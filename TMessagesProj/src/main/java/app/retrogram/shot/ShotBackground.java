package app.retrogram.shot;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Movie;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;

import org.telegram.messenger.FileLog;

import java.io.File;
import java.util.Random;

/**
 * Paints what lies behind a Shot or a Quote photo picture: the chat's wallpaper, a colour or gradient in the Quotly
 * format ({@link QuoteColor}), a photo, a frame of a GIF, nothing, or the soft backdrop the Quotly bot puts behind its
 * pictures ("auto").
 */
final class ShotBackground {

    private ShotBackground() {
    }

    /** One decoded photo, kept between previews. */
    private static String cachedPhotoPath;
    private static Bitmap cachedPhoto;

    /**
     * Paints the background of a w x h picture. {@code chatWallpaper} is the chat's own wallpaper (for {@link
     * ShotSettings#BG_CHAT}); {@code bubbleColors} are the quote's bubble colours (for {@link ShotSettings#BG_AUTO});
     * {@code gif} may be null, then its first frame is decoded from the file.
     */
    static void draw(Canvas canvas, int w, int h, ShotSettings s, Drawable chatWallpaper, int[] bubbleColors, Random random, GifFrames gif, int gifTimeMs) {
        switch (s.background) {
            case ShotSettings.BG_TRANSPARENT:
                return;
            case ShotSettings.BG_CHAT:
                drawWallpaper(canvas, w, h, chatWallpaper);
                return;
            case ShotSettings.BG_COLOR:
                drawColor(canvas, w, h, QuoteColor.resolve(QuoteColor.parseOrDefault(s.bgColor), random));
                return;
            case ShotSettings.BG_PHOTO: {
                Bitmap photo = photo(s.photoPath);
                if (photo != null) {
                    drawCover(canvas, photo, w, h);
                } else {
                    drawColor(canvas, w, h, QuoteColor.resolve(QuoteColor.parseOrDefault(s.bgColor), random));
                }
                drawDim(canvas, w, h, s.dim);
                return;
            }
            case ShotSettings.BG_GIF: {
                GifFrames frames = gif != null ? gif : GifFrames.open(s.gifPath);
                if (frames != null) {
                    frames.drawCover(canvas, w, h, gifTimeMs);
                } else {
                    drawColor(canvas, w, h, QuoteColor.resolve(QuoteColor.parseOrDefault(s.bgColor), random));
                }
                drawDim(canvas, w, h, s.dim);
                return;
            }
            case ShotSettings.BG_AUTO:
            default:
                drawBackdrop(canvas, w, h, bubbleColors != null ? bubbleColors : QuoteColor.resolve(QuoteColor.parseOrDefault(s.color), random));
        }
    }

    static void drawWallpaper(Canvas canvas, int w, int h, Drawable wallpaper) {
        if (wallpaper == null) {
            canvas.drawColor(0xFF7A8C9E);
            return;
        }
        // The drawable is the chat's own: its bounds are put back afterwards.
        Rect old = wallpaper.copyBounds();
        try {
            if (wallpaper instanceof BitmapDrawable && ((BitmapDrawable) wallpaper).getTileModeX() != Shader.TileMode.REPEAT && ((BitmapDrawable) wallpaper).getBitmap() != null) {
                drawCover(canvas, ((BitmapDrawable) wallpaper).getBitmap(), w, h);
            } else {
                wallpaper.setBounds(0, 0, w, h);
                wallpaper.draw(canvas);
            }
        } catch (Throwable t) {
            FileLog.e(t);
            canvas.drawColor(0xFF7A8C9E);
        } finally {
            wallpaper.setBounds(old);
        }
    }

    /** Top-left to bottom-right gradient of the two colours (one colour fills flat). */
    static void drawColor(Canvas canvas, int w, int h, int[] colors) {
        if (colors[0] == 0 && colors[1] == 0) {
            return;
        }
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (colors[0] == colors[1]) {
            paint.setColor(colors[0]);
        } else {
            paint.setShader(new LinearGradient(0, 0, w, h, colors[0], colors[1], Shader.TileMode.CLAMP));
        }
        canvas.drawRect(0, 0, w, h, paint);
    }

    static void drawDim(Canvas canvas, int w, int h, int percent) {
        if (percent > 0) {
            canvas.drawColor(QuoteColor.withAlpha(0xFF000000, percent / 100f));
        }
    }

    /** The bitmap scaled to cover w x h, centred. */
    static void drawCover(Canvas canvas, Bitmap bitmap, int w, int h) {
        float scale = Math.max(w / (float) bitmap.getWidth(), h / (float) bitmap.getHeight());
        float dw = bitmap.getWidth() * scale;
        float dh = bitmap.getHeight() * scale;
        RectF dst = new RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f);
        canvas.drawBitmap(bitmap, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
    }

    /** quote-api's "mesh" backdrop: base, three soft blobs and an edge falloff in a deeper shade of the same hue. */
    static void drawBackdrop(Canvas canvas, int w, int h, int[] bubbleColors) {
        int one = bubbleColors[0] == 0 ? 0xFF372E44 : bubbleColors[0];
        int two = bubbleColors[1] == 0 ? one : bubbleColors[1];
        QuoteColor.Backdrop pal = QuoteColor.backdrop(one, two);
        canvas.drawColor(pal.base);
        float r = Math.max(w, h) * 0.75f;
        blob(canvas, w * 0.15f, h * 0.2f, r, pal.blobs[0], 0.95f);
        blob(canvas, w * 0.9f, h * 0.85f, r, pal.blobs[1], 0.9f);
        blob(canvas, w * 0.8f, h * 0.08f, r * 0.7f, pal.blobs[2], 0.7f);
        float inner = Math.min(w, h) * 0.35f;
        float outer = (float) Math.hypot(w, h) / 2f;
        Paint vignette = new Paint(Paint.ANTI_ALIAS_FLAG);
        vignette.setShader(new RadialGradient(w / 2f, h / 2f, Math.max(1f, outer),
                new int[]{QuoteColor.withAlpha(pal.edge, 0f), QuoteColor.withAlpha(pal.edge, 0f), QuoteColor.withAlpha(pal.edge, 0.85f)},
                new float[]{0f, Math.min(0.99f, inner / Math.max(1f, outer)), 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, vignette);
    }

    private static void blob(Canvas canvas, float x, float y, float radius, int color, float alpha) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new RadialGradient(x, y, Math.max(1f, radius), QuoteColor.withAlpha(color, alpha), QuoteColor.withAlpha(color, 0f), Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, radius, paint);
    }

    static synchronized Bitmap photo(String path) {
        if (TextUtils.isEmpty(path)) {
            return null;
        }
        if (path.equals(cachedPhotoPath) && cachedPhoto != null && !cachedPhoto.isRecycled()) {
            return cachedPhoto;
        }
        File file = new File(path);
        if (!file.exists()) {
            return null;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / sample > 2560) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            Bitmap bitmap = BitmapFactory.decodeFile(path, options);
            cachedPhotoPath = path;
            cachedPhoto = bitmap;
            return bitmap;
        } catch (Throwable t) {
            FileLog.e(t);
            return null;
        }
    }

    /** The frames of a GIF file, through {@link Movie} (it can seek to any time, which is all that is needed here). */
    @SuppressWarnings("deprecation")
    static final class GifFrames {
        private final Movie movie;

        private GifFrames(Movie movie) {
            this.movie = movie;
        }

        static GifFrames open(String path) {
            if (TextUtils.isEmpty(path) || !new File(path).exists()) {
                return null;
            }
            try {
                Movie movie = Movie.decodeFile(path);
                if (movie == null || movie.width() <= 0 || movie.height() <= 0) {
                    return null;
                }
                return new GifFrames(movie);
            } catch (Throwable t) {
                FileLog.e(t);
                return null;
            }
        }

        /** Length of one loop in ms; 0 for a still image. */
        int duration() {
            return Math.max(0, movie.duration());
        }

        int width() {
            return movie.width();
        }

        int height() {
            return movie.height();
        }

        synchronized void drawCover(Canvas canvas, int w, int h, int timeMs) {
            int duration = duration();
            movie.setTime(duration > 0 ? Math.max(0, timeMs) % duration : 0);
            float scale = Math.max(w / (float) movie.width(), h / (float) movie.height());
            canvas.save();
            canvas.translate((w - movie.width() * scale) / 2f, (h - movie.height() * scale) / 2f);
            canvas.scale(scale, scale);
            movie.draw(canvas, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
            canvas.restore();
        }
    }
}
