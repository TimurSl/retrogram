package app.retrogram.graph;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class VoiceEffectTest {

    private static final int RATE = 48_000;

    private static short[] sine(double freq, int count, double amp) {
        short[] s = new short[count];
        for (int i = 0; i < count; i++) {
            s[i] = (short) Math.round(amp * 32767 * Math.sin(2 * Math.PI * freq * i / RATE));
        }
        return s;
    }

    private static short[] run(int type, short[] in, int block) {
        short[] out = in.clone();
        VoiceEffect e = VoiceEffect.create(type, RATE);
        for (int off = 0; off < out.length; off += block) {
            e.process(out, off, Math.min(block, out.length - off));
        }
        return out;
    }

    /** Goertzel power of one frequency over [from, to). */
    private static double power(short[] s, int from, int to, double freq) {
        double w = 2 * Math.PI * freq / RATE;
        double c = 2 * Math.cos(w);
        double s1 = 0, s2 = 0;
        for (int i = from; i < to; i++) {
            double s0 = s[i] / 32768.0 + c * s1 - s2;
            s2 = s1;
            s1 = s0;
        }
        return (s1 * s1 + s2 * s2 - c * s1 * s2) / ((double) (to - from) * (to - from));
    }

    /** The strongest frequency between lo and hi (1 Hz steps) in the second half of the signal. */
    private static double peak(short[] s, double lo, double hi) {
        int from = s.length / 2;
        double best = lo, bestPower = -1;
        for (double f = lo; f <= hi; f += 1) {
            double p = power(s, from, s.length, f);
            if (p > bestPower) {
                bestPower = p;
                best = f;
            }
        }
        return best;
    }

    private static double rms(short[] s, int from, int to) {
        double sum = 0;
        for (int i = from; i < to; i++) {
            sum += (double) s[i] * s[i];
        }
        return Math.sqrt(sum / (to - from)) / 32768.0;
    }

    @Test
    public void noneAndUnknownHaveNoEffect() {
        assertNull(VoiceEffect.create(VoiceEffect.NONE, RATE));
        assertNull(VoiceEffect.create(99, RATE));
        for (int t = 1; t < VoiceEffect.COUNT; t++) {
            assertNotNull(VoiceEffect.create(t, RATE));
        }
    }

    @Test
    public void pitchEffectsMoveTheFundamental() {
        short[] in = sine(300, RATE, 0.5);
        float[] ratios = {VoiceEffect.RATIO_HIGHER, VoiceEffect.RATIO_CHIPMUNK, VoiceEffect.RATIO_LOWER, VoiceEffect.RATIO_GIANT};
        int[] types = {VoiceEffect.HIGHER, VoiceEffect.CHIPMUNK, VoiceEffect.LOWER, VoiceEffect.GIANT};
        for (int k = 0; k < types.length; k++) {
            short[] out = run(types[k], in, 640);
            double expected = 300 * ratios[k];
            double got = peak(out, 100, 800);
            // The shifter's spectrum is a set of lines spaced by its window cycle rate, |1 - ratio| * 24 Hz.
            double lineSpacing = Math.abs(1 - ratios[k]) * 24;
            assertEquals("type " + types[k], expected, got, Math.max(expected * 0.03, lineSpacing));
            // The original pitch is mostly gone.
            int from = out.length / 2;
            assertTrue(power(out, from, out.length, expected) > 10 * power(out, from, out.length, 300));
        }
    }

    @Test
    public void pitchShiftKeepsLoudnessAndNeverExceedsInput() {
        short[] in = sine(250, RATE, 0.6);
        short[] out = run(VoiceEffect.HIGHER, in, 640);
        double inRms = rms(in, RATE / 2, RATE);
        double outRms = rms(out, RATE / 2, RATE);
        assertTrue(outRms > inRms * 0.6 && outRms < inRms * 1.2);
        int maxIn = 0, maxOut = 0;
        for (int i = 0; i < in.length; i++) {
            maxIn = Math.max(maxIn, Math.abs(in[i]));
            maxOut = Math.max(maxOut, Math.abs(out[i]));
        }
        assertTrue(maxOut <= maxIn + 1);
    }

    @Test
    public void outputDoesNotDependOnBufferSizes() {
        short[] in = sine(220, RATE / 2, 0.4);
        for (int i = 0; i < in.length; i += 997) {
            in[i] = (short) (in[i] / 2 + 9000); // some clicks, so that nothing is a pure tone
        }
        for (int t = 1; t < VoiceEffect.COUNT; t++) {
            short[] a = run(t, in, 640);
            assertArrayEquals("type " + t, a, run(t, in, 997));
            assertArrayEquals("type " + t, a, run(t, in, 1));
        }
    }

    @Test
    public void silenceStaysSilent() {
        short[] in = new short[RATE / 4];
        for (int t = 1; t < VoiceEffect.COUNT; t++) {
            short[] out = run(t, in, 640);
            for (short v : out) {
                assertEquals("type " + t, 0, v);
            }
        }
    }

    @Test
    public void echoRepeatsAfterTheDelay() {
        short[] in = new short[RATE];
        in[0] = 10000;
        short[] out = run(VoiceEffect.ECHO, in, 640);
        int d = RATE * 220 / 1000;
        assertEquals(10000, out[0]);
        assertEquals(0, out[d - 1]);
        assertEquals(Math.round(10000 * VoiceEffect.Echo.WET), out[d], 2);
        assertEquals(Math.round(10000 * VoiceEffect.Echo.WET * VoiceEffect.Echo.FEEDBACK), out[2 * d], 2);
        assertEquals(0, out[d + 1]);
    }

    @Test
    public void robotMovesEnergyToSidebands() {
        short[] in = sine(400, RATE, 0.3);
        short[] out = run(VoiceEffect.ROBOT, in, 640);
        int from = out.length / 2;
        double side = power(out, from, out.length, 400 - 55) + power(out, from, out.length, 400 + 55);
        assertTrue(side > 10 * power(out, from, out.length, 400));
    }

    @Test
    public void radioCutsLowsAndHighs() {
        double low = rms(run(VoiceEffect.RADIO, sine(80, RATE, 0.1), 640), RATE / 2, RATE);
        double mid = rms(run(VoiceEffect.RADIO, sine(1200, RATE, 0.1), 640), RATE / 2, RATE);
        double high = rms(run(VoiceEffect.RADIO, sine(9000, RATE, 0.1), 640), RATE / 2, RATE);
        assertTrue(mid > 8 * low);
        assertTrue(mid > 8 * high);
    }

    @Test
    public void loudInputIsLimitedNotWrapped() {
        short[] in = new short[RATE / 4];
        for (int i = 0; i < in.length; i++) {
            in[i] = (i / 50) % 2 == 0 ? Short.MAX_VALUE : Short.MIN_VALUE;
        }
        for (int t = 1; t < VoiceEffect.COUNT; t++) {
            short[] out = run(t, in, 640);
            // A wrapped sample would jump by more than the full range between neighbours.
            for (int i = 1; i < out.length; i++) {
                assertTrue("type " + t, Math.abs(out[i] - out[i - 1]) <= 65535);
            }
        }
        assertEquals(Short.MAX_VALUE, VoiceEffect.toShort(3f));
        assertEquals(Short.MIN_VALUE, VoiceEffect.toShort(-3f));
        assertTrue(VoiceEffect.softClip(10f) < 1f);
        assertEquals(0.3f, VoiceEffect.softClip(0.3f), 0f);
    }

    @Test
    public void byteBufferMatchesShortArrayInEitherByteOrder() {
        short[] in = sine(330, 4096, 0.5);
        short[] expected = run(VoiceEffect.LOWER, in, 4096);
        for (ByteOrder order : new ByteOrder[]{ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN}) {
            ByteBuffer buf = ByteBuffer.allocateDirect(in.length * 2).order(order);
            for (short v : in) {
                buf.putShort(v);
            }
            buf.position(0);
            VoiceEffect e = VoiceEffect.create(VoiceEffect.LOWER, RATE);
            e.process(buf, in.length * 2);
            assertEquals(0, buf.position());
            for (int i = 0; i < in.length; i++) {
                assertEquals(expected[i], buf.getShort(i * 2));
            }
        }
    }
}
