package app.retrogram.tweaks;

import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.retrogram.RetroConfig;

/**
 * Snooze a chat: mute it and move it to the archive for a while, then bring it back (seen in the ulu web client and
 * Inugram's feature list; written here from scratch). Telegram's own mute timer ends the mute; this class moves the
 * chat back out of the archive when the time is up: on a timer while the app runs, else the next time the chat list
 * opens. Stored per account in the main settings as {@link SnoozeRules} text.
 */
public final class ChatSnooze {

    private ChatSnooze() {
    }

    private static final String KEY = "retro_snoozed_chats";
    private static final Runnable[] timers = new Runnable[UserConfig.MAX_ACCOUNT_COUNT];

    public static boolean enabled() {
        return RetroConfig.chatSnooze.Bool();
    }

    /** Whether "Snooze" fits the selection: not Saved Messages. */
    public static boolean canSnooze(int account, List<Long> dialogIds) {
        if (dialogIds == null || dialogIds.isEmpty()) {
            return false;
        }
        long self = UserConfig.getInstance(account).getClientUserId();
        for (long did : dialogIds) {
            if (did == self) {
                return false;
            }
        }
        return true;
    }

    /** Lets the user pick how long, then snoozes the chats. {@code done} runs after the choice. */
    public static void pick(BaseFragment fragment, ArrayList<Long> dialogIds, Runnable done) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        CharSequence[] labels = new CharSequence[SnoozeRules.DURATIONS.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = label(SnoozeRules.DURATIONS[i]);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.RetroSnoozeFor));
        builder.setItems(labels, (dialog, which) -> {
            snooze(fragment, dialogIds, SnoozeRules.DURATIONS[which]);
            if (done != null) {
                done.run();
            }
        });
        fragment.showDialog(builder.create());
    }

    private static String label(int seconds) {
        if (seconds % (7 * 24 * 3600) == 0) {
            return LocaleController.formatPluralString("Weeks", seconds / (7 * 24 * 3600));
        } else if (seconds % (24 * 3600) == 0) {
            return LocaleController.formatPluralString("Days", seconds / (24 * 3600));
        }
        return LocaleController.formatPluralString("Hours", seconds / 3600);
    }

    public static void snooze(BaseFragment fragment, ArrayList<Long> dialogIds, int seconds) {
        int account = fragment.getCurrentAccount();
        if (!canSnooze(account, dialogIds)) {
            return;
        }
        int until = ConnectionsManager.getInstance(account).getCurrentTime() + seconds;
        Map<Long, Integer> map = load(account);
        ArrayList<Long> ids = new ArrayList<>(dialogIds);
        for (long did : ids) {
            NotificationsController.getInstance(account).muteUntil(did, 0, seconds);
            map.put(did, until);
        }
        save(account, map);
        MessagesController.getInstance(account).addDialogToFolder(ids, 1, -1, null, 0);
        schedule(account, map);
        String text = ids.size() == 1
                ? LocaleController.formatString(R.string.RetroSnoozedUntil, LocaleController.formatDateTime(until, true))
                : LocaleController.formatPluralString("RetroSnoozedChatsUntil", ids.size(), LocaleController.formatDateTime(until, true));
        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.ic_mute, text).show();
    }

    /** Brings back chats whose snooze has ended. Cheap when nothing is snoozed; runs whatever the switch says. */
    public static void check(int account) {
        try {
            Map<Long, Integer> map = load(account);
            if (map.isEmpty()) {
                return;
            }
            int now = ConnectionsManager.getInstance(account).getCurrentTime();
            MessagesController controller = MessagesController.getInstance(account);
            ArrayList<Long> unarchive = new ArrayList<>();
            boolean changed = false;
            for (long did : SnoozeRules.due(map, now)) {
                TLRPC.Dialog dialog = controller.dialogs_dict.get(did);
                if (dialog != null) {
                    if (dialog.folder_id == 1) {
                        unarchive.add(did);
                    }
                    map.remove(did);
                    changed = true;
                } else if (now - map.get(did) > SnoozeRules.FORGET_AFTER) {
                    map.remove(did); // the chat is gone
                    changed = true;
                }
                // else: chats not loaded yet; try again next time
            }
            if (changed) {
                save(account, map);
            }
            if (!unarchive.isEmpty()) {
                controller.addDialogToFolder(unarchive, 0, -1, null, 0);
            }
            schedule(account, map);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void schedule(int account, Map<Long, Integer> map) {
        if (account < 0 || account >= timers.length) {
            return;
        }
        if (timers[account] != null) {
            AndroidUtilities.cancelRunOnUIThread(timers[account]);
            timers[account] = null;
        }
        int delay = SnoozeRules.nextDelay(map, ConnectionsManager.getInstance(account).getCurrentTime());
        if (delay >= 0) {
            Runnable timer = () -> {
                timers[account] = null;
                check(account);
            };
            timers[account] = timer;
            AndroidUtilities.runOnUIThread(timer, Math.min(delay, 24 * 3600) * 1000L + 1000L);
        }
    }

    private static Map<Long, Integer> load(int account) {
        return SnoozeRules.parse(MessagesController.getMainSettings(account).getString(KEY, ""));
    }

    private static void save(int account, Map<Long, Integer> map) {
        SharedPreferences.Editor editor = MessagesController.getMainSettings(account).edit();
        if (map.isEmpty()) {
            editor.remove(KEY);
        } else {
            editor.putString(KEY, SnoozeRules.format(map));
        }
        editor.apply();
    }
}
