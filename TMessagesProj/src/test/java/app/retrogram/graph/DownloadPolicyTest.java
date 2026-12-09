package app.retrogram.graph;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class DownloadPolicyTest {

    private static DownloadPolicy policy(boolean wifiOnly, boolean scheduled, int from, int to) {
        DownloadPolicy p = new DownloadPolicy();
        p.wifiOnly = wifiOnly;
        p.scheduled = scheduled;
        p.fromMinute = from;
        p.toMinute = to;
        return p;
    }

    @Test
    public void noRulesAlwaysAllowed() {
        DownloadPolicy p = policy(false, false, 0, 0);
        assertTrue(p.isIdle());
        assertEquals(DownloadPolicy.ALLOWED, p.check(false, 12 * 60));
    }

    @Test
    public void wifiOnlyWaitsOnMobileAndComesFirst() {
        DownloadPolicy p = policy(true, true, 60, 7 * 60);
        assertFalse(p.isIdle());
        assertEquals(DownloadPolicy.WAIT_WIFI, p.check(false, 2 * 60));
        assertEquals(DownloadPolicy.WAIT_WIFI, p.check(false, 12 * 60));
        assertEquals(DownloadPolicy.ALLOWED, p.check(true, 2 * 60));
        assertEquals(DownloadPolicy.WAIT_SCHEDULE, p.check(true, 12 * 60));
    }

    @Test
    public void windowAcrossMidnight() {
        DownloadPolicy p = policy(false, true, 23 * 60, 6 * 60);
        assertEquals(DownloadPolicy.ALLOWED, p.check(false, 23 * 60));
        assertEquals(DownloadPolicy.ALLOWED, p.check(false, 5 * 60 + 59));
        assertEquals(DownloadPolicy.WAIT_SCHEDULE, p.check(false, 6 * 60));
        assertEquals(DownloadPolicy.WAIT_SCHEDULE, p.check(false, 22 * 60 + 59));
        assertEquals(60, p.minutesUntilOpen(22 * 60));
        assertEquals(17 * 60, p.minutesUntilOpen(6 * 60));
        assertEquals(0, p.minutesUntilOpen(1 * 60));
    }

    @Test
    public void windowWithinDayAndAllDay() {
        assertTrue(DownloadPolicy.inWindow(60, 120, 60));
        assertFalse(DownloadPolicy.inWindow(60, 120, 120));
        assertTrue(DownloadPolicy.inWindow(300, 300, 0));
        assertEquals(0, policy(false, false, 60, 120).minutesUntilOpen(0));
    }

    @Test
    public void notAllowedPausesWhatIsLoadingAndHoldsIt() {
        Set<Long> held = new HashSet<>();
        DownloadPolicy.Actions a = DownloadPolicy.plan(Arrays.asList(
                new DownloadPolicy.Item(1, true),
                new DownloadPolicy.Item(2, false)), held, false);
        assertEquals(Collections.singletonList(1L), a.pause);
        assertTrue(a.resume.isEmpty());
        assertEquals(Collections.singleton(1L), held);
    }

    @Test
    public void allowedResumesOnlyWhatWasHeld() {
        Set<Long> held = new HashSet<>(Collections.singletonList(1L));
        DownloadPolicy.Actions a = DownloadPolicy.plan(Arrays.asList(
                new DownloadPolicy.Item(1, false),   // held by us
                new DownloadPolicy.Item(2, false)),  // paused by the user
                held, true);
        assertEquals(Collections.singletonList(1L), a.resume);
        assertTrue(a.pause.isEmpty());
        assertTrue(held.isEmpty());
    }

    @Test
    public void heldButAlreadyLoadingIsJustReleased() {
        Set<Long> held = new HashSet<>(Collections.singletonList(1L));
        DownloadPolicy.Actions a = DownloadPolicy.plan(Collections.singletonList(new DownloadPolicy.Item(1, true)), held, true);
        assertTrue(a.isEmpty());
        assertTrue(held.isEmpty());
    }

    @Test
    public void goneDownloadsAreDroppedFromHeld() {
        Set<Long> held = new HashSet<>(Arrays.asList(1L, 9L));
        DownloadPolicy.plan(Collections.singletonList(new DownloadPolicy.Item(1, false)), held, false);
        assertEquals(Collections.singleton(1L), held);
    }

    @Test
    public void repeatedPlanningIsStable() {
        Set<Long> held = new HashSet<>();
        DownloadPolicy.plan(Collections.singletonList(new DownloadPolicy.Item(1, true)), held, false);
        // Now paused: planning again while still not allowed does nothing new.
        DownloadPolicy.Actions again = DownloadPolicy.plan(Collections.singletonList(new DownloadPolicy.Item(1, false)), held, false);
        assertTrue(again.isEmpty());
        assertEquals(Collections.singleton(1L), held);
    }
}
