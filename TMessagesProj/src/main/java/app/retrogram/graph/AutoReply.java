package app.retrogram.graph;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/**
 * Auto-reply (WP 6.3), a clean-room Graph Messenger feature (docs/plans/06-graph-features.md).
 *
 * <p>Incoming messages reach {@link #onNewMessages} from {@code NotificationsController.processNewMessages} (the
 * same list that drives notifications, so only new unread messages, not history). The rules are matched by
 * {@link AutoReplyEngine}; a reply goes out through the normal {@link SendMessagesHelper} path, as if typed. Replies
 * are sent from this phone only: while the app is not running or has no connection nothing is answered (Telegram
 * Business away messages, for Premium users, are server-side and work with the phone off).</p>
 *
 * <p>Never answered: your own messages, Saved Messages, bots, Telegram service notifications, deleted accounts,
 * channels, secret chats, service messages, scheduled-message pushes, and group messages that neither mention you nor
 * reply to you. Rules are shared by all accounts; cooldowns are kept per Telegram user id.</p>
 */
public final class AutoReply {

    private static final String PREFS = "retro_auto_reply";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_ONLY_AWAY = "onlyAway";
    private static final String KEY_SKIP_MUTED = "skipMuted";
    private static final String KEY_RULES = "rules";
    private static final String KEY_NEXT_ID = "nextId";
    private static final String KEY_SENT_TOTAL = "sentTotal";
    private static final String PREFIX_HISTORY = "history_";

    private static volatile boolean loaded;
    private static volatile boolean enabled;
    private static volatile boolean onlyAway;
    private static volatile boolean skipMuted;
    private static volatile List<AutoReplyRule> rules = Collections.emptyList();

    private static final long[] engineOwner = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final AutoReplyEngine[] engines = new AutoReplyEngine[UserConfig.MAX_ACCOUNT_COUNT];

    private AutoReply() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (AutoReply.class) {
            if (loaded) {
                return;
            }
            SharedPreferences p = prefs();
            enabled = p.getBoolean(KEY_ENABLED, false);
            onlyAway = p.getBoolean(KEY_ONLY_AWAY, true);
            skipMuted = p.getBoolean(KEY_SKIP_MUTED, true);
            rules = Collections.unmodifiableList(AutoReplyRule.parse(p.getString(KEY_RULES, "")));
            loaded = true;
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
    }

    public static boolean onlyWhenAway() {
        ensureLoaded();
        return onlyAway;
    }

    public static void setOnlyWhenAway(boolean value) {
        ensureLoaded();
        onlyAway = value;
        prefs().edit().putBoolean(KEY_ONLY_AWAY, value).apply();
    }

    public static boolean skipMuted() {
        ensureLoaded();
        return skipMuted;
    }

    public static void setSkipMuted(boolean value) {
        ensureLoaded();
        skipMuted = value;
        prefs().edit().putBoolean(KEY_SKIP_MUTED, value).apply();
    }

    public static int sentTotal() {
        return prefs().getInt(KEY_SENT_TOTAL, 0);
    }

    // ---- rules ----

    /** Copies, safe to edit. */
    public static List<AutoReplyRule> rules() {
        ensureLoaded();
        ArrayList<AutoReplyRule> out = new ArrayList<>();
        for (AutoReplyRule r : rules) {
            out.add(r.copy());
        }
        return out;
    }

    public static AutoReplyRule rule(long id) {
        ensureLoaded();
        for (AutoReplyRule r : rules) {
            if (r.id == id) {
                return r.copy();
            }
        }
        return null;
    }

    /** A new rule with defaults and a fresh id (not stored until {@link #saveRule}). */
    public static AutoReplyRule newRule() {
        SharedPreferences p = prefs();
        long id = Math.max(1, p.getLong(KEY_NEXT_ID, 1));
        p.edit().putLong(KEY_NEXT_ID, id + 1).apply();
        AutoReplyRule r = new AutoReplyRule();
        r.id = id;
        return r;
    }

    /** Adds or replaces (by id). An edited rule starts with fresh cooldowns. */
    public static synchronized void saveRule(AutoReplyRule rule) {
        ensureLoaded();
        ArrayList<AutoReplyRule> list = new ArrayList<>(rules);
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == rule.id) {
                list.set(i, rule.copy());
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            list.add(rule.copy());
        }
        storeRules(list);
        if (replaced) {
            forgetRuleEverywhere(rule.id);
        }
    }

    public static synchronized void deleteRule(long id) {
        ensureLoaded();
        ArrayList<AutoReplyRule> list = new ArrayList<>(rules);
        list.removeIf(r -> r.id == id);
        storeRules(list);
        forgetRuleEverywhere(id);
    }

    public static synchronized void setRuleEnabled(long id, boolean on) {
        ensureLoaded();
        ArrayList<AutoReplyRule> list = new ArrayList<>();
        for (AutoReplyRule r : rules) {
            AutoReplyRule c = r.copy();
            if (c.id == id) {
                c.enabled = on;
            }
            list.add(c);
        }
        storeRules(list);
    }

    /** Moves a rule one place up (rules are tried in order). */
    public static synchronized void moveRuleUp(long id) {
        ensureLoaded();
        ArrayList<AutoReplyRule> list = new ArrayList<>(rules);
        for (int i = 1; i < list.size(); i++) {
            if (list.get(i).id == id) {
                Collections.swap(list, i, i - 1);
                storeRules(list);
                return;
            }
        }
    }

    private static void storeRules(List<AutoReplyRule> list) {
        rules = Collections.unmodifiableList(new ArrayList<>(list));
        prefs().edit().putString(KEY_RULES, AutoReplyRule.serialize(list)).apply();
    }

    private static void forgetRuleEverywhere(long id) {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            AutoReplyEngine e = engines[a];
            if (e != null) {
                e.forgetRule(id);
                saveHistory(a, e);
            }
        }
        // Accounts not loaded yet: drop the rule's entries from their stored history.
        SharedPreferences p = prefs();
        SharedPreferences.Editor ed = null;
        String prefix = id + ":";
        for (String key : p.getAll().keySet()) {
            if (!key.startsWith(PREFIX_HISTORY)) {
                continue;
            }
            String stored = p.getString(key, "");
            if (!stored.contains("\n" + prefix) && !stored.startsWith(prefix)) {
                continue;
            }
            StringBuilder sb = new StringBuilder();
            for (String line : stored.split("\n")) {
                if (!line.startsWith(prefix) && !line.isEmpty()) {
                    sb.append(line).append('\n');
                }
            }
            if (ed == null) {
                ed = p.edit();
            }
            ed.putString(key, sb.toString());
        }
        if (ed != null) {
            ed.apply();
        }
    }

    // ---- per-account cooldowns ----

    private static AutoReplyEngine engine(int account) {
        long uid = UserConfig.getInstance(account).getClientUserId();
        if (engines[account] == null || engineOwner[account] != uid) {
            AutoReplyEngine e = new AutoReplyEngine();
            if (uid != 0) {
                e.load(prefs().getString(PREFIX_HISTORY + uid, ""));
            }
            engines[account] = e;
            engineOwner[account] = uid;
        }
        return engines[account];
    }

    private static void saveHistory(int account, AutoReplyEngine e) {
        long uid = engineOwner[account];
        if (uid == 0) {
            return;
        }
        HashSet<Long> once = new HashSet<>();
        for (AutoReplyRule r : rules) {
            if (r.cooldown == AutoReplyRule.COOLDOWN_ONCE) {
                once.add(r.id);
            }
        }
        prefs().edit().putString(PREFIX_HISTORY + uid, e.serialize(once, System.currentTimeMillis())).apply();
    }

    /** Replies sent by this account in the last hour. */
    public static int sentLastHour(int account) {
        return engine(account).sentLastHour(serverNowMs(account));
    }

    /** Forget who was already answered on this account. */
    public static void resetCooldowns(int account) {
        AutoReplyEngine e = engine(account);
        e.clear();
        saveHistory(account, e);
    }

    // ---- the hook ----

    /** Hook: {@code NotificationsController.processNewMessages}, UI thread, not for push-only (FCM) copies. */
    public static void onNewMessages(int account, ArrayList<MessageObject> messages) {
        if (messages == null || messages.isEmpty() || !isEnabled() || rules.isEmpty()) {
            return;
        }
        if (onlyAway && !isAway()) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            ArrayList<MessageObject> copy = new ArrayList<>(messages);
            AndroidUtilities.runOnUIThread(() -> onNewMessages(account, copy));
            return;
        }
        try {
            for (int i = 0; i < messages.size(); i++) {
                handle(account, messages.get(i));
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    /** "Not using the app": no Telegram screen in front, or the screen is off. */
    public static boolean isAway() {
        return ApplicationLoader.mainInterfacePaused || !ApplicationLoader.isScreenOn;
    }

    private static long serverNowMs(int account) {
        return ConnectionsManager.getInstance(account).getCurrentTime() * 1000L;
    }

    private static void handle(int account, MessageObject msg) {
        if (msg == null || msg.messageOwner == null || msg.isOut() || msg.messageOwner.from_scheduled || msg.getId() <= 0) {
            return;
        }
        if (msg.messageOwner.action != null && !(msg.messageOwner.action instanceof TLRPC.TL_messageActionEmpty)) {
            return;
        }
        if (msg.isStoryReactionPush || msg.localType != 0 || msg.isSponsored()) {
            return;
        }
        long dialogId = msg.getDialogId();
        if (dialogId == 0 || DialogObject.isEncryptedDialog(dialogId)) {
            return;
        }
        MessagesController mc = MessagesController.getInstance(account);
        long self = UserConfig.getInstance(account).getClientUserId();
        long senderId = msg.getSenderId();
        if (senderId == self || dialogId == self) {
            return;
        }
        int kind;
        TLRPC.User sender;
        if (DialogObject.isUserDialog(dialogId)) {
            sender = mc.getUser(dialogId);
            if (!canAnswer(sender)) {
                return;
            }
            kind = sender.contact ? AutoReplyRule.CHATS_CONTACTS : AutoReplyRule.CHATS_NON_CONTACTS;
        } else {
            TLRPC.Chat chat = mc.getChat(-dialogId);
            if (chat == null || ChatObject.isChannelAndNotMegaGroup(chat) || ChatObject.isNotInChat(chat) || !ChatObject.canSendMessages(chat)) {
                return;
            }
            if (senderId <= 0) {
                return;
            }
            sender = mc.getUser(senderId);
            if (!canAnswer(sender)) {
                return;
            }
            kind = AutoReplyRule.CHATS_GROUPS;
        }
        if (skipMuted && mc.isDialogMuted(dialogId, msg.getTopicId())) {
            return;
        }
        long now = serverNowMs(account);
        AutoReplyEngine.Incoming in = new AutoReplyEngine.Incoming(dialogId, senderId, kind, msg.messageOwner.mentioned,
                msg.messageOwner.message, msg.messageOwner.date * 1000L);
        Calendar cal = Calendar.getInstance();
        int dayOfWeek = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7; // Calendar: Sunday = 1 → 6, Monday = 2 → 0
        int minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        AutoReplyEngine engine = engine(account);
        AutoReplyRule rule = engine.decide(rules, in, now, dayOfWeek, minuteOfDay);
        if (rule == null) {
            return;
        }
        String text = expand(rule.text, sender);
        MessageObject replyTo = kind == AutoReplyRule.CHATS_GROUPS ? msg : null;
        SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(text, dialogId, replyTo, null, null,
                false, null, null, null, true, 0, 0, null, false);
        SendMessagesHelper.getInstance(account).sendMessage(params);
        engine.record(rule, in, now);
        saveHistory(account, engine);
        SharedPreferences p = prefs();
        p.edit().putInt(KEY_SENT_TOTAL, p.getInt(KEY_SENT_TOTAL, 0) + 1).apply();
    }

    private static boolean canAnswer(TLRPC.User user) {
        return user != null && !user.bot && !user.self && !user.deleted && !UserObject.isService(user.id)
                && !UserObject.isReplyUser(user) && !UserObject.isAnonymous(user);
    }

    /** {@code {name}} becomes the sender's first name. */
    static String expand(String template, TLRPC.User sender) {
        if (template == null) {
            return "";
        }
        if (!template.contains("{name}")) {
            return template;
        }
        String name = sender != null ? UserObject.getFirstName(sender) : "";
        return template.replace("{name}", name == null ? "" : name);
    }
}
