package app.retrogram.tweaks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

public class SnoozeRulesTest {

    @Test
    public void roundTrip() {
        Map<Long, Integer> map = SnoozeRules.parse("123:1000,-100456:2000");
        assertEquals(2, map.size());
        assertEquals(Integer.valueOf(2000), map.get(-100456L));
        assertEquals("123:1000,-100456:2000", SnoozeRules.format(map));
    }

    @Test
    public void brokenEntriesSkipped() {
        Map<Long, Integer> map = SnoozeRules.parse("x:1,:5,7:abc,8:9,,10");
        assertEquals(Collections.singletonMap(8L, 9), map);
        assertTrue(SnoozeRules.parse(null).isEmpty());
        assertTrue(SnoozeRules.parse("").isEmpty());
    }

    @Test
    public void dueAndNextDelay() {
        Map<Long, Integer> map = SnoozeRules.parse("1:100,2:200,3:300");
        assertEquals(Arrays.asList(1L, 2L), SnoozeRules.due(map, 200));
        assertEquals(100, SnoozeRules.nextDelay(map, 200));
        assertEquals(-1, SnoozeRules.nextDelay(map, 400));
        assertEquals(-1, SnoozeRules.nextDelay(Collections.emptyMap(), 0));
    }
}
