package app.retrogram.graph;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.ProfileActivity;
import org.telegram.ui.TopicsFragment;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Locked chats (WP 6.1) and hidden chats (WP 6.2), clean-room Graph Messenger features (docs/plans/06-graph-features.md).
 *
 * <ul>
 * <li><b>Locked chat</b>: opening it (chat, forum topic list or profile) shows {@link ChatLockGateActivity} first. The gate is put in
 *     place in {@code ActionBarLayout.presentFragment} / {@code addFragmentToStack}, so every way into a chat (list, search, links,
 *     notifications, shortcuts, bubbles) passes it. The chat's notifications show neither the sender nor the text. Messages
 *     are <i>not</i> encrypted on the device: the lock only covers the screens.</li>
 * <li><b>Hidden chat</b>: left out of every chat list, folder, the archive, the share and forward lists, search, recent searches and
 *     the top-people row. It still receives messages. Its notifications are off, or shown without name and text. The list
 *     of hidden chats opens after the code is entered: long-press on the chat list title, or Settings → Retrogram.</li>
 * </ul>
 * Both features share one code ({@link PrivateChatsCode}), are off by default and need the code to be turned off.
 * The sets are stored per Telegram user id, so they follow the account when account slots move.
 */
public final class PrivateChats {

    private static final String PREFS = "retro_private_chats";
    private static final String KEY_CODE = "code";
    private static final String KEY_CODE_TYPE = "codeType";
    private static final String KEY_LOCK_ENABLED = "lockEnabled";
    private static final String KEY_HIDDEN_ENABLED = "hiddenEnabled";
    private static final String KEY_RELOCK = "relockTimeout";
    private static final String KEY_BIOMETRIC = "biometric";
    private static final String KEY_HIDDEN_NOTIFICATIONS = "hiddenNotifications";
    private static final String KEY_TITLE_GESTURE = "titleGesture";
    private static final String PREFIX_LOCKED = "locked_";
    private static final String PREFIX_HIDDEN = "hidden_";

    public static final int RELOCK_IMMEDIATELY = 0;
    public static final int RELOCK_1_MIN = 1;
    public static final int RELOCK_5_MIN = 2;
    public static final int RELOCK_1_HOUR = 3;
    private static final long[] RELOCK_MS = {0, 60_000L, 5 * 60_000L, 60 * 60_000L};

    public static final int HIDDEN_NOTIFY_OFF = 0;
    public static final int HIDDEN_NOTIFY_ANONYMOUS = 1;

    private static volatile boolean loaded;
    private static volatile boolean lockEnabled;
    private static volatile boolean hiddenEnabled;
    private static volatile int hiddenNotifications;

    private static final long[] cacheOwner = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final DialogIdSet[] lockedCache = new DialogIdSet[UserConfig.MAX_ACCOUNT_COUNT];
    private static final DialogIdSet[] hiddenCache = new DialogIdSet[UserConfig.MAX_ACCOUNT_COUNT];

    private static final PrivateChatsLockState state = new PrivateChatsLockState(0);
    /** Chat screens counted as open in {@link #state}, with their key. */
    private static final WeakHashMap<BaseFragment, String> openScreens = new WeakHashMap<>();

    private PrivateChats() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (PrivateChats.class) {
            if (loaded) {
                return;
            }
            SharedPreferences p = prefs();
            boolean hasCode = p.contains(KEY_CODE);
            lockEnabled = hasCode && p.getBoolean(KEY_LOCK_ENABLED, false);
            hiddenEnabled = hasCode && p.getBoolean(KEY_HIDDEN_ENABLED, false);
            hiddenNotifications = p.getInt(KEY_HIDDEN_NOTIFICATIONS, HIDDEN_NOTIFY_OFF);
            state.setTimeoutMs(RELOCK_MS[clampRelock(p.getInt(KEY_RELOCK, RELOCK_IMMEDIATELY))]);
            loaded = true;
        }
    }

    private static int clampRelock(int v) {
        return v < 0 || v >= RELOCK_MS.length ? RELOCK_IMMEDIATELY : v;
    }

    private static long now() {
        return SystemClock.elapsedRealtime();
    }

    // ------------------------------------------------------------------------------------------------ settings

    public static boolean hasCode() {
        return prefs().contains(KEY_CODE);
    }

    public static int codeType() {
        return prefs().getInt(KEY_CODE_TYPE, PrivateChatsCode.TYPE_PIN);
    }

    /** Stores a new code (already validated by the caller). */
    public static void setCode(int type, String code) {
        prefs().edit().putString(KEY_CODE, PrivateChatsCode.hash(code)).putInt(KEY_CODE_TYPE, type).apply();
        loaded = false;
    }

    /** Checks [code]. Slow (PBKDF2): call it off the UI thread. Does not count attempts; see {@link #onCodeResult}. */
    public static boolean checkCode(String code) {
        return PrivateChatsCode.verify(code, prefs().getString(KEY_CODE, null));
    }

    /** Milliseconds before another code may be tried. */
    public static long codeBlockedFor() {
        return state.blockedFor(now());
    }

    public static void onCodeResult(boolean right) {
        if (right) {
            state.onRightCode();
        } else {
            state.onWrongCode(now());
        }
    }

    public static boolean isLockEnabled() {
        ensureLoaded();
        return lockEnabled;
    }

    public static boolean isHiddenEnabled() {
        ensureLoaded();
        return hiddenEnabled;
    }

    public static void setLockEnabled(boolean enabled) {
        prefs().edit().putBoolean(KEY_LOCK_ENABLED, enabled).apply();
        loaded = false;
        state.lockAll();
        refreshAll();
    }

    public static void setHiddenEnabled(boolean enabled) {
        prefs().edit().putBoolean(KEY_HIDDEN_ENABLED, enabled).apply();
        loaded = false;
        refreshAll();
    }

    public static int relockTimeout() {
        return clampRelock(prefs().getInt(KEY_RELOCK, RELOCK_IMMEDIATELY));
    }

    public static void setRelockTimeout(int value) {
        prefs().edit().putInt(KEY_RELOCK, clampRelock(value)).apply();
        loaded = false;
        ensureLoaded();
    }

    public static boolean biometricEnabled() {
        return prefs().getBoolean(KEY_BIOMETRIC, false);
    }

    public static void setBiometricEnabled(boolean enabled) {
        prefs().edit().putBoolean(KEY_BIOMETRIC, enabled).apply();
    }

    public static int hiddenNotifications() {
        ensureLoaded();
        return hiddenNotifications;
    }

    public static void setHiddenNotifications(int mode) {
        prefs().edit().putInt(KEY_HIDDEN_NOTIFICATIONS, mode).apply();
        loaded = false;
    }

    public static boolean titleGestureEnabled() {
        return prefs().getBoolean(KEY_TITLE_GESTURE, true);
    }

    public static void setTitleGestureEnabled(boolean enabled) {
        prefs().edit().putBoolean(KEY_TITLE_GESTURE, enabled).apply();
    }

    // ------------------------------------------------------------------------------------------------ sets

    private static long owner(int account) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) {
            return 0;
        }
        return UserConfig.getInstance(account).getClientUserId();
    }

    private static void loadSets(int account, long owner) {
        SharedPreferences p = prefs();
        lockedCache[account] = DialogIdSet.parse(p.getString(PREFIX_LOCKED + owner, null));
        hiddenCache[account] = DialogIdSet.parse(p.getString(PREFIX_HIDDEN + owner, null));
        cacheOwner[account] = owner;
    }

    /** The account's locked chats, whether or not the feature is on. */
    public static DialogIdSet lockedIds(int account) {
        long owner = owner(account);
        if (owner == 0) {
            return DialogIdSet.EMPTY;
        }
        synchronized (cacheOwner) {
            if (cacheOwner[account] != owner || lockedCache[account] == null) {
                loadSets(account, owner);
            }
            return lockedCache[account];
        }
    }

    /** The account's hidden chats, whether or not the feature is on. */
    public static DialogIdSet hiddenIds(int account) {
        long owner = owner(account);
        if (owner == 0) {
            return DialogIdSet.EMPTY;
        }
        synchronized (cacheOwner) {
            if (cacheOwner[account] != owner || hiddenCache[account] == null) {
                loadSets(account, owner);
            }
            return hiddenCache[account];
        }
    }

    public static boolean isLocked(int account, long dialogId) {
        return dialogId != 0 && isLockEnabled() && lockedIds(account).contains(dialogId);
    }

    /** Hot path: asked for every dialog while the chat list is sorted. */
    public static boolean isHidden(int account, long dialogId) {
        return dialogId != 0 && isHiddenEnabled() && hiddenIds(account).contains(dialogId);
    }

    public static void setLocked(int account, long dialogId, boolean locked) {
        long owner = owner(account);
        if (owner == 0 || dialogId == 0) {
            return;
        }
        synchronized (cacheOwner) {
            DialogIdSet set = lockedIds(account);
            set = locked ? set.with(dialogId) : set.without(dialogId);
            lockedCache[account] = set;
            prefs().edit().putString(PREFIX_LOCKED + owner, set.serialize()).apply();
        }
        state.lock(key(account, dialogId));
        refresh(account, dialogId);
    }

    public static void setHidden(int account, long dialogId, boolean hidden) {
        long owner = owner(account);
        if (owner == 0 || dialogId == 0) {
            return;
        }
        synchronized (cacheOwner) {
            DialogIdSet set = hiddenIds(account);
            set = hidden ? set.with(dialogId) : set.without(dialogId);
            hiddenCache[account] = set;
            prefs().edit().putString(PREFIX_HIDDEN + owner, set.serialize()).apply();
        }
        if (hidden) {
            removeHiddenTopPeers(account, MediaDataController.getInstance(account).hints);
        }
        refresh(account, dialogId);
    }

    private static void refresh(int account, long dialogId) {
        // Folder / archive unread counters are kept by MessagesStorage; recount them without (or with) the hidden chats.
        MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            try {
                storage.resetAllUnreadCounters(false);
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
        AndroidUtilities.runOnUIThread(() -> {
            MessagesController mc = MessagesController.getInstance(account);
            mc.sortDialogs(null);
            NotificationCenter nc = NotificationCenter.getInstance(account);
            nc.postNotificationName(NotificationCenter.dialogsNeedReload);
            nc.postNotificationName(NotificationCenter.reloadHints);
            ContactsController.getInstance(account).retroRebuildSections();
            if (dialogId != 0 && (isHidden(account, dialogId) || isLocked(account, dialogId))) {
                NotificationsController.getInstance(account).removeNotificationsForDialog(dialogId);
            }
        });
    }

    private static void refreshAll() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                refresh(a, 0);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ hooks: lists

    /** Removes hidden users and chats from the "top people" list (MediaDataController.hints) in place. */
    public static void removeHiddenTopPeers(int account, List<TLRPC.TL_topPeer> peers) {
        if (peers == null || !isHiddenEnabled() || hiddenIds(account).isEmpty()) {
            return;
        }
        for (int i = peers.size() - 1; i >= 0; i--) {
            TLRPC.TL_topPeer p = peers.get(i);
            if (p == null || p.peer == null) {
                continue;
            }
            long did = p.peer.user_id != 0 ? p.peer.user_id : p.peer.channel_id != 0 ? -p.peer.channel_id : -p.peer.chat_id;
            if (isHidden(account, did)) {
                peers.remove(i);
            }
        }
    }

    /**
     * The contact list without the people whose private chat is hidden: a new list when someone is left out, otherwise
     * [contacts] itself. For screens that list or search {@code ContactsController.contacts} (the alphabetical sections are
     * already built without them). Not used for story privacy lists, so a hidden person can still be excluded there.
     */
    public static List<TLRPC.TL_contact> visibleContacts(int account, List<TLRPC.TL_contact> contacts) {
        if (contacts == null || !isHiddenEnabled()) {
            return contacts;
        }
        return hiddenIds(account).filterOut(contacts, c -> c.user_id);
    }

    /** Whether a search result object (user, chat or secret chat) is a hidden chat. */
    public static boolean isHiddenObject(int account, Object obj) {
        if (!isHiddenEnabled()) {
            return false;
        }
        if (obj instanceof TLRPC.User) {
            return isHidden(account, ((TLRPC.User) obj).id);
        } else if (obj instanceof TLRPC.Chat) {
            return isHidden(account, -((TLRPC.Chat) obj).id);
        } else if (obj instanceof TLRPC.EncryptedChat) {
            return isHidden(account, DialogObject.makeEncryptedDialogId(((TLRPC.EncryptedChat) obj).id));
        } else if (obj instanceof TLRPC.Dialog) {
            return isHidden(account, ((TLRPC.Dialog) obj).id);
        }
        return false;
    }

    /** Removes hidden chats from a local search result and its parallel list of names. */
    public static void removeHiddenSearchResults(int account, ArrayList<Object> result, ArrayList<CharSequence> names) {
        if (result == null || !isHiddenEnabled() || hiddenIds(account).isEmpty()) {
            return;
        }
        for (int i = result.size() - 1; i >= 0; i--) {
            if (isHiddenObject(account, result.get(i))) {
                result.remove(i);
                if (names != null && i < names.size()) {
                    names.remove(i);
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ hooks: notifications

    /** Notifications of this chat are not shown at all (hidden chat, notifications off). */
    public static boolean muteNotifications(int account, long dialogId) {
        return isHidden(account, dialogId) && hiddenNotifications() == HIDDEN_NOTIFY_OFF;
    }

    /** Notifications of this chat show neither the sender, the chat name nor the text, and have no reply action. */
    public static boolean redactNotifications(int account, long dialogId) {
        return isLocked(account, dialogId) || isHidden(account, dialogId);
    }

    // ------------------------------------------------------------------------------------------------ hooks: navigation

    static String key(int account, long dialogId) {
        return owner(account) + ":" + dialogId;
    }

    /** The dialog a chat-like screen shows, or 0 for any other screen. Reads only the arguments (before onFragmentCreate). */
    public static long dialogIdOf(BaseFragment fragment) {
        if (fragment == null) {
            return 0;
        }
        Bundle args = fragment.getArguments();
        if (args == null) {
            return 0;
        }
        if (fragment instanceof ChatActivity) {
            int encId = args.getInt("enc_id", 0);
            if (encId != 0) {
                return DialogObject.makeEncryptedDialogId(encId);
            }
            long userId = args.getLong("user_id", 0);
            if (userId != 0) {
                return userId;
            }
            long chatId = args.getLong("chat_id", 0);
            return chatId != 0 ? -chatId : 0;
        } else if (fragment instanceof TopicsFragment) {
            long chatId = args.getLong("chat_id", 0);
            return chatId != 0 ? -chatId : 0;
        } else if (fragment instanceof ProfileActivity) {
            if (args.getBoolean("my_profile", false)) {
                return 0;
            }
            long dialogId = args.getLong("dialog_id", 0);
            if (DialogObject.isEncryptedDialog(dialogId)) {
                return dialogId;
            }
            long userId = args.getLong("user_id", 0);
            if (userId != 0) {
                return userId;
            }
            long chatId = args.getLong("chat_id", 0);
            return chatId != 0 ? -chatId : 0;
        }
        return 0;
    }

    /**
     * Called by {@code ActionBarLayout} before a screen is shown. Returns the gate to show instead when [fragment] is a
     * locked chat that is not unlocked, otherwise null.
     */
    public static BaseFragment gateFor(BaseFragment fragment) {
        if (fragment == null || fragment instanceof ChatLockGateActivity || !isLockEnabled()) {
            return null;
        }
        long dialogId = dialogIdOf(fragment);
        if (dialogId == 0) {
            return null;
        }
        int account = fragment.getCurrentAccount();
        if (!isLocked(account, dialogId) || state.isUnlocked(key(account, dialogId), now())) {
            return null;
        }
        return new ChatLockGateActivity(fragment, account, dialogId);
    }

    /** Called by {@code ActionBarLayout} once a screen was created and is being shown. */
    public static void onScreenShown(BaseFragment fragment) {
        if (fragment == null || fragment instanceof ChatLockGateActivity || !isLockEnabled()) {
            return;
        }
        long dialogId = dialogIdOf(fragment);
        if (dialogId == 0) {
            return;
        }
        int account = fragment.getCurrentAccount();
        if (!isLocked(account, dialogId)) {
            return;
        }
        String k = key(account, dialogId);
        synchronized (openScreens) {
            if (openScreens.containsKey(fragment)) {
                return;
            }
            state.onOpened(k, now());
            if (state.isUnlocked(k, now())) {
                openScreens.put(fragment, k);
            }
        }
    }

    /** Called from {@code BaseFragment.onFragmentDestroy()}. */
    public static void onScreenDestroyed(BaseFragment fragment) {
        String k;
        synchronized (openScreens) {
            if (openScreens.isEmpty()) {
                return;
            }
            k = openScreens.remove(fragment);
        }
        if (k != null) {
            state.onClosed(k, now());
        }
    }

    /** The code (or a fingerprint) was accepted for this chat. */
    static void unlock(int account, long dialogId) {
        state.unlock(key(account, dialogId), now());
    }

    // ------------------------------------------------------------------------------------------------ hooks: app lifecycle

    /** {@code LaunchActivity.onPause()}. */
    public static void onAppPaused() {
        if (loaded && lockEnabled) {
            state.onBackground(now());
        }
    }

    /**
     * {@code LaunchActivity.onActivityResult} / {@code onRequestPermissionsResult}: the pause was a picker, camera or permission
     * dialog the app opened itself (they report back before onResume), so it does not lock chats. Telegram's own passcode does the same.
     */
    public static void onReturnedFromOwnActivity() {
        state.cancelBackground();
    }

    /** {@code LaunchActivity.onResume()}: locks chats again after the timeout and covers a locked chat that is still on screen. */
    public static void onAppResumed(INavigationLayout... layouts) {
        if (!isLockEnabled() || !state.onForeground(now())) {
            return;
        }
        synchronized (openScreens) {
            openScreens.clear();
        }
        for (INavigationLayout layout : layouts) {
            try {
                coverIfNeeded(layout);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    private static void coverIfNeeded(INavigationLayout layout) {
        if (layout == null) {
            return;
        }
        List<BaseFragment> stack = layout.getFragmentStack();
        if (stack == null || stack.isEmpty()) {
            return;
        }
        BaseFragment last = stack.get(stack.size() - 1);
        if (last instanceof ChatLockGateActivity) {
            return;
        }
        for (int i = 0; i < stack.size(); i++) {
            BaseFragment f = stack.get(i);
            long dialogId = dialogIdOf(f);
            if (dialogId != 0 && isLocked(f.getCurrentAccount(), dialogId)) {
                layout.presentFragment(new INavigationLayout.NavigationParams(ChatLockGateActivity.cover(f, f.getCurrentAccount(), dialogId)).setNoAnimation(true));
                return;
            }
        }
    }
}
