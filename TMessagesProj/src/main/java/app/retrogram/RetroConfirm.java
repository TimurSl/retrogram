package app.retrogram;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;

/**
 * "Confirm with your screen lock" before deleting or clearing chats and before logging out (seen in Inugram, written
 * here from its feature list). After Telegram's own "Are you sure?" dialog, the system prompt asks for a fingerprint
 * or face, or the device PIN / pattern / password. Cancelling it cancels the action.
 *
 * <p>Off by default. When the device has no screen lock at all there is nothing to ask for, so the action goes ahead
 * after Telegram's dialog, as without the switch.
 */
public final class RetroConfirm {

    private RetroConfirm() {
    }

    private static final int AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

    public static boolean isEnabled() {
        return RetroConfig.confirmDestructive.Bool();
    }

    /** Whether the device can show the prompt (it has a fingerprint / face enrolled or a screen lock). */
    public static boolean canConfirm(Activity activity) {
        if (!(activity instanceof FragmentActivity)) {
            return false;
        }
        try {
            return BiometricManager.from(activity).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Exception e) {
            return false;
        }
    }

    /** Runs {@code action} after the screen lock confirms, or at once when the switch is off or there is no screen lock. */
    public static void run(Activity activity, CharSequence title, Runnable action) {
        if (action == null) {
            return;
        }
        if (!isEnabled() || !canConfirm(activity)) {
            action.run();
            return;
        }
        try {
            BiometricPrompt prompt = new BiometricPrompt((FragmentActivity) activity, ContextCompat.getMainExecutor(activity), new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                    action.run();
                }

                @Override
                public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                    // cancelled or locked out: the action does not happen
                }
            });
            BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                    .setTitle(title)
                    .setSubtitle(LocaleController.getString(R.string.RetroConfirmDestructiveSubtitle))
                    .setAllowedAuthenticators(AUTHENTICATORS)
                    .setConfirmationRequired(false)
                    .build();
            prompt.authenticate(info);
        } catch (Exception e) {
            // a broken prompt must not run a destructive action unasked; leave it undone
            FileLog.e(e);
        }
    }

    /** A delete callback that already asks for the screen lock; recognised so it is not wrapped twice. */
    private static final class Guarded implements MessagesStorage.BooleanCallback {
        private final BaseFragment fragment;
        private final MessagesStorage.BooleanCallback inner;
        private final CharSequence title;

        Guarded(BaseFragment fragment, MessagesStorage.BooleanCallback inner, CharSequence title) {
            this.fragment = fragment;
            this.inner = inner;
            this.title = title;
        }

        @Override
        public void run(boolean param) {
            Activity activity = fragment.getParentActivity();
            RetroConfirm.run(activity, title, () -> inner.run(param));
        }
    }

    /** Whether {@code callback} still needs {@link #guard} (switch on, not guarded yet). */
    public static boolean needsGuard(MessagesStorage.BooleanCallback callback) {
        return callback != null && !(callback instanceof Guarded) && isEnabled();
    }

    /** {@code callback} behind the screen-lock prompt. */
    public static MessagesStorage.BooleanCallback guard(BaseFragment fragment, MessagesStorage.BooleanCallback callback, boolean clear) {
        return new Guarded(fragment, callback, LocaleController.getString(clear ? R.string.RetroConfirmClearTitle : R.string.RetroConfirmDeleteTitle));
    }
}
