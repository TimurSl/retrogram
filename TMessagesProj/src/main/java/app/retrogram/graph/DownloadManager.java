package app.retrogram.graph;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.Bulletin;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;

/**
 * Download manager (WP 6.5), a clean-room Graph Messenger feature (docs/plans/06-graph-features.md).
 *
 * <p>Builds on Telegram's own list of manual downloads ({@code DownloadController.downloadingFiles}, the files you
 * tapped to download, kept across restarts) and adds rules on top: only on Wi-Fi and / or only in a time window. While a
 * rule says no, running downloads are paused ({@code FileLoader.cancelLoadFile}, which keeps the partial file) and
 * remembered as "held"; when the rules allow again exactly those are resumed. Downloads paused by you stay paused. A
 * download you start or resume by hand while a rule says no can be let through ("Download now").</p>
 *
 * <p>Auto-download (photos in chats and so on) is not touched: Telegram's own data settings decide that. Downloads run
 * only while the app runs, so a night window needs the app alive at night.</p>
 */
public final class DownloadManager {

    private static final String PREFS = "retro_downloads";
    private static final String KEY_WIFI_ONLY = "wifiOnly";
    private static final String KEY_SCHEDULED = "scheduled";
    private static final String KEY_FROM = "from";
    private static final String KEY_TO = "to";
    private static final String PREFIX_HELD = "held_";
    private static final long TICK_MS = 30_000L;

    public static final int STATUS_DOWNLOADING = 0;
    public static final int STATUS_PAUSED = 1;
    public static final int STATUS_WAIT_WIFI = 2;
    public static final int STATUS_WAIT_SCHEDULE = 3;

    private static final DownloadPolicy policy = new DownloadPolicy();
    private static boolean loaded;
    private static boolean started;
    private static ConnectivityManager.NetworkCallback networkCallback;
    private static volatile boolean onWifi;

    private static final long[] heldOwner = new long[UserConfig.MAX_ACCOUNT_COUNT];
    @SuppressWarnings("unchecked")
    private static final HashSet<Long>[] held = new HashSet[UserConfig.MAX_ACCOUNT_COUNT];
    /** Let through by hand while a rule says no; until done, not stored. */
    private static final HashSet<Long> exempt = new HashSet<>();

    private static final Runnable tick = new Runnable() {
        @Override
        public void run() {
            reevaluateAll();
            if (started && policy.scheduled) {
                AndroidUtilities.runOnUIThread(this, TICK_MS);
            }
        }
    };

    private DownloadManager() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        SharedPreferences p = prefs();
        policy.wifiOnly = p.getBoolean(KEY_WIFI_ONLY, false);
        policy.scheduled = p.getBoolean(KEY_SCHEDULED, false);
        policy.fromMinute = p.getInt(KEY_FROM, 60);
        policy.toMinute = p.getInt(KEY_TO, 7 * 60);
        loaded = true;
    }

    // ---- settings (UI thread) ----

    public static boolean wifiOnly() {
        ensureLoaded();
        return policy.wifiOnly;
    }

    public static boolean scheduled() {
        ensureLoaded();
        return policy.scheduled;
    }

    public static int fromMinute() {
        ensureLoaded();
        return policy.fromMinute;
    }

    public static int toMinute() {
        ensureLoaded();
        return policy.toMinute;
    }

    public static void setWifiOnly(boolean value) {
        ensureLoaded();
        policy.wifiOnly = value;
        prefs().edit().putBoolean(KEY_WIFI_ONLY, value).apply();
        restart();
    }

    public static void setScheduled(boolean value) {
        ensureLoaded();
        policy.scheduled = value;
        prefs().edit().putBoolean(KEY_SCHEDULED, value).apply();
        restart();
    }

    public static void setWindow(int from, int to) {
        ensureLoaded();
        policy.fromMinute = from;
        policy.toMinute = to;
        prefs().edit().putInt(KEY_FROM, from).putInt(KEY_TO, to).apply();
        restart();
    }

    // ---- watching the network and the clock ----

    private static void restart() {
        stop();
        ensureStarted();
        reevaluateAll();
    }

    private static void ensureStarted() {
        ensureLoaded();
        if (started || policy.isIdle()) {
            return;
        }
        started = true;
        onWifi = checkWifi();
        try {
            ConnectivityManager cm = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    changed();
                }

                @Override
                public void onLost(Network network) {
                    changed();
                }

                @Override
                public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    changed();
                }

                private void changed() {
                    AndroidUtilities.runOnUIThread(() -> {
                        boolean now = checkWifi();
                        if (now != onWifi) {
                            onWifi = now;
                            reevaluateAll();
                        }
                    });
                }
            };
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (Throwable t) {
            FileLog.e(t);
            networkCallback = null;
        }
        if (policy.scheduled) {
            AndroidUtilities.runOnUIThread(tick, TICK_MS);
        }
    }

    private static void stop() {
        if (!started) {
            return;
        }
        started = false;
        AndroidUtilities.cancelRunOnUIThread(tick);
        if (networkCallback != null) {
            try {
                ConnectivityManager cm = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
                cm.unregisterNetworkCallback(networkCallback);
            } catch (Throwable ignore) {
            }
            networkCallback = null;
        }
    }

    private static boolean checkWifi() {
        try {
            ConnectivityManager cm = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
        } catch (Throwable t) {
            return false;
        }
    }

    private static int minuteNow() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    /** {@link DownloadPolicy#ALLOWED} or why downloads wait now. */
    public static int state() {
        ensureLoaded();
        if (policy.isIdle()) {
            return DownloadPolicy.ALLOWED;
        }
        return policy.check(started ? onWifi : checkWifi(), minuteNow());
    }

    public static int minutesUntilOpen() {
        ensureLoaded();
        return policy.minutesUntilOpen(minuteNow());
    }

    // ---- held set per account ----

    private static HashSet<Long> held(int account) {
        long uid = UserConfig.getInstance(account).getClientUserId();
        if (held[account] == null || heldOwner[account] != uid) {
            HashSet<Long> set = new HashSet<>();
            if (uid != 0) {
                DialogIdSet stored = DialogIdSet.parse(prefs().getString(PREFIX_HELD + uid, ""));
                for (int i = 0; i < stored.size(); i++) {
                    set.add(stored.get(i));
                }
            }
            held[account] = set;
            heldOwner[account] = uid;
        }
        return held[account];
    }

    private static void saveHeld(int account) {
        long uid = heldOwner[account];
        if (uid != 0) {
            prefs().edit().putString(PREFIX_HELD + uid, DialogIdSet.of(held(account)).serialize()).apply();
        }
    }

    // ---- enforcing ----

    private static void reevaluateAll() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                reevaluate(a);
            }
        }
    }

    private static void reevaluate(int account) {
        try {
            DownloadController dc = DownloadController.getInstance(account);
            FileLoader fl = FileLoader.getInstance(account);
            boolean allowed = state() == DownloadPolicy.ALLOWED;
            ArrayList<DownloadPolicy.Item> items = new ArrayList<>();
            ArrayList<MessageObject> objects = new ArrayList<>();
            for (MessageObject mo : new ArrayList<>(dc.downloadingFiles)) {
                TLRPC.Document doc = mo == null ? null : mo.getDocument();
                if (doc == null || exempt.contains(doc.id)) {
                    continue;
                }
                items.add(new DownloadPolicy.Item(doc.id, fl.isLoadingFile(mo.getFileName())));
                objects.add(mo);
            }
            HashSet<Long> h = held(account);
            HashSet<Long> before = new HashSet<>(h);
            DownloadPolicy.Actions actions = DownloadPolicy.plan(items, h, allowed);
            for (MessageObject mo : objects) {
                long id = mo.getDocument().id;
                if (actions.pause.contains(id)) {
                    fl.cancelLoadFile(mo.getDocument());
                } else if (actions.resume.contains(id)) {
                    load(fl, mo);
                }
            }
            if (!actions.isEmpty() || !before.equals(h)) {
                saveHeld(account);
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.onDownloadingFilesChanged);
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    private static void load(FileLoader fl, MessageObject mo) {
        mo.putInDownloadsStore = true;
        fl.loadFile(mo.getDocument(), mo, FileLoader.PRIORITY_NORMAL, 0);
    }

    // ---- hooks (UI thread) ----

    /** {@code DownloadController.loadDownloadingFiles}: the stored list is back after a start. */
    public static void onListLoaded(int account) {
        ensureLoaded();
        if (policy.isIdle() && held(account).isEmpty()) {
            return;
        }
        ensureStarted();
        reevaluate(account);
    }

    /** {@code DownloadController.startDownloadFile}: a manual download starts (or is restarted). */
    public static void onDownloadStarted(int account, MessageObject mo) {
        ensureLoaded();
        if (policy.isIdle() || mo == null || mo.getDocument() == null) {
            return;
        }
        ensureStarted();
        long id = mo.getDocument().id;
        int state = state();
        if (state == DownloadPolicy.ALLOWED || exempt.contains(id)) {
            return;
        }
        FileLoader.getInstance(account).cancelLoadFile(mo.getDocument());
        held(account).add(id);
        saveHeld(account);
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.onDownloadingFilesChanged);
        String text = LocaleController.getString(state == DownloadPolicy.WAIT_WIFI ? R.string.RetroDownloadsHeldWifi : R.string.RetroDownloadsHeldSchedule);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.showBulletin, Bulletin.TYPE_SUCCESS, text);
    }

    // ---- what the manager screen does ----

    public static List<MessageObject> downloading(int account) {
        return new ArrayList<>(DownloadController.getInstance(account).downloadingFiles);
    }

    public static List<MessageObject> completed(int account) {
        return new ArrayList<>(DownloadController.getInstance(account).recentDownloadingFiles);
    }

    public static int status(int account, MessageObject mo) {
        TLRPC.Document doc = mo.getDocument();
        if (doc != null && FileLoader.getInstance(account).isLoadingFile(mo.getFileName())) {
            return STATUS_DOWNLOADING;
        }
        if (doc != null && held(account).contains(doc.id)) {
            int s = state();
            if (s == DownloadPolicy.WAIT_WIFI) {
                return STATUS_WAIT_WIFI;
            } else if (s == DownloadPolicy.WAIT_SCHEDULE) {
                return STATUS_WAIT_SCHEDULE;
            }
        }
        return STATUS_PAUSED;
    }

    public static void pause(int account, MessageObject mo) {
        TLRPC.Document doc = mo.getDocument();
        if (doc == null) {
            return;
        }
        held(account).remove(doc.id);
        exempt.remove(doc.id);
        saveHeld(account);
        FileLoader.getInstance(account).cancelLoadFile(doc);
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.onDownloadingFilesChanged);
    }

    /** Resume by hand: goes through even while a rule says no. */
    public static void resume(int account, MessageObject mo) {
        TLRPC.Document doc = mo.getDocument();
        if (doc == null) {
            return;
        }
        held(account).remove(doc.id);
        saveHeld(account);
        if (state() != DownloadPolicy.ALLOWED) {
            exempt.add(doc.id);
        }
        load(FileLoader.getInstance(account), mo);
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.onDownloadingFilesChanged);
    }

    /** Stops a download or drops a finished one: deletes the (partial) file and takes it off the list. */
    public static void cancel(int account, MessageObject mo) {
        TLRPC.Document doc = mo.getDocument();
        if (doc == null) {
            return;
        }
        held(account).remove(doc.id);
        exempt.remove(doc.id);
        saveHeld(account);
        ArrayList<MessageObject> list = new ArrayList<>();
        list.add(mo);
        DownloadController.getInstance(account).deleteRecentFiles(list);
    }

    public static void pauseAll(int account) {
        for (MessageObject mo : downloading(account)) {
            if (status(account, mo) == STATUS_DOWNLOADING) {
                pause(account, mo);
            }
        }
    }

    /** Resumes everything paused; while a rule says no, only marks them to start when it allows. */
    public static void resumeAll(int account) {
        boolean allowed = state() == DownloadPolicy.ALLOWED;
        HashSet<Long> h = held(account);
        for (MessageObject mo : downloading(account)) {
            TLRPC.Document doc = mo.getDocument();
            if (doc == null || status(account, mo) == STATUS_DOWNLOADING) {
                continue;
            }
            if (allowed) {
                load(FileLoader.getInstance(account), mo);
            } else {
                h.add(doc.id);
            }
        }
        saveHeld(account);
        if (!allowed) {
            ensureStarted();
        }
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.onDownloadingFilesChanged);
    }
}
