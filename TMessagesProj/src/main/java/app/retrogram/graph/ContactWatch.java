package app.retrogram.graph;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Special contacts / change log (WP 6.6), a clean-room Graph Messenger feature (docs/plans/06-graph-features.md).
 *
 * <p>For the people you choose, Retrogram logs name, username, profile photo and phone changes and when they come online
 * or go offline, with an optional notification. It only sees what Telegram already sends this app (people you share a
 * chat with or have in contacts, within their privacy settings) and polls nothing. Hooks in {@code MessagesController}:
 * {@code putUser} (fresh user objects, not the cache) and the main-thread handlers of {@code updateUserStatus},
 * {@code updateUserName}, {@code updateUserPhoto} and {@code updateUserPhone}. A contact's name is taken only from
 * {@code updateUserName}: the user object carries the name you saved for them.</p>
 *
 * <p>Everything stays on the phone: the watched set and last known profiles in {@code retro_contact_watch} prefs, the log
 * in {@code files/retro_contact_watch_<user id>.log}, per Telegram user id.</p>
 */
public final class ContactWatch {

    private static final String PREFS = "retro_contact_watch";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_NOTIFY_PROFILE = "notifyProfile";
    private static final String KEY_NOTIFY_ONLINE = "notifyOnline";
    private static final String PREFIX_WATCHED = "watched_";
    private static final String PREFIX_STATE = "state_";
    private static final String CHANNEL = "retro_contact_watch";

    private static volatile boolean loaded;
    private static volatile boolean enabled;
    private static volatile boolean notifyProfile;
    private static volatile boolean notifyOnline;

    private static final long[] owner = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final DialogIdSet[] watched = new DialogIdSet[UserConfig.MAX_ACCOUNT_COUNT];
    private static final ContactWatchState[] states = new ContactWatchState[UserConfig.MAX_ACCOUNT_COUNT];
    private static final ContactWatchLog[] logs = new ContactWatchLog[UserConfig.MAX_ACCOUNT_COUNT];

    private static final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();

    private ContactWatch() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (ContactWatch.class) {
            if (!loaded) {
                SharedPreferences p = prefs();
                enabled = p.getBoolean(KEY_ENABLED, false);
                notifyProfile = p.getBoolean(KEY_NOTIFY_PROFILE, true);
                notifyOnline = p.getBoolean(KEY_NOTIFY_ONLINE, false);
                loaded = true;
            }
        }
    }

    // ---- settings ----

    public static boolean isEnabled() {
        ensureLoaded();
        return enabled;
    }

    public static void setEnabled(boolean value) {
        ensureLoaded();
        enabled = value;
        prefs().edit().putBoolean(KEY_ENABLED, value).apply();
        if (value) {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    takeBaselines(a);
                }
            }
        }
    }

    public static boolean notifyProfile() {
        ensureLoaded();
        return notifyProfile;
    }

    public static void setNotifyProfile(boolean value) {
        ensureLoaded();
        notifyProfile = value;
        prefs().edit().putBoolean(KEY_NOTIFY_PROFILE, value).apply();
    }

    public static boolean notifyOnline() {
        ensureLoaded();
        return notifyOnline;
    }

    public static void setNotifyOnline(boolean value) {
        ensureLoaded();
        notifyOnline = value;
        prefs().edit().putBoolean(KEY_NOTIFY_ONLINE, value).apply();
    }

    public static void addListener(Runnable r) {
        listeners.addIfAbsent(r);
    }

    public static void removeListener(Runnable r) {
        listeners.remove(r);
    }

    // ---- per account ----

    /** Loads (or reloads after an account switch) the account's set, state and log. UI thread. */
    private static boolean ensureAccount(int account) {
        long uid = UserConfig.getInstance(account).getClientUserId();
        if (uid == 0) {
            return false;
        }
        if (owner[account] != uid || watched[account] == null) {
            SharedPreferences p = prefs();
            watched[account] = DialogIdSet.parse(p.getString(PREFIX_WATCHED + uid, ""));
            ContactWatchState s = new ContactWatchState();
            s.load(p.getString(PREFIX_STATE + uid, ""));
            states[account] = s;
            ContactWatchLog log = new ContactWatchLog();
            try {
                File f = logFile(uid);
                if (f.exists()) {
                    log.load(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                }
            } catch (Throwable t) {
                FileLog.e(t);
            }
            logs[account] = log;
            owner[account] = uid;
        }
        return true;
    }

    private static File logFile(long uid) {
        return new File(ApplicationLoader.getFilesDirFixed(), "retro_contact_watch_" + uid + ".log");
    }

    public static DialogIdSet watchedIds(int account) {
        return ensureAccount(account) ? watched[account] : DialogIdSet.parse("");
    }

    public static boolean isWatched(int account, long userId) {
        return isEnabled() && ensureAccount(account) && watched[account].contains(userId);
    }

    public static void setWatched(int account, long userId, boolean watch) {
        if (!ensureAccount(account) || userId <= 0) {
            return;
        }
        DialogIdSet set = watch ? watched[account].with(userId) : watched[account].without(userId);
        watched[account] = set;
        SharedPreferences.Editor ed = prefs().edit().putString(PREFIX_WATCHED + owner[account], set.serialize());
        if (watch) {
            TLRPC.User user = MessagesController.getInstance(account).getUser(userId);
            if (user != null) {
                states[account].observe(userId, fromUser(user));
            }
        } else {
            states[account].forget(userId);
        }
        ed.putString(PREFIX_STATE + owner[account], states[account].serialize()).apply();
        notifyListeners();
    }

    /** Entries newest first; {@code userId} 0 = everyone. */
    public static List<ContactWatchLog.Entry> entries(int account, long userId) {
        return ensureAccount(account) ? logs[account].newestFirst(userId) : new ArrayList<>();
    }

    public static void clearLog(int account, long userId) {
        if (!ensureAccount(account)) {
            return;
        }
        if (userId == 0) {
            logs[account].clear();
        } else {
            logs[account].removeUser(userId);
        }
        rewriteLog(owner[account], logs[account].serialize());
        notifyListeners();
    }

    private static void takeBaselines(int account) {
        if (!ensureAccount(account)) {
            return;
        }
        MessagesController mc = MessagesController.getInstance(account);
        DialogIdSet set = watched[account];
        for (int i = 0; i < set.size(); i++) {
            TLRPC.User user = mc.getUser(set.get(i));
            if (user != null) {
                states[account].observe(user.id, fromUser(user));
            }
        }
        prefs().edit().putString(PREFIX_STATE + owner[account], states[account].serialize()).apply();
    }

    // ---- hooks (UI thread) ----

    /** {@code MessagesController.putUser}: a user object from the server (not the local cache). */
    public static void onUser(int account, TLRPC.User user, boolean fromCache) {
        if (fromCache || user == null || !isWatched(account, user.id)) {
            return;
        }
        handle(account, user.id, fromUser(user));
    }

    public static void onStatus(int account, long userId, TLRPC.UserStatus status) {
        if (!isWatched(account, userId)) {
            return;
        }
        Boolean online = onlineOf(status);
        if (online != null) {
            handle(account, userId, new ContactWatchState.Observation().online(online));
        }
    }

    public static void onName(int account, long userId, String first, String last, ArrayList<TLRPC.TL_username> usernames) {
        if (!isWatched(account, userId)) {
            return;
        }
        ContactWatchState.Observation o = new ContactWatchState.Observation().name(join(first, last));
        String u = "";
        if (usernames != null) {
            for (TLRPC.TL_username n : usernames) {
                if (n != null && n.active && n.username != null && !n.username.isEmpty()) {
                    u = n.username;
                    break;
                }
            }
        }
        o.username(u);
        handle(account, userId, o);
    }

    public static void onPhoto(int account, long userId, TLRPC.UserProfilePhoto photo) {
        if (!isWatched(account, userId)) {
            return;
        }
        handle(account, userId, new ContactWatchState.Observation().photo(photoId(photo)));
    }

    public static void onPhone(int account, long userId, String phone) {
        if (!isWatched(account, userId)) {
            return;
        }
        handle(account, userId, new ContactWatchState.Observation().phone(phone));
    }

    private static ContactWatchState.Observation fromUser(TLRPC.User user) {
        ContactWatchState.Observation o = new ContactWatchState.Observation();
        Boolean online = onlineOf(user.status);
        if (online != null) {
            o.online(online);
        }
        if (!user.min) {
            if (!user.contact) {
                o.name(join(user.first_name, user.last_name));
            }
            String u = UserObject.getPublicUsername(user);
            o.username(u == null ? "" : u);
            o.photo(photoId(user.photo));
            o.phone(user.phone);
        } else if (user.apply_min_photo) {
            o.photo(photoId(user.photo));
        }
        return o;
    }

    private static Boolean onlineOf(TLRPC.UserStatus status) {
        if (status instanceof TLRPC.TL_userStatusOnline) {
            return true;
        }
        if (status instanceof TLRPC.TL_userStatusOffline) {
            return false;
        }
        return null; // "recently" and friends: hidden by privacy, says nothing
    }

    private static long photoId(TLRPC.UserProfilePhoto photo) {
        return photo == null || photo instanceof TLRPC.TL_userProfilePhotoEmpty ? 0 : photo.photo_id;
    }

    private static String join(String first, String last) {
        String f = first == null ? "" : first.trim();
        String l = last == null ? "" : last.trim();
        return l.isEmpty() ? f : f.isEmpty() ? l : f + " " + l;
    }

    private static void handle(int account, long userId, ContactWatchState.Observation o) {
        try {
            List<ContactWatchState.Change> changes = states[account].observe(userId, o);
            if (changes.isEmpty()) {
                return;
            }
            long now = System.currentTimeMillis();
            long uid = owner[account];
            StringBuilder lines = new StringBuilder();
            boolean trimmed = false;
            for (ContactWatchState.Change c : changes) {
                ContactWatchLog.Entry e = new ContactWatchLog.Entry(now, userId, c.type, c.oldValue, c.newValue);
                trimmed |= logs[account].add(e);
                lines.append(e.toLine()).append('\n');
                maybeNotify(account, e);
            }
            boolean profileChanged = false;
            for (ContactWatchState.Change c : changes) {
                if (c.type != ContactWatchState.ONLINE && c.type != ContactWatchState.OFFLINE) {
                    profileChanged = true;
                    break;
                }
            }
            if (profileChanged) {
                prefs().edit().putString(PREFIX_STATE + uid, states[account].serialize()).apply();
            }
            if (trimmed) {
                rewriteLog(uid, logs[account].serialize());
            } else {
                appendLog(uid, lines.toString());
            }
            notifyListeners();
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    private static void notifyListeners() {
        for (Runnable r : listeners) {
            r.run();
        }
    }

    private static void appendLog(long uid, String text) {
        Utilities.globalQueue.postRunnable(() -> write(logFile(uid), text, true));
    }

    private static void rewriteLog(long uid, String text) {
        Utilities.globalQueue.postRunnable(() -> write(logFile(uid), text, false));
    }

    private static void write(File f, String text, boolean append) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f, append), StandardCharsets.UTF_8)) {
            w.write(text);
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    // ---- text and notifications ----

    /** What happened, without the person's name ("changed profile photo"). */
    public static String describe(ContactWatchLog.Entry e) {
        switch (e.type) {
            case ContactWatchState.NAME:
                return LocaleController.formatString(R.string.RetroWatchName, e.oldValue, e.newValue);
            case ContactWatchState.USERNAME:
                if (e.newValue.isEmpty()) {
                    return LocaleController.formatString(R.string.RetroWatchUsernameRemoved, e.oldValue);
                } else if (e.oldValue.isEmpty()) {
                    return LocaleController.formatString(R.string.RetroWatchUsernameSet, e.newValue);
                }
                return LocaleController.formatString(R.string.RetroWatchUsername, e.oldValue, e.newValue);
            case ContactWatchState.PHOTO:
                if ("0".equals(e.newValue)) {
                    return LocaleController.getString(R.string.RetroWatchPhotoRemoved);
                } else if ("0".equals(e.oldValue)) {
                    return LocaleController.getString(R.string.RetroWatchPhotoSet);
                }
                return LocaleController.getString(R.string.RetroWatchPhoto);
            case ContactWatchState.PHONE:
                return LocaleController.formatString(R.string.RetroWatchPhone, e.oldValue, e.newValue);
            case ContactWatchState.ONLINE:
                return LocaleController.getString(R.string.RetroWatchOnline);
            case ContactWatchState.OFFLINE:
                return LocaleController.getString(R.string.RetroWatchOffline);
            default:
                return "";
        }
    }

    private static void maybeNotify(int account, ContactWatchLog.Entry e) {
        boolean status = e.type == ContactWatchState.ONLINE || e.type == ContactWatchState.OFFLINE;
        if (status ? !(notifyOnline() && e.type == ContactWatchState.ONLINE) : !notifyProfile()) {
            return;
        }
        // A hidden or locked chat gives nothing away in the notification shade.
        if (PrivateChats.isHidden(account, e.userId) || PrivateChats.isLocked(account, e.userId)) {
            return;
        }
        try {
            Context ctx = ApplicationLoader.applicationContext;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm.getNotificationChannel(CHANNEL) == null) {
                    NotificationChannel ch = new NotificationChannel(CHANNEL, LocaleController.getString(R.string.RetroWatch), NotificationManager.IMPORTANCE_DEFAULT);
                    ch.setShowBadge(false);
                    nm.createNotificationChannel(ch);
                }
            }
            TLRPC.User user = MessagesController.getInstance(account).getUser(e.userId);
            String name = user != null ? UserObject.getUserName(user) : String.valueOf(e.userId);
            Intent intent = new Intent(ctx, LaunchActivity.class);
            intent.setAction("com.tmessages.openchat" + Math.random() + Integer.MAX_VALUE);
            intent.putExtra("userId", e.userId);
            intent.putExtra("currentAccount", account);
            intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
            PendingIntent pi = PendingIntent.getActivity(ctx, (int) (e.userId & 0x7fffffff), intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.notification)
                    .setContentTitle(name)
                    .setContentText(describe(e))
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT);
            NotificationManagerCompat.from(ctx).notify("retro_watch_" + account, (int) (e.userId & 0x7fffffff), b.build());
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }
}
