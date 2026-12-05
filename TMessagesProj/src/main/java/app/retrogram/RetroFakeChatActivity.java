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
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.text.TextUtils;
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
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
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
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.ChatAttachAlert;
import org.telegram.ui.Components.ChatAvatarContainer;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ReactionsContainerLayout;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SizeNotifierFrameLayout;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.ui.Components.blur3.source.BlurredBackgroundSourceColor;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;

import xyz.nextalone.nagram.NaConfig;

/**
 * Fake message creator (chat list menu → Fake message): a screen that looks exactly like a private chat with a basic
 * user, for screenshots. Nothing is sent anywhere; the conversation is kept on this device only.
 *
 * It is built from the chat screen's own pieces, set up the way ChatActivity sets them up, so it follows the same
 * Retrogram settings (classic chat header, classic input bar, classic emoji panel...):
 * <ul>
 *     <li>the chat header ({@link ChatAvatarContainer}) on a solid or glass action bar, with the wallpaper behind it;</li>
 *     <li>{@link ChatMessageCell} bubbles fed with local {@link MessageObject}s (text, photos with captions, reactions)
 *     and {@link ChatActionCell} date pills;</li>
 *     <li>the real input bar ({@link ChatActivityEnterView}) with its emoji panel, attach button and "edit message"
 *     mode; sending only adds the message here (the text never reaches the network);</li>
 *     <li>the attach sheet ({@link ChatAttachAlert}) to put gallery or camera photos into the chat;</li>
 *     <li>the message menu with the reactions bar ({@link ReactionsContainerLayout}) on top.</li>
 * </ul>
 *
 * Two people take part: the one in the header ("them", incoming) and the other one (outgoing, with read checks). Each has
 * a nickname and an avatar picked from the gallery (or a letter avatar); the header person also has a status line. The
 * input bar sends (and reactions are put) as one of them: "Swap roles" in the three dots menu switches to the other.
 */
public class RetroFakeChatActivity extends BaseFragment {

    private static final int REQUEST_AVATAR = 6973;

    private static final int MENU_SWAP = 1;
    private static final int MENU_EDIT_THEM = 2;
    private static final int MENU_EDIT_ME = 3;
    private static final int MENU_CLEAR = 4;

    /** Messages of one sender less than this far apart are drawn as one run (no tail in between), as in ChatActivity. */
    private static final int GROUP_SECONDS = 5 * 60;

    /**
     * Made-up user ids for the two people, far above any real one. A bubble's reactions show the avatar of who put them,
     * which ReactionsLayoutInBubble looks up as a user; the ids also give the two letter avatars different colours (the
     * colour comes from the id modulo 7: 5 and 1).
     */
    private static final long FAKE_USER_BASE = 7_777_777_777_777_770L;
    private static final long[] FAKE_USER_IDS = {FAKE_USER_BASE + 5, FAKE_USER_BASE + 1};
    /** One user object per person for the whole process, so the copy registered with MessagesController stays current. */
    private static final TLRPC.User[] fakeUsers = new TLRPC.User[2];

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
    private ChatActivityEnterView enterView;
    private LinearLayout editPanel;
    private TextView editPanelText;
    private ChatAttachAlert chatAttachAlert;
    private ActionBarMenuSubItem swapItem;
    private ActionBarMenuSubItem editThemItem;
    private ActionBarMenuSubItem editMeItem;

    /** The Retrogram settings this screen was built with: solid header, flat full-width input bar. */
    private boolean classicHeader;
    private boolean classicInput;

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
        updateFakeUsers();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        if (enterView != null) {
            enterView.onDestroy();
        }
        if (chatAttachAlert != null) {
            chatAttachAlert.dismissInternal();
            chatAttachAlert.onDestroy();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        AndroidUtilities.requestAdjustResize(getParentActivity(), classGuid);
        if (enterView != null) {
            enterView.onResume();
        }
        if (chatAttachAlert != null) {
            chatAttachAlert.onResume();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (enterView != null) {
            enterView.onPause();
        }
        if (chatAttachAlert != null) {
            chatAttachAlert.onPause();
        }
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (enterView != null && enterView.isPopupShowing()) {
            if (invoked) {
                enterView.hidePopup(true);
            }
            return false;
        }
        if (editing != null) {
            if (invoked) {
                stopEditing();
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }

    private int headerHeight() {
        return ActionBar.getCurrentActionBarHeight() + (actionBar.getOccupyStatusBar() ? AndroidUtilities.statusBarHeight : 0);
    }

    @Override
    public View createView(Context context) {
        Theme.createChatResources(context, false);
        classicHeader = RetroConfig.isClassicChatHeader();
        classicInput = RetroConfig.isClassicInput();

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

        // The chat header, configured like ChatActivity's.
        final boolean centerTitle = NaConfig.INSTANCE.getCenterActionBarTitle().Bool();
        avatarContainer = new ChatAvatarContainer(context, null, false) {
            @Override
            protected boolean isCentered() {
                return centerTitle;
            }
        };
        avatarContainer.setGlassMode();
        avatarContainer.allowShorterStatus = true;
        avatarContainer.setClipChildren(false);
        avatarContainer.setOccupyStatusBar(!AndroidUtilities.isTablet());
        avatarContainer.setOnClickListener(v -> editPerson(RetroFakeChatStore.THEM));
        actionBar.addView(avatarContainer, 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.TOP | Gravity.LEFT, 52, 0, 52, 0));
        actionBar.createMenu().bringToFront();
        if (classicHeader) {
            // Retrogram's classic chat header: the solid action bar.
            actionBar.setBackgroundColor(Theme.getColor(Theme.key_actionBarDefault));
        } else {
            // The floating glass pills of the new chat header. There is no live blur source here, so the pills are
            // filled with the header colour.
            BlurredBackgroundSourceColor source = new BlurredBackgroundSourceColor();
            source.setColor(0);
            actionBar.setupGlass(new BlurredBackgroundDrawableViewFactory(source), BlurredBackgroundProviderImpl.topPanelChatActivity(null), false);
        }
        actionBar.setChatAvatarContainer(avatarContainer);

        contentView = new SizeNotifierFrameLayout(context, parentLayout) {
            /**
             * Laid out like the old chat screen: the message column (list + input bar) gives up the room the emoji panel
             * takes while the keyboard is closed, the panel sits under it, and everything else (wallpaper, action bar)
             * keeps the full height.
             */
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int widthSize = MeasureSpec.getSize(widthMeasureSpec);
                int heightSize = MeasureSpec.getSize(heightMeasureSpec);
                setMeasuredDimension(widthSize, heightSize);

                FrameLayout.LayoutParams columnParams = (FrameLayout.LayoutParams) column.getLayoutParams();
                columnParams.topMargin = classicHeader ? headerHeight() : 0;
                int columnHeight = heightSize - emojiPadding();
                for (int i = 0; i < getChildCount(); i++) {
                    View child = getChildAt(i);
                    if (child.getVisibility() == GONE) {
                        continue;
                    }
                    if (enterView != null && enterView.isPopupView(child)) {
                        int height = Math.max(0, child.getLayoutParams().height);
                        child.measure(MeasureSpec.makeMeasureSpec(widthSize, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
                    } else if (child == column) {
                        measureChildWithMargins(child, widthMeasureSpec, 0, MeasureSpec.makeMeasureSpec(Math.max(0, columnHeight), MeasureSpec.EXACTLY), 0);
                    } else {
                        measureChildWithMargins(child, widthMeasureSpec, 0, MeasureSpec.makeMeasureSpec(heightSize, MeasureSpec.EXACTLY), 0);
                    }
                }
            }

            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
                int width = r - l;
                int height = b - t;
                int paddingBottom = emojiPadding();
                for (int i = 0; i < getChildCount(); i++) {
                    View child = getChildAt(i);
                    if (child.getVisibility() == GONE) {
                        continue;
                    }
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) child.getLayoutParams();
                    int childWidth = child.getMeasuredWidth();
                    int childHeight = child.getMeasuredHeight();
                    int gravity = lp.gravity == -1 ? Gravity.TOP | Gravity.LEFT : lp.gravity;
                    int childLeft;
                    switch (gravity & Gravity.HORIZONTAL_GRAVITY_MASK) {
                        case Gravity.CENTER_HORIZONTAL:
                            childLeft = (width - childWidth) / 2 + lp.leftMargin - lp.rightMargin;
                            break;
                        case Gravity.RIGHT:
                            childLeft = width - childWidth - lp.rightMargin;
                            break;
                        default:
                            childLeft = lp.leftMargin;
                    }
                    int bottom = child == column ? height - paddingBottom : height;
                    int childTop;
                    if (enterView != null && enterView.isPopupView(child)) {
                        childTop = height - paddingBottom;
                    } else if ((gravity & Gravity.VERTICAL_GRAVITY_MASK) == Gravity.BOTTOM) {
                        childTop = bottom - childHeight - lp.bottomMargin;
                    } else if ((gravity & Gravity.VERTICAL_GRAVITY_MASK) == Gravity.CENTER_VERTICAL) {
                        childTop = (bottom - childHeight) / 2 + lp.topMargin - lp.bottomMargin;
                    } else {
                        childTop = lp.topMargin;
                    }
                    child.layout(childLeft, childTop, childLeft + childWidth, childTop + childHeight);
                }
                notifyHeightChanged();
                updateVisibleParts();
            }

            /** Room the emoji panel takes below the input bar while the keyboard is closed. */
            private int emojiPadding() {
                return enterView != null && measureKeyboardHeight() <= dp(20) ? enterView.getEmojiPadding() : 0;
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
        // Under the glass header the messages scroll behind the action bar, as in the chat.
        listView.setPadding(0, dp(4) + (classicHeader ? 0 : headerHeight()), 0, dp(3));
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
        rebuild(true);
        return fragmentView;
    }

    /**
     * The chat's own input bar ({@link ChatActivityEnterView}, as the popup reply window uses it without a chat). It
     * follows Retrogram's input settings by itself; here it is only placed like ChatActivity places it: flat and full
     * width for the classic bar, a rounded island floating over the wallpaper otherwise. Sending never reaches the
     * network: {@link #onSend} takes the text before anything else sees it.
     */
    private void createInputBar(Context context) {
        enterView = new ChatActivityEnterView(getParentActivity(), contentView, null, true) {
            @Override
            public boolean processSendingText(CharSequence text, boolean notify, int scheduleDate, int scheduleRepeatPeriod, long payStars, SendMessageInternalParams internalParams) {
                return onSend(text);
            }

            @Override
            public void doneEditingMessage() {
                finishEditing();
            }

            @Override
            public void doneEditingMessage(boolean withMarkdown) {
                finishEditing();
            }

            @Override
            public void drawBackground(Canvas canvas, boolean withComposeShadowDrawable) {
                // The island draws its own rounded background.
                if (classicInput) {
                    super.drawBackground(canvas, withComposeShadowDrawable);
                }
            }
        };
        enterView.setDelegate(new EnterViewDelegate());
        enterView.setMinimumHeight(dp(51));
        // Emoji only: a sticker or GIF picked from the panel would be sent for real.
        enterView.setAllowStickersAndGifs(true, false, false);
        // No schedule / silent send popup, and no voice or video recording: there is nowhere to send them.
        enterView.setOnSendButtonLongClick(v -> true);
        View recordButton = enterView.getAudioVideoButtonContainer();
        if (recordButton != null) {
            recordButton.setOnTouchListener((v, event) -> true);
        }

        // "Edit message" panel above the field, shown while a message is being edited (ChatActivity's top view).
        editPanel = new LinearLayout(context);
        editPanel.setOrientation(LinearLayout.HORIZONTAL);
        editPanel.setGravity(Gravity.CENTER_VERTICAL);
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
        enterView.addTopView(editPanel, 48);

        if (classicInput) {
            column.addView(enterView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        } else {
            // The input island: rounded, inset from the sides and the bottom (ChatInputViewsContainer's sizes).
            FrameLayout island = new FrameLayout(context);
            GradientDrawable background = new GradientDrawable();
            background.setColor(Theme.getColor(Theme.key_chat_messagePanelBackground));
            background.setCornerRadius(dp(22));
            island.setBackground(background);
            island.setClipToOutline(true);
            island.addView(enterView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            column.addView(island, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 7, 0, 7, 9));
        }
    }

    private class EnterViewDelegate implements ChatActivityEnterView.ChatActivityEnterViewDelegate {
        @Override
        public void onMessageSend(CharSequence message, boolean notify, int scheduleDate, int scheduleRepeatPeriod, long payStars) {
        }

        @Override
        public void needSendTyping() {
        }

        @Override
        public void onTextChanged(CharSequence text, boolean bigChange, boolean fromDraft) {
        }

        @Override
        public void onTextSelectionChanged(int start, int end) {
        }

        @Override
        public void onTextSpansChanged(CharSequence text) {
        }

        @Override
        public void onAttachButtonHidden() {
        }

        @Override
        public void onAttachButtonShow() {
        }

        @Override
        public void onWindowSizeChanged(int size) {
        }

        @Override
        public void onStickersTab(boolean opened) {
        }

        @Override
        public void onMessageEditEnd(boolean loading) {
        }

        @Override
        public void didPressAttachButton() {
            openAttachMenu();
        }

        @Override
        public void needStartRecordVideo(int state, boolean notify, int scheduleDate, int scheduleRepeatPeriod, int ttl, long effectId, long stars) {
        }

        @Override
        public void toggleVideoRecordingPause() {
        }

        @Override
        public boolean isVideoRecordingPaused() {
            return false;
        }

        @Override
        public void needChangeVideoPreviewState(int state, float seekProgress) {
        }

        @Override
        public void onSwitchRecordMode(boolean video) {
        }

        @Override
        public void onPreAudioVideoRecord() {
        }

        @Override
        public void needStartRecordAudio(int state) {
        }

        @Override
        public void needShowMediaBanHint() {
        }

        @Override
        public void onStickersExpandedChange() {
        }

        @Override
        public void onUpdateSlowModeButton(View button, boolean show, CharSequence time) {
        }

        @Override
        public void onSendLongClick() {
        }

        @Override
        public void onAudioVideoInterfaceUpdated() {
        }
    }

    // ---- attachments ----

    /** The chat's attach sheet; picked photos (with the caption typed there) become photo messages. */
    private void openAttachMenu() {
        if (getParentActivity() == null) {
            return;
        }
        if (chatAttachAlert == null) {
            chatAttachAlert = new ChatAttachAlert(getParentActivity(), this, false, false);
            chatAttachAlert.setDelegate(new ChatAttachAlert.ChatAttachViewDelegate() {
                @Override
                public void didPressedButton(int button, boolean arg, boolean notify, int scheduleDate, int scheduleRepeatPeriod, long effectId, boolean invertMedia, boolean forceDocument, long payStars) {
                    if (getParentActivity() == null || chatAttachAlert == null) {
                        return;
                    }
                    if (button == 8 || button == 7) {
                        if (button != 8) {
                            chatAttachAlert.dismiss(true);
                        }
                        HashMap<Object, Object> selected = chatAttachAlert.getPhotoLayout().getSelectedPhotos();
                        ArrayList<Object> order = chatAttachAlert.getPhotoLayout().getSelectedPhotosOrder();
                        ArrayList<MediaController.PhotoEntry> photos = new ArrayList<>();
                        for (int a = 0; a < order.size(); a++) {
                            Object object = selected.get(order.get(a));
                            if (object instanceof MediaController.PhotoEntry) {
                                photos.add((MediaController.PhotoEntry) object);
                            }
                        }
                        addPhotos(photos);
                    } else {
                        chatAttachAlert.dismissWithButtonClick(button);
                    }
                }

                @Override
                public void doOnIdle(Runnable runnable) {
                    NotificationCenter.getInstance(currentAccount).doOnIdle(runnable);
                }
            });
        }
        chatAttachAlert.setMaxSelectedPhotos(10, true);
        chatAttachAlert.getPhotoLayout().loadGalleryPhotos();
        if (enterView != null) {
            enterView.closeKeyboard();
            enterView.hidePopup(false);
        }
        chatAttachAlert.init();
        showDialog(chatAttachAlert);
    }

    /** Copies the picked photos in (off the UI thread) and adds one photo message per picture, as the sender. */
    private void addPhotos(ArrayList<MediaController.PhotoEntry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        ArrayList<String> paths = new ArrayList<>();
        ArrayList<Integer> orientations = new ArrayList<>();
        ArrayList<String> captions = new ArrayList<>();
        for (MediaController.PhotoEntry entry : entries) {
            if (entry.isVideo) {
                continue;
            }
            boolean edited = entry.imagePath != null;
            paths.add(edited ? entry.imagePath : entry.path);
            orientations.add(edited ? 0 : entry.orientation);
            captions.add(entry.caption != null ? entry.caption.toString().trim() : "");
            entry.reset();
        }
        if (paths.isEmpty()) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroFakeChatPhotoError)).show();
            return;
        }
        final int author = store.sender;
        Utilities.globalQueue.postRunnable(() -> {
            ArrayList<RetroFakeChatStore.Photo> imported = new ArrayList<>();
            for (int i = 0; i < paths.size(); i++) {
                RetroFakeChatStore.Photo photo = null;
                try {
                    photo = RetroFakeChatStore.importPhoto(paths.get(i), orientations.get(i));
                } catch (Exception e) {
                    FileLog.e("Retrogram: could not use the picked photo", e);
                }
                imported.add(photo);
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (store == null) {
                    return;
                }
                boolean failed = false;
                for (int i = 0; i < imported.size(); i++) {
                    RetroFakeChatStore.Photo photo = imported.get(i);
                    if (photo == null) {
                        failed = true;
                        continue;
                    }
                    RetroFakeChatStore.Message message = new RetroFakeChatStore.Message(author, captions.get(i), nextDate());
                    message.photo = photo.path;
                    message.photoWidth = photo.width;
                    message.photoHeight = photo.height;
                    store.messages.add(message);
                }
                store.save();
                rebuild(true);
                if (failed) {
                    BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroFakeChatPhotoError)).show();
                }
            });
        });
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
                    store.cleanPhotos();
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
        updateFakeUsers();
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
        // Reactions show the people's names and avatars.
        rebuild(false);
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


    /**
     * The fake users behind the two people, for the avatars on reactions: the header person is registered (in memory
     * only) because a bubble looks up the chat's user for reactions put by the other side.
     */
    private void updateFakeUsers() {
        for (int person = 0; person < 2; person++) {
            TLRPC.User user = fakeUsers[person];
            if (user == null) {
                user = new TLRPC.TL_user();
                user.id = FAKE_USER_IDS[person];
                fakeUsers[person] = user;
            }
            user.first_name = store.persons[person].name;
            user.last_name = null;
            if (avatarBitmaps[person] != null) {
                // No file location: the image receiver shows this bitmap in place of a downloaded photo.
                TLRPC.TL_userProfilePhoto photo = new TLRPC.TL_userProfilePhoto();
                photo.strippedBitmap = new BitmapDrawable(org.telegram.messenger.ApplicationLoader.applicationContext.getResources(), avatarBitmaps[person]);
                user.photo = photo;
            } else {
                user.photo = null;
            }
        }
        MessagesController controller = MessagesController.getInstance(currentAccount);
        if (controller.getUser(FAKE_USER_IDS[RetroFakeChatStore.THEM]) == null) {
            controller.putUser(fakeUsers[RetroFakeChatStore.THEM], true);
        }
    }

    // ---- messages ----

    /** Time for a new message: now, but not before the last one, so the conversation stays in order. */
    private int nextDate() {
        int now = (int) (System.currentTimeMillis() / 1000);
        if (!store.messages.isEmpty()) {
            now = Math.max(now, store.messages.get(store.messages.size() - 1).date);
        }
        return now;
    }

    /** Called by the input bar in place of sending: adds the message as the current sender. */
    private boolean onSend(CharSequence text) {
        String value = text == null ? "" : text.toString().trim();
        if (value.isEmpty() || store == null) {
            return false;
        }
        store.messages.add(new RetroFakeChatStore.Message(store.sender, value, nextDate()));
        store.save();
        rebuild(true);
        return true;
    }

    /** Puts the input bar into its "edit message" mode for a message (its text, or a photo's caption). */
    private void startEditing(RetroFakeChatStore.Message message) {
        if (enterView == null) {
            return;
        }
        if (editing != null) {
            stopEditing();
        }
        editing = message;
        CharSequence preview = TextUtils.isEmpty(message.text) ? getString(R.string.AttachPhoto) : message.text.replace('\n', ' ');
        editPanelText.setText(Emoji.replaceEmoji(preview, editPanelText.getPaint().getFontMetricsInt(), false));
        enterView.setEditingMessageObject(createMessageObject(message, 1), null, message.hasPhoto());
        enterView.showTopView(true, true);
    }

    /** The input bar's done (check) button: keeps the new text. */
    private void finishEditing() {
        if (editing == null) {
            enterView.setEditingMessageObject(null, null, false);
            return;
        }
        CharSequence field = enterView.getFieldText();
        String text = field == null ? "" : field.toString().trim();
        if (!text.isEmpty() || editing.hasPhoto()) {
            editing.text = text;
            store.save();
        }
        stopEditing();
        rebuild(false);
    }

    private void stopEditing() {
        if (editing == null) {
            return;
        }
        editing = null;
        if (enterView != null) {
            enterView.setEditingMessageObject(null, null, false);
            enterView.hideTopView(true);
        }
    }

    /**
     * Telegram's message menu: the message lifted over the dimmed chat, the reactions bar and the actions under it.
     * Reactions are put as the person the input bar sends as.
     */
    private void showMessageMenu(View view, int position) {
        if (!(view instanceof ChatMessageCell) || position < 0 || position >= rowSource.size()) {
            return;
        }
        RetroFakeChatStore.Message message = rowSource.get(position);
        if (message == null) {
            return;
        }
        int other = message.author == RetroFakeChatStore.ME ? RetroFakeChatStore.THEM : RetroFakeChatStore.ME;
        boolean right = message.author == RetroFakeChatStore.ME;
        ItemOptions options = ItemOptions.makeOptions(this, view);
        if (!TextUtils.isEmpty(message.text)) {
            options.add(R.drawable.msg_copy, getString(R.string.Copy), () -> {
                AndroidUtilities.addToClipboard(message.text);
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show();
            });
        }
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
            store.cleanPhotos();
            rebuild(false);
        });
        if (right) {
            options.setGravity(Gravity.RIGHT);
        }
        ReactionsContainerLayout reactionsLayout = null;
        try {
            reactionsLayout = addReactionsBar(options, message, rows.get(position), right);
        } catch (Exception e) {
            FileLog.e("Retrogram: no reactions bar for the fake chat", e);
        }
        options.show();
        if (reactionsLayout != null) {
            reactionsLayout.startEnterAnimation(false);
        }
    }

    /**
     * Puts the chat's reactions bar above the menu card, sized as in the chat (a little wider than the card, scrolling
     * past that), its bubbles hanging over the card's top edge.
     */
    private ReactionsContainerLayout addReactionsBar(ItemOptions options, RetroFakeChatStore.Message message, MessageObject object, boolean right) {
        Context context = getContext();
        ViewGroup card = options.getLayout();
        if (context == null || card == null) {
            return null;
        }
        ReactionsContainerLayout reactionsLayout = new ReactionsContainerLayout(ReactionsContainerLayout.TYPE_DEFAULT, this, context, currentAccount, getResourceProvider());
        reactionsLayout.setPadding(dp(4), dp(4), dp(4), dp(22));
        reactionsLayout.setDelegate(new ReactionsContainerLayout.ReactionsContainerDelegate() {
            @Override
            public void onReactionClicked(View v, ReactionsLayoutInBubble.VisibleReaction visibleReaction, boolean longpress, boolean addToRecent) {
                options.dismiss();
                toggleReaction(message, visibleReaction);
            }

            @Override
            public void hideMenu() {
                options.dismiss();
            }
        });
        reactionsLayout.setMessage(object, null, true);
        TLRPC.Reaction current = reactionFromKey(message.reactions[store.sender]);
        reactionsLayout.setSelectedReaction(current != null ? ReactionsLayoutInBubble.VisibleReaction.fromTL(current) : null);

        card.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int menuWidth = card.getMeasuredWidth();
        // Turns the menu into a column of cards; the empty card it starts is not needed.
        options.addSpaceGap();
        ViewGroup layout = options.getLayout();
        if (!(layout instanceof LinearLayout) || layout == card) {
            return null;
        }
        layout.getChildAt(layout.getChildCount() - 1).setVisibility(View.GONE);
        LinearLayout.LayoutParams cardParams = (LinearLayout.LayoutParams) card.getLayoutParams();
        cardParams.width = LayoutHelper.WRAP_CONTENT;
        cardParams.gravity = right ? Gravity.RIGHT : Gravity.LEFT;
        card.setLayoutParams(cardParams);

        int width = Math.min(reactionsLayout.getTotalWidth() + dp(8), menuWidth + dp(68));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, dp(52 + 22));
        params.gravity = right ? Gravity.RIGHT : Gravity.LEFT;
        params.bottomMargin = -dp(20);
        layout.addView(reactionsLayout, 0, params);
        return reactionsLayout;
    }

    /** Puts (or, if it is already there, takes back) the sender's reaction on a message. */
    private void toggleReaction(RetroFakeChatStore.Message message, ReactionsLayoutInBubble.VisibleReaction reaction) {
        String key = reactionKey(reaction);
        if (key == null) {
            return;
        }
        int person = store.sender;
        message.reactions[person] = key.equals(message.reactions[person]) ? null : key;
        store.save();
        rebuild(false);
    }

    private static String reactionKey(ReactionsLayoutInBubble.VisibleReaction reaction) {
        if (reaction == null) {
            return null;
        }
        if (reaction.emojicon != null) {
            return "e:" + reaction.emojicon;
        }
        if (reaction.documentId != 0) {
            return "c:" + reaction.documentId;
        }
        return null;
    }

    private static TLRPC.Reaction reactionFromKey(String key) {
        if (key == null || key.length() < 3) {
            return null;
        }
        String value = key.substring(2);
        if (key.startsWith("e:")) {
            TLRPC.TL_reactionEmoji emoji = new TLRPC.TL_reactionEmoji();
            emoji.emoticon = value;
            return emoji;
        }
        if (key.startsWith("c:")) {
            try {
                TLRPC.TL_reactionCustomEmoji custom = new TLRPC.TL_reactionCustomEmoji();
                custom.document_id = Long.parseLong(value);
                return custom;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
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

    /**
     * A message the way ThemePreviewActivity builds its sample messages (local only, already read, no avatar), in the
     * header person's private chat. A photo points straight at its file (AyuGram's file location); reactions are laid
     * out as in a private chat, each with the avatar of who put it.
     */
    private MessageObject createMessageObject(RetroFakeChatStore.Message message, int id) {
        long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
        boolean out = message.author == RetroFakeChatStore.ME;
        TLRPC.TL_message m = new TLRPC.TL_message();
        m.message = message.text;
        m.date = message.date;
        m.dialog_id = FAKE_USER_IDS[RetroFakeChatStore.THEM];
        m.id = id;
        m.flags = out ? 259 : 256;
        m.out = out;
        m.unread = false;
        m.from_id = new TLRPC.TL_peerUser();
        m.from_id.user_id = out ? selfId : 0;
        m.peer_id = new TLRPC.TL_peerUser();
        m.peer_id.user_id = selfId;
        if (message.hasPhoto()) {
            TLRPC.TL_photoSize size = new TLRPC.TL_photoSize();
            size.type = "y";
            size.w = message.photoWidth > 0 ? message.photoWidth : 500;
            size.h = message.photoHeight > 0 ? message.photoHeight : 500;
            size.size = (int) new java.io.File(message.photo).length();
            size.location = new com.radolyn.ayugram.utils.AyuFileLocation(message.photo);
            TLRPC.TL_messageMediaPhoto media = new TLRPC.TL_messageMediaPhoto();
            media.flags = 1;
            media.photo = new TLRPC.TL_photo();
            media.photo.id = id;
            media.photo.date = message.date;
            media.photo.has_stickers = false;
            media.photo.file_reference = new byte[0];
            media.photo.sizes.add(size);
            m.media = media;
            m.flags |= TLRPC.MESSAGE_FLAG_HAS_MEDIA;
            m.attachPath = message.photo;
        } else {
            m.media = new TLRPC.TL_messageMediaEmpty();
        }
        if (message.hasReactions()) {
            String mine = message.reactions[RetroFakeChatStore.ME];
            String theirs = message.reactions[RetroFakeChatStore.THEM];
            boolean same = mine != null && mine.equals(theirs);
            TLRPC.TL_messageReactions reactions = new TLRPC.TL_messageReactions();
            TLRPC.Reaction myReaction = reactionFromKey(mine);
            if (myReaction != null) {
                // Own reactions are the "chosen" (highlighted) ones.
                TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
                count.reaction = myReaction;
                count.count = same ? 2 : 1;
                count.chosen = true;
                count.chosen_order = 1;
                count.flags |= 1;
                reactions.results.add(count);
            }
            TLRPC.Reaction theirReaction = same ? null : reactionFromKey(theirs);
            if (theirReaction != null) {
                TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
                count.reaction = theirReaction;
                count.count = 1;
                reactions.results.add(count);
            }
            if (!reactions.results.isEmpty()) {
                m.reactions = reactions;
            }
        }
        MessageObject object = new MessageObject(currentAccount, m, true, false) {
            @Override
            public boolean needDrawAvatar() {
                return false;
            }
        };
        object.eventId = 1;
        object.reactionsChanged = true;
        object.resetLayout();
        if (message.hasPhoto()) {
            object.checkMediaExistance();
        }
        return object;
    }

    /**
     * The bubble shows the account's own avatar on the "chosen" reaction; it is the other made-up person who put it.
     * Same number of avatars, so the reaction keeps its size.
     */
    private void applyReactionAvatars(ChatMessageCell cell, RetroFakeChatStore.Message message) {
        String mine = message.reactions[RetroFakeChatStore.ME];
        TLRPC.Reaction reaction = reactionFromKey(mine);
        if (reaction == null || UserConfig.getInstance(currentAccount).getCurrentUser() == null) {
            return;
        }
        ReactionsLayoutInBubble.ReactionButton button = cell.reactionsLayoutInBubble.getReactionButton(ReactionsLayoutInBubble.VisibleReaction.fromTL(reaction));
        if (button == null) {
            return;
        }
        ArrayList<TLObject> users = new ArrayList<>();
        users.add(fakeUsers[RetroFakeChatStore.ME]);
        if (mine.equals(message.reactions[RetroFakeChatStore.THEM])) {
            users.add(fakeUsers[RetroFakeChatStore.THEM]);
        }
        button.setUsers(users);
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
            RetroFakeChatStore.Message message = rowSource.get(position);
            if (message != null && message.hasReactions()) {
                applyReactionAvatars(cell, message);
            }
        }
    }
}
