package app.retrogram.shot;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class ShotPagingTest {

    @Test
    public void onePageWhenUnlimited() {
        List<int[]> pages = ShotPaging.pages(new int[]{1, 1, 3}, 0);
        assertEquals(1, pages.size());
        assertArrayEquals(new int[]{0, 3}, pages.get(0));
    }

    @Test
    public void splitsByMessagesAndKeepsAlbums() {
        // 1, album of 3, 1, 1, 1 with 3 per page: [1] [3] [1 1 1]
        List<int[]> pages = ShotPaging.pages(new int[]{1, 3, 1, 1, 1}, 3);
        assertEquals(3, pages.size());
        assertArrayEquals(new int[]{0, 1}, pages.get(0));
        assertArrayEquals(new int[]{1, 2}, pages.get(1));
        assertArrayEquals(new int[]{2, 5}, pages.get(2));
        // an album bigger than a page gets one of its own
        List<int[]> big = ShotPaging.pages(new int[]{5, 1}, 2);
        assertEquals(2, big.size());
        assertArrayEquals(new int[]{0, 1}, big.get(0));
        assertTrue(ShotPaging.pages(new int[0], 3).isEmpty());
    }

    @Test
    public void runs() {
        assertTrue(ShotPaging.sameRun(1, 1000, 1, 1200, true));
        assertFalse(ShotPaging.sameRun(1, 1000, 1, 1400, true));
        assertFalse(ShotPaging.sameRun(1, 1000, 2, 1001, true));
        assertFalse(ShotPaging.sameRun(1, 1000, 1, 1001, false));
    }

    @Test
    public void scaleBudget() {
        assertEquals(2f, ShotPaging.fitScale(1000, 1000, 2f, 12_000_000L), 0.0001f);
        float s = ShotPaging.fitScale(1000, 10000, 3f, 12_000_000L);
        assertTrue(s < 3f && 1000 * 10000 * s * s <= 12_000_001L);
        assertArrayEquals(new int[]{3, 3}, ShotPaging.pageNumber(7, 3));
        assertArrayEquals(new int[]{0, 0}, ShotPaging.pageNumber(0, 0));
    }
}
