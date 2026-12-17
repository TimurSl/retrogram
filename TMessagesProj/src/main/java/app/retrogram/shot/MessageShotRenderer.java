package app.retrogram.shot;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatMessageSharedResources;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Message Shot, as AyuGram Desktop's: the selected messages drawn by the chat's own message cells, in the chat's
 * theme, then cut to what they cover. The cells live on an off-screen {@link Stage} attached to the Shot screen (so
 * their pictures load like in the chat) and draw only into bitmaps. They show copies of the messages, so hiding
 * reactions or replies and revealing spoilers never touches the chat.
 */
final class MessageShotRenderer {

    /** What the chat lends to the cells: its cell setup (group, forum, bot...) and its admin titles. */
    interface Host {
        void setupCell(ChatMessageCell cell);

        String adminRank(long uid);

        boolean isOwner(long uid);
    }

    /** One message or one album: never split over two pages. */
    private static final class Unit {
        final ArrayList<MessageObject> originals = new ArrayList<>();
        long sender;
        int date;
        boolean service;
    }

    private static final class PageViews {
        final ArrayList<View> views = new ArrayList<>();
    }

    private final Context context;
    private final int account;
    private final Theme.ResourcesProvider resourcesProvider;
    private final Host host;
    private final ChatMessageSharedResources sharedResources;
    private final Stage stage;
    private final ArrayList<Unit> units = new ArrayList<>();
    private final ArrayList<PageViews> pages = new ArrayList<>();
    private ShotSettings settings;
    private float lastScale = 1f;

    MessageShotRenderer(Context context, int account, Theme.ResourcesProvider resourcesProvider, Host host, List<MessageObject> messages) {
        this.context = context;
        this.account = account;
        this.resourcesProvider = resourcesProvider;
        this.host = host;
        this.sharedResources = new ChatMessageSharedResources(context);
        this.stage = new Stage(context);
        Unit last = null;
        for (MessageObject message : messages) {
            if (message == null || message.messageOwner == null) {
                continue;
            }
            long group = message.getGroupId();
            if (last != null && group != 0 && last.originals.get(0).getGroupId() == group) {
                last.originals.add(message);
                continue;
            }
            Unit unit = new Unit();
            unit.originals.add(message);
            unit.sender = message.getFromChatId();
            unit.date = message.messageOwner.date;
            unit.service = message.contentType == 1 || message.messageOwner instanceof TLRPC.TL_messageService;
            units.add(unit);
            last = unit;
        }
    }

    /** The view to attach (out of sight) to the Shot screen; the cells need a window to load their pictures. */
    View stage() {
        return stage;
    }

    /** Called when something on the stage redraws (a picture came in): the pages should be drawn again. */
    void setOnChanged(Runnable onChanged) {
        stage.onChanged = onChanged;
    }

    /** Messages counted for paging: an album counts as its pictures. */
    int messageCount() {
        int n = 0;
        for (Unit unit : units) {
            n += unit.originals.size();
        }
        return n;
    }

    /** Lays the cells out again for these settings (paging, what is shown). */
    void build(ShotSettings s) {
        this.settings = s;
        stage.removeAllViews();
        pages.clear();
        int[] sizes = new int[units.size()];
        for (int i = 0; i < units.size(); i++) {
            sizes[i] = units.get(i).originals.size();
        }
        for (int[] range : ShotPaging.pages(sizes, s.perPage)) {
            PageViews page = new PageViews();
            Unit previous = null;
            for (int i = range[0]; i < range[1]; i++) {
                Unit unit = units.get(i);
                if (s.dateSeparators && (previous == null || !sameDay(previous.date, unit.date))) {
                    page.views.add(dateCell(unit.date));
                }
                Unit next = i + 1 < range[1] ? units.get(i + 1) : null;
                boolean topNear = previous != null && near(previous, unit);
                boolean bottomNear = next != null && near(unit, next) && (!s.dateSeparators || sameDay(unit.date, next.date));
                if (s.dateSeparators && previous != null && !sameDay(previous.date, unit.date)) {
                    topNear = false;
                }
                addUnit(page, unit, topNear, bottomNear, s);
                previous = unit;
            }
            pages.add(page);
        }
        stage.requestLayout();
    }

    int pageCount() {
        return pages.size();
    }

    /**
     * Draws page {@code index}: the messages cut to what they cover, at {@code scale}, shrunk if the picture would
     * have more than {@code maxPixels} pixels. Null if the stage is not laid out yet. {@link #lastScale()} then tells
     * the scale it was drawn at.
     */
    Bitmap drawPage(int index, float scale, long maxPixels) {
        int[] span = span(index);
        if (span == null) {
            return null;
        }
        PageViews page = pages.get(index);
        int top = span[0];
        int width = stage.getWidth();
        int height = span[1] - span[0];
        float k = ShotPaging.fitScale(width, height, scale, maxPixels);
        Bitmap bitmap;
        try {
            bitmap = Bitmap.createBitmap(Math.max(1, Math.round(width * k)), Math.max(1, Math.round(height * k)), Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            FileLog.e(e);
            return null;
        }
        lastScale = k;
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(k, k);
        canvas.translate(0, -top);
        try {
            drawViews(canvas, page.views);
        } catch (Throwable t) {
            FileLog.e(t);
        }
        Rect bounds = ShotCompose.bounds(bitmap, 1);
        Bitmap cropped = ShotCompose.crop(bitmap, bounds);
        if (cropped != bitmap) {
            bitmap.recycle();
        }
        return cropped;
    }

    /** The scale of the last {@link #drawPage}. */
    float lastScale() {
        return lastScale;
    }

    /** The scale {@link #drawPage} would use for these arguments, without drawing; 0 if it can't draw yet. */
    float scaleFor(int index, float scale, long maxPixels) {
        int[] span = span(index);
        if (span == null) {
            return 0;
        }
        return ShotPaging.fitScale(stage.getWidth(), span[1] - span[0], scale, maxPixels);
    }

    /** Top and bottom of page {@code index} on the stage, or null when there is nothing to draw (yet). */
    private int[] span(int index) {
        if (index < 0 || index >= pages.size() || !stage.isLaidOut()) {
            return null;
        }
        PageViews page = pages.get(index);
        if (page.views.isEmpty()) {
            return null;
        }
        stage.updateVisibleParts();
        int top = Integer.MAX_VALUE;
        int bottom = 0;
        for (View v : page.views) {
            top = Math.min(top, v.getTop());
            bottom = Math.max(bottom, v.getBottom());
        }
        if (stage.getWidth() <= 0 || bottom - top <= 0) {
            return null;
        }
        return new int[]{top, bottom};
    }

    void release() {
        stage.onChanged = null;
        stage.removeAllViews();
        pages.clear();
        if (stage.getParent() instanceof ViewGroup) {
            ((ViewGroup) stage.getParent()).removeView(stage);
        }
    }

    // ---- building ----------------------------------------------------------------------------------------------

    private boolean near(Unit a, Unit b) {
        return !a.service && !b.service && ShotPaging.sameRun(a.sender, a.date, b.sender, b.date, sameDay(a.date, b.date));
    }

    private static boolean sameDay(int a, int b) {
        Calendar ca = Calendar.getInstance();
        ca.setTimeInMillis(a * 1000L);
        Calendar cb = Calendar.getInstance();
        cb.setTimeInMillis(b * 1000L);
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR);
    }

    private View dateCell(int date) {
        TLRPC.TL_message m = new TLRPC.TL_message();
        m.message = LocaleController.formatDateChat(date);
        m.id = 0;
        m.date = date;
        MessageObject object = new MessageObject(account, m, false, false);
        object.type = MessageObject.TYPE_DATE;
        object.contentType = 1;
        object.isDateObject = true;
        ChatActionCell cell = new ChatActionCell(context, false, resourcesProvider);
        cell.setDelegate(new ChatActionCell.ChatActionCellDelegate() {
        });
        stage.addView(cell);
        cell.setMessageObject(object);
        return cell;
    }

    private void addUnit(PageViews page, Unit unit, boolean topNear, boolean bottomNear, ShotSettings s) {
        ArrayList<MessageObject> copies = new ArrayList<>();
        for (MessageObject original : unit.originals) {
            copies.add(copy(original, s));
        }
        if (unit.service) {
            ChatActionCell cell = new ChatActionCell(context, false, resourcesProvider);
            cell.setDelegate(new ChatActionCell.ChatActionCellDelegate() {
            });
            stage.addView(cell);
            cell.setMessageObject(copies.get(0));
            page.views.add(cell);
            return;
        }
        MessageObject.GroupedMessages group = null;
        if (copies.size() > 1) {
            group = new MessageObject.GroupedMessages();
            group.groupId = unit.originals.get(0).getGroupId();
            group.messages.addAll(copies);
            group.calculate();
        }
        for (MessageObject copy : copies) {
            ChatMessageCell cell = new ChatMessageCell(context, account, false, sharedResources, resourcesProvider);
            cell.setDelegate(new ChatMessageCell.ChatMessageCellDelegate() {
                @Override
                public String getAdminRank(long uid) {
                    return settings != null && settings.showAdminTitles ? host.adminRank(uid) : null;
                }

                @Override
                public boolean isOwner(long uid) {
                    return settings != null && settings.showAdminTitles && host.isOwner(uid);
                }

                @Override
                public boolean canPerformActions() {
                    return false;
                }
            });
            host.setupCell(cell);
            if (!s.showAvatars) {
                cell.isChat = false;
            }
            cell.setFullyDraw(true);
            cell.retroHideTime = !s.showTime;
            stage.addView(cell);
            cell.setMessageObject(copy, group, bottomNear, topNear, false);
            page.views.add(cell);
        }
    }

    /** A private copy of the message, with what the settings hide taken out. */
    private MessageObject copy(MessageObject original, ShotSettings s) {
        TLRPC.Message owner = original.messageOwner;
        TLRPC.Message msg;
        try {
            SerializedData out = new SerializedData(owner.getObjectSize());
            owner.serializeToStream(out);
            SerializedData in = new SerializedData(out.toByteArray());
            msg = TLRPC.Message.TLdeserialize(in, in.readInt32(false), false);
            out.cleanup();
            in.cleanup();
        } catch (Throwable t) {
            FileLog.e(t);
            msg = null;
        }
        if (msg == null) {
            return original;
        }
        msg.dialog_id = owner.dialog_id;
        msg.attachPath = owner.attachPath;
        msg.send_state = owner.send_state;
        msg.unread = false;
        msg.media_unread = false;
        msg.replyMessage = owner.replyMessage;
        if (!s.showReactions) {
            msg.reactions = null;
            msg.flags &= ~1048576;
        }
        MessageObject replyTo = original.replyMessageObject;
        if (!s.showReplies) {
            msg.reply_to = null;
            msg.replyMessage = null;
            msg.flags &= ~8;
            replyTo = null;
        }
        MessageObject copy;
        try {
            copy = new MessageObject(account, msg, replyTo, true, true);
        } catch (Throwable t) {
            FileLog.e(t);
            return original;
        }
        copy.isSpoilersRevealed = s.revealSpoilers;
        copy.isMediaSpoilersRevealed = s.revealSpoilers;
        copy.forceUpdate = true;
        return copy;
    }

    // ---- drawing -----------------------------------------------------------------------------------------------

    /** Draws the cells the way the chat list does: bubbles and contents, then album names, captions and times, then avatars. */
    private void drawViews(Canvas canvas, List<View> views) {
        for (View v : views) {
            canvas.save();
            canvas.translate(v.getLeft(), v.getTop());
            v.draw(canvas);
            canvas.restore();
        }
        for (View v : views) {
            if (!(v instanceof ChatMessageCell)) {
                continue;
            }
            ChatMessageCell cell = (ChatMessageCell) v;
            MessageObject.GroupedMessagePosition position = cell.getCurrentPosition();
            if (position == null) {
                continue;
            }
            canvas.save();
            canvas.translate(cell.getLeft(), cell.getTop() + cell.getPaddingTop());
            if ((position.flags & cell.captionFlag()) != 0) {
                boolean selectionOnly = (position.flags & MessageObject.POSITION_FLAG_LEFT) == 0;
                cell.drawCaptionLayout(canvas, selectionOnly, 1f);
            }
            if ((position.flags & MessageObject.POSITION_FLAG_BOTTOM) != 0 && (position.flags & MessageObject.POSITION_FLAG_LEFT) != 0) {
                cell.drawReactionsLayout(canvas, 1f, null);
            }
            if (position.minX == 0 && position.minY == 0 && cell.hasNameLayout()) {
                cell.drawNamesLayout(canvas, 1f);
            }
            if (position.last && !cell.retroHideTime) {
                cell.drawTime(canvas, 1f, true);
            }
            canvas.restore();
        }
        for (View v : views) {
            if (!(v instanceof ChatMessageCell)) {
                continue;
            }
            ChatMessageCell cell = (ChatMessageCell) v;
            ImageReceiver avatar = cell.getAvatarImage();
            if (avatar == null || cell.drawPinnedBottom()) {
                continue;
            }
            MessageObject.GroupedMessagePosition position = cell.getCurrentPosition();
            if (position != null && (position.flags & MessageObject.POSITION_FLAG_BOTTOM) == 0) {
                continue;
            }
            float y = cell.getTop() + cell.getPaddingTop() + cell.getLayoutHeight();
            canvas.save();
            canvas.translate(cell.getLeft(), 0);
            avatar.setImageY(y - AndroidUtilities.dp(44));
            avatar.setVisible(true, false);
            avatar.setAlpha(1f);
            cell.drawStatusWithImage(canvas, avatar, AndroidUtilities.dp(7));
            canvas.restore();
        }
    }

    /**
     * Holds the cells: as wide as the screen, each as tall as it wants, stacked. It draws nothing itself (the Shot
     * screen covers it); it only tells when a cell asked to be redrawn.
     */
    static final class Stage extends ViewGroup {
        Runnable onChanged;
        private boolean posted;
        private final Runnable fire = () -> {
            posted = false;
            if (onChanged != null) {
                onChanged.run();
            }
        };

        Stage(Context context) {
            super(context);
            setWillNotDraw(true);
            setClipChildren(false);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = AndroidUtilities.displaySize.x;
            int childWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
            int childHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            int total = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                child.measure(childWidth, childHeight);
                total += child.getMeasuredHeight();
            }
            setMeasuredDimension(width, Math.max(1, total));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int y = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                child.layout(0, y, child.getMeasuredWidth(), y + child.getMeasuredHeight());
                y += child.getMeasuredHeight();
            }
            updateVisibleParts();
            changed();
        }

        /** Every cell is fully "on screen": gradient bubbles, service pills and long texts draw whole. */
        void updateVisibleParts() {
            int height = getMeasuredHeight();
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child instanceof ChatMessageCell) {
                    ChatMessageCell cell = (ChatMessageCell) child;
                    cell.setParentBounds(0, height);
                    cell.setVisiblePart(0, child.getMeasuredHeight(), height, 0, child.getTop(), getMeasuredWidth(), height, 0, 0, child.getTop());
                } else if (child instanceof ChatActionCell) {
                    ((ChatActionCell) child).setVisiblePart(child.getTop(), height);
                }
            }
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            // drawn into bitmaps only
        }

        @Override
        public void onDescendantInvalidated(View child, View target) {
            super.onDescendantInvalidated(child, target);
            changed();
        }

        private void changed() {
            if (!posted && onChanged != null) {
                posted = true;
                AndroidUtilities.runOnUIThread(fire, 250);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            AndroidUtilities.cancelRunOnUIThread(fire);
            posted = false;
        }
    }
}
