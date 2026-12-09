package app.retrogram.graph;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class DialogIdSetTest {

    @Test
    public void sortedUniqueWithoutZero() {
        DialogIdSet s = DialogIdSet.of(5, -100123, 5, 0, 42);
        assertArrayEquals(new long[]{-100123, 5, 42}, s.toArray());
        assertTrue(s.contains(-100123));
        assertTrue(s.contains(42));
        assertFalse(s.contains(0));
        assertFalse(s.contains(6));
    }

    @Test
    public void roundTrip() {
        DialogIdSet s = DialogIdSet.of(Arrays.asList(777000L, -1001234567890L, -5L, 9223372036854775807L));
        assertEquals(s, DialogIdSet.parse(s.serialize()));
        assertEquals("-1001234567890,-5,777000,9223372036854775807", s.serialize());
    }

    @Test
    public void parseSkipsJunk() {
        assertEquals(DialogIdSet.of(1, 2), DialogIdSet.parse("1, x,2,,0"));
        assertSame(DialogIdSet.EMPTY, DialogIdSet.parse(null));
        assertSame(DialogIdSet.EMPTY, DialogIdSet.parse(""));
        assertSame(DialogIdSet.EMPTY, DialogIdSet.parse("x"));
    }

    @Test
    public void withAndWithout() {
        DialogIdSet s = DialogIdSet.EMPTY.with(3).with(1).with(3);
        assertArrayEquals(new long[]{1, 3}, s.toArray());
        assertSame(s, s.with(0));
        assertSame(s, s.without(2));
        assertEquals(DialogIdSet.of(3), s.without(1));
        assertSame(DialogIdSet.EMPTY, s.without(1).without(3));
        assertTrue(DialogIdSet.EMPTY.isEmpty());
        assertEquals(2, s.size());
        assertEquals(1, s.get(0));
    }

    @Test
    public void filterOut() {
        java.util.List<Long> items = java.util.Arrays.asList(1L, 2L, null, 3L, 4L);
        assertSame(items, DialogIdSet.EMPTY.filterOut(items, x -> x));
        assertSame(items, DialogIdSet.of(9).filterOut(items, x -> x));
        assertEquals(java.util.Arrays.asList(1L, null, 4L), DialogIdSet.of(2, 3).filterOut(items, x -> x));
        assertEquals(java.util.Arrays.asList(2L, null, 3L, 4L), DialogIdSet.of(1).filterOut(items, x -> x));
        assertEquals(java.util.Collections.singletonList(null), DialogIdSet.of(1, 2, 3, 4).filterOut(items, x -> x));
        assertNull(DialogIdSet.of(1).filterOut(null, (Long x) -> x));
    }
}
