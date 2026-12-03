package app.retrogram;

import android.animation.ValueAnimator;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * "Quicker animations" (Settings → Retrogram → Animation speed).
 * <p>
 * Most of the app animates through {@link ValueAnimator} (ObjectAnimator, AnimatorSet, ViewPropertyAnimator, layout and
 * RecyclerView item animations, ripples, popup menus with their staggered item delays, bottom sheets, dialogs). All of
 * them follow the process-wide animator duration scale, which Android sets from Developer options → "Animator duration
 * scale". This class multiplies that scale by the chosen factor, so durations <em>and</em> start delays shrink together,
 * and keeps it applied when the system writes its own value back (first window, setting changed).
 * <p>
 * What does not go through {@link ValueAnimator} is sped up where it is driven: {@code AnimatedFloat} /
 * {@code AnimatedColor} (custom-drawn buttons and badges) and the screen transitions of {@code ActionBarLayout}
 * (its frame loop and its spring animations), via {@link #scale(long)} and {@link #springStiffness(float)}.
 * <p>
 * Sticker, emoji, GIF and video playback are not animations in this sense and keep their speed.
 */
public final class RetroAnimations {

    public static final int SPEED_NORMAL = 0;
    /** Highest valid value of {@link RetroConfig#animationSpeed}. */
    public static final int SPEED_MAX = 3;
    /** How many times faster than normal, per setting value. */
    private static final float[] SPEEDS = {1f, 1.5f, 2f, 3f};

    /** Duration multiplier, 1 = normal; 0.5 = twice as fast. */
    private static volatile float factor = 1f;

    private static boolean installed;
    private static boolean reflectionFailed;
    private static Method setDurationScaleMethod;
    private static Field durationScaleField;
    /** Strong reference: ValueAnimator only keeps a weak one to its duration-scale listeners. */
    private static Object durationScaleListener;

    private RetroAnimations() {
    }

    /** How many times faster than normal the given setting value is (1 for an unknown value). */
    public static float speedFor(int speed) {
        return speed >= 0 && speed < SPEEDS.length ? SPEEDS[speed] : 1f;
    }

    /** Duration multiplier for the current setting: 1 at normal speed, smaller when faster. */
    public static float factor() {
        return factor;
    }

    /** {@code durationMs} at the current speed. */
    public static long scale(long durationMs) {
        final float f = factor;
        if (f == 1f || durationMs <= 0) {
            return durationMs;
        }
        return Math.max(1, Math.round(durationMs * f));
    }

    /** {@code durationMs} at the current speed. */
    public static float scale(float durationMs) {
        return durationMs * factor;
    }

    /**
     * Spring stiffness that makes a spring settle {@code 1 / factor} times faster: a spring's natural frequency grows with
     * the square root of its stiffness.
     */
    public static float springStiffness(float stiffness) {
        final float f = factor;
        return f == 1f ? stiffness : stiffness / (f * f);
    }

    /** Called once from {@code ApplicationLoader.onCreate}, after {@link RetroConfig#init()}. Main thread. */
    public static void init() {
        if (!installed) {
            installed = true;
            installWatchers();
        }
        update();
    }

    /** The setting changed (or was just loaded): recompute the factor and apply it to all animators. */
    public static void update() {
        factor = 1f / speedFor(RetroConfig.animationSpeed.Int());
        applyAnimatorScale();
    }

    /**
     * The system may have put its own animator scale back (it does so when the first window of the process is created
     * and when the developer setting changes). Called from the main activity's onResume; posted, so that it also runs
     * after the window of a freshly started activity has been added.
     */
    public static void reapplySoon() {
        if (factor == 1f) {
            return;
        }
        AndroidUtilities.runOnUIThread(RetroAnimations::applyAnimatorScale);
    }

    private static float systemScale() {
        final Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return 1f;
        }
        try {
            return Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        } catch (Throwable e) {
            return 1f;
        }
    }

    private static void applyAnimatorScale() {
        final float target = systemScale() * factor;
        if (ValueAnimator.getDurationScale() == target) {
            return;
        }
        setAnimatorScale(target);
    }

    /** {@code ValueAnimator.setDurationScale} is hidden but greylisted (@UnsupportedAppUsage), so reflection reaches it. */
    private static void setAnimatorScale(float scale) {
        if (reflectionFailed) {
            return;
        }
        try {
            if (setDurationScaleMethod == null && durationScaleField == null) {
                try {
                    setDurationScaleMethod = ValueAnimator.class.getDeclaredMethod("setDurationScale", float.class);
                    setDurationScaleMethod.setAccessible(true);
                } catch (Throwable e) {
                    durationScaleField = ValueAnimator.class.getDeclaredField("sDurationScale");
                    durationScaleField.setAccessible(true);
                }
            }
            if (setDurationScaleMethod != null) {
                setDurationScaleMethod.invoke(null, scale);
            } else {
                durationScaleField.setFloat(null, scale);
            }
        } catch (Throwable e) {
            // Only the AnimatedFloat / screen transition parts of the setting will work.
            reflectionFailed = true;
            FileLog.e("Retrogram: cannot change the animator duration scale", e);
        }
    }

    private static void installWatchers() {
        final Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return;
        }
        // The user changed "Animator duration scale" in Developer options: multiply the new value.
        try {
            final ContentResolver resolver = context.getContentResolver();
            resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false,
                    new ContentObserver(new Handler(Looper.getMainLooper())) {
                        @Override
                        public void onChange(boolean selfChange) {
                            // The system writes its value into ValueAnimator from a binder call that can arrive after this.
                            AndroidUtilities.runOnUIThread(RetroAnimations::applyAnimatorScale, 300);
                        }
                    });
        } catch (Throwable e) {
            FileLog.e(e);
        }
        // Android 13+ tells us whenever anyone sets the scale, the system included: put ours back.
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                final ValueAnimator.DurationScaleChangeListener listener = scale -> {
                    if (factor != 1f) {
                        AndroidUtilities.runOnUIThread(RetroAnimations::applyAnimatorScale);
                    }
                };
                durationScaleListener = listener;
                ValueAnimator.registerDurationScaleChangeListener(listener);
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
    }
}
