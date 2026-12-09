package app.retrogram.graph;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Decides whether an incoming message gets an auto-reply (WP 6.3) and remembers what was sent, so that a sender gets
 * a rule's reply at most once per its cooldown. Plain Java, one instance per account, not thread safe (used on the UI
 * thread).
 *
 * <p>Limits that no rule can lift, against loops with another auto-replier and against looking like a spam bot:
 * at most {@link #MAX_PER_HOUR} replies an hour, at most one per chat every {@link #CHAT_GAP_MS}, nothing for
 * messages older than {@link #MAX_MESSAGE_AGE_MS} (history fetched after a long time offline), and in groups only
 * messages that mention you or reply to you.</p>
 */
public final class AutoReplyEngine {

    public static final int MAX_PER_HOUR = 20;
    public static final long CHAT_GAP_MS = 60_000L;
    public static final long MAX_MESSAGE_AGE_MS = 60 * 60_000L;
    private static final long HOUR_MS = 3_600_000L;
    /** Cooldown entries older than this are dropped when saved, except for "once" rules. */
    private static final long KEEP_MS = 24 * HOUR_MS;
    private static final int MAX_ENTRIES = 5000;

    /** An incoming message, reduced to what the rules look at. */
    public static final class Incoming {
        public long dialogId;
        public long senderId;
        /** One of the {@code AutoReplyRule.CHATS_*} bits. */
        public int kind;
        /** Mentions you or replies to one of your messages (only looked at in groups). */
        public boolean addressedToMe;
        public String text;
        public long sentAtMs;

        public Incoming(long dialogId, long senderId, int kind, boolean addressedToMe, String text, long sentAtMs) {
            this.dialogId = dialogId;
            this.senderId = senderId;
            this.kind = kind;
            this.addressedToMe = addressedToMe;
            this.text = text;
            this.sentAtMs = sentAtMs;
        }
    }

    /** "ruleId:dialogId:senderId" → time of the last reply by that rule to that sender in that chat. */
    private final HashMap<String, Long> lastReply = new HashMap<>();
    private final HashMap<Long, Long> lastInChat = new HashMap<>();
    private final ArrayDeque<Long> recent = new ArrayDeque<>();

    /**
     * The first rule (in list order) that answers this message now, or null.
     *
     * @param dayOfWeek   local day, 0 = Monday … 6 = Sunday
     * @param minuteOfDay local minutes after midnight
     */
    public AutoReplyRule decide(List<AutoReplyRule> rules, Incoming in, long nowMs, int dayOfWeek, int minuteOfDay) {
        if (rules == null || rules.isEmpty() || in == null) {
            return null;
        }
        if (nowMs - in.sentAtMs > MAX_MESSAGE_AGE_MS) {
            return null;
        }
        if (in.kind == AutoReplyRule.CHATS_GROUPS && !in.addressedToMe) {
            return null;
        }
        pruneRecent(nowMs);
        if (recent.size() >= MAX_PER_HOUR) {
            return null;
        }
        Long chatLast = lastInChat.get(in.dialogId);
        if (chatLast != null && nowMs - chatLast < CHAT_GAP_MS) {
            return null;
        }
        for (AutoReplyRule rule : rules) {
            if (!rule.enabled || !rule.isUsable() || (rule.chats & in.kind) == 0) {
                continue;
            }
            if (!rule.isActiveAt(dayOfWeek, minuteOfDay) || !rule.matchesText(in.text)) {
                continue;
            }
            Long last = lastReply.get(key(rule.id, in));
            if (last != null && (rule.cooldown == AutoReplyRule.COOLDOWN_ONCE || nowMs - last < AutoReplyRule.cooldownMs(rule.cooldown))) {
                continue;
            }
            return rule;
        }
        return null;
    }

    /** Call after the reply chosen by {@link #decide} was sent. */
    public void record(AutoReplyRule rule, Incoming in, long nowMs) {
        lastReply.put(key(rule.id, in), nowMs);
        lastInChat.put(in.dialogId, nowMs);
        recent.addLast(nowMs);
    }

    /** Replies sent in the last hour. */
    public int sentLastHour(long nowMs) {
        pruneRecent(nowMs);
        return recent.size();
    }

    /** Forget the cooldowns of a rule (edited or deleted), so that it starts afresh. */
    public void forgetRule(long ruleId) {
        String prefix = ruleId + ":";
        lastReply.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public void clear() {
        lastReply.clear();
        lastInChat.clear();
        recent.clear();
    }

    private void pruneRecent(long nowMs) {
        while (!recent.isEmpty() && nowMs - recent.peekFirst() >= HOUR_MS) {
            recent.pollFirst();
        }
    }

    private static String key(long ruleId, Incoming in) {
        return ruleId + ":" + in.dialogId + ":" + in.senderId;
    }

    // ---- storage ----

    /**
     * Cooldowns and the hourly count as text. Entries older than a day are dropped unless their rule is in
     * {@code onceRuleIds}; at most {@link #MAX_ENTRIES} entries, newest kept.
     */
    public String serialize(Set<Long> onceRuleIds, long nowMs) {
        pruneRecent(nowMs);
        StringBuilder sb = new StringBuilder();
        for (Long t : recent) {
            sb.append("t=").append(t).append('\n');
        }
        int kept = 0;
        java.util.ArrayList<Map.Entry<String, Long>> entries = new java.util.ArrayList<>(lastReply.entrySet());
        entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        for (Map.Entry<String, Long> e : entries) {
            if (kept >= MAX_ENTRIES) {
                break;
            }
            long ruleId = parseRuleId(e.getKey());
            if (nowMs - e.getValue() > KEEP_MS && (onceRuleIds == null || !onceRuleIds.contains(ruleId))) {
                continue;
            }
            sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
            kept++;
        }
        return sb.toString();
    }

    public void load(String stored) {
        clear();
        if (stored == null || stored.isEmpty()) {
            return;
        }
        for (String line : stored.split("\n")) {
            int eq = line.lastIndexOf('=');
            if (eq <= 0) {
                continue;
            }
            try {
                long t = Long.parseLong(line.substring(eq + 1));
                String k = line.substring(0, eq);
                if ("t".equals(k)) {
                    recent.addLast(t);
                } else {
                    String[] parts = k.split(":");
                    if (parts.length != 3) {
                        continue;
                    }
                    long dialogId = Long.parseLong(parts[1]);
                    Long.parseLong(parts[0]);
                    Long.parseLong(parts[2]);
                    lastReply.put(k, t);
                    Long chat = lastInChat.get(dialogId);
                    if (chat == null || chat < t) {
                        lastInChat.put(dialogId, t);
                    }
                }
            } catch (NumberFormatException ignore) {
                // skip a damaged line
            }
        }
    }

    private static long parseRuleId(String key) {
        int c = key.indexOf(':');
        try {
            return Long.parseLong(c < 0 ? key : key.substring(0, c));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** For tests: number of remembered cooldowns. */
    int cooldownCount() {
        return lastReply.size();
    }
}
