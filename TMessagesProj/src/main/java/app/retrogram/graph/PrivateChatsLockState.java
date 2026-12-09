package app.retrogram.graph;

import java.util.HashMap;
import java.util.Map;

/**
 * Which locked chats are open right now, and when they lock again (WP 6.1). Pure Java, unit-tested; times are passed in.
 *
 * A chat is unlocked by entering the code (or a fingerprint). It stays unlocked while any screen of it is open, and
 * for {@code timeoutMs} after the last one closes or the app goes to the background. A timeout of 0 means "lock as soon
 * as the chat is closed or the app is left". Keys are opaque strings (owner user id + dialog id).
 *
 * Wrong codes are throttled like Telegram's own passcode: after {@link #FREE_ATTEMPTS} wrong tries in a row each new
 * wrong try blocks input for {@link #LOCKOUT_STEP_MS} times the number of extra tries, up to {@link #MAX_LOCKOUT_MS}.
 */
public final class PrivateChatsLockState {

    public static final int FREE_ATTEMPTS = 5;
    public static final long LOCKOUT_STEP_MS = 30_000L;
    public static final long MAX_LOCKOUT_MS = 10 * 60_000L;

    private static final class Entry {
        int open;
        /** When the chat was last closed (or the app left while it was open); 0 while it is open. */
        long leftAt;
    }

    private final Map<String, Entry> unlocked = new HashMap<>();
    private long timeoutMs;
    private int failures;
    private long blockedUntil;
    private long backgroundAt;

    public PrivateChatsLockState(long timeoutMs) {
        this.timeoutMs = Math.max(0, timeoutMs);
    }

    public synchronized void setTimeoutMs(long timeoutMs) {
        this.timeoutMs = Math.max(0, timeoutMs);
    }

    public synchronized long getTimeoutMs() {
        return timeoutMs;
    }

    /** The code was entered for [key]: it is unlocked until it has been closed for longer than the timeout. */
    public synchronized void unlock(String key, long now) {
        Entry e = unlocked.get(key);
        if (e == null) {
            e = new Entry();
            unlocked.put(key, e);
        }
        if (e.open == 0) {
            e.leftAt = now;
        }
    }

    public synchronized boolean isUnlocked(String key, long now) {
        Entry e = unlocked.get(key);
        if (e == null) {
            return false;
        }
        if (e.open > 0) {
            return true;
        }
        if (timeoutMs > 0 && now - e.leftAt < timeoutMs) {
            return true;
        }
        // Grace for the screen that is being opened right after the code was entered.
        if (now - e.leftAt < OPEN_GRACE_MS) {
            return true;
        }
        unlocked.remove(key);
        return false;
    }

    /** How long after unlocking the chat screen may take to open, even with a timeout of 0. */
    static final long OPEN_GRACE_MS = 5_000L;

    /** A screen of [key] was opened (only counted while it is unlocked). */
    public synchronized void onOpened(String key, long now) {
        if (!isUnlocked(key, now)) {
            return;
        }
        Entry e = unlocked.get(key);
        if (e != null) {
            e.open++;
            e.leftAt = 0;
        }
    }

    /** A screen of [key] was closed. With a timeout of 0 the chat locks when its last screen closes. */
    public synchronized void onClosed(String key, long now) {
        Entry e = unlocked.get(key);
        if (e == null) {
            return;
        }
        if (e.open > 0) {
            e.open--;
        }
        if (e.open == 0) {
            if (timeoutMs == 0) {
                unlocked.remove(key);
            } else {
                e.leftAt = now;
            }
        }
    }

    public synchronized void onBackground(long now) {
        backgroundAt = now;
    }

    /**
     * The app came back. If it was away for at least the timeout (always, for a timeout of 0) every chat locks again,
     * open or not, and this returns true: the caller covers any locked chat that is still on screen.
     */
    public synchronized boolean onForeground(long now) {
        if (backgroundAt == 0) {
            return false;
        }
        long away = now - backgroundAt;
        backgroundAt = 0;
        if (unlocked.isEmpty()) {
            return false;
        }
        if (timeoutMs == 0 || away >= timeoutMs) {
            unlocked.clear();
            return true;
        }
        // Shorter than the timeout: open chats stay unlocked, closed ones keep counting from when they were closed.
        return false;
    }

    /** Forget the last {@link #onBackground}: the app only showed one of its own activities (picker, camera, permission dialog). */
    public synchronized void cancelBackground() {
        backgroundAt = 0;
    }

    public synchronized void lockAll() {
        unlocked.clear();
    }

    public synchronized void lock(String key) {
        unlocked.remove(key);
    }

    // ------------------------------------------------------------------------------------------------ attempts

    /** Milliseconds until a code may be entered again; 0 when input is allowed. */
    public synchronized long blockedFor(long now) {
        return Math.max(0, blockedUntil - now);
    }

    public synchronized void onWrongCode(long now) {
        failures++;
        if (failures > FREE_ATTEMPTS) {
            long wait = Math.min(MAX_LOCKOUT_MS, LOCKOUT_STEP_MS * (failures - FREE_ATTEMPTS));
            blockedUntil = now + wait;
        }
    }

    public synchronized void onRightCode() {
        failures = 0;
        blockedUntil = 0;
    }

    public synchronized int failures() {
        return failures;
    }
}
