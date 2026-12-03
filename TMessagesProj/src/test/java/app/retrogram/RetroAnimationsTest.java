package app.retrogram;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class RetroAnimationsTest {

    @Test
    public void speedPerSetting() {
        assertEquals(1f, RetroAnimations.speedFor(RetroAnimations.SPEED_NORMAL), 0f);
        assertEquals(1.5f, RetroAnimations.speedFor(1), 0f);
        assertEquals(2f, RetroAnimations.speedFor(2), 0f);
        assertEquals(3f, RetroAnimations.speedFor(RetroAnimations.SPEED_MAX), 0f);
        assertEquals(1f, RetroAnimations.speedFor(RetroAnimations.SPEED_MAX + 1), 0f);
        assertEquals(1f, RetroAnimations.speedFor(-1), 0f);
    }

    @Test
    public void normalSpeedChangesNothing() {
        // Nothing has called update(): the factor is 1 and every value passes through.
        assertEquals(1f, RetroAnimations.factor(), 0f);
        assertEquals(200L, RetroAnimations.scale(200L));
        assertEquals(0L, RetroAnimations.scale(0L));
        assertEquals(150f, RetroAnimations.scale(150f), 0f);
        assertEquals(700f, RetroAnimations.springStiffness(700f), 0f);
    }
}
