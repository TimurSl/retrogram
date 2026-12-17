package app.retrogram.shot;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

/**
 * Shot and Quote photo for selected messages: a live preview of every page on top, all the options below, and Send,
 * Send as file, Save and Share in the action bar. Without messages (Settings → Retrogram) it only edits the defaults.
 */
public class ShotActivity extends BaseFragment {

    private static final int MENU_SEND = 1;
    private static final int MENU_SEND_FILE = 2;
    private static final int MENU_SAVE = 3;
    private static final int MENU_SHARE = 4;
    private static final int MENU_RESET = 5;

    private static final int REQUEST_PHOTO = 7101;
    private static final int REQUEST_GIF = 7102;

    /** Re-draws of the Shot pages when pictures come in, at most, after each change. */
    private static final int MAX_AUTO_RENDERS = 12;
    /**
     * Largest preview bitmap, px. The preview is a box on the screen, so the page it shows is drawn smaller than the
     * saved one; with many messages a full-size page (up to {@link ShotPaging#MAX_PAGE_PIXELS}) took long to draw.
     */
    private static final long PREVIEW_MAX_PIXELS = 3_000_000L;

    private final int mode;
    private final ChatActivity chat;
    private final ArrayList<MessageObject> messages;
    private final ShotSettings settings;

    private PreviewView preview;
    private RecyclerListView listView;
    private Adapter adapter;
    private MessageShotRenderer shotRenderer;
    private QuoteBuilder quoteBuilder;
    private String quoteBuilderKey;
    /** The Shot settings the stage's cells were built for; other settings only change how the pages are composed. */
    private String shotBuildKey;
    private int[] bubble = {0, 0};
    private long seed = System.currentTimeMillis();
    private int autoRenders;
    private Bitmap wallpaperSnapshot;
    private boolean exporting;
    private int pickingFor = -1;

    private final Runnable renderRunnable = this::render;

    /** Opens Shot ({@link ShotSettings#MODE_SHOT}) or Quote photo for these messages of {@code chat}. */
    public static void open(ChatActivity chat, ArrayList<MessageObject> selected, int mode) {
        if (chat == null || selected == null || selected.isEmpty()) {
            return;
        }
        ArrayList<MessageObject> sorted = new ArrayList<>(selected);
        Collections.sort(sorted, (a, b) -> {
            int c = Integer.compare(a.messageOwner.date, b.messageOwner.date);
            return c != 0 ? c : Integer.compare(a.getId(), b.getId());
        });
        chat.presentFragment(new ShotActivity(mode, chat, sorted));
    }

    /** The defaults page (Settings → Retrogram). */
    public static ShotActivity defaults(int mode) {
        return new ShotActivity(mode, null, new ArrayList<>());
    }

    private ShotActivity(int mode, ChatActivity chat, ArrayList<MessageObject> messages) {
        this.mode = mode;
        this.chat = chat;
        this.messages = messages;
        this.settings = ShotSettings.of(mode);
    }

    private boolean isShot() {
        return mode == ShotSettings.MODE_SHOT;
    }

    private boolean hasMessages() {
        return chat != null && !messages.isEmpty();
    }

    @Override
    public Theme.ResourcesProvider getResourceProvider() {
        return chat != null ? chat.getResourceProvider() : super.getResourceProvider();
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(isShot() ? R.string.RetroShot : R.string.RetroQuotePhoto));
        if (!hasMessages()) {
            actionBar.setSubtitle(getString(R.string.RetroShotDefaults));
        }
        ActionBarMenu menu = actionBar.createMenu();
        if (hasMessages()) {
            menu.addItem(MENU_SEND, R.drawable.msg_send);
        }
        ActionBarMenuItem other = menu.addItem(0, R.drawable.ic_ab_other);
        if (hasMessages()) {
            other.addSubItem(MENU_SEND_FILE, R.drawable.msg_sendfile, getString(R.string.RetroShotSendAsFile));
            other.addSubItem(MENU_SAVE, R.drawable.msg_gallery, getString(R.string.RetroShotSave));
            other.addSubItem(MENU_SHARE, R.drawable.msg_shareout, getString(R.string.RetroShotShare));
        }
        other.addSubItem(MENU_RESET, R.drawable.msg_reset, getString(R.string.RetroShotReset));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_SEND) {
                    export(MENU_SEND);
                } else if (id == MENU_SEND_FILE || id == MENU_SAVE || id == MENU_SHARE) {
                    export(id);
                } else if (id == MENU_RESET) {
                    settings.reset();
                    seed = System.currentTimeMillis();
                    changed(true);
                }
            }
        });

        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        fragmentView = root;

        if (hasMessages() && isShot()) {
            shotRenderer = new MessageShotRenderer(context, currentAccount, chat.getResourceProvider(), new MessageShotRenderer.Host() {
                @Override
                public void setupCell(ChatMessageCell cell) {
                    chat.retroSetupShotCell(cell);
                }

                @Override
                public String adminRank(long uid) {
                    return chat.retroAdminRank(uid);
                }

                @Override
                public boolean isOwner(long uid) {
                    return chat.retroIsOwner(uid);
                }
            }, messages);
            shotRenderer.setOnChanged(() -> {
                if (autoRenders++ < MAX_AUTO_RENDERS) {
                    scheduleRender(0);
                }
            });
            // out of sight behind the screen; the cells need a window to load their pictures
            root.addView(shotRenderer.stage(), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            snapshotWallpaper();
        }

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        root.addView(column, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        if (hasMessages()) {
            preview = new PreviewView(context);
            int height = (int) (Math.min(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y) * 0.85f);
            column.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
        }

        listView = new RecyclerListView(context);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setVerticalScrollBarEnabled(false);
        adapter = new Adapter(context);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(this::onRowClick);
        column.addView(listView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        updateRows();
        if (hasMessages()) {
            changed(true);
        }
        return fragmentView;
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        AndroidUtilities.cancelRunOnUIThread(renderRunnable);
        if (shotRenderer != null) {
            shotRenderer.release();
        }
        if (quoteBuilder != null) {
            quoteBuilder.release();
        }
        if (preview != null) {
            preview.release();
        }
        settings.save();
    }

    /** The chat's wallpaper as a picture of the screen, so it can be drawn on another thread too. */
    private void snapshotWallpaper() {
        Drawable drawable = null;
        try {
            if (chat.themeDelegate != null) {
                drawable = chat.themeDelegate.getWallpaperDrawable();
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        if (drawable == null) {
            drawable = Theme.getCachedWallpaperNonBlocking();
        }
        if (drawable == null) {
            return;
        }
        try {
            int w = AndroidUtilities.displaySize.x;
            int h = AndroidUtilities.displaySize.y;
            Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            ShotBackground.drawWallpaper(new Canvas(bitmap), w, h, drawable);
            wallpaperSnapshot = bitmap;
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    private Drawable wallpaper() {
        return wallpaperSnapshot != null ? new BitmapDrawable(ApplicationLoader.applicationContext.getResources(), wallpaperSnapshot) : null;
    }

    // ---- rendering ---------------------------------------------------------------------------------------------

    /** Settings changed: keep them, update the rows, draw again. */
    private void changed(boolean rows) {
        settings.save();
        if (rows) {
            updateRows();
        }
        if (!hasMessages()) {
            return;
        }
        bubble = ShotCompose.bubble(settings, seed);
        if (preview != null) {
            preview.setBusy(true);
        }
        if (isShot()) {
            String key = settings.perPage + ":" + settings.dateSeparators + ":" + settings.showAvatars + ":" + settings.showAdminTitles
                    + ":" + settings.showTime + ":" + settings.showReactions + ":" + settings.showReplies + ":" + settings.revealSpoilers;
            if (!key.equals(shotBuildKey)) {
                // building makes a cell per message: with many messages, only when the cells change
                shotBuildKey = key;
                autoRenders = 0;
                shotRenderer.build(settings);
                // the stage lays out, then calls back; draw anyway in case nothing changed in its layout
                scheduleRender(300);
            } else {
                scheduleRender(80);
            }
        } else {
            String key = settings.includeReply + ":" + settings.forwardAsAuthor + ":" + settings.showAvatars + ":" + settings.showAdminTitles + ":" + settings.media;
            if (quoteBuilder == null || !key.equals(quoteBuilderKey)) {
                if (quoteBuilder != null) {
                    quoteBuilder.release();
                }
                quoteBuilderKey = key;
                QuoteBuilder builder = new QuoteBuilder(currentAccount, chat.getCurrentChat() != null ? chat.getCurrentChat().id : 0, settings);
                quoteBuilder = builder;
                builder.build(messages, () -> {
                    if (quoteBuilder == builder) {
                        scheduleRender(0);
                    }
                });
            } else {
                scheduleRender(80);
            }
        }
    }

    private void scheduleRender(long delay) {
        AndroidUtilities.cancelRunOnUIThread(renderRunnable);
        AndroidUtilities.runOnUIThread(renderRunnable, delay);
    }

    /** Draws the page the preview shows, and only that one: with many messages there can be many pages. */
    private void render() {
        if (fragmentView == null || exporting || preview == null) {
            return;
        }
        ShotCompose.Page page = null;
        int count = 0;
        int index = 0;
        try {
            count = pageCount();
            index = Math.max(0, Math.min(preview.index, count - 1));
            page = count > 0 ? previewPage(index) : null;
        } catch (Throwable t) {
            FileLog.e(t);
        }
        preview.setPage(page, index, count);
    }

    private int pageCount() {
        if (isShot()) {
            return shotRenderer.pageCount();
        }
        return quoteBuilder != null ? quoteRanges().size() : 0;
    }

    /** The messages of each Quote photo page, as {first, end} pairs. */
    private List<int[]> quoteRanges() {
        int[] sizes = new int[quoteBuilder.messages().size()];
        Arrays.fill(sizes, 1);
        return ShotPaging.pages(sizes, settings.perPage);
    }

    private ShotCompose.Page quotePage(int index) {
        List<int[]> ranges = quoteRanges();
        if (index < 0 || index >= ranges.size()) {
            return null;
        }
        int[] range = ranges.get(index);
        return ShotCompose.quote(quoteBuilder.messages().subList(range[0], range[1]), settings, bubble);
    }

    /** Page {@code index} for the preview: a Shot page drawn small, with the size the saved one will have. */
    private ShotCompose.Page previewPage(int index) {
        if (!isShot()) {
            return quotePage(index);
        }
        Bitmap content = shotRenderer.drawPage(index, 1f, PREVIEW_MAX_PIXELS);
        if (content == null) {
            return null;
        }
        float k = shotRenderer.lastScale();
        int contentW = content.getWidth();
        int contentH = content.getHeight();
        ShotCompose.Page page = ShotCompose.shot(content, Math.round(dp(settings.padding) * k));
        float savedK = shotRenderer.scaleFor(index, settings.scale(), ShotPaging.MAX_PAGE_PIXELS);
        if (k > 0 && savedK > 0) {
            int pad = Math.round(dp(settings.padding) * settings.scale());
            page.savedWidth = Math.round(contentW / k * savedK) + 2 * pad;
            page.savedHeight = Math.round(contentH / k * savedK) + 2 * pad;
        }
        return page;
    }

    /** Page {@code index} as it is saved and sent. */
    private ShotCompose.Page exportPage(int index) {
        if (!isShot()) {
            return quotePage(index);
        }
        float scale = settings.scale();
        Bitmap content = shotRenderer.drawPage(index, scale, ShotPaging.MAX_PAGE_PIXELS);
        return content != null ? ShotCompose.shot(content, Math.round(dp(settings.padding) * scale)) : null;
    }

    // ---- export ------------------------------------------------------------------------------------------------

    private void export(int action) {
        Activity activity = getParentActivity();
        if (activity == null || exporting || quoteBuilder == null && shotRenderer == null) {
            return;
        }
        int count;
        try {
            count = pageCount();
        } catch (Throwable t) {
            FileLog.e(t);
            count = 0;
        }
        if (count <= 0) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroShotError)).show();
            return;
        }
        exporting = true;
        AlertDialog progress = new AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER);
        progress.setCanCancel(false);
        showDialog(progress);
        // the cells draw on the UI thread: one page per pass, so the screen keeps moving between pages
        int total = count;
        ArrayList<ShotCompose.Page> out = new ArrayList<>();
        AndroidUtilities.runOnUIThread(() -> drawExportPage(0, total, out, progress, action));
    }

    private void drawExportPage(int index, int count, ArrayList<ShotCompose.Page> out, AlertDialog progress, int action) {
        if (fragmentView == null) {
            exporting = false;
            dismissQuietly(progress);
            return;
        }
        try {
            ShotCompose.Page page = exportPage(index);
            if (page != null) {
                out.add(page);
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        if (index + 1 < count) {
            AndroidUtilities.runOnUIThread(() -> drawExportPage(index + 1, count, out, progress, action));
            return;
        }
        if (out.isEmpty()) {
            exporting = false;
            dismissQuietly(progress);
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroShotError)).show();
            return;
        }
        write(out, progress, action);
    }

    private static void dismissQuietly(AlertDialog progress) {
        try {
            progress.dismiss();
        } catch (Throwable ignore) {
        }
    }

    private void write(List<ShotCompose.Page> toWrite, AlertDialog progress, int action) {
        final Drawable wallpaper = wallpaper();
        final long writeSeed = seed;
        final String base = (isShot() ? "shot_" : "quote_") + (System.currentTimeMillis() / 1000);
        Utilities.globalQueue.postRunnable(() -> {
            ArrayList<File> files = ShotExport.write(toWrite, settings, wallpaper, writeSeed, base, null);
            AndroidUtilities.runOnUIThread(() -> {
                exporting = false;
                dismissQuietly(progress);
                if (files == null || files.isEmpty()) {
                    BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroShotError)).show();
                    return;
                }
                Activity a = getParentActivity();
                if (a == null) {
                    return;
                }
                switch (action) {
                    case MENU_SEND:
                    case MENU_SEND_FILE:
                        chat.retroSendShotFiles(ShotExport.paths(files), action == MENU_SEND_FILE);
                        finishFragment();
                        break;
                    case MENU_SAVE:
                        ShotExport.save(files, (saved, total) -> {
                            if (fragmentView == null || getParentActivity() == null) {
                                return;
                            }
                            if (saved == total) {
                                BulletinFactory.of(this).createSimpleBulletin(R.raw.done, getString(R.string.RetroShotSaved)).show();
                            } else {
                                BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroShotError)).show();
                            }
                        });
                        break;
                    case MENU_SHARE:
                        ShotExport.share(a, files);
                        break;
                }
            });
        });
    }

    // ---- background pictures -----------------------------------------------------------------------------------

    private void pick(int background) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType(background == ShotSettings.BG_GIF ? "image/gif" : "image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        pickingFor = background;
        try {
            startActivityForResult(intent, background == ShotSettings.BG_GIF ? REQUEST_GIF : REQUEST_PHOTO);
        } catch (ActivityNotFoundException e) {
            pickingFor = -1;
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroShotError)).show();
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_PHOTO && requestCode != REQUEST_GIF) {
            super.onActivityResultFragment(requestCode, resultCode, data);
            return;
        }
        final int background = pickingFor;
        pickingFor = -1;
        Uri uri = resultCode == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (uri == null || background < 0) {
            return;
        }
        final boolean gif = background == ShotSettings.BG_GIF;
        Utilities.globalQueue.postRunnable(() -> {
            String path = null;
            try {
                path = importPicture(uri, gif);
            } catch (Throwable t) {
                FileLog.e(t);
            }
            final String result = path;
            AndroidUtilities.runOnUIThread(() -> {
                if (result == null) {
                    BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroShotError)).show();
                    return;
                }
                if (gif) {
                    settings.gifPath = result;
                } else {
                    settings.photoPath = result;
                }
                settings.background = background;
                if (preview != null) {
                    preview.resetGif();
                }
                changed(true);
            });
        });
    }

    /** Copies the picked picture into the app's files (one photo and one GIF per mode). */
    private String importPicture(Uri uri, boolean gif) throws Exception {
        File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), "retro_shot_bg");
        if (!dir.exists() && !dir.mkdirs()) {
            return null;
        }
        String name = (isShot() ? "shot_" : "quote_") + (gif ? "gif_" : "photo_") + System.currentTimeMillis() + (gif ? ".gif" : ".img");
        File file = new File(dir, name);
        try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(file)) {
            if (in == null) {
                return null;
            }
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buffer)) > 0) {
                total += n;
                if (total > 64L * 1024 * 1024) {
                    throw new IllegalStateException("picture too big");
                }
                out.write(buffer, 0, n);
            }
        }
        if (gif ? ShotBackground.GifFrames.open(file.getAbsolutePath()) == null : ShotBackground.photo(file.getAbsolutePath()) == null) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return null;
        }
        // keep only the newest picture of this kind
        String prefix = (isShot() ? "shot_" : "quote_") + (gif ? "gif_" : "photo_");
        File[] old = dir.listFiles();
        if (old != null) {
            for (File f : old) {
                if (f.getName().startsWith(prefix) && !f.getName().equals(name)) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
        return file.getAbsolutePath();
    }

    // ---- rows --------------------------------------------------------------------------------------------------

    private static final int VIEW_HEADER = 0;
    private static final int VIEW_CHECK = 1;
    private static final int VIEW_INFO = 2;
    private static final int VIEW_SETTING = 3;

    // row ids
    private static final int H_PAGES = 1, PER_PAGE = 2, I_PAGES = 3;
    private static final int H_BACKGROUND = 10, BACKGROUND = 11, BG_COLOR = 12, BG_PHOTO = 13, BG_GIF = 14, DIM = 15, PADDING = 16, I_BACKGROUND = 17, SIGNATURE = 18;
    private static final int H_LOOK = 20, SCALE = 21, TIME = 22, DATES = 23, REACTIONS = 24, ADMIN = 25, REPLIES = 26, AVATARS = 27, SPOILERS = 28, I_LOOK = 29;
    private static final int H_QUOTE = 30, TYPE = 31, STYLE = 32, COLOR = 33, I_QUOTE = 34;
    private static final int H_CONTENT = 40, REPLY = 41, MEDIA = 42, FORWARD = 43, I_CONTENT = 44;

    private final ArrayList<Integer> rows = new ArrayList<>();

    private void updateRows() {
        rows.clear();
        ShotSettings s = settings;
        if (isShot()) {
            rows.add(H_PAGES);
            rows.add(PER_PAGE);
            rows.add(I_PAGES);
            addBackgroundRows(true);
            rows.add(H_LOOK);
            rows.add(SCALE);
            rows.add(TIME);
            rows.add(DATES);
            rows.add(REACTIONS);
            rows.add(REPLIES);
            rows.add(ADMIN);
            rows.add(AVATARS);
            rows.add(SPOILERS);
            rows.add(I_LOOK);
        } else {
            rows.add(H_QUOTE);
            rows.add(TYPE);
            rows.add(STYLE);
            rows.add(COLOR);
            rows.add(SCALE);
            rows.add(PER_PAGE);
            rows.add(I_QUOTE);
            rows.add(H_CONTENT);
            rows.add(REPLY);
            rows.add(MEDIA);
            rows.add(FORWARD);
            rows.add(AVATARS);
            rows.add(ADMIN);
            rows.add(SPOILERS);
            rows.add(I_CONTENT);
            if (s.backgroundDrawn()) {
                addBackgroundRows(false);
            }
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void addBackgroundRows(boolean shot) {
        ShotSettings s = settings;
        rows.add(H_BACKGROUND);
        rows.add(BACKGROUND);
        if (s.background == ShotSettings.BG_COLOR) {
            rows.add(BG_COLOR);
        } else if (s.background == ShotSettings.BG_PHOTO) {
            rows.add(BG_PHOTO);
        } else if (s.background == ShotSettings.BG_GIF) {
            rows.add(BG_GIF);
        }
        if (s.background == ShotSettings.BG_PHOTO || s.background == ShotSettings.BG_GIF) {
            rows.add(DIM);
        }
        if (shot || s.type == ShotSettings.TYPE_IMAGE) {
            rows.add(PADDING);
        }
        if (!shot) {
            rows.add(SIGNATURE);
        }
        rows.add(I_BACKGROUND);
    }

    private int[] backgroundChoices() {
        return isShot()
                ? new int[]{ShotSettings.BG_CHAT, ShotSettings.BG_COLOR, ShotSettings.BG_PHOTO, ShotSettings.BG_GIF, ShotSettings.BG_TRANSPARENT}
                : new int[]{ShotSettings.BG_AUTO, ShotSettings.BG_COLOR, ShotSettings.BG_PHOTO, ShotSettings.BG_GIF, ShotSettings.BG_TRANSPARENT};
    }

    private static String backgroundName(int background) {
        switch (background) {
            case ShotSettings.BG_CHAT:
                return getString(R.string.RetroShotBgChat);
            case ShotSettings.BG_COLOR:
                return getString(R.string.RetroShotBgColor);
            case ShotSettings.BG_PHOTO:
                return getString(R.string.RetroShotBgPhoto);
            case ShotSettings.BG_GIF:
                return getString(R.string.RetroShotBgGif);
            case ShotSettings.BG_TRANSPARENT:
                return getString(R.string.RetroShotBgTransparent);
            default:
                return getString(R.string.RetroShotBgAuto);
        }
    }

    private static String typeName(int type) {
        switch (type) {
            case ShotSettings.TYPE_PNG:
                return getString(R.string.RetroQuoteTypePng);
            case ShotSettings.TYPE_IMAGE:
                return getString(R.string.RetroQuoteTypeImage);
            case ShotSettings.TYPE_STORIES:
                return getString(R.string.RetroQuoteTypeStories);
            default:
                return getString(R.string.RetroQuoteTypeSticker);
        }
    }

    private static String mediaName(int media) {
        switch (media) {
            case ShotSettings.MEDIA_CROP:
                return getString(R.string.RetroQuoteMediaCrop);
            case ShotSettings.MEDIA_HIDE:
                return getString(R.string.RetroQuoteMediaHide);
            default:
                return getString(R.string.RetroQuoteMediaShow);
        }
    }

    private String perPageName(int n) {
        return n <= 0 ? getString(R.string.RetroShotPerPageAll) : String.valueOf(n);
    }

    private String scaleName(float scale) {
        if (scale <= 0) {
            return getString(R.string.RetroShotScaleAuto);
        }
        return (scale == (int) scale ? String.valueOf((int) scale) : String.valueOf(scale)) + "×";
    }

    private void onRowClick(View view, int position) {
        if (position < 0 || position >= rows.size()) {
            return;
        }
        ShotSettings s = settings;
        int id = rows.get(position);
        switch (id) {
            case PER_PAGE: {
                int[] choices = ShotPaging.PER_PAGE_CHOICES;
                String[] names = new String[choices.length];
                int current = 0;
                for (int i = 0; i < choices.length; i++) {
                    names[i] = perPageName(choices[i]);
                    if (choices[i] == s.perPage) {
                        current = i;
                    }
                }
                choose(getString(R.string.RetroShotPerPage), names, current, which -> {
                    s.perPage = choices[which];
                    changed(true);
                });
                break;
            }
            case BACKGROUND: {
                int[] choices = backgroundChoices();
                String[] names = new String[choices.length];
                int current = 0;
                for (int i = 0; i < choices.length; i++) {
                    names[i] = backgroundName(choices[i]);
                    if (choices[i] == s.background) {
                        current = i;
                    }
                }
                choose(getString(R.string.RetroShotBackground), names, current, which -> {
                    int chosen = choices[which];
                    if (chosen == ShotSettings.BG_PHOTO && !exists(s.photoPath) || chosen == ShotSettings.BG_GIF && !exists(s.gifPath)) {
                        pick(chosen);
                        return;
                    }
                    s.background = chosen;
                    changed(true);
                });
                break;
            }
            case BG_COLOR:
                chooseColor(false);
                break;
            case COLOR:
                chooseColor(true);
                break;
            case BG_PHOTO:
                pick(ShotSettings.BG_PHOTO);
                break;
            case BG_GIF:
                pick(ShotSettings.BG_GIF);
                break;
            case DIM: {
                int[] choices = ShotSettings.DIM_CHOICES;
                String[] names = new String[choices.length];
                int current = 0;
                for (int i = 0; i < choices.length; i++) {
                    names[i] = choices[i] + "%";
                    if (choices[i] == s.dim) {
                        current = i;
                    }
                }
                choose(getString(R.string.RetroShotDim), names, current, which -> {
                    s.dim = choices[which];
                    changed(true);
                });
                break;
            }
            case PADDING: {
                int[] choices = ShotSettings.PADDING_CHOICES;
                String[] names = new String[choices.length];
                int current = 0;
                for (int i = 0; i < choices.length; i++) {
                    names[i] = String.valueOf(choices[i]);
                    if (choices[i] == s.padding) {
                        current = i;
                    }
                }
                choose(getString(isShot() ? R.string.RetroShotPadding : R.string.RetroShotMargin), names, current, which -> {
                    s.padding = choices[which];
                    changed(true);
                });
                break;
            }
            case SIGNATURE:
                editSignature();
                break;
            case SCALE: {
                float[] choices = isShot() ? ShotSettings.SHOT_SCALES : ShotSettings.QUOTE_SCALES;
                String[] names = new String[choices.length];
                for (int i = 0; i < choices.length; i++) {
                    names[i] = scaleName(choices[i]);
                }
                choose(getString(R.string.RetroShotScale), names, s.scaleIndex, which -> {
                    s.scaleIndex = which;
                    changed(true);
                });
                break;
            }
            case TYPE: {
                String[] names = {typeName(0), typeName(1), typeName(2), typeName(3)};
                choose(getString(R.string.RetroQuoteType), names, s.type, which -> {
                    s.type = which;
                    changed(true);
                });
                break;
            }
            case STYLE: {
                String[] names = {getString(R.string.RetroQuoteStyleGlass), getString(R.string.RetroQuoteStyleClassic)};
                choose(getString(R.string.RetroQuoteStyle), names, s.style, which -> {
                    s.style = which;
                    changed(true);
                });
                break;
            }
            case MEDIA: {
                String[] names = {mediaName(0), mediaName(1), mediaName(2)};
                choose(getString(R.string.RetroQuoteMedia), names, s.media, which -> {
                    s.media = which;
                    changed(true);
                });
                break;
            }
            case TIME:
                s.showTime = toggle(view, s.showTime);
                break;
            case DATES:
                s.dateSeparators = toggle(view, s.dateSeparators);
                break;
            case REACTIONS:
                s.showReactions = toggle(view, s.showReactions);
                break;
            case REPLIES:
                s.showReplies = toggle(view, s.showReplies);
                break;
            case ADMIN:
                s.showAdminTitles = toggle(view, s.showAdminTitles);
                break;
            case AVATARS:
                s.showAvatars = toggle(view, s.showAvatars);
                break;
            case SPOILERS:
                s.revealSpoilers = toggle(view, s.revealSpoilers);
                break;
            case REPLY:
                s.includeReply = toggle(view, s.includeReply);
                break;
            case FORWARD:
                s.forwardAsAuthor = toggle(view, s.forwardAsAuthor);
                break;
            default:
                return;
        }
    }

    private boolean toggle(View view, boolean value) {
        boolean on = !value;
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(on);
        }
        AndroidUtilities.runOnUIThread(() -> changed(false));
        return on;
    }

    private static boolean exists(String path) {
        return !TextUtils.isEmpty(path) && new File(path).exists();
    }

    private interface Chosen {
        void on(int which);
    }

    private void choose(String title, String[] names, int current, Chosen chosen) {
        if (getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        b.setTitle(title);
        CharSequence[] items = new CharSequence[names.length];
        for (int i = 0; i < names.length; i++) {
            items[i] = (i == current ? "✓ " : "") + names[i];
        }
        b.setItems(items, (d, which) -> chosen.on(which));
        b.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    /** quote-bot's colour presets, then "random" and a field for any colour in its syntax. */
    private void chooseColor(boolean bubbleColor) {
        ShotSettings s = settings;
        String[] specs = bubbleColor
                ? new String[]{QuoteColor.DEFAULT_SPEC, "#000000", "#ffffff", "//#2f6ea5", "//#c2185b", "//#2e7d32", "random"}
                : new String[]{isShot() ? ShotSettings.DEFAULT_SHOT_BG : ShotSettings.DEFAULT_QUOTE_BG, "#000000", "#ffffff", "#4f9cf9/#a35fe0", "//#f2a65a", "//#1e8f7e", "random"};
        String[] labels = {
                getString(R.string.RetroShotColorDefault), getString(R.string.RetroShotColorBlack), getString(R.string.RetroShotColorWhite),
                bubbleColor ? getString(R.string.RetroShotColorBlue) : getString(R.string.RetroShotColorBluePurple),
                bubbleColor ? getString(R.string.RetroShotColorPink) : getString(R.string.RetroShotColorOrange),
                bubbleColor ? getString(R.string.RetroShotColorGreen) : getString(R.string.RetroShotColorTeal),
                getString(R.string.RetroShotColorRandom)
        };
        String current = bubbleColor ? s.color : s.bgColor;
        String[] names = new String[specs.length + 1];
        int selected = specs.length;
        for (int i = 0; i < specs.length; i++) {
            names[i] = labels[i];
            if (specs[i].equalsIgnoreCase(current)) {
                selected = i;
            }
        }
        names[specs.length] = getString(R.string.RetroShotColorCustom) + (selected == specs.length ? " (" + current + ")" : "");
        choose(getString(bubbleColor ? R.string.RetroQuoteColor : R.string.RetroShotBgColorValue), names, selected, which -> {
            if (which < specs.length) {
                setColor(bubbleColor, specs[which]);
            } else {
                editColor(bubbleColor, current);
            }
        });
    }

    private void setColor(boolean bubbleColor, String spec) {
        if (bubbleColor) {
            settings.color = spec;
        } else {
            settings.bgColor = spec;
        }
        // a new pick of "random" draws new colours
        seed = System.currentTimeMillis();
        changed(true);
    }

    private void editColor(boolean bubbleColor, String current) {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        EditTextBoldCursor field = field(activity, getString(R.string.RetroShotColorHint), current);
        AlertDialog.Builder b = new AlertDialog.Builder(activity, getResourceProvider());
        b.setTitle(getString(bubbleColor ? R.string.RetroQuoteColor : R.string.RetroShotBgColorValue));
        b.setMessage(getString(R.string.RetroShotColorInfo));
        b.setView(wrap(activity, field));
        b.setPositiveButton(getString(R.string.OK), (d, w) -> {
            String spec = field.getText().toString().trim();
            if (!QuoteColor.isValid(spec)) {
                BulletinFactory.of(this).createErrorBulletin(getString(R.string.RetroShotColorInvalid)).show();
                return;
            }
            setColor(bubbleColor, spec);
        });
        b.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private void editSignature() {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        EditTextBoldCursor field = field(activity, getString(R.string.RetroQuoteSignature), settings.signature);
        AlertDialog.Builder b = new AlertDialog.Builder(activity, getResourceProvider());
        b.setTitle(getString(R.string.RetroQuoteSignature));
        b.setMessage(getString(R.string.RetroQuoteSignatureInfo));
        b.setView(wrap(activity, field));
        b.setPositiveButton(getString(R.string.OK), (d, w) -> {
            String text = field.getText().toString().trim();
            settings.signature = text.length() > 64 ? text.substring(0, 64) : text;
            changed(true);
        });
        b.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private static View wrap(Context context, View field) {
        FrameLayout frame = new FrameLayout(context);
        frame.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 64, Gravity.TOP, 24, 0, 24, 0));
        return frame;
    }

    private static EditTextBoldCursor field(Context context, String hint, String value) {
        EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setHintColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        field.setHeaderHintColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        field.setHintText(hint);
        field.setTransformHintToHeader(true);
        field.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setBackground(null);
        field.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField), Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated), Theme.getColor(Theme.key_text_RedRegular));
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        field.setCursorSize(dp(20));
        field.setCursorWidth(1.5f);
        field.setPadding(0, 0, 0, dp(6));
        field.setText(value);
        return field;
    }

    private class Adapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        Adapter(Context context) {
            this.context = context;
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            int id = rows.get(position);
            switch (id) {
                case H_PAGES:
                case H_BACKGROUND:
                case H_LOOK:
                case H_QUOTE:
                case H_CONTENT:
                    return VIEW_HEADER;
                case I_PAGES:
                case I_BACKGROUND:
                case I_LOOK:
                case I_QUOTE:
                case I_CONTENT:
                    return VIEW_INFO;
                case TIME:
                case DATES:
                case REACTIONS:
                case REPLIES:
                case ADMIN:
                case AVATARS:
                case SPOILERS:
                case REPLY:
                case FORWARD:
                    return VIEW_CHECK;
                default:
                    return VIEW_SETTING;
            }
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int t = holder.getItemViewType();
            return t == VIEW_CHECK || t == VIEW_SETTING;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case VIEW_HEADER:
                    view = new HeaderCell(context);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case VIEW_CHECK:
                    view = new TextCheckCell(context);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case VIEW_INFO:
                    view = new TextInfoPrivacyCell(context);
                    break;
                default:
                    view = new TextSettingsCell(context);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            ShotSettings s = settings;
            int id = rows.get(position);
            boolean divider = position + 1 < rows.size() && getItemViewType(position + 1) != VIEW_INFO;
            switch (holder.getItemViewType()) {
                case VIEW_HEADER: {
                    int text;
                    switch (id) {
                        case H_PAGES:
                            text = R.string.RetroShotPages;
                            break;
                        case H_BACKGROUND:
                            text = R.string.RetroShotBackground;
                            break;
                        case H_QUOTE:
                            text = R.string.RetroQuotePhoto;
                            break;
                        case H_CONTENT:
                            text = R.string.RetroQuoteContent;
                            break;
                        default:
                            text = R.string.RetroShotLook;
                    }
                    ((HeaderCell) holder.itemView).setText(getString(text));
                    break;
                }
                case VIEW_INFO: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    int text;
                    switch (id) {
                        case I_PAGES:
                            text = R.string.RetroShotPerPageInfo;
                            break;
                        case I_BACKGROUND:
                            text = R.string.RetroShotBgInfo;
                            break;
                        case I_QUOTE:
                            text = R.string.RetroQuoteInfo;
                            break;
                        case I_CONTENT:
                            text = R.string.RetroQuoteContentInfo;
                            break;
                        default:
                            text = R.string.RetroShotInfo;
                    }
                    cell.setText(getString(text));
                    boolean last = position == rows.size() - 1;
                    cell.setBackground(Theme.getThemedDrawableByKey(context, last ? R.drawable.greydivider_bottom : R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
                    break;
                }
                case VIEW_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    switch (id) {
                        case TIME:
                            cell.setTextAndCheck(getString(R.string.RetroShotShowTime), s.showTime, divider);
                            break;
                        case DATES:
                            cell.setTextAndCheck(getString(R.string.RetroShotDateSeparators), s.dateSeparators, divider);
                            break;
                        case REACTIONS:
                            cell.setTextAndCheck(getString(R.string.RetroShotReactions), s.showReactions, divider);
                            break;
                        case REPLIES:
                            cell.setTextAndCheck(getString(R.string.RetroShotReplies), s.showReplies, divider);
                            break;
                        case ADMIN:
                            cell.setTextAndCheck(getString(R.string.RetroShotAdminTitles), s.showAdminTitles, divider);
                            break;
                        case AVATARS:
                            cell.setTextAndCheck(getString(R.string.RetroShotAvatars), s.showAvatars, divider);
                            break;
                        case SPOILERS:
                            cell.setTextAndCheck(getString(R.string.RetroShotRevealSpoilers), s.revealSpoilers, divider);
                            break;
                        case REPLY:
                            cell.setTextAndCheck(getString(R.string.RetroQuoteIncludeReply), s.includeReply, divider);
                            break;
                        case FORWARD:
                            cell.setTextAndCheck(getString(R.string.RetroQuoteForwardAsAuthor), s.forwardAsAuthor, divider);
                            break;
                    }
                    break;
                }
                case VIEW_SETTING: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    String text;
                    String value;
                    switch (id) {
                        case PER_PAGE:
                            text = getString(R.string.RetroShotPerPage);
                            value = perPageName(s.perPage);
                            break;
                        case BACKGROUND:
                            text = getString(R.string.RetroShotBackground);
                            value = backgroundName(s.background);
                            break;
                        case BG_COLOR:
                            text = getString(R.string.RetroShotBgColorValue);
                            value = s.bgColor;
                            break;
                        case BG_PHOTO:
                            text = getString(R.string.RetroShotChoosePhoto);
                            value = getString(exists(s.photoPath) ? R.string.RetroShotChosen : R.string.RetroShotNotChosen);
                            break;
                        case BG_GIF:
                            text = getString(R.string.RetroShotChooseGif);
                            value = getString(exists(s.gifPath) ? R.string.RetroShotChosen : R.string.RetroShotNotChosen);
                            break;
                        case DIM:
                            text = getString(R.string.RetroShotDim);
                            value = s.dim + "%";
                            break;
                        case PADDING:
                            text = getString(isShot() ? R.string.RetroShotPadding : R.string.RetroShotMargin);
                            value = String.valueOf(s.padding);
                            break;
                        case SIGNATURE:
                            text = getString(R.string.RetroQuoteSignature);
                            value = TextUtils.isEmpty(s.signature) ? getString(R.string.RetroQuoteSignatureNone) : s.signature;
                            break;
                        case SCALE:
                            text = getString(R.string.RetroShotScale);
                            value = scaleName(s.scale());
                            break;
                        case TYPE:
                            text = getString(R.string.RetroQuoteType);
                            value = typeName(s.type);
                            break;
                        case STYLE:
                            text = getString(R.string.RetroQuoteStyle);
                            value = getString(s.style == ShotSettings.STYLE_CLASSIC ? R.string.RetroQuoteStyleClassic : R.string.RetroQuoteStyleGlass);
                            break;
                        case COLOR:
                            text = getString(R.string.RetroQuoteColor);
                            value = s.color;
                            break;
                        case MEDIA:
                            text = getString(R.string.RetroQuoteMedia);
                            value = mediaName(s.media);
                            break;
                        default:
                            text = "";
                            value = "";
                    }
                    cell.setTextAndValue(text, value, divider);
                    break;
                }
            }
        }
    }

    // ---- preview -----------------------------------------------------------------------------------------------

    /** The current page on a checkerboard (transparency shows), with "Page x of y"; tap a side to turn pages. */
    private class PreviewView extends View {
        /** The page drawn for the preview: page {@link #index} of {@link #count}. */
        private ShotCompose.Page shown;
        private int count;
        private int index;
        private boolean busy = true;
        private ShotBackground.GifFrames gif;
        private String gifPath;
        private Drawable wallpaper;
        private final Paint checker = new Paint();
        private final TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final long start = SystemClock.uptimeMillis();

        PreviewView(Context context) {
            super(context);
            int s = dp(8);
            Bitmap tile = Bitmap.createBitmap(s * 2, s * 2, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(tile);
            c.drawColor(0xFFFFFFFF);
            Paint p = new Paint();
            p.setColor(0xFFDCDCDC);
            c.drawRect(0, 0, s, s, p);
            c.drawRect(s, s, s * 2, s * 2, p);
            checker.setShader(new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
            label.setTextSize(dp(13));
            label.setTextAlign(Paint.Align.CENTER);
            label.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            wallpaper = wallpaper();
        }

        void setPage(ShotCompose.Page page, int index, int count) {
            if (shown != null && shown != page && shown.foreground != null && (page == null || shown.foreground != page.foreground)) {
                // only the preview holds it; big pages add up quickly
                shown.foreground.recycle();
            }
            shown = page;
            this.count = count;
            this.index = Math.max(0, Math.min(index, count - 1));
            busy = false;
            invalidate();
        }

        void setBusy(boolean busy) {
            this.busy = busy;
            invalidate();
        }

        void resetGif() {
            gif = null;
            gifPath = null;
        }

        void release() {
            gif = null;
        }

        private ShotBackground.GifFrames gif() {
            if (!settings.isAnimated()) {
                return null;
            }
            if (gif == null || !TextUtils.equals(gifPath, settings.gifPath)) {
                gifPath = settings.gifPath;
                gif = ShotBackground.GifFrames.open(gifPath);
            }
            return gif;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                return true;
            }
            if (event.getAction() == MotionEvent.ACTION_UP && count > 1) {
                if (event.getX() < getWidth() / 2f) {
                    index = (index - 1 + count) % count;
                } else {
                    index = (index + 1) % count;
                }
                setBusy(true);
                scheduleRender(0);
                return true;
            }
            return super.onTouchEvent(event);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int labelH = dp(28);
            int pad = dp(12);
            float availW = getWidth() - 2 * pad;
            float availH = getHeight() - pad - labelH;
            String text;
            if (shown == null || shown.foreground != null && shown.foreground.isRecycled()) {
                text = getString(busy ? R.string.RetroShotRendering : R.string.RetroShotError);
            } else {
                ShotCompose.Page page = shown;
                float scale = Math.min(Math.min(availW / page.width, availH / page.height), 2f);
                float w = page.width * scale;
                float h = page.height * scale;
                float x = (getWidth() - w) / 2f;
                float y = pad + (availH - h) / 2f;
                canvas.save();
                canvas.translate(x, y);
                canvas.clipRect(0, 0, w, h);
                canvas.drawRect(0, 0, w, h, checker);
                ShotBackground.GifFrames frames = page.background ? gif() : null;
                int time = (int) (SystemClock.uptimeMillis() - start);
                try {
                    ShotCompose.drawInto(canvas, page, settings, wallpaper, frames, time, seed, scale);
                } catch (Throwable t) {
                    FileLog.e(t);
                }
                canvas.restore();
                text = count > 1
                        ? "‹  " + LocaleController.formatString(R.string.RetroShotPage, index + 1, count) + "  ›"
                        : (page.savedWidth > 0 ? page.savedWidth : page.width) + " × " + (page.savedHeight > 0 ? page.savedHeight : page.height);
                if (busy) {
                    text = getString(R.string.RetroShotRendering);
                }
                if (frames != null && frames.duration() > 0) {
                    postInvalidateOnAnimation();
                }
            }
            canvas.drawText(text, getWidth() / 2f, getHeight() - labelH / 2f + dp(4), label);
        }
    }
}
