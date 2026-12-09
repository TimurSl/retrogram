package app.retrogram.graph;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Download manager rules (WP 6.5), plain Java: when manual downloads may run (Wi-Fi only, a time window) and what to
 * pause or resume when that changes.
 *
 * <p>The manager only resumes what it paused itself (the "held" set): a download the user paused stays paused.</p>
 */
public final class DownloadPolicy {

    public static final int ALLOWED = 0;
    public static final int WAIT_WIFI = 1;
    public static final int WAIT_SCHEDULE = 2;

    public boolean wifiOnly;
    public boolean scheduled;
    /** Minutes after midnight; from == to means the whole day; from > to crosses midnight. */
    public int fromMinute = 60;
    public int toMinute = 7 * 60;

    /** Why downloads must wait now, or {@link #ALLOWED}. Wi-Fi is checked first. */
    public int check(boolean onWifi, int minuteOfDay) {
        if (wifiOnly && !onWifi) {
            return WAIT_WIFI;
        }
        if (scheduled && !inWindow(fromMinute, toMinute, minuteOfDay)) {
            return WAIT_SCHEDULE;
        }
        return ALLOWED;
    }

    /** True when neither rule is on, so the manager has nothing to enforce. */
    public boolean isIdle() {
        return !wifiOnly && !scheduled;
    }

    static boolean inWindow(int from, int to, int minute) {
        if (from == to) {
            return true;
        }
        if (from < to) {
            return minute >= from && minute < to;
        }
        return minute >= from || minute < to;
    }

    /** Minutes from {@code minuteOfDay} until the window opens; 0 when it is open or there is no schedule. */
    public int minutesUntilOpen(int minuteOfDay) {
        if (!scheduled || inWindow(fromMinute, toMinute, minuteOfDay)) {
            return 0;
        }
        return Math.floorMod(fromMinute - minuteOfDay, 24 * 60);
    }

    /** A download in the list: its document id and whether it is loading right now. */
    public static final class Item {
        public final long id;
        public final boolean loading;

        public Item(long id, boolean loading) {
            this.id = id;
            this.loading = loading;
        }
    }

    public static final class Actions {
        public final List<Long> pause = new ArrayList<>();
        public final List<Long> resume = new ArrayList<>();

        public boolean isEmpty() {
            return pause.isEmpty() && resume.isEmpty();
        }
    }

    /**
     * What to do with the current downloads. Updates {@code held}: drops ids no longer in the list, adds what gets paused,
     * removes what gets resumed.
     */
    public static Actions plan(List<Item> items, Set<Long> held, boolean allowed) {
        Actions out = new Actions();
        HashSet<Long> present = new HashSet<>();
        for (Item i : items) {
            present.add(i.id);
        }
        held.retainAll(present);
        for (Item i : items) {
            if (!allowed) {
                if (i.loading) {
                    out.pause.add(i.id);
                    held.add(i.id);
                }
            } else if (held.contains(i.id)) {
                if (!i.loading) {
                    out.resume.add(i.id);
                }
                held.remove(i.id);
            }
        }
        return out;
    }
}
