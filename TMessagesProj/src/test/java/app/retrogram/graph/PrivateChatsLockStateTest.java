package app.retrogram.graph;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PrivateChatsLockStateTest {

    private static final long MIN = 60_000L;

    @Test
    public void lockedUntilUnlocked() {
        PrivateChatsLockState s = new PrivateChatsLockState(MIN);
        assertFalse(s.isUnlocked("a", 1000));
        s.unlock("a", 1000);
        assertTrue(s.isUnlocked("a", 1000));
        assertFalse(s.isUnlocked("b", 1000));
    }

    @Test
    public void staysUnlockedWhileOpen() {
        PrivateChatsLockState s = new PrivateChatsLockState(MIN);
        s.unlock("a", 0);
        s.onOpened("a", 10);
        assertTrue(s.isUnlocked("a", 10 * MIN));
    }

    @Test
    public void timeoutCountsFromClose() {
        PrivateChatsLockState s = new PrivateChatsLockState(MIN);
        s.unlock("a", 0);
        s.onOpened("a", 10);
        s.onClosed("a", 5 * MIN);
        assertTrue(s.isUnlocked("a", 5 * MIN + MIN - 1));
        assertFalse(s.isUnlocked("a", 5 * MIN + MIN));
        // once expired it stays locked
        assertFalse(s.isUnlocked("a", 5 * MIN + 1));
    }

    @Test
    public void twoScreensOfOneChat() {
        PrivateChatsLockState s = new PrivateChatsLockState(MIN);
        s.unlock("a", 0);
        s.onOpened("a", 1);
        s.onOpened("a", 2);
        s.onClosed("a", 3);
        assertTrue(s.isUnlocked("a", 10 * MIN));
        s.onClosed("a", 10 * MIN);
        assertFalse(s.isUnlocked("a", 12 * MIN));
    }

    @Test
    public void zeroTimeoutLocksOnClose() {
        PrivateChatsLockState s = new PrivateChatsLockState(0);
        s.unlock("a", 0);
        assertTrue("grace while the chat screen opens", s.isUnlocked("a", 100));
        s.onOpened("a", 100);
        s.onClosed("a", 200);
        assertFalse(s.isUnlocked("a", 201));
    }

    @Test
    public void graceExpiresWithZeroTimeout() {
        PrivateChatsLockState s = new PrivateChatsLockState(0);
        s.unlock("a", 0);
        assertFalse(s.isUnlocked("a", PrivateChatsLockState.OPEN_GRACE_MS));
    }

    @Test
    public void openingALockedChatDoesNotCount() {
        PrivateChatsLockState s = new PrivateChatsLockState(MIN);
        s.onOpened("a", 0);
        assertFalse(s.isUnlocked("a", 0));
        s.onClosed("a", 1); // no entry: ignored
        assertFalse(s.isUnlocked("a", 2));
    }

    @Test
    public void backgroundLongerThanTimeoutLocksEverything() {
        PrivateChatsLockState s = new PrivateChatsLockState(MIN);
        s.unlock("a", 0);
        s.onOpened("a", 0);
        s.onBackground(10);
        assertTrue(s.onForeground(10 + MIN));
        assertFalse(s.isUnlocked("a", 10 + MIN));
    }

    @Test
    public void shortBackgroundKeepsOpenChat() {
        PrivateChatsLockState s = new PrivateChatsLockState(MIN);
        s.unlock("a", 0);
        s.onOpened("a", 0);
        s.onBackground(10);
        assertFalse(s.onForeground(20));
        assertTrue(s.isUnlocked("a", 20));
    }

    @Test
    public void zeroTimeoutLocksOnAnyBackground() {
        PrivateChatsLockState s = new PrivateChatsLockState(0);
        s.unlock("a", 0);
        s.onOpened("a", 0);
        s.onBackground(10);
        assertTrue(s.onForeground(11));
        assertFalse(s.isUnlocked("a", 11));
    }

    @Test
    public void foregroundWithoutBackgroundOrUnlockedChatsIsQuiet() {
        PrivateChatsLockState s = new PrivateChatsLockState(0);
        assertFalse(s.onForeground(5));
        s.onBackground(10);
        assertFalse("nothing was unlocked", s.onForeground(20));
    }

    @Test
    public void ownActivityDoesNotLock() {
        PrivateChatsLockState s = new PrivateChatsLockState(0);
        s.unlock("a", 0);
        s.onOpened("a", 0);
        s.onBackground(10);
        s.cancelBackground();
        assertFalse(s.onForeground(10 * MIN));
        assertTrue(s.isUnlocked("a", 10 * MIN));
    }

    @Test
    public void lockAllAndLockOne() {
        PrivateChatsLockState s = new PrivateChatsLockState(MIN);
        s.unlock("a", 0);
        s.unlock("b", 0);
        s.lock("a");
        assertFalse(s.isUnlocked("a", 1));
        assertTrue(s.isUnlocked("b", 1));
        s.lockAll();
        assertFalse(s.isUnlocked("b", 1));
    }

    @Test
    public void wrongCodesAreThrottled() {
        PrivateChatsLockState s = new PrivateChatsLockState(MIN);
        for (int i = 0; i < PrivateChatsLockState.FREE_ATTEMPTS; i++) {
            s.onWrongCode(0);
            assertEquals(0, s.blockedFor(0));
        }
        s.onWrongCode(0);
        assertEquals(PrivateChatsLockState.LOCKOUT_STEP_MS, s.blockedFor(0));
        s.onWrongCode(0);
        assertEquals(2 * PrivateChatsLockState.LOCKOUT_STEP_MS, s.blockedFor(0));
        assertEquals(0, s.blockedFor(2 * PrivateChatsLockState.LOCKOUT_STEP_MS));
        for (int i = 0; i < 100; i++) {
            s.onWrongCode(0);
        }
        assertEquals(PrivateChatsLockState.MAX_LOCKOUT_MS, s.blockedFor(0));
        s.onRightCode();
        assertEquals(0, s.blockedFor(0));
        assertEquals(0, s.failures());
    }
}
