package app.retrogram.graph;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Special contacts / change log (WP 6.6), plain-Java core: the last known profile of each watched person, and the
 * changes found when Telegram tells us something new about them.
 *
 * <p>Telegram only sends what it already sends for people you share a chat with or have in contacts, and some fields
 * come and go with privacy settings, so every field of an {@link Observation} may be "unknown" (null). An unknown field
 * changes nothing; the first known value of a field is the baseline and logs nothing.</p>
 */
public final class ContactWatchState {

    public static final int NAME = 1;
    public static final int USERNAME = 2;
    public static final int PHOTO = 3;
    public static final int PHONE = 4;
    public static final int ONLINE = 5;
    public static final int OFFLINE = 6;

    /** What one update says about a person; null = this update does not say. */
    public static final class Observation {
        public String name;
        /** "" = no username. */
        public String username;
        /** 0 = no photo. */
        public Long photoId;
        /** "" is treated as unknown (hidden by privacy). */
        public String phone;
        public Boolean online;

        public Observation name(String v) {
            name = v;
            return this;
        }

        public Observation username(String v) {
            username = v;
            return this;
        }

        public Observation photo(long id) {
            photoId = id;
            return this;
        }

        public Observation phone(String v) {
            phone = v;
            return this;
        }

        public Observation online(boolean v) {
            online = v;
            return this;
        }
    }

    /** One change: what changed, from what to what. Photo values are ids as text ("0" = none). */
    public static final class Change {
        public final int type;
        public final String oldValue;
        public final String newValue;

        Change(int type, String oldValue, String newValue) {
            this.type = type;
            this.oldValue = oldValue == null ? "" : oldValue;
            this.newValue = newValue == null ? "" : newValue;
        }
    }

    private static final class Known {
        String name;
        String username;
        Long photoId;
        String phone;
        Boolean online;
    }

    private final HashMap<Long, Known> known = new HashMap<>();

    /** Applies what an update says about {@code userId} and returns what changed (empty on the first sight of a field). */
    public List<Change> observe(long userId, Observation o) {
        ArrayList<Change> out = new ArrayList<>();
        if (o == null) {
            return out;
        }
        Known k = known.get(userId);
        if (k == null) {
            k = new Known();
            known.put(userId, k);
        }
        if (o.name != null) {
            String n = o.name.trim();
            if (!n.isEmpty()) {
                if (k.name != null && !k.name.equals(n)) {
                    out.add(new Change(NAME, k.name, n));
                }
                k.name = n;
            }
        }
        if (o.username != null) {
            String u = o.username.trim();
            if (k.username != null && !k.username.equalsIgnoreCase(u)) {
                out.add(new Change(USERNAME, k.username, u));
            }
            k.username = u;
        }
        if (o.photoId != null) {
            if (k.photoId != null && !k.photoId.equals(o.photoId)) {
                out.add(new Change(PHOTO, String.valueOf(k.photoId), String.valueOf(o.photoId)));
            }
            k.photoId = o.photoId;
        }
        if (o.phone != null) {
            String p = o.phone.trim();
            if (!p.isEmpty()) {
                if (k.phone != null && !k.phone.equals(p)) {
                    out.add(new Change(PHONE, k.phone, p));
                }
                k.phone = p;
            }
        }
        if (o.online != null) {
            if (k.online != null && !k.online.equals(o.online)) {
                out.add(new Change(o.online ? ONLINE : OFFLINE, "", ""));
            }
            k.online = o.online;
        }
        return out;
    }

    public void forget(long userId) {
        known.remove(userId);
    }

    public int size() {
        return known.size();
    }

    // ---- storage (online state is not stored: after a restart the next status is a new baseline) ----

    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Long, Known> e : known.entrySet()) {
            Known k = e.getValue();
            sb.append("s1|").append(e.getKey())
                    .append('|').append(field(k.name))
                    .append('|').append(field(k.username))
                    .append('|').append(k.photoId == null ? "" : String.valueOf(k.photoId))
                    .append('|').append(field(k.phone))
                    .append('\n');
        }
        return sb.toString();
    }

    public void load(String stored) {
        known.clear();
        if (stored == null) {
            return;
        }
        for (String line : stored.split("\n")) {
            String[] f = line.split("\\|", -1);
            if (f.length != 6 || !"s1".equals(f[0])) {
                continue;
            }
            try {
                Known k = new Known();
                long id = Long.parseLong(f[1]);
                k.name = unfield(f[2]);
                k.username = unfield(f[3]);
                k.photoId = f[4].isEmpty() ? null : Long.parseLong(f[4]);
                k.phone = unfield(f[5]);
                known.put(id, k);
            } catch (NumberFormatException ignore) {
                // skip a damaged line
            }
        }
    }

    /** null → "", a value → "=" + escaped value, so that an unknown and an empty value stay apart. */
    private static String field(String v) {
        return v == null ? "" : "=" + AutoReplyRule.escape(v);
    }

    private static String unfield(String f) {
        return f.isEmpty() ? null : AutoReplyRule.unescape(f.substring(1));
    }
}
