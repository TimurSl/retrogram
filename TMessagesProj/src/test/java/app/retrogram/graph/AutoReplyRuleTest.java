package app.retrogram.graph;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class AutoReplyRuleTest {

    private static final int MON = 0, TUE = 1, SAT = 5, SUN = 6;

    private static AutoReplyRule rule(int match, String keywords) {
        AutoReplyRule r = new AutoReplyRule();
        r.text = "away";
        r.match = match;
        r.keywords = keywords;
        return r;
    }

    @Test
    public void anyMatchesEverything() {
        AutoReplyRule r = rule(AutoReplyRule.MATCH_ANY, "");
        assertTrue(r.matchesText("hello"));
        assertTrue(r.matchesText(""));
        assertTrue(r.matchesText(null));
    }

    @Test
    public void containsIsWholeWordAndCaseInsensitive() {
        AutoReplyRule r = rule(AutoReplyRule.MATCH_CONTAINS, "hi, price list ,Привет");
        assertTrue(r.matchesText("Hi there"));
        assertTrue(r.matchesText("well, HI!"));
        assertFalse(r.matchesText("this is it"));          // "hi" inside "this"
        assertTrue(r.matchesText("send the PRICE   list please"));
        assertTrue(r.matchesText("привет, как дела"));
        assertFalse(r.matchesText("приветствую"));
        assertFalse(r.matchesText(""));
    }

    @Test
    public void exactIgnoresCaseSpacesAndEndPunctuation() {
        AutoReplyRule r = rule(AutoReplyRule.MATCH_EXACT, "are you there");
        assertTrue(r.matchesText("  Are   you there?? "));
        assertFalse(r.matchesText("are you there now"));
    }

    @Test
    public void keywordMatchWithoutKeywordsIsUnusable() {
        assertFalse(rule(AutoReplyRule.MATCH_CONTAINS, " , ,").isUsable());
        assertTrue(rule(AutoReplyRule.MATCH_ANY, "").isUsable());
        AutoReplyRule noText = rule(AutoReplyRule.MATCH_ANY, "");
        noText.text = "  ";
        assertFalse(noText.isUsable());
        AutoReplyRule noChats = rule(AutoReplyRule.MATCH_ANY, "");
        noChats.chats = 0;
        assertFalse(noChats.isUsable());
        AutoReplyRule noDays = rule(AutoReplyRule.MATCH_ANY, "");
        noDays.days = 0;
        assertFalse(noDays.isUsable());
    }

    @Test
    public void scheduleWithinDay() {
        AutoReplyRule r = rule(AutoReplyRule.MATCH_ANY, "");
        r.days = 0x1f; // Mon–Fri
        r.fromMinute = 9 * 60;
        r.toMinute = 18 * 60;
        assertTrue(r.isActiveAt(MON, 9 * 60));
        assertTrue(r.isActiveAt(TUE, 17 * 60 + 59));
        assertFalse(r.isActiveAt(TUE, 18 * 60));
        assertFalse(r.isActiveAt(TUE, 8 * 60));
        assertFalse(r.isActiveAt(SAT, 12 * 60));
    }

    @Test
    public void scheduleAcrossMidnightBelongsToStartDay() {
        AutoReplyRule r = rule(AutoReplyRule.MATCH_ANY, "");
        r.days = 1 << SUN; // Sunday night only
        r.fromMinute = 22 * 60;
        r.toMinute = 7 * 60;
        assertTrue(r.isActiveAt(SUN, 23 * 60));
        assertTrue(r.isActiveAt(MON, 6 * 60));      // Monday morning is still Sunday's night
        assertFalse(r.isActiveAt(MON, 23 * 60));
        assertFalse(r.isActiveAt(SUN, 6 * 60));     // that would be Saturday's night
        assertFalse(r.isActiveAt(SUN, 12 * 60));
    }

    @Test
    public void allDayWhenFromEqualsTo() {
        AutoReplyRule r = rule(AutoReplyRule.MATCH_ANY, "");
        r.days = 1 << SAT | 1 << SUN;
        assertTrue(r.isAllDay());
        assertTrue(r.isActiveAt(SAT, 0));
        assertTrue(r.isActiveAt(SUN, 24 * 60 - 1));
        assertFalse(r.isActiveAt(MON, 12 * 60));
    }

    @Test
    public void serializeRoundTripKeepsEveryField() {
        AutoReplyRule a = rule(AutoReplyRule.MATCH_CONTAINS, "a|b, c\\d");
        a.id = 42;
        a.enabled = false;
        a.text = "line one\nline | two \\ end\r";
        a.chats = AutoReplyRule.CHATS_GROUPS;
        a.days = 0x41;
        a.fromMinute = 1;
        a.toMinute = 1439;
        a.cooldown = AutoReplyRule.COOLDOWN_ONCE;
        AutoReplyRule b = rule(AutoReplyRule.MATCH_ANY, "");
        b.id = 7;
        List<AutoReplyRule> back = AutoReplyRule.parse(AutoReplyRule.serialize(Arrays.asList(a, b)));
        assertEquals(2, back.size());
        AutoReplyRule x = back.get(0);
        assertEquals(42, x.id);
        assertFalse(x.enabled);
        assertEquals(a.text, x.text);
        assertEquals(a.keywords, x.keywords);
        assertEquals(AutoReplyRule.CHATS_GROUPS, x.chats);
        assertEquals(AutoReplyRule.MATCH_CONTAINS, x.match);
        assertEquals(0x41, x.days);
        assertEquals(1, x.fromMinute);
        assertEquals(1439, x.toMinute);
        assertEquals(AutoReplyRule.COOLDOWN_ONCE, x.cooldown);
        assertEquals(7, back.get(1).id);
        assertTrue(back.get(1).enabled);
    }

    @Test
    public void parseSkipsDamagedLines() {
        String good = AutoReplyRule.serialize(Arrays.asList(rule(AutoReplyRule.MATCH_ANY, "")));
        List<AutoReplyRule> back = AutoReplyRule.parse("garbage\nr1|x|1|3|0|127|0|0|3||t\n" + good + "\nr9|1|2");
        assertEquals(1, back.size());
        assertTrue(AutoReplyRule.parse(null).isEmpty());
        assertTrue(AutoReplyRule.parse("").isEmpty());
    }
}
