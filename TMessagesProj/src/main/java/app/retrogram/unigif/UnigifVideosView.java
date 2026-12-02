package app.retrogram.unigif;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ContextLinkCell;
import org.telegram.ui.Components.ExtendedGridLayoutManager;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.Size;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import app.retrogram.unigif.UnigifModels.GifPage;
import app.retrogram.unigif.UnigifModels.Tag;
import app.retrogram.unigif.UnigifModels.UnigifError;

/**
 * The "Videos" page of the emoji panel (docs/plans/08-unigif.md, WP U.11): the UniGif library's videos with sound
 * ({@code kind=video}). Tiles play the silent preview; a tap sends the full video, with its sound, as a normal
 * video (see {@link UnigifSender}). A row of chips on top picks the order ("Most used", "Newest") or one of the
 * library's popular hashtags. There is no text search here: the panel's search field belongs to the other pages.
 */
@SuppressLint("ViewConstructor")
public class UnigifVideosView extends FrameLayout {

    public interface Delegate {
        /** A tile was tapped. {@code cell} may be used for the send animation. */
        void onVideoSelected(View cell, TLRPC.BotInlineResult result);

        /** Hook for the long-press preview: called from the grid's {@code onInterceptTouchEvent}. */
        default boolean onInterceptTouch(MotionEvent event, RecyclerListView grid) {
            return false;
        }

        /** Hook for the long-press preview: the grid's touch listener. True = consumed. */
        default boolean onTouch(MotionEvent event, RecyclerListView grid, RecyclerListView.OnItemClickListener click) {
            return false;
        }
    }

    /** The list is re-read when the page is shown and the last load is older than this. */
    private static final long REFRESH_INTERVAL_MS = 60_000;
    private static final int CHIPS_HEIGHT_DP = 48;

    private static final int FILTER_USED = 0;
    private static final int FILTER_NEW = 1;
    private static final int FILTER_TAG = 2;

    private final Theme.ResourcesProvider resourcesProvider;
    private final Delegate delegate;

    private final RecyclerListView gridView;
    private final ExtendedGridLayoutManager layoutManager;
    private final GridAdapter gridAdapter = new GridAdapter();
    private final RecyclerListView chipsView;
    private final ChipAdapter chipAdapter = new ChipAdapter();
    private final FrameLayout emptyView;
    private final TextView emptyText;
    private final RadialProgressView progressView;

    private final ArrayList<TLRPC.BotInlineResult> results = new ArrayList<>();
    private final HashSet<String> resultIds = new HashSet<>();
    private final ArrayList<Tag> tags = new ArrayList<>();
    private final Size size = new Size();

    private int filter = FILTER_USED;
    /** The selected hashtag when {@link #filter} is {@link #FILTER_TAG}. */
    private String filterTag = "";
    private String nextCursor = "";
    private boolean endReached;
    private boolean loading;
    private boolean loadedOnce;
    private long loadedAt;
    private int token;
    private okhttp3.Call call;
    private okhttp3.Call tagsCall;
    private boolean tagsLoaded;
    private int bottomPadding;

    public UnigifVideosView(Context context, Theme.ResourcesProvider resourcesProvider, Delegate delegate) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        this.delegate = delegate;

        gridView = new RecyclerListView(context, resourcesProvider) {
            private int measuredWidth;

            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(widthSpec, heightSpec);
                if (measuredWidth != getMeasuredWidth()) {
                    // The flow layout sizes its rows from the width; tiles bound at width 0 must be laid out again.
                    measuredWidth = getMeasuredWidth();
                    gridAdapter.notifyDataSetChanged();
                }
            }

            @Override
            public boolean onInterceptTouchEvent(MotionEvent event) {
                boolean preview = UnigifVideosView.this.delegate.onInterceptTouch(event, this);
                return super.onInterceptTouchEvent(event) || preview;
            }
        };
        gridView.setClipToPadding(false);
        gridView.setLayoutManager(layoutManager = new ExtendedGridLayoutManager(context, 100, true) {
            {
                setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
                    @Override
                    public int getSpanSize(int position) {
                        return getSpanSizeForItem(position);
                    }
                });
            }

            @Override
            protected Size getSizeForItem(int i) {
                size.width = size.height = 100;
                TLRPC.BotInlineResult result = i >= 0 && i < results.size() ? results.get(i) : null;
                if (result != null && result.content != null) {
                    for (TLRPC.DocumentAttribute attribute : result.content.attributes) {
                        if (attribute instanceof TLRPC.TL_documentAttributeVideo && attribute.w > 0 && attribute.h > 0) {
                            size.width = attribute.w;
                            size.height = attribute.h;
                            break;
                        }
                    }
                }
                return size;
            }
        });
        gridView.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                int position = parent.getChildAdapterPosition(view);
                outRect.left = 0;
                outRect.bottom = 0;
                outRect.top = dp(2);
                outRect.right = position >= 0 && layoutManager.isLastInRow(position) ? 0 : dp(2);
            }
        });
        ((SimpleItemAnimator) gridView.getItemAnimator()).setSupportsChangeAnimations(false);
        gridView.setAdapter(gridAdapter);
        final RecyclerListView.OnItemClickListener click = (view, position) -> {
            if (position >= 0 && position < results.size()) {
                this.delegate.onVideoSelected(view, results.get(position));
            }
        };
        gridView.setOnItemClickListener(click);
        gridView.setOnTouchListener((v, event) -> this.delegate.onTouch(event, gridView, click));
        gridView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                int last = layoutManager.findLastVisibleItemPosition();
                if (last != RecyclerView.NO_POSITION && last >= results.size() - 10) {
                    loadMore();
                }
            }
        });
        addView(gridView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        emptyView = new FrameLayout(context);
        emptyText = new TextView(context);
        emptyText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(dp(24), 0, dp(24), 0);
        emptyView.addView(emptyText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
        progressView = new RadialProgressView(context, resourcesProvider);
        emptyView.addView(progressView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
        emptyView.setVisibility(GONE);
        addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP, 0, CHIPS_HEIGHT_DP, 0, 0));

        chipsView = new RecyclerListView(context, resourcesProvider);
        chipsView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false));
        chipsView.setItemAnimator(null);
        chipsView.setClipToPadding(false);
        chipsView.setPadding(dp(10), dp(10), dp(10), dp(10));
        chipsView.setOverScrollMode(OVER_SCROLL_NEVER);
        chipsView.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                outRect.right = dp(6);
            }
        });
        chipsView.setAdapter(chipAdapter);
        addView(chipsView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, CHIPS_HEIGHT_DP, Gravity.TOP));

        updateColors();
        applyPadding();
    }

    public RecyclerListView getGridView() {
        return gridView;
    }

    /** Room for the panel's bottom tab bar and the navigation bar. */
    public void setBottomPadding(int padding) {
        if (bottomPadding != padding) {
            bottomPadding = padding;
            applyPadding();
        }
    }

    private void applyPadding() {
        gridView.setPadding(0, dp(CHIPS_HEIGHT_DP), 0, bottomPadding);
        emptyView.setPadding(0, 0, 0, bottomPadding);
    }

    @SuppressLint("NotifyDataSetChanged")
    public void updateColors() {
        setBackgroundColor(0);
        emptyText.setTextColor(color(Theme.key_chat_emojiPanelEmptyText));
        progressView.setProgressColor(color(Theme.key_progressCircle));
        chipsView.setBackgroundColor(color(Theme.key_chat_emojiPanelBackground));
        chipAdapter.notifyDataSetChanged();
    }

    private int color(int key) {
        return Theme.getColor(key, resourcesProvider);
    }

    /** The page became visible: loads it the first time, and again when the list is old. */
    public void onShown() {
        if (!tagsLoaded && tagsCall == null) {
            loadTags();
        }
        if (!loadedOnce || !loading && SystemClock.elapsedRealtime() - loadedAt > REFRESH_INTERVAL_MS) {
            reload();
        }
    }

    /** Forgets everything (UniGif switched off or to another server). The next {@link #onShown} starts over. */
    @SuppressLint("NotifyDataSetChanged")
    public void reset() {
        cancel();
        if (tagsCall != null) {
            tagsCall.cancel();
            tagsCall = null;
        }
        tags.clear();
        tagsLoaded = false;
        filter = FILTER_USED;
        filterTag = "";
        results.clear();
        resultIds.clear();
        loadedOnce = false;
        endReached = false;
        nextCursor = "";
        gridAdapter.notifyDataSetChanged();
        chipAdapter.notifyDataSetChanged();
        emptyView.setVisibility(GONE);
    }

    /** WP U.8: takes a deleted library item out of the grid. */
    @SuppressLint("NotifyDataSetChanged")
    public void remove(String resultId) {
        if (resultId == null || !resultIds.remove(resultId)) {
            return;
        }
        for (int i = 0; i < results.size(); i++) {
            if (resultId.equals(results.get(i).id)) {
                results.remove(i);
                break;
            }
        }
        // A full rebind: the flow layout sizes its rows from the whole list.
        gridAdapter.notifyDataSetChanged();
        if (results.isEmpty()) {
            if (endReached) {
                showEmpty(emptyMessage(), false);
            } else {
                reload();
            }
        }
    }

    public void scrollToTop() {
        gridView.smoothScrollToPosition(0);
    }

    private void cancel() {
        token++;
        if (call != null) {
            call.cancel();
            call = null;
        }
        loading = false;
    }

    @SuppressLint("NotifyDataSetChanged")
    private void reload() {
        cancel();
        results.clear();
        resultIds.clear();
        nextCursor = "";
        endReached = false;
        gridAdapter.notifyDataSetChanged();
        load("");
    }

    private void loadMore() {
        if (!loading && !endReached && loadedOnce && !TextUtils.isEmpty(nextCursor)) {
            load(nextCursor);
        }
    }

    private void load(String cursor) {
        final boolean firstPage = TextUtils.isEmpty(cursor);
        final int callToken = ++token;
        loading = true;
        if (firstPage) {
            showEmpty(null, true);
        }
        final String q = filter == FILTER_TAG ? UnigifQuery.tagName(filterTag) + " " : null;
        final String sort = filter == FILTER_TAG ? null : filter == FILTER_NEW ? "new" : "used";
        final okhttp3.Call started = UnigifClient.listVideos(q, sort, cursor, (page, error) -> {
            if (callToken != token) {
                return;
            }
            call = null;
            loading = false;
            if (error != null) {
                onError(firstPage, error);
                return;
            }
            onPage(firstPage, page);
        });
        if (loading && callToken == token) {
            call = started;
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private void onPage(boolean firstPage, GifPage page) {
        if (firstPage) {
            loadedOnce = true;
            loadedAt = SystemClock.elapsedRealtime();
            results.clear();
            resultIds.clear();
        }
        final TLRPC.TL_messages_botResults res = UnigifResults.toBotResults(page);
        for (TLRPC.BotInlineResult result : res.results) {
            if (resultIds.add(result.id)) {
                results.add(result);
            }
        }
        nextCursor = res.next_offset == null ? "" : res.next_offset;
        endReached = nextCursor.isEmpty();
        gridAdapter.notifyDataSetChanged();
        if (firstPage) {
            gridView.scrollToPosition(0);
        }
        if (results.isEmpty()) {
            showEmpty(emptyMessage(), false);
        } else {
            emptyView.setVisibility(GONE);
            // A short first page may not fill the grid, so no scroll would ask for the next one.
            AndroidUtilities.runOnUIThread(this::checkFilled);
        }
    }

    private void checkFilled() {
        int last = layoutManager.findLastVisibleItemPosition();
        if (last != RecyclerView.NO_POSITION && last >= results.size() - 1) {
            loadMore();
        }
    }

    private void onError(boolean firstPage, UnigifError error) {
        final String message = UnigifErrors.message(error);
        if (firstPage || results.isEmpty()) {
            showEmpty(message, false);
        }
        // A later page that failed is tried again on the next scroll.
    }

    private String emptyMessage() {
        return getString(filter == FILTER_TAG ? R.string.UnigifVideosNotFound : R.string.UnigifVideosEmpty);
    }

    private void showEmpty(String message, boolean progress) {
        if (!progress && message == null) {
            emptyView.setVisibility(GONE);
            return;
        }
        if (progress && !results.isEmpty()) {
            return;
        }
        emptyView.setVisibility(VISIBLE);
        progressView.setVisibility(progress ? VISIBLE : GONE);
        emptyText.setVisibility(progress ? GONE : VISIBLE);
        if (message != null) {
            emptyText.setText(message);
        }
    }

    private void loadTags() {
        tagsCall = UnigifClient.listTags("", (result, error) -> {
            tagsCall = null;
            if (error != null || result == null) {
                return; // the order chips still work; tried again the next time the page is shown
            }
            tagsLoaded = true;
            setTags(result);
        });
    }

    @SuppressLint("NotifyDataSetChanged")
    private void setTags(List<Tag> list) {
        tags.clear();
        for (Tag tag : list) {
            if (tag != null && !UnigifQuery.tagName(tag.name).isEmpty()) {
                tags.add(tag);
            }
        }
        chipAdapter.notifyDataSetChanged();
    }

    @SuppressLint("NotifyDataSetChanged")
    private void select(int newFilter, String tag) {
        final String newTag = tag == null ? "" : tag;
        if (newFilter == filter && newTag.equals(filterTag)) {
            scrollToTop();
            return;
        }
        filter = newFilter;
        filterTag = newTag;
        chipAdapter.notifyDataSetChanged();
        reload();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (loading) {
            // Dropped here; the next onShown loads again.
            cancel();
            loadedOnce = loadedOnce && !results.isEmpty();
        }
        if (tagsCall != null) {
            tagsCall.cancel();
            tagsCall = null;
        }
    }

    private class GridAdapter extends RecyclerListView.SelectionAdapter {

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @Override
        public int getItemCount() {
            return results.size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            VideoCell cell = new VideoCell(parent.getContext(), resourcesProvider);
            cell.setIsKeyboard(true);
            cell.setCanPreviewGif(true);
            return new RecyclerListView.Holder(cell);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            ((VideoCell) holder.itemView).setLink(results.get(position), null, true, false, false, true);
        }
    }

    /** A tile with the length and a speaker sign in the corner, so videos with sound read as such. */
    private static class VideoCell extends ContextLinkCell {

        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path speaker = new Path();
        private final RectF rect = new RectF();
        private String duration;

        VideoCell(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context, false, resourcesProvider);
            textPaint.setTextSize(dp(11));
            textPaint.setColor(0xffffffff);
            textPaint.setTypeface(AndroidUtilities.bold());
            backgroundPaint.setColor(0x66000000);
            iconPaint.setColor(0xffffffff);
            iconPaint.setStyle(Paint.Style.FILL);
        }

        @Override
        public void setLink(TLRPC.BotInlineResult contextResult, TLRPC.User bot, boolean media, boolean divider, boolean shadow, boolean forceGif) {
            super.setLink(contextResult, bot, media, divider, shadow, forceGif);
            duration = null;
            if (contextResult != null && contextResult.content != null) {
                for (TLRPC.DocumentAttribute attribute : contextResult.content.attributes) {
                    if (attribute instanceof TLRPC.TL_documentAttributeVideo && attribute.duration > 0) {
                        duration = AndroidUtilities.formatShortDuration((int) Math.round(attribute.duration));
                        break;
                    }
                }
            }
            invalidate();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            final float icon = dp(10);
            final float padding = dp(5);
            final float textWidth = duration == null ? 0 : textPaint.measureText(duration);
            final float width = padding + icon + (duration == null ? 0 : dp(4) + textWidth) + padding;
            final float height = dp(17);
            final float left = dp(4);
            final float bottom = getMeasuredHeight() - dp(4);
            if (getMeasuredWidth() < width + left * 2) {
                return;
            }
            rect.set(left, bottom - height, left + width, bottom);
            canvas.drawRoundRect(rect, height / 2, height / 2, backgroundPaint);

            // A small speaker: a box and a cone.
            final float cx = rect.left + padding;
            final float cy = rect.centerY();
            speaker.rewind();
            speaker.moveTo(cx, cy - icon * 0.2f);
            speaker.lineTo(cx + icon * 0.3f, cy - icon * 0.2f);
            speaker.lineTo(cx + icon * 0.7f, cy - icon * 0.5f);
            speaker.lineTo(cx + icon * 0.7f, cy + icon * 0.5f);
            speaker.lineTo(cx + icon * 0.3f, cy + icon * 0.2f);
            speaker.lineTo(cx, cy + icon * 0.2f);
            speaker.close();
            canvas.drawPath(speaker, iconPaint);
            canvas.drawRect(cx + icon * 0.85f, cy - icon * 0.25f, cx + icon, cy + icon * 0.25f, iconPaint);

            if (duration != null) {
                final float baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2;
                canvas.drawText(duration, cx + icon + dp(4), baseline, textPaint);
            }
        }
    }

    private class ChipAdapter extends RecyclerListView.SelectionAdapter {

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return false; // chips handle their own clicks
        }

        @Override
        public int getItemCount() {
            return 2 + tags.size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final TextView chip = new TextView(parent.getContext());
            chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            chip.setSingleLine(true);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(dp(10), 0, dp(10), 0);
            chip.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
            chip.setOnClickListener(v -> {
                Object tag = v.getTag();
                if (tag instanceof Integer) {
                    select((Integer) tag, null);
                } else if (tag instanceof Tag) {
                    select(FILTER_TAG, ((Tag) tag).name);
                }
            });
            return new RecyclerListView.Holder(chip);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            final TextView chip = (TextView) holder.itemView;
            final boolean selected;
            final CharSequence text;
            if (position == 0) {
                text = getString(R.string.UnigifTabUsed);
                selected = filter == FILTER_USED;
                chip.setTag(FILTER_USED);
            } else if (position == 1) {
                text = getString(R.string.UnigifTabNewest);
                selected = filter == FILTER_NEW;
                chip.setTag(FILTER_NEW);
            } else {
                final Tag tag = tags.get(position - 2);
                final String name = UnigifQuery.tagName(tag.name);
                text = "#" + name;
                selected = filter == FILTER_TAG && name.equals(UnigifQuery.tagName(filterTag));
                chip.setTag(tag);
            }
            chip.setText(text);
            chip.setContentDescription(text);
            chip.setSelected(selected);
            final int accent = color(Theme.key_chat_emojiPanelIconSelected);
            final int idle = Theme.multAlpha(color(Theme.key_chat_emojiPanelIcon), 0.15f);
            final int background = selected ? Theme.multAlpha(accent, 0.2f) : idle;
            chip.setTextColor(selected ? accent : color(Theme.key_chat_emojiPanelIcon));
            chip.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(14), background, Theme.multAlpha(accent, 0.3f)));
        }
    }
}
