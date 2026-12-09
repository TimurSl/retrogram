package app.retrogram.graph;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The change log of WP 6.6: entries in time order, at most {@link #MAX_ENTRIES} (oldest dropped), stored one per line.
 * Plain Java, not thread safe.
 */
public final class ContactWatchLog {

    public static final int MAX_ENTRIES = 2000;

    public static final class Entry {
        public final long timeMs;
        public final long userId;
        public final int type;
        public final String oldValue;
        public final String newValue;

        public Entry(long timeMs, long userId, int type, String oldValue, String newValue) {
            this.timeMs = timeMs;
            this.userId = userId;
            this.type = type;
            this.oldValue = oldValue == null ? "" : oldValue;
            this.newValue = newValue == null ? "" : newValue;
        }

        public String toLine() {
            return "e1|" + timeMs + '|' + userId + '|' + type + '|' + AutoReplyRule.escape(oldValue) + '|' + AutoReplyRule.escape(newValue);
        }

        public static Entry fromLine(String line) {
            String[] f = line.split("\\|", -1);
            if (f.length != 6 || !"e1".equals(f[0])) {
                return null;
            }
            try {
                return new Entry(Long.parseLong(f[1]), Long.parseLong(f[2]), Integer.parseInt(f[3]),
                        AutoReplyRule.unescape(f[4]), AutoReplyRule.unescape(f[5]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    private final ArrayList<Entry> entries = new ArrayList<>();

    /** Adds an entry; returns true when old entries were dropped (the stored file should be rewritten). */
    public boolean add(Entry e) {
        entries.add(e);
        if (entries.size() > MAX_ENTRIES + MAX_ENTRIES / 10) {
            entries.subList(0, entries.size() - MAX_ENTRIES).clear();
            return true;
        }
        return false;
    }

    /** Newest first; {@code userId} 0 = everyone. */
    public List<Entry> newestFirst(long userId) {
        ArrayList<Entry> out = new ArrayList<>();
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry e = entries.get(i);
            if (userId == 0 || e.userId == userId) {
                out.add(e);
            }
        }
        return out;
    }

    public int size() {
        return entries.size();
    }

    public void clear() {
        entries.clear();
    }

    public void removeUser(long userId) {
        entries.removeIf(e -> e.userId == userId);
    }

    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) {
            sb.append(e.toLine()).append('\n');
        }
        return sb.toString();
    }

    /** Damaged lines are skipped; only the newest {@link #MAX_ENTRIES} are kept; entries are put in time order. */
    public void load(String stored) {
        entries.clear();
        if (stored == null || stored.isEmpty()) {
            return;
        }
        for (String line : stored.split("\n")) {
            Entry e = Entry.fromLine(line);
            if (e != null) {
                entries.add(e);
            }
        }
        Collections.sort(entries, (a, b) -> Long.compare(a.timeMs, b.timeMs));
        if (entries.size() > MAX_ENTRIES) {
            entries.subList(0, entries.size() - MAX_ENTRIES).clear();
        }
    }
}
