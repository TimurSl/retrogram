package app.retrogram.graph;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public class AutoReplyEngineTest {

    private static final long MIN = 60_000L;
    private static final long HOUR = 60 * MIN;
    private static final long T0 = 1_000_000_000_000L;
    private static final int MON = 0;
    private static final int NOON = 12 * 60;

    private static AutoReplyRule rule(long id, int cooldown) {
        AutoReplyRule r = new AutoReplyRule();
        r.id = id;
        r.text = "reply " + id;
        r.cooldown = cooldown;
        return r;
    }

    private static AutoReplyEngine.Incoming dm(long dialogId, long at) {
        return new AutoReplyEngine.Incoming(dialogId, dialogId, AutoReplyRule.CHATS_CONTACTS, false, "hello", at);
    }

    private static AutoReplyRule fire(AutoReplyEngine e, List<AutoReplyRule> rules, AutoReplyEngine.Incoming in, long now) {
        AutoReplyRule r = e.decide(rules, in, now, MON, NOON);
        if (r != null) {
            e.record(r, in, now);
        }
        return r;
    }

    @Test
    public void firstMatchingRuleWins() {
        AutoReplyRule keyword = rule(1, AutoReplyRule.COOLDOWN_NONE);
        keyword.match = AutoReplyRule.MATCH_CONTAINS;
        keyword.keywords = "price";
        AutoReplyRule any = rule(2, AutoReplyRule.COOLDOWN_NONE);
        List<AutoReplyRule> rules = Arrays.asList(keyword, any);
        AutoReplyEngine e = new AutoReplyEngine();
        AutoReplyEngine.Incoming in = dm(10, T0);
        in.text = "what's the price?";
        assertSame(keyword, e.decide(rules, in, T0, MON, NOON));
        in.text = "hello";
        assertSame(any, e.decide(rules, in, T0, MON, NOON));
    }

    @Test
    public void disabledUnusableWrongChatTypeOrScheduleAreSkipped() {
        AutoReplyRule off = rule(1, AutoReplyRule.COOLDOWN_NONE);
        off.enabled = false;
        AutoReplyRule empty = rule(2, AutoReplyRule.COOLDOWN_NONE);
        empty.text = "";
        AutoReplyRule strangers = rule(3, AutoReplyRule.COOLDOWN_NONE);
        strangers.chats = AutoReplyRule.CHATS_NON_CONTACTS;
        AutoReplyRule night = rule(4, AutoReplyRule.COOLDOWN_NONE);
        night.fromMinute = 22 * 60;
        night.toMinute = 7 * 60;
        AutoReplyEngine e = new AutoReplyEngine();
        assertNull(e.decide(Arrays.asList(off, empty, strangers, night), dm(10, T0), T0, MON, NOON));
    }

    @Test
    public void cooldownPerSenderPerRule() {
        List<AutoReplyRule> rules = Collections.singletonList(rule(1, AutoReplyRule.COOLDOWN_1_HOUR));
        AutoReplyEngine e = new AutoReplyEngine();
        assertNotNull(fire(e, rules, dm(10, T0), T0));
        assertNull(fire(e, rules, dm(10, T0 + 30 * MIN), T0 + 30 * MIN));
        assertNotNull(fire(e, rules, dm(11, T0 + 30 * MIN), T0 + 30 * MIN)); // another sender
        assertNotNull(fire(e, rules, dm(10, T0 + 61 * MIN), T0 + 61 * MIN));
    }

    @Test
    public void onceMeansOnce() {
        List<AutoReplyRule> rules = Collections.singletonList(rule(1, AutoReplyRule.COOLDOWN_ONCE));
        AutoReplyEngine e = new AutoReplyEngine();
        assertNotNull(fire(e, rules, dm(10, T0), T0));
        long later = T0 + 1000 * HOUR;
        assertNull(fire(e, rules, dm(10, later), later));
    }

    @Test
    public void cooldownSurvivesSaveAndLoad() {
        AutoReplyRule once = rule(1, AutoReplyRule.COOLDOWN_ONCE);
        AutoReplyRule hourly = rule(2, AutoReplyRule.COOLDOWN_1_HOUR);
        AutoReplyEngine e = new AutoReplyEngine();
        fire(e, Collections.singletonList(once), dm(10, T0), T0);
        fire(e, Collections.singletonList(hourly), dm(11, T0), T0);

        long now = T0 + 2 * HOUR;
        AutoReplyEngine back = new AutoReplyEngine();
        back.load(e.serialize(new HashSet<>(Collections.singletonList(1L)), now));
        assertNull(back.decide(Collections.singletonList(once), dm(10, now), now, MON, NOON));
        assertNotNull(back.decide(Collections.singletonList(hourly), dm(11, now), now, MON, NOON));

        // After a day the hourly entry is dropped from storage, the "once" one kept.
        long dayLater = T0 + 25 * HOUR;
        AutoReplyEngine trimmed = new AutoReplyEngine();
        trimmed.load(e.serialize(new HashSet<>(Collections.singletonList(1L)), dayLater));
        assertEquals(1, trimmed.cooldownCount());
    }

    @Test
    public void oneReplyPerChatPerMinuteWhateverTheRule() {
        List<AutoReplyRule> rules = Arrays.asList(rule(1, AutoReplyRule.COOLDOWN_NONE));
        AutoReplyEngine e = new AutoReplyEngine();
        assertNotNull(fire(e, rules, dm(10, T0), T0));
        assertNull(fire(e, rules, dm(10, T0 + 30_000), T0 + 30_000));
        assertNotNull(fire(e, rules, dm(10, T0 + MIN), T0 + MIN));
    }

    @Test
    public void hourlyCapAcrossChats() {
        List<AutoReplyRule> rules = Arrays.asList(rule(1, AutoReplyRule.COOLDOWN_NONE));
        AutoReplyEngine e = new AutoReplyEngine();
        for (int i = 0; i < AutoReplyEngine.MAX_PER_HOUR; i++) {
            assertNotNull(fire(e, rules, dm(100 + i, T0 + i), T0 + i));
        }
        assertNull(fire(e, rules, dm(999, T0 + MIN), T0 + MIN));
        assertEquals(AutoReplyEngine.MAX_PER_HOUR, e.sentLastHour(T0 + MIN));
        long hourLater = T0 + HOUR + AutoReplyEngine.MAX_PER_HOUR;
        assertNotNull(fire(e, rules, dm(999, hourLater), hourLater));
    }

    @Test
    public void oldMessagesAreIgnored() {
        List<AutoReplyRule> rules = Arrays.asList(rule(1, AutoReplyRule.COOLDOWN_NONE));
        AutoReplyEngine e = new AutoReplyEngine();
        long now = T0 + AutoReplyEngine.MAX_MESSAGE_AGE_MS + 1;
        assertNull(e.decide(rules, dm(10, T0), now, MON, NOON));
    }

    @Test
    public void groupsOnlyWhenAddressed() {
        AutoReplyRule r = rule(1, AutoReplyRule.COOLDOWN_NONE);
        r.chats = AutoReplyRule.CHATS_GROUPS;
        List<AutoReplyRule> rules = Collections.singletonList(r);
        AutoReplyEngine e = new AutoReplyEngine();
        AutoReplyEngine.Incoming in = new AutoReplyEngine.Incoming(-5, 10, AutoReplyRule.CHATS_GROUPS, false, "hi all", T0);
        assertNull(e.decide(rules, in, T0, MON, NOON));
        in.addressedToMe = true;
        assertSame(r, e.decide(rules, in, T0, MON, NOON));
    }

    @Test
    public void groupCooldownIsPerSender() {
        AutoReplyRule r = rule(1, AutoReplyRule.COOLDOWN_24_HOURS);
        r.chats = AutoReplyRule.CHATS_GROUPS;
        List<AutoReplyRule> rules = Collections.singletonList(r);
        AutoReplyEngine e = new AutoReplyEngine();
        assertNotNull(fire(e, rules, new AutoReplyEngine.Incoming(-5, 10, AutoReplyRule.CHATS_GROUPS, true, "@me", T0), T0));
        long t = T0 + 2 * MIN;
        assertNull(fire(e, rules, new AutoReplyEngine.Incoming(-5, 10, AutoReplyRule.CHATS_GROUPS, true, "@me", t), t));
        assertNotNull(fire(e, rules, new AutoReplyEngine.Incoming(-5, 11, AutoReplyRule.CHATS_GROUPS, true, "@me", t), t));
    }

    @Test
    public void forgetRuleResetsItsCooldowns() {
        AutoReplyRule r = rule(1, AutoReplyRule.COOLDOWN_ONCE);
        List<AutoReplyRule> rules = new ArrayList<>(Collections.singletonList(r));
        AutoReplyEngine e = new AutoReplyEngine();
        fire(e, rules, dm(10, T0), T0);
        e.forgetRule(1);
        long t = T0 + 2 * MIN;
        assertNotNull(e.decide(rules, dm(10, t), t, MON, NOON));
    }

    @Test
    public void loadIgnoresGarbage() {
        AutoReplyEngine e = new AutoReplyEngine();
        e.load("nonsense\nt=abc\n1:2=5\nx:y:z=1\n=4");
        assertEquals(0, e.cooldownCount());
        assertEquals(0, e.sentLastHour(T0));
    }
}
