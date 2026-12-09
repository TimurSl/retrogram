package app.retrogram.graph;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

/**
 * Voice changer (WP 6.4), a clean-room Graph Messenger feature (docs/plans/06-graph-features.md).
 *
 * <p>When it is on, every voice message recorded in Retrogram goes through the chosen {@link VoiceEffect} before the
 * Opus encoder, in both recorders: the classic one in {@code MediaController} and NagramX's recorder
 * ({@code AudioCapture}, after its noise suppression). The effect is part of the file, so Telegram's own preview
 * (lock the recording, stop, listen) plays it before sending. Round video messages are not changed.</p>
 */
public final class VoiceChanger {

    private static final String PREFS = "retro_voice_changer";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_EFFECT = "effect";

    private static volatile boolean loaded;
    private static volatile boolean enabled;
    private static volatile int effect = VoiceEffect.HIGHER;

    private VoiceChanger() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (VoiceChanger.class) {
            if (!loaded) {
                SharedPreferences p = prefs();
                enabled = p.getBoolean(KEY_ENABLED, false);
                effect = clamp(p.getInt(KEY_EFFECT, VoiceEffect.HIGHER));
                loaded = true;
            }
        }
    }

    private static int clamp(int e) {
        return e < 0 || e >= VoiceEffect.COUNT ? VoiceEffect.NONE : e;
    }

    /** The feature is on (shows the chat menu entry); the effect may still be "None". */
    public static boolean isEnabled() {
        ensureLoaded();
        return enabled;
    }

    public static void setEnabled(boolean value) {
        ensureLoaded();
        enabled = value;
        prefs().edit().putBoolean(KEY_ENABLED, value).apply();
    }

    public static int effect() {
        ensureLoaded();
        return effect;
    }

    public static void setEffect(int value) {
        ensureLoaded();
        effect = clamp(value);
        prefs().edit().putInt(KEY_EFFECT, effect).apply();
    }

    /** True when the next voice message will be changed. */
    public static boolean isActive() {
        return isEnabled() && effect() != VoiceEffect.NONE;
    }

    /** Hook: a recording starts. A fresh effect, or null when nothing is to be changed. */
    public static VoiceEffect newEffect(int sampleRate) {
        try {
            return isActive() ? VoiceEffect.create(effect, sampleRate) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    public static String[] effectNames() {
        return new String[]{
                LocaleController.getString(R.string.RetroVoiceEffectNone),
                LocaleController.getString(R.string.RetroVoiceEffectHigher),
                LocaleController.getString(R.string.RetroVoiceEffectChipmunk),
                LocaleController.getString(R.string.RetroVoiceEffectLower),
                LocaleController.getString(R.string.RetroVoiceEffectGiant),
                LocaleController.getString(R.string.RetroVoiceEffectRobot),
                LocaleController.getString(R.string.RetroVoiceEffectEcho),
                LocaleController.getString(R.string.RetroVoiceEffectRadio),
        };
    }

    public static String effectName(int e) {
        String[] names = effectNames();
        return names[clamp(e)];
    }
}
