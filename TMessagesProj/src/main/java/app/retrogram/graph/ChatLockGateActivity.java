package app.retrogram.graph;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.OutlineTextContainerView;

import java.util.List;

/**
 * The code screen of locked and hidden chats (WP 6.1 / 6.2). Four uses:
 * <ul>
 * <li>{@link #MODE_GATE}: shown instead of a locked chat; the right code replaces it with the chat.</li>
 * <li>{@link #MODE_COVER}: put over a locked chat that was still open when the lock timed out; back closes the chat.</li>
 * <li>{@link #MODE_VERIFY}: asks for the code before something else (the hidden chats list, a settings change).</li>
 * <li>{@link #MODE_SETUP}: sets a new code (enter twice; PIN or password).</li>
 * </ul>
 */
public class ChatLockGateActivity extends BaseFragment {

    public static final int MODE_GATE = 0;
    public static final int MODE_COVER = 1;
    public static final int MODE_VERIFY = 2;
    public static final int MODE_SETUP = 3;

    public interface OnDone {
        /** The code was right (or set). [gate] is still on screen: finish it or replace it. */
        void onDone(ChatLockGateActivity gate);
    }

    private final int mode;
    private final BaseFragment target;
    private final int account;
    private final long dialogId;
    private String customTitle;
    private OnDone onDone;

    private OutlineTextContainerView outline;
    private EditTextBoldCursor field;
    private TextView subtitleView;
    private TextView errorView;
    private TextView switchTypeView;
    private ImageView fingerprintButton;
    private boolean checking;
    private boolean done;
    /** The fingerprint prompt opens by itself once per screen (on some devices it is an activity: cancelling it resumes us). */
    private boolean biometricAutoShown;

    // setup
    private int setupType = PrivateChatsCode.TYPE_PIN;
    private String firstEntry;

    private final Runnable blockedTicker = this::updateBlocked;

    ChatLockGateActivity(BaseFragment target, int account, long dialogId) {
        this(MODE_GATE, target, account, dialogId);
    }

    private ChatLockGateActivity(int mode, BaseFragment target, int account, long dialogId) {
        super();
        this.mode = mode;
        this.target = target;
        this.account = account;
        this.dialogId = dialogId;
        setCurrentAccount(account);
    }

    static ChatLockGateActivity cover(BaseFragment covered, int account, long dialogId) {
        return new ChatLockGateActivity(MODE_COVER, covered, account, dialogId);
    }

    /** Asks for the code, then runs [onDone]. */
    public static ChatLockGateActivity verify(String title, OnDone onDone) {
        ChatLockGateActivity gate = new ChatLockGateActivity(MODE_VERIFY, null, org.telegram.messenger.UserConfig.selectedAccount, 0);
        gate.customTitle = title;
        gate.onDone = onDone;
        return gate;
    }

    /** Sets a new code, then runs [onDone]. */
    public static ChatLockGateActivity setup(OnDone onDone) {
        ChatLockGateActivity gate = new ChatLockGateActivity(MODE_SETUP, null, org.telegram.messenger.UserConfig.selectedAccount, 0);
        gate.onDone = onDone;
        return gate;
    }

    /**
     * Shows the code screen when [needed], otherwise runs [then] at once. For actions that must not happen without the
     * code (turning a feature off, unhiding, removing a lock).
     */
    public static void requireCode(BaseFragment from, boolean needed, String title, Runnable then) {
        if (!needed || !PrivateChats.hasCode()) {
            then.run();
            return;
        }
        from.presentFragment(verify(title, gate -> {
            gate.finishFragment();
            then.run();
        }));
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(titleText());
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1 && onBackPressed(true)) {
                    finishFragment();
                }
            }
        });

        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        fragmentView = root;

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        root.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(dp(24), dp(40), dp(24), dp(24));
        scroll.addView(column, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        column.addView(createIcon(context), LayoutHelper.createLinear(80, 80, Gravity.CENTER_HORIZONTAL));

        TextView titleView = new TextView(context);
        titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setGravity(Gravity.CENTER);
        titleView.setText(headline());
        column.addView(titleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 16, 0, 0));

        subtitleView = new TextView(context);
        subtitleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText6));
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        subtitleView.setGravity(Gravity.CENTER);
        column.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 8, 0, 0));

        outline = new OutlineTextContainerView(context);
        field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        field.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        field.setBackground(null);
        field.setSingleLine(true);
        field.setMaxLines(1);
        field.setGravity(Gravity.CENTER);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setTypeface(Typeface.DEFAULT);
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated));
        field.setCursorSize(dp(20));
        field.setCursorWidth(1.5f);
        field.setPadding(dp(16), dp(16), dp(16), dp(16));
        field.setOnFocusChangeListener((v, hasFocus) -> outline.animateSelection(hasFocus ? 1 : 0));
        field.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_NEXT) {
                submit();
                return true;
            }
            return false;
        });
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (errorView.getVisibility() == View.VISIBLE && s.length() > 0) {
                    setError(null);
                }
                if (currentType() == PrivateChatsCode.TYPE_PIN && s.length() == PrivateChatsCode.PIN_LENGTH) {
                    submit();
                }
            }
        });
        outline.attachEditText(field);
        outline.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        column.addView(outline, LayoutHelper.createLinear(220, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 24, 0, 0));

        errorView = new TextView(context);
        errorView.setTextColor(Theme.getColor(Theme.key_text_RedRegular));
        errorView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        errorView.setGravity(Gravity.CENTER);
        errorView.setVisibility(View.GONE);
        column.addView(errorView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 12, 0, 0));

        fingerprintButton = new ImageView(context);
        fingerprintButton.setImageResource(R.drawable.fingerprint);
        fingerprintButton.setScaleType(ImageView.ScaleType.CENTER);
        fingerprintButton.setColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteBlueIcon));
        fingerprintButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 1, dp(28)));
        fingerprintButton.setContentDescription(LocaleController.getString(R.string.RetroPrivateUseFingerprint));
        fingerprintButton.setOnClickListener(v -> showBiometricPrompt());
        fingerprintButton.setVisibility(canUseBiometric() ? View.VISIBLE : View.GONE);
        column.addView(fingerprintButton, LayoutHelper.createLinear(56, 56, Gravity.CENTER_HORIZONTAL, 0, 20, 0, 0));

        switchTypeView = new TextView(context);
        switchTypeView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4));
        switchTypeView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        switchTypeView.setGravity(Gravity.CENTER);
        switchTypeView.setPadding(dp(12), dp(10), dp(12), dp(10));
        switchTypeView.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
        switchTypeView.setOnClickListener(v -> {
            setupType = setupType == PrivateChatsCode.TYPE_PIN ? PrivateChatsCode.TYPE_PASSWORD : PrivateChatsCode.TYPE_PIN;
            firstEntry = null;
            applyInputType();
        });
        switchTypeView.setVisibility(mode == MODE_SETUP ? View.VISIBLE : View.GONE);
        column.addView(switchTypeView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 16, 0, 0));

        applyInputType();
        updateBlocked();
        return fragmentView;
    }

    private View createIcon(Context context) {
        TLObject peer = dialogId != 0 ? MessagesController.getInstance(account).getUserOrChat(dialogIdForPeer()) : null;
        if (peer != null) {
            BackupImageView avatar = new BackupImageView(context);
            avatar.setRoundRadius(dp(40));
            AvatarDrawable drawable = new AvatarDrawable();
            drawable.setInfo(account, peer);
            avatar.setForUserOrChat(peer, drawable);
            return avatar;
        }
        ImageView icon = new ImageView(context);
        icon.setImageResource(R.drawable.msg_secret);
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setScaleX(2f);
        icon.setScaleY(2f);
        icon.setColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteBlueIcon));
        return icon;
    }

    private long dialogIdForPeer() {
        if (org.telegram.messenger.DialogObject.isEncryptedDialog(dialogId)) {
            org.telegram.tgnet.TLRPC.EncryptedChat chat = MessagesController.getInstance(account).getEncryptedChat(org.telegram.messenger.DialogObject.getEncryptedChatId(dialogId));
            return chat != null ? chat.user_id : 0;
        }
        return dialogId;
    }

    private String titleText() {
        if (customTitle != null) {
            return customTitle;
        }
        if (mode == MODE_SETUP) {
            return LocaleController.getString(R.string.RetroPrivateSetCode);
        }
        return LocaleController.getString(R.string.RetroPrivateLockedChat);
    }

    private CharSequence headline() {
        if (dialogId != 0) {
            long peerId = dialogIdForPeer();
            String name = peerId != 0 ? org.telegram.messenger.DialogObject.getName(account, peerId) : null;
            if (!TextUtils.isEmpty(name)) {
                return name;
            }
        }
        return mode == MODE_SETUP ? LocaleController.getString(R.string.RetroPrivateSetCode) : LocaleController.getString(R.string.RetroPrivateEnterCode);
    }

    private int currentType() {
        return mode == MODE_SETUP ? setupType : PrivateChats.codeType();
    }

    private void applyInputType() {
        if (field == null) {
            return;
        }
        int type = currentType();
        if (type == PrivateChatsCode.TYPE_PIN) {
            field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PrivateChatsCode.PIN_LENGTH)});
        } else {
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setFilters(new InputFilter[0]);
        }
        field.setTransformationMethod(PasswordTransformationMethod.getInstance());
        field.setTypeface(Typeface.DEFAULT);
        field.setText("");
        outline.setText(LocaleController.getString(type == PrivateChatsCode.TYPE_PIN ? R.string.RetroPrivatePin : R.string.RetroPrivatePassword));
        if (mode == MODE_SETUP) {
            switchTypeView.setText(LocaleController.getString(type == PrivateChatsCode.TYPE_PIN ? R.string.RetroPrivateUsePassword : R.string.RetroPrivateUsePin));
            subtitleView.setText(LocaleController.getString(firstEntry == null
                    ? (type == PrivateChatsCode.TYPE_PIN ? R.string.RetroPrivateSetupPinInfo : R.string.RetroPrivateSetupPasswordInfo)
                    : R.string.RetroPrivateSetupRepeat));
        } else {
            subtitleView.setText(LocaleController.getString(mode == MODE_VERIFY ? R.string.RetroPrivateVerifyInfo : R.string.RetroPrivateGateInfo));
        }
        setError(null);
    }

    private void setError(CharSequence text) {
        if (errorView == null) {
            return;
        }
        errorView.setText(text);
        errorView.setVisibility(text == null ? View.GONE : View.VISIBLE);
        outline.animateError(text == null ? 0f : 1f);
    }

    private void fail(CharSequence text) {
        field.setText("");
        setError(text);
        AndroidUtilities.shakeViewSpring(outline, 8);
        try {
            fragmentView.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
        } catch (Exception ignored) {
        }
    }

    private void submit() {
        if (checking || done || field == null) {
            return;
        }
        final String code = field.getText().toString();
        if (mode == MODE_SETUP) {
            submitSetup(code);
            return;
        }
        if (PrivateChats.codeBlockedFor() > 0) {
            updateBlocked();
            return;
        }
        if (code.isEmpty()) {
            return;
        }
        checking = true;
        Utilities.globalQueue.postRunnable(() -> {
            final boolean right = PrivateChats.checkCode(code);
            AndroidUtilities.runOnUIThread(() -> {
                checking = false;
                PrivateChats.onCodeResult(right);
                if (right) {
                    onUnlocked();
                } else if (PrivateChats.codeBlockedFor() > 0) {
                    field.setText("");
                    updateBlocked();
                    AndroidUtilities.shakeViewSpring(outline, 8);
                } else {
                    fail(LocaleController.getString(R.string.RetroPrivateWrongCode));
                }
            });
        });
    }

    private void submitSetup(String code) {
        if (firstEntry == null) {
            if (!PrivateChatsCode.isValid(setupType, code)) {
                fail(LocaleController.getString(setupType == PrivateChatsCode.TYPE_PIN ? R.string.RetroPrivateSetupPinInfo : R.string.RetroPrivatePasswordTooShort));
                return;
            }
            firstEntry = code;
            field.setText("");
            subtitleView.setText(LocaleController.getString(R.string.RetroPrivateSetupRepeat));
            switchTypeView.setVisibility(View.GONE);
            return;
        }
        if (!firstEntry.equals(code)) {
            firstEntry = null;
            switchTypeView.setVisibility(View.VISIBLE);
            subtitleView.setText(LocaleController.getString(setupType == PrivateChatsCode.TYPE_PIN ? R.string.RetroPrivateSetupPinInfo : R.string.RetroPrivateSetupPasswordInfo));
            fail(LocaleController.getString(R.string.RetroPrivateCodesDiffer));
            return;
        }
        checking = true;
        final int type = setupType;
        Utilities.globalQueue.postRunnable(() -> {
            PrivateChats.setCode(type, code);
            AndroidUtilities.runOnUIThread(() -> {
                checking = false;
                done = true;
                AndroidUtilities.hideKeyboard(field);
                if (onDone != null) {
                    onDone.onDone(this);
                } else {
                    finishFragment();
                }
            });
        });
    }

    private void updateBlocked() {
        AndroidUtilities.cancelRunOnUIThread(blockedTicker);
        if (field == null || mode == MODE_SETUP) {
            return;
        }
        long blocked = PrivateChats.codeBlockedFor();
        if (blocked > 0) {
            field.setEnabled(false);
            setError(LocaleController.formatString(R.string.RetroPrivateTooManyAttempts, (int) Math.ceil(blocked / 1000.0)));
            AndroidUtilities.runOnUIThread(blockedTicker, 1000);
        } else if (!field.isEnabled()) {
            field.setEnabled(true);
            setError(null);
            AndroidUtilities.showKeyboard(field);
        }
    }

    private void onUnlocked() {
        if (done) {
            return;
        }
        done = true;
        AndroidUtilities.hideKeyboard(field);
        switch (mode) {
            case MODE_GATE:
                PrivateChats.unlock(account, dialogId);
                if (target != null && getParentLayout() != null) {
                    // On tablets LaunchActivity may open the chat in the other column and refuse it here: then just close the gate.
                    if (!getParentLayout().presentFragment(new INavigationLayout.NavigationParams(target).setRemoveLast(true))) {
                        finishFragment();
                    }
                } else {
                    finishFragment();
                }
                break;
            case MODE_COVER:
                PrivateChats.unlock(account, dialogId);
                INavigationLayout layout = getParentLayout();
                if (layout != null) {
                    for (BaseFragment f : layout.getFragmentStack()) {
                        if (f != this) {
                            PrivateChats.onScreenShown(f);
                        }
                    }
                }
                finishFragment();
                break;
            default:
                if (onDone != null) {
                    onDone.onDone(this);
                } else {
                    finishFragment();
                }
                break;
        }
    }

    // ------------------------------------------------------------------------------------------------ biometric

    private boolean canUseBiometric() {
        if (mode == MODE_SETUP || !PrivateChats.biometricEnabled() || Build.VERSION.SDK_INT < 23) {
            return false;
        }
        Activity activity = getParentActivity();
        if (!(activity instanceof FragmentActivity)) {
            return false;
        }
        try {
            return BiometricManager.from(activity).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Exception e) {
            return false;
        }
    }

    private void showBiometricPrompt() {
        Activity activity = getParentActivity();
        if (!canUseBiometric() || done || PrivateChats.codeBlockedFor() > 0) {
            return;
        }
        try {
            BiometricPrompt prompt = new BiometricPrompt((FragmentActivity) activity, ContextCompat.getMainExecutor(activity), new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                    PrivateChats.onCodeResult(true);
                    onUnlocked();
                }

                @Override
                public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                    if (field != null) {
                        AndroidUtilities.showKeyboard(field);
                    }
                }
            });
            BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                    .setTitle(titleText())
                    .setSubtitle(headline().toString())
                    .setNegativeButtonText(LocaleController.getString(R.string.RetroPrivateUseCode))
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                    .build();
            AndroidUtilities.hideKeyboard(field);
            prompt.authenticate(info);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // ------------------------------------------------------------------------------------------------ lifecycle

    @Override
    public void onResume() {
        super.onResume();
        if (done || field == null) {
            return;
        }
        if (canUseBiometric() && !biometricAutoShown) {
            biometricAutoShown = true;
            AndroidUtilities.runOnUIThread(this::showBiometricPrompt, 300);
        } else {
            AndroidUtilities.runOnUIThread(() -> {
                if (field != null && field.isEnabled() && !done) {
                    field.requestFocus();
                    AndroidUtilities.showKeyboard(field);
                }
            }, 200);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (field != null) {
            AndroidUtilities.hideKeyboard(field);
        }
    }

    @Override
    public void onFragmentDestroy() {
        AndroidUtilities.cancelRunOnUIThread(blockedTicker);
        super.onFragmentDestroy();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (mode == MODE_COVER && invoked && !done) {
            closeCoveredScreens();
            return false;
        }
        return super.onBackPressed(invoked);
    }

    /** Back on a cover: close the locked chat (and what was opened on top of it) together with the cover. */
    private void closeCoveredScreens() {
        INavigationLayout layout = getParentLayout();
        if (layout == null) {
            return;
        }
        List<BaseFragment> stack = layout.getFragmentStack();
        int index = target != null ? stack.indexOf(target) : -1;
        if (index <= 0) {
            Activity activity = getParentActivity();
            if (activity != null) {
                activity.moveTaskToBack(true);
            }
            return;
        }
        for (int i = stack.size() - 1; i >= index; i--) {
            BaseFragment f = stack.get(i);
            if (f != this) {
                layout.removeFragmentFromStack(f);
            }
        }
        finishFragment();
    }

    @Override
    public boolean isSwipeBackEnabled(android.view.MotionEvent event) {
        return mode != MODE_COVER;
    }
}
