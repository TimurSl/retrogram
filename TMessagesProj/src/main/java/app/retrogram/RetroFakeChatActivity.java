package app.retrogram;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ChatActivityEnterViewAnimatedIconView;
import org.telegram.ui.Components.ChatAvatarContainer;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SizeNotifierFrameLayout;

import java.util.ArrayList;
import java.util.Calendar;

/**
 * Fake message creator (chat list menu → Fake message): a screen that looks exactly like a private chat with a basic
 * user, for screenshots. Nothing is sent anywhere; the conversation is kept on this device only.
 *
 * It is built from Telegram's own pieces so it matches a real chat: the chat header ({@link ChatAvatarContainer}), the
 * wallpaper behind the action bar, {@link ChatMessageCell} bubbles fed with local {@link MessageObject}s (as in the theme
 * preview), {@link ChatActionCell} date pills, the message popup menu style ({@link ItemOptions}) and the classic input
 * bar's icons, including its "Edit message" panel.
 *
 * Two people take part: the one in the header ("them", incoming) and the other one (outgoing, with read checks). Each has
 * a nickname and an avatar picked from the gallery (or a letter avatar); the header person also has a status line. The
 * input bar sends as one of them: "Swap roles" in the three dots menu switches to writing as the other person.
 */
public class RetroFakeChatActivity extends BaseFragment {

    private static final int REQUEST_AVATAR = 6973;

    private static final int MENU_SWAP = 1;
    private static final int MENU_EDIT_THEM = 2;
    private static final int MENU_EDIT_ME = 3;
    private static final int MENU_CLEAR = 4;

    /** Messages of one sender less than this far apart are drawn as one run (no tail in between), as in ChatActivity. */
    private static final int GROUP_SECONDS = 5 * 60;

    /** AvatarDrawable ids that give the two letter avatars different colours. */
    private static final long[] AVATAR_COLOR_IDS = {5, 1};

    private RetroFakeChatStore store;
    private final Bitmap[] avatarBitmaps = new Bitmap[2];
    /** List rows: date objects and messages, oldest first; {@link #rowSource} maps a message row to its stored message. */
    private final ArrayList<MessageObject> rows = new ArrayList<>();
    private final ArrayList<RetroFakeChatStore.Message> rowSource = new ArrayList<>();

    private SizeNotifierFrameLayout contentView;
    private LinearLayout column;
    private RecyclerListView listView;
    private ListAdapter adapter;
    private ChatAvatarContainer avatarContainer;
    private EditTextBoldCursor input;
    private View attachButton;
    private View micButton;
    private ImageView sendButton;
    private LinearLayout editPanel;
    private TextView editPanelText;
    private ActionBarMenuSubItem swapItem;
    private ActionBarMenuSubItem editThemItem;
    private ActionBarMenuSubItem editMeItem;

    /** The message being edited in the input bar, or null. */
    private RetroFakeChatStore.Message editing;

    /** While the gallery is open: whose avatar is being picked, and the avatar view of the open edit dialog to refresh. */
    private int pickingAvatarFor = -1;
    private BackupImageView dialogAvatarView;

    @Override
    public boolean onFragmentCreate() {
        TLRPC.User self = UserConfig.getInstance(currentAccount).getCurrentUser();
        String myName = self != null ? UserObject.getFirstName(self) : null;
        if (TextUtils.isEmpty(myName)) {
            myName = getString(R.string.RetroFakeChatDefaultMe);
        }
        store = RetroFakeChatStore.load(getString(R.string.RetroFakeChatDefaultThem), getString(R.string.Lately), myName);
        loadAvatar(RetroFakeChatStore.THEM);
        loadAvatar(RetroFakeChatStore.ME);
        return super.onFragmentCreate();
    }

    @Override
    public void onResume() {
        super.onResume();
        AndroidUtilities.requestAdjustResize(getParentActivity(), classGuid);
    }

    @Override
    public View createView(Context context) {
        Theme.createChatResources(context, false);

        // As in ChatActivity: the action bar lives inside the content view, so the wallpaper also runs behind it and
        // lines up with the service (date) pills, which read it.
        actionBar.setAddToContainer(false);
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(false);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                onMenu(id);
            }
        });
        ActionBarMenu menu = actionBar.createMenu();
        ActionBarMenuItem otherItem = menu.addItem(0, R.drawable.ic_ab_other);
        otherItem.setContentDescription(getString(R.string.AccDescrMoreOptions));
        swapItem = otherItem.addSubItem(MENU_SWAP, R.drawable.msg_replace, getString(R.string.RetroFakeChatSwapRoles));
        editThemItem = otherItem.addSubItem(MENU_EDIT_THEM, R.drawable.msg_edit, "");
        editMeItem = otherItem.addSubItem(MENU_EDIT_ME, R.drawable.msg_edit, "");
        otherItem.addSubItem(MENU_CLEAR, R.drawable.msg_clear, getString(R.string.ClearHistory));

        avatarContainer = new ChatAvatarContainer(context, null, false);
        avatarContainer.setOccupyStatusBar(!AndroidUtilities.isTablet());
        avatarContainer.setOnClickListener(v -> editPerson(RetroFakeChatStore.THEM));
        actionBar.addView(avatarContainer, 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.TOP | Gravity.LEFT, 52, 0, 52, 0));

        contentView = new SizeNotifierFrameLayout(context, parentLayout) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int top = ActionBar.getCurrentActionBarHeight() + (actionBar.getOccupyStatusBar() ? AndroidUtilities.statusBarHeight : 0);
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) column.getLayoutParams();
                if (lp.topMargin != top) {
                    lp.topMargin = top;
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }

            @Override
            protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                updateVisibleParts();
            }
        };
        contentView.setBackgroundImage(Theme.getCachedWallpaper(), Theme.isWallpaperMotion());
        fragmentView = contentView;

        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        contentView.addView(column, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        contentView.addView(actionBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        listView = new RecyclerListView(context);
        LinearLayoutManager layoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false);
        layoutManager.setStackFromEnd(true);
        listView.setLayoutManager(layoutManager);
        listView.setVerticalScrollBarEnabled(true);
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(4), 0, dp(3));
        listView.setItemAnimator(null);
        listView.setSelectorDrawableColor(0);
        adapter = new ListAdapter(context);
        listView.setAdapter(adapter);
        // Tapping a message opens its menu, as in a chat.
        listView.setOnItemClickListener((view, position) -> showMessageMenu(view, position));
        listView.setOnItemLongClickListener((view, position) -> {
            showMessageMenu(view, position);
            return true;
        });
        listView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                updateVisibleParts();
            }
        });
        column.addView(listView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        createInputBar(context);

        updatePeople();
        updateInputButtons();
        rebuild(true);
        return fragmentView;
    }

    /** The classic input bar of a private chat: emoji button, "Message" field, attach and voice buttons, send when typing. */
    private void createInputBar(Context context) {
        View barShadow = new View(context);
        barShadow.setBackgroundResource(R.drawable.compose_panel_shadow);
        column.addView(barShadow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 2));

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Theme.getColor(Theme.key_chat_messagePanelBackground));
        column.addView(panel, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        // "Edit message" panel above the field, shown while a message is being edited.
        editPanel = new LinearLayout(context);
        editPanel.setOrientation(LinearLayout.HORIZONTAL);
        editPanel.setGravity(Gravity.CENTER_VERTICAL);
        editPanel.setVisibility(View.GONE);
        ImageView editIcon = new ImageView(context);
        editIcon.setImageResource(R.drawable.group_edit);
        editIcon.setScaleType(ImageView.ScaleType.CENTER);
        editIcon.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_chat_replyPanelIcons), PorterDuff.Mode.MULTIPLY));
        editPanel.addView(editIcon, LayoutHelper.createLinear(52, 46));
        View line = new View(context);
        line.setBackgroundColor(Theme.getColor(Theme.key_chat_replyPanelLine));
        editPanel.addView(line, LayoutHelper.createLinear(2, 32, 0, 0, 8, 0));
        LinearLayout editTexts = new LinearLayout(context);
        editTexts.setOrientation(LinearLayout.VERTICAL);
        TextView editTitle = new TextView(context);
        editTitle.setText(getString(R.string.EditMessage));
        editTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        editTitle.setTypeface(AndroidUtilities.bold());
        editTitle.setSingleLine(true);
        editTitle.setTextColor(Theme.getColor(Theme.key_chat_replyPanelName));
        editTexts.addView(editTitle, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        editPanelText = new TextView(context);
        editPanelText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        editPanelText.setSingleLine(true);
        editPanelText.setEllipsize(TextUtils.TruncateAt.END);
        editPanelText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        editTexts.addView(editPanelText, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        editPanel.addView(editTexts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        ImageView editClose = new ImageView(context);
        editClose.setImageResource(R.drawable.input_clear);
        editClose.setScaleType(ImageView.ScaleType.CENTER);
        editClose.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_chat_replyPanelClose), PorterDuff.Mode.MULTIPLY));
        editClose.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 1));
        editClose.setOnClickListener(v -> stopEditing());
        editPanel.addView(editClose, LayoutHelper.createLinear(52, 46));
        panel.addView(editPanel, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46));

        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.BOTTOM);
        panel.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        int iconColor = Theme.getColor(Theme.key_glass_defaultIcon);
        ChatActivityEnterViewAnimatedIconView emojiButton = new ChatActivityEnterViewAnimatedIconView(context);
        emojiButton.setState(ChatActivityEnterViewAnimatedIconView.State.SMILE, false);
        int padding = dp(7.5f);
        emojiButton.setPadding(padding, padding, padding, padding);
        emojiButton.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN));
        emojiButton.setBackground(Theme.createInsetRoundRectDrawable(Theme.getColor(Theme.key_listSelector), dp(19), dp(1), dp(3)));
        emojiButton.setContentDescription(getString(R.string.AccDescrEmojiButton));
        emojiButton.setOnClickListener(v -> {
            input.requestFocus();
            AndroidUtilities.showKeyboard(input);
        });
        bar.addView(emojiButton, LayoutHelper.createLinear(48, 48, Gravity.BOTTOM, 3, 0, 0, 0));

        input = new EditTextBoldCursor(context);
        input.setHint(getString(R.string.TypeMessage));
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMaxLines(6);
        input.setBackground(null);
        input.setPadding(0, dp(11), 0, dp(12));
        input.setTextColor(Theme.getColor(Theme.key_chat_messagePanelText));
        input.setHintTextColor(Theme.getColor(Theme.key_chat_messagePanelHint));
        input.setCursorColor(Theme.getColor(Theme.key_chat_messagePanelCursor));
        input.setCursorSize(dp(20));
        input.setCursorWidth(1.5f);
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateInputButtons();
            }
        });
        bar.addView(input, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.BOTTOM, 3, 0, 0, 0));

        // Look only, like the bar of a real chat: attachments and voice messages have nothing to do here.
        ImageView attach = new ImageView(context);
        attach.setImageResource(R.drawable.msg_input_attach2);
        attach.setScaleType(ImageView.ScaleType.CENTER);
        attach.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN));
        attach.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        attachButton = attach;
        bar.addView(attach, LayoutHelper.createLinear(48, 48, Gravity.BOTTOM));

        ChatActivityEnterViewAnimatedIconView mic = new ChatActivityEnterViewAnimatedIconView(context, 24);
        mic.setState(ChatActivityEnterViewAnimatedIconView.State.VOICE, false);
        mic.setScaleType(ImageView.ScaleType.CENTER);
        mic.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN));
        mic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        micButton = mic;
        bar.addView(mic, LayoutHelper.createLinear(48, 48, Gravity.BOTTOM));

        sendButton = new ImageView(context);
        sendButton.setScaleType(ImageView.ScaleType.CENTER);
        sendButton.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_chat_messagePanelSend), PorterDuff.Mode.SRC_IN));
        sendButton.setContentDescription(getString(R.string.Send));
        sendButton.setOnClickListener(v -> send());
        bar.addView(sendButton, LayoutHelper.createLinear(48, 48, Gravity.BOTTOM));
    }

    private void onMenu(int id) {
        switch (id) {
            case -1:
                finishFragment();
                break;
            case MENU_SWAP:
                swapRoles();
                break;
            case MENU_EDIT_THEM:
                editPerson(RetroFakeChatStore.THEM);
                break;
            case MENU_EDIT_ME:
                editPerson(RetroFakeChatStore.ME);
                break;
            case MENU_CLEAR: {
                if (store.messages.isEmpty() || getParentActivity() == null) {
                    break;
                }
                AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
                builder.setTitle(getString(R.string.ClearHistory));
                builder.setMessage(getString(R.string.AreYouSureClearHistory));
                builder.setPositiveButton(getString(R.string.Delete), (dialog, which) -> {
                    stopEditing();
                    store.messages.clear();
                    store.save();
                    rebuild(false);
                });
                builder.setNegativeButton(getString(R.string.Cancel), null);
                AlertDialog dialog = builder.create();
                showDialog(dialog);
                View button = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
                if (button instanceof TextView) {
                    ((TextView) button).setTextColor(Theme.getColor(Theme.key_text_RedBold));
                }
                break;
            }
            default:
                break;
        }
    }

    // ---- people ----

    private void swapRoles() {
        store.sender = store.sender == RetroFakeChatStore.ME ? RetroFakeChatStore.THEM : RetroFakeChatStore.ME;
        store.save();
        updatePeople();
        BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check,
                formatString(R.string.RetroFakeChatTypingAs, store.persons[store.sender].name)).show();
    }

    private void updatePeople() {
        if (avatarContainer == null) {
            return;
        }
        RetroFakeChatStore.Person them = store.persons[RetroFakeChatStore.THEM];
        avatarContainer.setTitle(them.name);
        if (TextUtils.isEmpty(them.status)) {
            avatarContainer.setSubtitle("");
        } else {
            avatarContainer.setSubtitle(them.status);
        }
        boolean online = TextUtils.equals(them.status, getString(R.string.Online));
        avatarContainer.setTitleColors(Theme.getColor(Theme.key_actionBarDefaultTitle),
                Theme.getColor(online ? Theme.key_chat_status : Theme.key_actionBarDefaultSubtitle));
        setAvatar(avatarContainer.getAvatarImageView(), RetroFakeChatStore.THEM);
        swapItem.setSubtext(formatString(R.string.RetroFakeChatTypingAs, store.persons[store.sender].name));
        editThemItem.setText(formatString(R.string.RetroFakeChatEditPerson, them.name));
        editMeItem.setText(formatString(R.string.RetroFakeChatEditPerson, store.persons[RetroFakeChatStore.ME].name));
    }

    private void setAvatar(BackupImageView view, int person) {
        if (view == null) {
            return;
        }
        if (avatarBitmaps[person] != null) {
            view.setImageBitmap(avatarBitmaps[person]);
        } else {
            AvatarDrawable drawable = new AvatarDrawable();
            drawable.setInfo(AVATAR_COLOR_IDS[person], store.persons[person].name, null);
            view.setImageDrawable(drawable);
        }
    }

    private void loadAvatar(int person) {
        String path = store.persons[person].avatar;
        avatarBitmaps[person] = TextUtils.isEmpty(path) ? null : BitmapFactory.decodeFile(path);
    }

    private void editPerson(int person) {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        RetroFakeChatStore.Person data = store.persons[person];

        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(24), dp(8), dp(24), 0);

        BackupImageView avatarView = new BackupImageView(activity);
        avatarView.setRoundRadius(dp(40));
        setAvatar(avatarView, person);
        avatarView.setContentDescription(getString(R.string.SetPhoto));
        avatarView.setOnClickListener(v -> showAvatarOptions(person, avatarView));
        layout.addView(avatarView, LayoutHelper.createLinear(80, 80, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 4));

        TextView photoLink = new TextView(activity);
        photoLink.setText(getString(R.string.SetPhoto));
        photoLink.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        photoLink.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4));
        photoLink.setPadding(dp(8), dp(4), dp(8), dp(4));
        photoLink.setOnClickListener(v -> showAvatarOptions(person, avatarView));
        layout.addView(photoLink, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 8));

        EditTextBoldCursor nameField = dialogField(activity, getString(R.string.RetroFakeChatNickname), data.name);
        layout.addView(nameField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 64, 0, 0, 0, 4));
        EditTextBoldCursor statusField = null;
        if (person == RetroFakeChatStore.THEM) {
            statusField = dialogField(activity, getString(R.string.RetroFakeChatStatus), data.status);
            layout.addView(statusField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 64, 0, 0, 0, 4));
        }

        final EditTextBoldCursor status = statusField;
        AlertDialog.Builder builder = new AlertDialog.Builder(activity, getResourceProvider());
        builder.setTitle(getString(person == RetroFakeChatStore.THEM ? R.string.RetroFakeChatPersonThem : R.string.RetroFakeChatPersonMe));
        builder.setView(layout);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            String name = nameField.getText().toString().trim();
            if (!name.isEmpty()) {
                data.name = name;
            }
            if (status != null) {
                data.status = status.getText().toString().trim();
            }
            store.save();
            updatePeople();
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(d -> {
            if (dialogAvatarView == avatarView) {
                dialogAvatarView = null;
            }
        });
        showDialog(dialog);
        nameField.setSelection(nameField.length());
    }

    private EditTextBoldCursor dialogField(Context context, String hint, String value) {
        EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setHintColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        field.setHeaderHintColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        if (hint != null) {
            // The label moves above the text, so a filled field still says what it is.
            field.setHintText(hint);
            field.setTransformHintToHeader(true);
        }
        field.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        field.setBackground(null);
        field.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField), Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated), Theme.getColor(Theme.key_text_RedRegular));
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        field.setCursorSize(dp(20));
        field.setCursorWidth(1.5f);
        field.setPadding(0, 0, 0, dp(6));
        field.setText(value);
        return field;
    }

    private void showAvatarOptions(int person, BackupImageView avatarView) {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        boolean hasPhoto = !TextUtils.isEmpty(store.persons[person].avatar);
        CharSequence[] items = hasPhoto
                ? new CharSequence[]{getString(R.string.ChoosePhoto), getString(R.string.DeletePhoto)}
                : new CharSequence[]{getString(R.string.ChoosePhoto)};
        AlertDialog.Builder builder = new AlertDialog.Builder(activity, getResourceProvider());
        builder.setItems(items, (dialog, which) -> {
            if (which == 0) {
                pickAvatar(person, avatarView);
            } else {
                store.persons[person].avatar = "";
                avatarBitmaps[person] = null;
                store.save();
                store.cleanAvatars();
                setAvatar(avatarView, person);
                updatePeople();
            }
        });
        // Shown over the edit dialog, which must stay open: not through showDialog(), which would dismiss it.
        builder.show();
    }

    private void pickAvatar(int person, BackupImageView avatarView) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        pickingAvatarFor = person;
        dialogAvatarView = avatarView;
        try {
            startActivityForResult(intent, REQUEST_AVATAR);
        } catch (ActivityNotFoundException e) {
            pickingAvatarFor = -1;
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroFakeChatPhotoError)).show();
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_AVATAR) {
            super.onActivityResultFragment(requestCode, resultCode, data);
            return;
        }
        final int person = pickingAvatarFor;
        pickingAvatarFor = -1;
        Uri uri = resultCode == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (uri == null || person < 0) {
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            String path = null;
            try {
                path = RetroFakeChatStore.importAvatar(uri, person);
            } catch (Exception e) {
                FileLog.e("Retrogram: could not use the picked avatar", e);
            }
            final String result = path;
            final Bitmap bitmap = path != null ? BitmapFactory.decodeFile(path) : null;
            AndroidUtilities.runOnUIThread(() -> {
                if (result == null || bitmap == null) {
                    BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroFakeChatPhotoError)).show();
                    return;
                }
                store.persons[person].avatar = result;
                avatarBitmaps[person] = bitmap;
                store.save();
                store.cleanAvatars();
                if (dialogAvatarView != null) {
                    setAvatar(dialogAvatarView, person);
                }
                updatePeople();
            });
        });
    }

    // ---- messages ----

    private void updateInputButtons() {
        if (sendButton == null) {
            return;
        }
        boolean has = input.length() > 0 && input.getText().toString().trim().length() > 0;
        boolean showSend = has || editing != null;
        sendButton.setImageResource(editing != null ? R.drawable.input_done : R.drawable.ic_send);
        sendButton.setVisibility(showSend ? View.VISIBLE : View.GONE);
        attachButton.setVisibility(showSend ? View.GONE : View.VISIBLE);
        micButton.setVisibility(showSend ? View.GONE : View.VISIBLE);
    }

    private void send() {
        String text = input.getText().toString().trim();
        if (editing != null) {
            if (!text.isEmpty()) {
                editing.text = text;
                store.save();
            }
            stopEditing();
            rebuild(false);
            return;
        }
        if (text.isEmpty()) {
            return;
        }
        int now = (int) (System.currentTimeMillis() / 1000);
        // Keep the conversation in order when an earlier message was given a later time.
        if (!store.messages.isEmpty()) {
            now = Math.max(now, store.messages.get(store.messages.size() - 1).date);
        }
        store.messages.add(new RetroFakeChatStore.Message(store.sender, text, now));
        store.save();
        input.setText("");
        rebuild(true);
    }

    private void startEditing(RetroFakeChatStore.Message message) {
        editing = message;
        editPanelText.setText(Emoji.replaceEmoji(message.text.replace('\n', ' '), editPanelText.getPaint().getFontMetricsInt(), false));
        editPanel.setVisibility(View.VISIBLE);
        input.setText(message.text);
        input.setSelection(input.length());
        input.requestFocus();
        AndroidUtilities.showKeyboard(input);
        updateInputButtons();
    }

    private void stopEditing() {
        if (editing == null) {
            return;
        }
        editing = null;
        editPanel.setVisibility(View.GONE);
        input.setText("");
        updateInputButtons();
    }

    /** Telegram's message menu (popup over the dimmed chat, the message on top of the dim). */
    private void showMessageMenu(View view, int position) {
        if (!(view instanceof ChatMessageCell) || position < 0 || position >= rowSource.size()) {
            return;
        }
        RetroFakeChatStore.Message message = rowSource.get(position);
        if (message == null) {
            return;
        }
        int other = message.author == RetroFakeChatStore.ME ? RetroFakeChatStore.THEM : RetroFakeChatStore.ME;
        ItemOptions options = ItemOptions.makeOptions(this, view);
        options.add(R.drawable.msg_copy, getString(R.string.Copy), () -> {
            AndroidUtilities.addToClipboard(message.text);
            BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show();
        });
        options.add(R.drawable.msg_edit, getString(R.string.Edit), () -> startEditing(message));
        options.add(R.drawable.msg_recent, getString(R.string.RetroFakeChatChangeTime), () -> changeTime(message));
        options.add(R.drawable.msg_replace, formatString(R.string.RetroFakeChatSendAs, store.persons[other].name), () -> {
            message.author = other;
            store.save();
            rebuild(false);
        });
        options.add(R.drawable.msg_delete, getString(R.string.Delete), true, () -> {
            if (editing == message) {
                stopEditing();
            }
            store.messages.remove(message);
            store.save();
            rebuild(false);
        });
        if (message.author == RetroFakeChatStore.ME) {
            options.setGravity(Gravity.RIGHT);
        }
        options.show();
    }

    private void changeTime(RetroFakeChatStore.Message message) {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(message.date * 1000L);
        new TimePickerDialog(activity, (view, hourOfDay, minute) -> {
            calendar.set(Calendar.HOUR_OF_DAY, hourOfDay);
            calendar.set(Calendar.MINUTE, minute);
            calendar.set(Calendar.SECOND, 0);
            message.date = (int) (calendar.getTimeInMillis() / 1000);
            store.save();
            rebuild(false);
        }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), LocaleController.is24HourFormat).show();
    }

    /** Rebuilds the rows: a date pill before the first message of each day, then the messages, as Telegram message objects. */
    private void rebuild(boolean scrollToEnd) {
        rows.clear();
        rowSource.clear();
        Calendar calendar = Calendar.getInstance();
        int lastDay = -1;
        int id = 1;
        for (RetroFakeChatStore.Message message : store.messages) {
            calendar.setTimeInMillis(message.date * 1000L);
            int day = calendar.get(Calendar.YEAR) * 1000 + calendar.get(Calendar.DAY_OF_YEAR);
            if (day != lastDay) {
                rows.add(createDateObject(message.date));
                rowSource.add(null);
                lastDay = day;
            }
            rows.add(createMessageObject(message, id++));
            rowSource.add(message);
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
            if (scrollToEnd && !rows.isEmpty()) {
                listView.scrollToPosition(rows.size() - 1);
            }
        }
    }

    /** A text message the way ThemePreviewActivity builds its sample messages: local only, already read, no avatar. */
    private MessageObject createMessageObject(RetroFakeChatStore.Message message, int id) {
        long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
        boolean out = message.author == RetroFakeChatStore.ME;
        TLRPC.TL_message m = new TLRPC.TL_message();
        m.message = message.text;
        m.date = message.date;
        m.dialog_id = 1;
        m.id = id;
        m.flags = out ? 259 : 256;
        m.media = new TLRPC.TL_messageMediaEmpty();
        m.out = out;
        m.unread = false;
        m.from_id = new TLRPC.TL_peerUser();
        m.from_id.user_id = out ? selfId : 0;
        m.peer_id = new TLRPC.TL_peerUser();
        m.peer_id.user_id = selfId;
        MessageObject object = new MessageObject(currentAccount, m, true, false) {
            @Override
            public boolean needDrawAvatar() {
                return false;
            }
        };
        object.eventId = 1;
        object.resetLayout();
        return object;
    }

    /** The date pill object ChatActivity puts before the first message of a day. */
    private MessageObject createDateObject(int date) {
        TLRPC.TL_message m = new TLRPC.TL_message();
        m.message = LocaleController.formatDateChat(date);
        m.id = 0;
        m.date = date;
        MessageObject object = new MessageObject(currentAccount, m, false, false);
        object.type = MessageObject.TYPE_DATE;
        object.contentType = 1;
        object.isDateObject = true;
        return object;
    }

    /** Tells the cells where they are over the wallpaper, as ChatActivity does: gradient bubbles and service pills read it. */
    private void updateVisibleParts() {
        if (listView == null || contentView == null) {
            return;
        }
        int listHeight = listView.getMeasuredHeight();
        float listTop = column.getTop() + listView.getTop() - contentView.getBackgroundTranslationY();
        for (int i = 0; i < listView.getChildCount(); i++) {
            View child = listView.getChildAt(i);
            float visibleTop = child.getY() + listTop;
            if (child instanceof ChatMessageCell) {
                ChatMessageCell cell = (ChatMessageCell) child;
                int top = child.getTop();
                int viewTop = top >= 0 ? 0 : -top;
                int viewBottom = Math.min(child.getMeasuredHeight(), listHeight - top);
                cell.setParentBounds(0, listHeight);
                cell.setVisiblePart(viewTop, Math.max(0, viewBottom - viewTop), listHeight, 0, visibleTop,
                        listView.getMeasuredWidth(), contentView.getBackgroundSizeY(), 0, 0, top);
            } else if (child instanceof ChatActionCell) {
                ((ChatActionCell) child).setVisiblePart(visibleTop, contentView.getBackgroundSizeY());
            }
            child.invalidate();
        }
    }

    private boolean groupedWith(int position, int otherPosition) {
        if (otherPosition < 0 || otherPosition >= rowSource.size()) {
            return false;
        }
        RetroFakeChatStore.Message a = rowSource.get(position);
        RetroFakeChatStore.Message b = rowSource.get(otherPosition);
        return a != null && b != null && a.author == b.author && Math.abs(a.date - b.date) <= GROUP_SECONDS;
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private static final int TYPE_MESSAGE = 0;
        private static final int TYPE_DATE = 1;

        private final Context context;

        ListAdapter(Context context) {
            this.context = context;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() == TYPE_MESSAGE;
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).isDateObject ? TYPE_DATE : TYPE_MESSAGE;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view;
            if (viewType == TYPE_DATE) {
                ChatActionCell cell = new ChatActionCell(context);
                cell.setDelegate(new ChatActionCell.ChatActionCellDelegate() {
                });
                view = cell;
            } else {
                ChatMessageCell cell = new ChatMessageCell(context, currentAccount);
                cell.setDelegate(new ChatMessageCell.ChatMessageCellDelegate() {
                });
                view = cell;
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            MessageObject object = rows.get(position);
            if (holder.itemView instanceof ChatActionCell) {
                ((ChatActionCell) holder.itemView).setMessageObject(object);
                return;
            }
            ChatMessageCell cell = (ChatMessageCell) holder.itemView;
            cell.isChat = false;
            cell.setFullyDraw(true);
            // bottomNear: the next (newer) message belongs to the same run; topNear: the previous one does.
            cell.setMessageObject(object, null, groupedWith(position, position + 1), groupedWith(position, position - 1), false);
        }
    }
}
