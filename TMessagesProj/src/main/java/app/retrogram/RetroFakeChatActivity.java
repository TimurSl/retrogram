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
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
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
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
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
import org.telegram.ui.ActionBar.MessageDrawable;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SizeNotifierFrameLayout;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;

/**
 * Fake message creator (chat list menu → Fake message): a chat screen that looks like a private chat with a made-up
 * person, for screenshots. Nothing is sent anywhere; the conversation is kept on this device only.
 *
 * Two people take part: the one in the header ("them", incoming bubbles on the left) and the other one (outgoing
 * bubbles on the right, with read checks). Each has a nickname and an avatar picked from the gallery (or a letter
 * avatar); the header person also has a status line. The input bar sends as one of them: "Swap roles" in the three
 * dots menu, or a tap on the small avatar in the input bar, switches to typing as the other person. Tapping a message
 * edits it, changes its time or sender, or deletes it.
 */
public class RetroFakeChatActivity extends BaseFragment {

    private static final int REQUEST_AVATAR = 6973;

    private static final int MENU_SWAP = 1;
    private static final int MENU_EDIT_THEM = 2;
    private static final int MENU_EDIT_ME = 3;
    private static final int MENU_CLEAR = 4;

    /** AvatarDrawable ids that give the two letter avatars different colours. */
    private static final long[] AVATAR_COLOR_IDS = {5, 1};

    private RetroFakeChatStore store;
    private final Bitmap[] avatarBitmaps = new Bitmap[2];
    private final ArrayList<Object> rows = new ArrayList<>();

    private RecyclerListView listView;
    private LinearLayoutManager layoutManager;
    private ListAdapter adapter;
    private Header header;
    private BackupImageView senderAvatar;
    private EditTextBoldCursor input;
    private ImageView sendButton;
    private TextView emptyView;
    private ActionBarMenuSubItem editThemItem;
    private ActionBarMenuSubItem editMeItem;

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
        otherItem.addSubItem(MENU_SWAP, R.drawable.msg_replace, getString(R.string.RetroFakeChatSwapRoles));
        editThemItem = otherItem.addSubItem(MENU_EDIT_THEM, R.drawable.msg_edit, "");
        editMeItem = otherItem.addSubItem(MENU_EDIT_ME, R.drawable.msg_edit, "");
        otherItem.addSubItem(MENU_CLEAR, R.drawable.msg_clear, getString(R.string.ClearHistory));

        header = new Header(context);
        header.setOnClickListener(v -> editPerson(RetroFakeChatStore.THEM));
        actionBar.addView(header, 0, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP | Gravity.LEFT, 56, 0, 40, 0));

        SizeNotifierFrameLayout root = new SizeNotifierFrameLayout(context, parentLayout);
        root.setBackgroundImage(Theme.getCachedWallpaper(), Theme.isWallpaperMotion());
        fragmentView = root;

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        FrameLayout listFrame = new FrameLayout(context);
        column.addView(listFrame, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        listView = new RecyclerListView(context);
        layoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false);
        layoutManager.setStackFromEnd(true);
        listView.setLayoutManager(layoutManager);
        listView.setVerticalScrollBarEnabled(true);
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(4), 0, dp(4));
        listView.setItemAnimator(null);
        adapter = new ListAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((view, position) -> {
            Object row = position >= 0 && position < rows.size() ? rows.get(position) : null;
            if (row instanceof RetroFakeChatStore.Message) {
                showMessageMenu((RetroFakeChatStore.Message) row);
            }
        });
        listView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                // Gradient bubbles depend on their position on screen.
                for (int i = 0; i < listView.getChildCount(); i++) {
                    listView.getChildAt(i).invalidate();
                }
            }
        });
        listFrame.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        emptyView = new TextView(context);
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        emptyView.setTextColor(Theme.getColor(Theme.key_chat_serviceText));
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(16), dp(10), dp(16), dp(10));
        emptyView.setBackground(Theme.createRoundRectDrawable(dp(16), Theme.getColor(Theme.key_chat_serviceBackground)));
        emptyView.setText(getString(R.string.RetroFakeChatEmpty));
        listFrame.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 32, 0, 32, 0));

        View barShadow = new View(context);
        barShadow.setBackgroundResource(R.drawable.compose_panel_shadow);
        column.addView(barShadow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 2));

        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.BOTTOM);
        bar.setBackgroundColor(Theme.getColor(Theme.key_chat_messagePanelBackground));
        column.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        // Who the next message is from, like the "send as" button of channels; a tap swaps roles.
        FrameLayout senderButton = new FrameLayout(context);
        senderButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 1));
        senderButton.setContentDescription(getString(R.string.RetroFakeChatSwapRoles));
        senderButton.setOnClickListener(v -> swapRoles());
        senderAvatar = new BackupImageView(context);
        senderAvatar.setRoundRadius(dp(15));
        senderButton.addView(senderAvatar, LayoutHelper.createFrame(30, 30, Gravity.CENTER));
        bar.addView(senderButton, LayoutHelper.createLinear(48, 48));

        input = new EditTextBoldCursor(context);
        input.setHint(getString(R.string.TypeMessage));
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMaxLines(6);
        input.setBackground(null);
        input.setPadding(dp(2), dp(12), dp(4), dp(12));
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
                updateSendButton();
            }
        });
        bar.addView(input, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        sendButton = new ImageView(context);
        sendButton.setImageResource(R.drawable.ic_send);
        sendButton.setColorFilter(Theme.getColor(Theme.key_chat_messagePanelSend));
        sendButton.setScaleType(ImageView.ScaleType.CENTER);
        sendButton.setContentDescription(getString(R.string.Send));
        sendButton.setOnClickListener(v -> send());
        bar.addView(sendButton, LayoutHelper.createLinear(48, 48));

        updatePeople();
        updateSendButton();
        rebuild(true);
        return fragmentView;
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
                    store.messages.clear();
                    store.save();
                    rebuild(false);
                });
                builder.setNegativeButton(getString(R.string.Cancel), null);
                AlertDialog dialog = builder.create();
                showDialog(dialog);
                TextView button = (TextView) dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
                if (button != null) {
                    button.setTextColor(Theme.getColor(Theme.key_text_RedBold));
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
        if (header == null) {
            return;
        }
        RetroFakeChatStore.Person them = store.persons[RetroFakeChatStore.THEM];
        header.title.setText(them.name);
        header.subtitle.setText(them.status);
        boolean online = TextUtils.equals(them.status, getString(R.string.Online));
        header.subtitle.setTextColor(Theme.getColor(online ? Theme.key_chat_status : Theme.key_actionBarDefaultSubtitle));
        setAvatar(header.avatar, RetroFakeChatStore.THEM);
        setAvatar(senderAvatar, store.sender);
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

    private void updateSendButton() {
        if (sendButton == null) {
            return;
        }
        boolean has = input.length() > 0 && input.getText().toString().trim().length() > 0;
        sendButton.setEnabled(has);
        sendButton.setAlpha(has ? 1f : 0.5f);
    }

    private void send() {
        String text = input.getText().toString().trim();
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

    private void showMessageMenu(RetroFakeChatStore.Message message) {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        int other = message.author == RetroFakeChatStore.ME ? RetroFakeChatStore.THEM : RetroFakeChatStore.ME;
        CharSequence[] items = {
                getString(R.string.Edit),
                getString(R.string.RetroFakeChatChangeTime),
                formatString(R.string.RetroFakeChatSendAs, store.persons[other].name),
                getString(R.string.Delete),
        };
        int[] icons = {R.drawable.msg_edit, R.drawable.msg_recent, R.drawable.msg_replace, R.drawable.msg_delete};
        AlertDialog.Builder builder = new AlertDialog.Builder(activity, getResourceProvider());
        builder.setItems(items, icons, (dialog, which) -> {
            switch (which) {
                case 0:
                    editMessage(message);
                    break;
                case 1:
                    changeTime(message);
                    break;
                case 2:
                    message.author = other;
                    store.save();
                    rebuild(false);
                    break;
                case 3:
                    store.messages.remove(message);
                    store.save();
                    rebuild(false);
                    break;
                default:
                    break;
            }
        });
        showDialog(builder.create());
    }

    private void editMessage(RetroFakeChatStore.Message message) {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        EditTextBoldCursor field = dialogField(activity, null, message.text);
        field.setSingleLine(false);
        field.setMaxLines(8);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        FrameLayout frame = new FrameLayout(activity);
        frame.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 24, 8, 24, 8));
        AlertDialog.Builder builder = new AlertDialog.Builder(activity, getResourceProvider());
        builder.setTitle(getString(R.string.EditMessage));
        builder.setView(frame);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            String text = field.getText().toString().trim();
            if (!text.isEmpty()) {
                message.text = text;
                store.save();
                rebuild(false);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
        field.setSelection(field.length());
        AndroidUtilities.runOnUIThread(() -> AndroidUtilities.showKeyboard(field), 200);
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
            message.date = (int) (calendar.getTimeInMillis() / 1000);
            store.save();
            rebuild(false);
        }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), LocaleController.is24HourFormat).show();
    }

    /** Rebuilds the rows: a date label before the first message of each day, then the messages. */
    private void rebuild(boolean scrollToEnd) {
        rows.clear();
        Calendar calendar = Calendar.getInstance();
        int lastDay = -1;
        for (RetroFakeChatStore.Message message : store.messages) {
            calendar.setTimeInMillis(message.date * 1000L);
            int day = calendar.get(Calendar.YEAR) * 1000 + calendar.get(Calendar.DAY_OF_YEAR);
            if (day != lastDay) {
                rows.add(LocaleController.formatDateChat(message.date));
                lastDay = day;
            }
            rows.add(message);
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
            emptyView.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
            if (scrollToEnd && !rows.isEmpty()) {
                listView.scrollToPosition(rows.size() - 1);
            }
        }
    }

    private RetroFakeChatStore.Message messageAt(int position) {
        Object row = position >= 0 && position < rows.size() ? rows.get(position) : null;
        return row instanceof RetroFakeChatStore.Message ? (RetroFakeChatStore.Message) row : null;
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private static final int TYPE_DATE = 0;
        private static final int TYPE_MESSAGE = 1;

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
            return rows.get(position) instanceof String ? TYPE_DATE : TYPE_MESSAGE;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = viewType == TYPE_DATE ? new DateRow(parent.getContext()) : new MessageRow(parent.getContext());
            view.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            if (holder.itemView instanceof DateRow) {
                ((DateRow) holder.itemView).set((String) rows.get(position));
                return;
            }
            RetroFakeChatStore.Message message = messageAt(position);
            if (message == null) {
                return;
            }
            RetroFakeChatStore.Message above = messageAt(position - 1);
            RetroFakeChatStore.Message below = messageAt(position + 1);
            ((MessageRow) holder.itemView).set(message,
                    above != null && above.author == message.author,
                    below != null && below.author == message.author);
        }
    }

    // ---- views ----

    /** Title area like Telegram's chat header: 42dp round avatar, name, status line. */
    private static final class Header extends FrameLayout {
        final BackupImageView avatar;
        final TextView title;
        final TextView subtitle;

        Header(Context context) {
            super(context);
            setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_actionBarDefaultSelector), Theme.RIPPLE_MASK_ROUNDRECT_6DP));
            avatar = new BackupImageView(context);
            avatar.setRoundRadius(dp(21));
            addView(avatar, LayoutHelper.createFrame(42, 42, Gravity.LEFT | Gravity.CENTER_VERTICAL, 4, 0, 0, 0));

            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setGravity(Gravity.CENTER_VERTICAL);
            title = new TextView(context);
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
            title.setTypeface(AndroidUtilities.bold());
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setTextColor(Theme.getColor(Theme.key_actionBarDefaultTitle));
            texts.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
            subtitle = new TextView(context);
            subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            subtitle.setSingleLine(true);
            subtitle.setEllipsize(TextUtils.TruncateAt.END);
            subtitle.setTextColor(Theme.getColor(Theme.key_actionBarDefaultSubtitle));
            texts.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 1, 0, 0));
            addView(texts, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.LEFT | Gravity.TOP, 58, 0, 8, 0));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            // The action bar gives extra children its full height, status bar included: keep the content below it.
            int extra = Math.max(0, MeasureSpec.getSize(heightMeasureSpec) - ActionBar.getCurrentActionBarHeight());
            if (getPaddingTop() != extra) {
                setPadding(0, extra, 0, 0);
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }

    /** The day label between messages. */
    private static final class DateRow extends FrameLayout {
        private final TextView label;

        DateRow(Context context) {
            super(context);
            label = new TextView(context);
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            label.setTypeface(AndroidUtilities.bold());
            label.setPadding(dp(10), dp(3), dp(10), dp(4));
            addView(label, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 8, 0, 8));
        }

        void set(String text) {
            label.setText(text);
            label.setTextColor(Theme.getColor(Theme.key_chat_serviceText));
            GradientDrawable background = new GradientDrawable();
            background.setColor(Theme.getColor(Theme.key_chat_serviceBackground));
            background.setCornerRadius(dp(12));
            label.setBackground(background);
        }
    }

    /**
     * A text bubble drawn with the theme's {@link MessageDrawable} (tail on the last message of a run), with the time
     * (and read checks on outgoing messages) on the last text line when it fits, under the text otherwise.
     */
    private static final class MessageRow extends FrameLayout {
        // Space the MessageDrawable keeps around its body: 2dp all round, plus 6dp for the tail on the tail side.
        private static final int TAIL_SIDE = 17;
        private static final int OTHER_SIDE = 11;

        private final Bubble bubble;
        private boolean outgoing;
        private boolean topNear;
        private boolean bottomNear;

        MessageRow(Context context) {
            super(context);
            setWillNotDraw(false);
            bubble = new Bubble(context);
            addView(bubble, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        }

        void set(RetroFakeChatStore.Message message, boolean topNear, boolean bottomNear) {
            this.outgoing = message.author == RetroFakeChatStore.ME;
            this.topNear = topNear;
            this.bottomNear = bottomNear;
            bubble.setPadding(dp(outgoing ? OTHER_SIDE : TAIL_SIDE), dp(7), dp(outgoing ? TAIL_SIDE : OTHER_SIDE), dp(7));
            bubble.text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, SharedConfig.fontSize);
            bubble.text.setText(Emoji.replaceEmoji(message.text, bubble.text.getPaint().getFontMetricsInt(), false));
            bubble.text.setTextColor(Theme.getColor(outgoing ? Theme.key_chat_messageTextOut : Theme.key_chat_messageTextIn));
            bubble.text.setLinkTextColor(Theme.getColor(outgoing ? Theme.key_chat_messageLinkOut : Theme.key_chat_messageLinkIn));
            bubble.time.setText(LocaleController.getInstance().getFormatterDay().format(new Date(message.date * 1000L)));
            bubble.time.setTextColor(Theme.getColor(outgoing ? Theme.key_chat_outTimeText : Theme.key_chat_inTimeText));
            if (outgoing) {
                bubble.time.setCompoundDrawablesWithIntrinsicBounds(null, null, new ReadChecksDrawable(getContext()), null);
            } else {
                bubble.time.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null);
            }
            requestLayout();
            invalidate();
        }

        private int topMargin() {
            return dp(topNear ? 1 : 4);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int max = Math.min((int) (width * 0.8f), dp(420));
            bubble.measure(MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            setMeasuredDimension(width, bubble.getMeasuredHeight() + topMargin() + dp(1));
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int bw = bubble.getMeasuredWidth();
            int bh = bubble.getMeasuredHeight();
            int l = outgoing ? (right - left) - bw - dp(3) : dp(3);
            bubble.layout(l, topMargin(), l + bw, topMargin() + bh);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            MessageDrawable d = outgoing ? Theme.chat_msgOutDrawable : Theme.chat_msgInDrawable;
            if (d == null) {
                return;
            }
            // The theme's bubble drawables are shared by every cell; like ChatMessageCell, position them right before drawing.
            View parent = (View) getParent();
            int parentHeight = parent != null ? parent.getMeasuredHeight() : getMeasuredHeight();
            int parentWidth = parent != null ? parent.getMeasuredWidth() : getMeasuredWidth();
            d.setTop((int) getY() + bubble.getTop(), parentWidth, parentHeight, topNear, bottomNear);
            Drawable shadow = d.getShadowDrawable();
            if (shadow != null) {
                shadow.setBounds(bubble.getLeft(), bubble.getTop(), bubble.getRight(), bubble.getBottom());
                shadow.draw(canvas);
            }
            d.setBounds(bubble.getLeft(), bubble.getTop(), bubble.getRight(), bubble.getBottom());
            d.draw(canvas);
        }
    }

    /** Text with the time block in its bottom right corner, sharing the last line with the text when there is room. */
    private static final class Bubble extends ViewGroup {
        final TextView text;
        final TextView time;
        private boolean timeOnOwnLine;

        Bubble(Context context) {
            super(context);
            text = new TextView(context);
            text.setLineSpacing(dp(1), 1f);
            text.setIncludeFontPadding(true);
            addView(text);
            time = new TextView(context);
            time.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            time.setSingleLine(true);
            time.setCompoundDrawablePadding(dp(3));
            time.setIncludeFontPadding(false);
            addView(time);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int horizontal = getPaddingLeft() + getPaddingRight();
            int maxContent = Math.max(0, MeasureSpec.getSize(widthMeasureSpec) - horizontal);
            int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            time.measure(unspecified, unspecified);
            text.measure(MeasureSpec.makeMeasureSpec(maxContent, MeasureSpec.AT_MOST), unspecified);
            int timeWidth = time.getMeasuredWidth() + dp(8);
            int textWidth = text.getMeasuredWidth();
            Layout layout = text.getLayout();
            float lastLine = 0;
            if (layout != null && layout.getLineCount() > 0) {
                int last = layout.getLineCount() - 1;
                // Right-to-left lines end on the left: then the time cannot share the line.
                lastLine = layout.getParagraphDirection(last) == Layout.DIR_RIGHT_TO_LEFT ? maxContent : layout.getLineWidth(last);
            }
            int content;
            int height;
            if (lastLine + timeWidth <= maxContent) {
                timeOnOwnLine = false;
                content = Math.max(textWidth, (int) Math.ceil(lastLine) + timeWidth);
                height = text.getMeasuredHeight() + dp(2);
            } else {
                timeOnOwnLine = true;
                content = Math.max(textWidth, time.getMeasuredWidth());
                height = text.getMeasuredHeight() + time.getMeasuredHeight() + dp(2);
            }
            setMeasuredDimension(content + horizontal, height + getPaddingTop() + getPaddingBottom());
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int left = getPaddingLeft();
            int top = getPaddingTop();
            text.layout(left, top, left + text.getMeasuredWidth(), top + text.getMeasuredHeight());
            int timeRight = (r - l) - getPaddingRight() + dp(3);
            int timeBottom = (b - t) - getPaddingBottom() + dp(1);
            time.layout(timeRight - time.getMeasuredWidth(), timeBottom - time.getMeasuredHeight(), timeRight, timeBottom);
        }
    }

    /** Telegram's two "read" check marks in the theme's read colour. */
    private static final class ReadChecksDrawable extends Drawable {
        private final Drawable check;
        private final Drawable halfCheck;

        ReadChecksDrawable(Context context) {
            check = context.getResources().getDrawable(R.drawable.msg_check_s).mutate();
            halfCheck = context.getResources().getDrawable(R.drawable.msg_halfcheck_s).mutate();
            PorterDuffColorFilter filter = new PorterDuffColorFilter(Theme.getColor(Theme.key_chat_outSentCheckRead), PorterDuff.Mode.MULTIPLY);
            check.setColorFilter(filter);
            halfCheck.setColorFilter(filter);
        }

        @Override
        public int getIntrinsicWidth() {
            return check.getIntrinsicWidth() + dp(4);
        }

        @Override
        public int getIntrinsicHeight() {
            return check.getIntrinsicHeight();
        }

        @Override
        public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            int w = check.getIntrinsicWidth();
            int h = check.getIntrinsicHeight();
            int y = b.centerY() - h / 2;
            // The full check on the left, the half one 4dp to its right (as in ChatMessageCell).
            check.setBounds(b.right - w - dp(4), y, b.right - dp(4), y + h);
            check.draw(canvas);
            int hw = halfCheck.getIntrinsicWidth();
            int hh = halfCheck.getIntrinsicHeight();
            int hy = b.centerY() - hh / 2;
            halfCheck.setBounds(b.right - hw, hy, b.right, hy + hh);
            halfCheck.draw(canvas);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
