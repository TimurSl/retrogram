package app.retrogram.shot;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;

import org.telegram.messenger.FileLog;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Puts rendered messages on their final canvas: a Shot page on its background with padding, or a quote as the Quotly
 * bot delivers it (a 512 px sticker with the 75 px strip for the time badge, a transparent PNG, a picture with a margin,
 * soft shadow and signature, or a 720×1280 story).
 */
final class ShotCompose {

    static final String WEBP = "webp";
    static final String PNG = "png";
    static final String GIF = "gif";

    /** quote-api STICKER: side, strip under the quote, re-render threshold and its scale ceiling. */
    static final int STICKER_SIDE = 512;
    static final int STICKER_DOWN_PADDING = 75;
    private static final float STICKER_RERENDER_ABOVE = 1.05f;
    private static final float STICKER_MAX_RENDER_SCALE = 6f;
    /** A quote taller than this (logical px) is not legible as a sticker and becomes a PNG, as in quote-api. */
    private static final int STICKER_MAX_LOGICAL_HEIGHT = 1024;
    private static final int STORY_W = 720;
    private static final int STORY_H = 1280;

    /** One finished page: everything but the background in {@link #foreground}, the size of the page. */
    static final class Page {
        int width;
        int height;
        Bitmap foreground;
        boolean background;
        int[] bubble;
        String format = PNG;
        /** The size the saved picture will have, when this page is a smaller preview of it; 0 when it is that size. */
        int savedWidth;
        int savedHeight;
    }

    private ShotCompose() {
    }

    // ---- Shot --------------------------------------------------------------------------------------------------

    /** A Shot page: {@code content} (trimmed messages) with {@code padding} px around it on the chosen background. */
    static Page shot(Bitmap content, int padding) {
        Page page = new Page();
        page.width = content.getWidth() + 2 * padding;
        page.height = content.getHeight() + 2 * padding;
        if (padding == 0) {
            page.foreground = content;
        } else {
            page.foreground = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888);
            new Canvas(page.foreground).drawBitmap(content, padding, padding, null);
            content.recycle();
        }
        page.background = true;
        page.format = PNG;
        return page;
    }

    // ---- Quote photo -------------------------------------------------------------------------------------------

    /** The bubble colours of this render: the spec resolved once (a "random" spec picks new colours each time). */
    static int[] bubble(ShotSettings s, long seed) {
        return QuoteColor.resolve(QuoteColor.parseOrDefault(s.color), new Random(seed));
    }

    /** Layout width and scale as quote-bot asks the renderer for them. */
    static float quoteScale(ShotSettings s) {
        float scale = s.scale();
        if (scale > 0) {
            return scale;
        }
        return s.type == ShotSettings.TYPE_STICKER ? 2f : 3f;
    }

    static int quoteLayoutWidth(ShotSettings s) {
        return s.type == ShotSettings.TYPE_STICKER ? QuoteRenderer.BASE_WIDTH : Math.round(QuoteRenderer.BASE_WIDTH * 1.2f);
    }

    /** One quote page from its messages. */
    static Page quote(List<QuoteRenderer.Msg> messages, ShotSettings s, int[] bubble) {
        boolean glass = s.style == ShotSettings.STYLE_GLASS;
        int type = s.type;
        boolean picture = type == ShotSettings.TYPE_IMAGE || type == ShotSettings.TYPE_STORIES;
        float k = quoteScale(s);
        int layoutWidth = quoteLayoutWidth(s);
        boolean capLines = type == ShotSettings.TYPE_STICKER;
        Bitmap quote = renderSafely(messages, glass, picture, bubble, k, layoutWidth, capLines, s);
        if (quote == null) {
            return null;
        }
        if (type == ShotSettings.TYPE_STICKER && quote.getHeight() / k > STICKER_MAX_LOGICAL_HEIGHT) {
            type = ShotSettings.TYPE_PNG;
        }
        Page page = new Page();
        page.bubble = bubble;
        switch (type) {
            case ShotSettings.TYPE_STICKER: {
                float fit = Math.min(STICKER_SIDE / (float) quote.getWidth(), (STICKER_SIDE - STICKER_DOWN_PADDING) / (float) quote.getHeight());
                if (fit > STICKER_RERENDER_ABOVE && k < STICKER_MAX_RENDER_SCALE) {
                    // a short quote: render it sharper instead of upscaling the pixels
                    float exact = Math.min(STICKER_MAX_RENDER_SCALE, (float) Math.ceil(k * fit * 100) / 100f);
                    Bitmap sharper = renderSafely(messages, glass, false, bubble, exact, layoutWidth, true, s);
                    if (sharper != null) {
                        quote = sharper;
                        fit = Math.min(STICKER_SIDE / (float) quote.getWidth(), (STICKER_SIDE - STICKER_DOWN_PADDING) / (float) quote.getHeight());
                    }
                }
                int outW = Math.max(1, Math.min(STICKER_SIDE, Math.round(quote.getWidth() * fit)));
                int outH = Math.max(1, Math.min(STICKER_SIDE - STICKER_DOWN_PADDING, Math.round(quote.getHeight() * fit)));
                page.width = outW;
                page.height = outH + STICKER_DOWN_PADDING;
                page.foreground = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(page.foreground);
                c.drawBitmap(quote, null, new Rect(0, 0, outW, outH), new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
                page.format = WEBP;
                page.background = false;
                return page;
            }
            case ShotSettings.TYPE_PNG: {
                Rect ink = bounds(quote, 1);
                int pad = Math.round(Math.min(s.padding, 16) * k / 2f);
                page.width = ink.width() + 2 * pad;
                page.height = ink.height() + 2 * pad;
                page.foreground = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888);
                new Canvas(page.foreground).drawBitmap(quote, pad - ink.left, pad - ink.top, null);
                page.format = PNG;
                page.background = false;
                return page;
            }
            case ShotSettings.TYPE_STORIES: {
                page.width = STORY_W;
                page.height = STORY_H;
                page.foreground = Bitmap.createBitmap(STORY_W, STORY_H, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(page.foreground);
                QuoteColor.Backdrop wp = QuoteColor.backdrop(bubble[0], bubble[1]);
                float fit = Math.min(STORY_W * 0.8f / quote.getWidth(), (STORY_H - 2 * 110f) / quote.getHeight());
                int fitW = Math.max(1, Math.round(quote.getWidth() * fit));
                int fitH = Math.max(1, Math.round(quote.getHeight() * fit));
                int x = Math.round((STORY_W - fitW) / 2f);
                int y = Math.round((STORY_H - fitH) / 2f - STORY_H * 0.02f);
                Paint shadow = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
                shadow.setShadowLayer(20, 0, 4, ambient(wp, s));
                c.drawBitmap(quote, null, new Rect(x, y, x + fitW, y + fitH), shadow);
                if (!TextUtils.isEmpty(s.signature)) {
                    TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
                    tp.setTextSize(22);
                    tp.setColor(signatureColor(wp, s));
                    tp.setTextAlign(Paint.Align.CENTER);
                    c.drawText(ellipsize(s.signature, tp, STORY_W - 96), STORY_W / 2f, STORY_H - 56, tp);
                }
                page.format = PNG;
                page.background = true;
                return page;
            }
            case ShotSettings.TYPE_IMAGE:
            default: {
                Rect ink = bounds(quote, 160);
                int margin = Math.round(s.padding * k);
                page.width = ink.width() + 2 * margin;
                page.height = ink.height() + 2 * margin;
                float fitScale = ShotPaging.fitScale(page.width, page.height, 1f, ShotPaging.MAX_PAGE_PIXELS);
                page.width = Math.max(1, Math.round(page.width * fitScale));
                page.height = Math.max(1, Math.round(page.height * fitScale));
                page.foreground = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(page.foreground);
                c.scale(fitScale, fitScale);
                QuoteColor.Backdrop wp = QuoteColor.backdrop(bubble[0], bubble[1]);
                Paint shadow = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
                shadow.setShadowLayer(18 * k, 0, 4 * k, ambient(wp, s));
                c.drawBitmap(quote, margin - ink.left, margin - ink.top, shadow);
                if (!TextUtils.isEmpty(s.signature) && margin > 0) {
                    TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
                    tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
                    tp.setTextSize(11 * k);
                    tp.setColor(signatureColor(wp, s));
                    tp.setTextAlign(Paint.Align.RIGHT);
                    float w = ink.width() + 2 * margin;
                    float h = ink.height() + 2 * margin;
                    Paint.FontMetrics fm = tp.getFontMetrics();
                    c.drawText(ellipsize(s.signature, tp, ink.width()), w - margin, h - margin / 2f - (fm.ascent + fm.descent) / 2f, tp);
                }
                page.format = PNG;
                page.background = true;
                return page;
            }
        }
    }

    /** Renders, stepping the scale down if the phone runs out of memory on a very long quote. */
    private static Bitmap renderSafely(List<QuoteRenderer.Msg> messages, boolean glass, boolean picture, int[] bubble, float k,
                                       int layoutWidth, boolean capLines, ShotSettings s) {
        float scale = k;
        while (true) {
            try {
                return QuoteRenderer.render(messages, glass, picture, bubble, scale, layoutWidth, capLines, s.revealSpoilers, s.showAvatars, s.media);
            } catch (OutOfMemoryError e) {
                FileLog.e(e);
                if (scale <= 1f) {
                    return null;
                }
                scale = Math.max(1f, scale / 2f);
            }
        }
    }

    private static boolean darkBackground(QuoteColor.Backdrop wp, ShotSettings s) {
        if (s.background == ShotSettings.BG_AUTO) {
            return wp.dark;
        }
        if (s.background == ShotSettings.BG_COLOR) {
            int[] c = QuoteColor.resolve(QuoteColor.parseOrDefault(s.bgColor), new Random(1));
            return !QuoteColor.isLight(c[0]);
        }
        return true;
    }

    private static int ambient(QuoteColor.Backdrop wp, ShotSettings s) {
        return darkBackground(wp, s) ? 0x4D000000 : 0x1F000000;
    }

    private static int signatureColor(QuoteColor.Backdrop wp, ShotSettings s) {
        return darkBackground(wp, s) ? 0x9EFFFFFF : 0x73000000;
    }

    private static String ellipsize(String text, TextPaint paint, float width) {
        return TextUtils.ellipsize(text, paint, Math.max(1, width), TextUtils.TruncateAt.END).toString();
    }

    // ---- shared ------------------------------------------------------------------------------------------------

    /** The page as one picture: the background (for {@code timeMs} of a GIF) under the foreground. */
    static Bitmap draw(Page page, ShotSettings s, Drawable wallpaper, ShotBackground.GifFrames gif, int timeMs, long seed, float scale) {
        int w = Math.max(1, Math.round(page.width * scale));
        int h = Math.max(1, Math.round(page.height * scale));
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        drawInto(c, page, s, wallpaper, gif, timeMs, seed, scale);
        return out;
    }

    static void drawInto(Canvas c, Page page, ShotSettings s, Drawable wallpaper, ShotBackground.GifFrames gif, int timeMs, long seed, float scale) {
        int w = Math.max(1, Math.round(page.width * scale));
        int h = Math.max(1, Math.round(page.height * scale));
        if (page.background && s.background != ShotSettings.BG_TRANSPARENT) {
            ShotBackground.draw(c, w, h, s, wallpaper, page.bubble, new Random(seed), gif, timeMs);
        }
        if (page.foreground != null) {
            if (scale == 1f) {
                c.drawBitmap(page.foreground, 0, 0, null);
            } else {
                c.drawBitmap(page.foreground, null, new Rect(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
            }
        }
    }

    /** Whether this page comes out animated (a GIF background under it). */
    static boolean animated(Page page, ShotSettings s) {
        return page.background && s.isAnimated();
    }

    /** Bounds of the pixels with at least {@code minAlpha}; the whole bitmap when it is empty. */
    static Rect bounds(Bitmap bitmap, int minAlpha) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int[] row = new int[w];
        int left = w;
        int right = -1;
        int top = -1;
        int bottom = -1;
        int threshold = Math.max(1, Math.min(255, minAlpha));
        for (int y = 0; y < h; y++) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1);
            int first = -1;
            int last = -1;
            for (int x = 0; x < w; x++) {
                if ((row[x] >>> 24) >= threshold) {
                    if (first < 0) {
                        first = x;
                    }
                    last = x;
                }
            }
            if (first >= 0) {
                if (top < 0) {
                    top = y;
                }
                bottom = y;
                left = Math.min(left, first);
                right = Math.max(right, last);
            }
        }
        if (top < 0) {
            return new Rect(0, 0, w, h);
        }
        return new Rect(left, top, right + 1, bottom + 1);
    }

    /** {@code bitmap} cut to {@code rect} (the same object when nothing is cut). */
    static Bitmap crop(Bitmap bitmap, Rect rect) {
        if (rect.left == 0 && rect.top == 0 && rect.width() == bitmap.getWidth() && rect.height() == bitmap.getHeight()) {
            return bitmap;
        }
        return Bitmap.createBitmap(bitmap, rect.left, rect.top, rect.width(), rect.height());
    }

    /** Pages of a quote: {@code perPage} messages each (0: all on one). */
    static List<Page> quotes(List<QuoteRenderer.Msg> messages, ShotSettings s, int[] bubble) {
        ArrayList<Page> pages = new ArrayList<>();
        int[] sizes = new int[messages.size()];
        java.util.Arrays.fill(sizes, 1);
        for (int[] range : ShotPaging.pages(sizes, s.perPage)) {
            Page page = quote(messages.subList(range[0], range[1]), s, bubble);
            if (page != null) {
                pages.add(page);
            }
        }
        return pages;
    }
}
