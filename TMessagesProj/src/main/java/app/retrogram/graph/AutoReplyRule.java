package app.retrogram.graph;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One auto-reply rule (WP 6.3). Plain Java so the matcher can be unit tested; stored by {@link AutoReply} as text
 * ({@link #serialize(List)} / {@link #parse(String)}).
 */
public final class AutoReplyRule {

    /** Private chats with people in your contacts. */
    public static final int CHATS_CONTACTS = 1;
    /** Private chats with people not in your contacts. */
    public static final int CHATS_NON_CONTACTS = 2;
    /** Groups, only for messages that mention you or reply to you. */
    public static final int CHATS_GROUPS = 4;

    public static final int MATCH_ANY = 0;
    /** Any keyword appears as a whole word. */
    public static final int MATCH_CONTAINS = 1;
    /** The whole message is one of the keywords (case, spaces and end punctuation ignored). */
    public static final int MATCH_EXACT = 2;

    public static final int DAYS_ALL = 0x7f;

    public static final int COOLDOWN_NONE = 0;
    public static final int COOLDOWN_1_HOUR = 1;
    public static final int COOLDOWN_6_HOURS = 2;
    public static final int COOLDOWN_24_HOURS = 3;
    public static final int COOLDOWN_ONCE = 4;
    private static final long[] COOLDOWN_MS = {0, 3_600_000L, 6 * 3_600_000L, 24 * 3_600_000L, Long.MAX_VALUE};

    public long id;
    public boolean enabled = true;
    public String text = "";
    public int chats = CHATS_CONTACTS | CHATS_NON_CONTACTS;
    public int match = MATCH_ANY;
    /** Comma separated. */
    public String keywords = "";
    /** Bit 0 = Monday … bit 6 = Sunday. */
    public int days = DAYS_ALL;
    /** Minutes after midnight; {@code fromMinute == toMinute} means the whole day; {@code from > to} crosses midnight. */
    public int fromMinute;
    public int toMinute;
    public int cooldown = COOLDOWN_24_HOURS;

    public AutoReplyRule() {
    }

    public AutoReplyRule copy() {
        AutoReplyRule r = new AutoReplyRule();
        r.id = id;
        r.enabled = enabled;
        r.text = text;
        r.chats = chats;
        r.match = match;
        r.keywords = keywords;
        r.days = days;
        r.fromMinute = fromMinute;
        r.toMinute = toMinute;
        r.cooldown = cooldown;
        return r;
    }

    public static long cooldownMs(int cooldown) {
        return COOLDOWN_MS[Math.max(0, Math.min(COOLDOWN_MS.length - 1, cooldown))];
    }

    public boolean isAllDay() {
        return fromMinute == toMinute;
    }

    /** A rule that can never fire: no text, no chat type, no day, or a keyword match without keywords. */
    public boolean isUsable() {
        return text != null && !text.trim().isEmpty() && chats != 0 && (days & DAYS_ALL) != 0
                && (match == MATCH_ANY || !keywordList().isEmpty());
    }

    public List<String> keywordList() {
        ArrayList<String> out = new ArrayList<>();
        if (keywords == null) {
            return out;
        }
        for (String k : keywords.split(",")) {
            String n = normalize(k);
            if (!n.isEmpty()) {
                out.add(n);
            }
        }
        return out;
    }

    /** Is the rule's time window open at this local time? {@code dayOfWeek}: 0 = Monday … 6 = Sunday. */
    public boolean isActiveAt(int dayOfWeek, int minuteOfDay) {
        int day = 1 << dayOfWeek;
        int prevDay = 1 << ((dayOfWeek + 6) % 7);
        if (fromMinute == toMinute) {
            return (days & day) != 0;
        }
        if (fromMinute < toMinute) {
            return (days & day) != 0 && minuteOfDay >= fromMinute && minuteOfDay < toMinute;
        }
        // Crosses midnight: the part after midnight belongs to the day the window opened.
        return minuteOfDay >= fromMinute && (days & day) != 0 || minuteOfDay < toMinute && (days & prevDay) != 0;
    }

    public boolean matchesText(String message) {
        if (match == MATCH_ANY) {
            return true;
        }
        String msg = normalize(message);
        if (msg.isEmpty()) {
            return false;
        }
        for (String k : keywordList()) {
            if (match == MATCH_EXACT) {
                if (msg.equals(k)) {
                    return true;
                }
            } else if (containsWord(msg, k)) {
                return true;
            }
        }
        return false;
    }

    static boolean containsWord(String haystack, String word) {
        int from = 0;
        while (true) {
            int i = haystack.indexOf(word, from);
            if (i < 0) {
                return false;
            }
            int end = i + word.length();
            boolean startOk = i == 0 || !Character.isLetterOrDigit(haystack.charAt(i - 1));
            boolean endOk = end == haystack.length() || !Character.isLetterOrDigit(haystack.charAt(end));
            if (startOk && endOk) {
                return true;
            }
            from = i + 1;
        }
    }

    /** Lower case, inner spaces collapsed, surrounding spaces and punctuation cut. */
    static String normalize(String s) {
        if (s == null) {
            return "";
        }
        String lower = s.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        int a = 0;
        int b = lower.length();
        while (a < b && !Character.isLetterOrDigit(lower.charAt(a))) {
            a++;
        }
        while (b > a && !Character.isLetterOrDigit(lower.charAt(b - 1))) {
            b--;
        }
        return lower.substring(a, b);
    }

    // ---- storage ----

    private static final String VERSION = "r1";

    public static String serialize(List<AutoReplyRule> rules) {
        StringBuilder sb = new StringBuilder();
        for (AutoReplyRule r : rules) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(VERSION).append('|').append(r.id).append('|').append(r.enabled ? 1 : 0).append('|').append(r.chats)
                    .append('|').append(r.match).append('|').append(r.days).append('|').append(r.fromMinute).append('|').append(r.toMinute)
                    .append('|').append(r.cooldown).append('|').append(escape(r.keywords)).append('|').append(escape(r.text));
        }
        return sb.toString();
    }

    /** Lines that do not parse are skipped. */
    public static List<AutoReplyRule> parse(String stored) {
        ArrayList<AutoReplyRule> out = new ArrayList<>();
        if (stored == null || stored.isEmpty()) {
            return out;
        }
        for (String line : stored.split("\n")) {
            String[] f = line.split("\\|", -1);
            if (f.length != 11 || !VERSION.equals(f[0])) {
                continue;
            }
            try {
                AutoReplyRule r = new AutoReplyRule();
                r.id = Long.parseLong(f[1]);
                r.enabled = "1".equals(f[2]);
                r.chats = Integer.parseInt(f[3]);
                r.match = Integer.parseInt(f[4]);
                r.days = Integer.parseInt(f[5]);
                r.fromMinute = clampMinute(Integer.parseInt(f[6]));
                r.toMinute = clampMinute(Integer.parseInt(f[7]));
                r.cooldown = Integer.parseInt(f[8]);
                r.keywords = unescape(f[9]);
                r.text = unescape(f[10]);
                out.add(r);
            } catch (RuntimeException ignore) {
                // skip a damaged line
            }
        }
        return out;
    }

    private static int clampMinute(int m) {
        return Math.max(0, Math.min(24 * 60 - 1, m));
    }

    static String escape(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '|': sb.append("\\p"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    static String unescape(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 'p': sb.append('|'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    default: sb.append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
