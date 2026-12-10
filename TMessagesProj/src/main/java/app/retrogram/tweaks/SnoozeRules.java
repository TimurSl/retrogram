package app.retrogram.tweaks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure rules for snoozed chats ({@link ChatSnooze}): the stored "dialogId:untilSeconds,..." form and which entries are
 * due. Unit-tested in {@code SnoozeRulesTest}.
 */
public final class SnoozeRules {

    private SnoozeRules() {
    }

    /** Snooze lengths offered, in seconds: 1 hour, 3 hours, 8 hours, 1 day, 1 week. */
    public static final int[] DURATIONS = {3600, 3 * 3600, 8 * 3600, 24 * 3600, 7 * 24 * 3600};

    /** An entry whose chat cannot be found is dropped this long after it was due (the chat was deleted or left). */
    public static final int FORGET_AFTER = 7 * 24 * 3600;

    public static Map<Long, Integer> parse(String stored) {
        Map<Long, Integer> map = new LinkedHashMap<>();
        if (stored == null || stored.isEmpty()) {
            return map;
        }
        for (String part : stored.split(",")) {
            int colon = part.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            try {
                map.put(Long.parseLong(part.substring(0, colon).trim()), Integer.parseInt(part.substring(colon + 1).trim()));
            } catch (NumberFormatException ignored) {
                // skip a broken entry, keep the rest
            }
        }
        return map;
    }

    public static String format(Map<Long, Integer> map) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Long, Integer> e : map.entrySet()) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(e.getKey()).append(':').append(e.getValue());
        }
        return sb.toString();
    }

    /** Dialog ids whose snooze has ended at {@code now} (seconds). */
    public static List<Long> due(Map<Long, Integer> map, int now) {
        List<Long> due = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : map.entrySet()) {
            if (e.getValue() <= now) {
                due.add(e.getKey());
            }
        }
        return due;
    }

    /** Seconds until the next snooze that has not ended yet ends, or -1 when none is waiting. */
    public static int nextDelay(Map<Long, Integer> map, int now) {
        int best = -1;
        for (int until : map.values()) {
            if (until <= now) {
                continue;
            }
            int delay = until - now;
            if (best < 0 || delay < best) {
                best = delay;
            }
        }
        return best;
    }
}
