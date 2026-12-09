package app.retrogram.graph;

import java.nio.ByteBuffer;

/**
 * Voice changer effects (WP 6.4): streaming DSP on 16-bit mono PCM, applied to a voice message before the Opus encoder.
 * Plain Java so the effects can be unit tested; one instance per recording, fed buffers in order on one thread.
 *
 * <p>Every effect works sample by sample with its state carried between calls, so the output does not depend on how the
 * recorder cuts its buffers. Nothing is added after the last sample (an echo tail is cut with the recording).</p>
 */
public abstract class VoiceEffect {

    public static final int NONE = 0;
    public static final int HIGHER = 1;
    public static final int CHIPMUNK = 2;
    public static final int LOWER = 3;
    public static final int GIANT = 4;
    public static final int ROBOT = 5;
    public static final int ECHO = 6;
    public static final int RADIO = 7;
    public static final int COUNT = 8;

    /** Pitch ratios of the pitch effects (about +6, +10, −5 and −10 semitones). */
    static final float RATIO_HIGHER = 1.4f;
    static final float RATIO_CHIPMUNK = 1.8f;
    static final float RATIO_LOWER = 0.75f;
    static final float RATIO_GIANT = 0.55f;

    private float[] work = new float[0];

    /** A new effect, or null for {@link #NONE} and unknown types. */
    public static VoiceEffect create(int type, int sampleRate) {
        switch (type) {
            case HIGHER:
                return new PitchShift(sampleRate, RATIO_HIGHER);
            case CHIPMUNK:
                return new PitchShift(sampleRate, RATIO_CHIPMUNK);
            case LOWER:
                return new PitchShift(sampleRate, RATIO_LOWER);
            case GIANT:
                return new PitchShift(sampleRate, RATIO_GIANT);
            case ROBOT:
                return new Robot(sampleRate);
            case ECHO:
                return new Echo(sampleRate);
            case RADIO:
                return new Radio(sampleRate);
            default:
                return null;
        }
    }

    /** Processes {@code count} samples in place, as floats in −1…1. */
    protected abstract void processFloat(float[] x, int count);

    /** Processes 16-bit samples in place. */
    public final void process(short[] samples, int offset, int count) {
        if (count <= 0) {
            return;
        }
        float[] x = buffer(count);
        for (int i = 0; i < count; i++) {
            x[i] = samples[offset + i] / 32768f;
        }
        processFloat(x, count);
        for (int i = 0; i < count; i++) {
            samples[offset + i] = toShort(x[i]);
        }
    }

    /**
     * Processes the first {@code byteCount} bytes of {@code buffer} (16-bit samples in the buffer's byte order) in place.
     * Position and limit are left as they were.
     */
    public final void process(ByteBuffer buffer, int byteCount) {
        int count = byteCount / 2;
        if (count <= 0) {
            return;
        }
        float[] x = buffer(count);
        for (int i = 0; i < count; i++) {
            x[i] = buffer.getShort(i * 2) / 32768f;
        }
        processFloat(x, count);
        for (int i = 0; i < count; i++) {
            buffer.putShort(i * 2, toShort(x[i]));
        }
    }

    private float[] buffer(int count) {
        if (work.length < count) {
            work = new float[count];
        }
        return work;
    }

    static short toShort(float v) {
        int s = Math.round(v * 32768f);
        if (s > Short.MAX_VALUE) {
            return Short.MAX_VALUE;
        }
        if (s < Short.MIN_VALUE) {
            return Short.MIN_VALUE;
        }
        return (short) s;
    }

    /** Soft limiter: linear up to 0.5, then bends towards ±1 without a hard edge. */
    static float softClip(float v) {
        float a = Math.abs(v);
        if (a <= 0.5f) {
            return v;
        }
        float over = a - 0.5f;
        float bent = 0.5f + over / (1f + 2f * over);
        return v < 0 ? -bent : bent;
    }

    // ---- effects ----

    /**
     * Delay-line pitch shifter: two read taps sweep through a short delay at a rate of {@code 1 − ratio}, half a window
     * apart, crossfaded with complementary raised-cosine gains, so one tap is silent while it jumps back. Cheap, no
     * latency to speak of, and a natural sound for speech within about an octave.
     */
    static final class PitchShift extends VoiceEffect {
        private final float ratio;
        private final int window;
        private final float[] delay;
        private final int mask;
        private int write;
        private float phase;

        PitchShift(int sampleRate, float ratio) {
            this.ratio = ratio;
            window = Math.max(64, sampleRate / 24); // ~42 ms
            int size = Integer.highestOneBit(window * 2 + 4) << 1;
            delay = new float[size];
            mask = size - 1;
        }

        @Override
        protected void processFloat(float[] x, int count) {
            float step = (1f - ratio) / window;
            for (int i = 0; i < count; i++) {
                delay[write] = x[i];
                float p2 = phase + 0.5f;
                if (p2 >= 1f) {
                    p2 -= 1f;
                }
                float g1 = 0.5f - 0.5f * (float) Math.cos(2 * Math.PI * phase);
                float g2 = 1f - g1;
                x[i] = g1 * tap(phase * window) + g2 * tap(p2 * window);
                write = (write + 1) & mask;
                phase += step;
                if (phase >= 1f) {
                    phase -= 1f;
                } else if (phase < 0f) {
                    phase += 1f;
                }
            }
        }

        /** The sample {@code d} (fractional) samples before the one just written. */
        private float tap(float d) {
            int whole = (int) d;
            float frac = d - whole;
            float a = delay[(write - whole) & mask];
            float b = delay[(write - whole - 1) & mask];
            return a + (b - a) * frac;
        }
    }

    /** Ring modulator at a low carrier plus a short metallic comb. */
    static final class Robot extends VoiceEffect {
        private final double carrierStep;
        private double carrierPhase;
        private final float[] comb;
        private int pos;

        Robot(int sampleRate) {
            carrierStep = 2 * Math.PI * 55.0 / sampleRate;
            comb = new float[Math.max(1, sampleRate / 200)]; // 5 ms
        }

        @Override
        protected void processFloat(float[] x, int count) {
            for (int i = 0; i < count; i++) {
                float ring = x[i] * (float) Math.sin(carrierPhase);
                carrierPhase += carrierStep;
                if (carrierPhase >= 2 * Math.PI) {
                    carrierPhase -= 2 * Math.PI;
                }
                float y = ring + 0.6f * comb[pos];
                comb[pos] = y;
                pos = (pos + 1) % comb.length;
                x[i] = softClip(y * 1.2f);
            }
        }
    }

    /** Feedback echo: 220 ms, each repeat at 45 %. */
    static final class Echo extends VoiceEffect {
        static final float FEEDBACK = 0.45f;
        static final float WET = 0.6f;
        final int delaySamples;
        private final float[] line;
        private int pos;

        Echo(int sampleRate) {
            delaySamples = Math.max(1, sampleRate * 220 / 1000);
            line = new float[delaySamples];
        }

        @Override
        protected void processFloat(float[] x, int count) {
            for (int i = 0; i < count; i++) {
                float delayed = line[pos];
                line[pos] = x[i] + FEEDBACK * delayed;
                pos = (pos + 1) % delaySamples;
                x[i] = softClip(x[i] + WET * delayed);
            }
        }
    }

    /** Old radio / phone: band-pass 500–3000 Hz, a little drive. */
    static final class Radio extends VoiceEffect {
        private final Biquad highPass;
        private final Biquad lowPass;

        Radio(int sampleRate) {
            highPass = Biquad.highPass(sampleRate, 500, 0.707);
            lowPass = Biquad.lowPass(sampleRate, 3000, 0.707);
        }

        @Override
        protected void processFloat(float[] x, int count) {
            for (int i = 0; i < count; i++) {
                float y = lowPass.next(highPass.next(x[i]));
                x[i] = softClip(y * 2.2f);
            }
        }
    }

    /** RBJ cookbook biquad, direct form I. */
    static final class Biquad {
        private final double b0, b1, b2, a1, a2;
        private double x1, x2, y1, y2;

        private Biquad(double b0, double b1, double b2, double a0, double a1, double a2) {
            this.b0 = b0 / a0;
            this.b1 = b1 / a0;
            this.b2 = b2 / a0;
            this.a1 = a1 / a0;
            this.a2 = a2 / a0;
        }

        static Biquad lowPass(int sampleRate, double freq, double q) {
            double w = 2 * Math.PI * freq / sampleRate;
            double alpha = Math.sin(w) / (2 * q);
            double c = Math.cos(w);
            return new Biquad((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha);
        }

        static Biquad highPass(int sampleRate, double freq, double q) {
            double w = 2 * Math.PI * freq / sampleRate;
            double alpha = Math.sin(w) / (2 * q);
            double c = Math.cos(w);
            return new Biquad((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha);
        }

        float next(float in) {
            double out = b0 * in + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = in;
            y2 = y1;
            y1 = out;
            return (float) out;
        }
    }
}
