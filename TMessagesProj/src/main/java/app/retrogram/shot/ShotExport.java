package app.retrogram.shot;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;

import androidx.core.content.FileProvider;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaController;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes finished pages to files in the app cache ({@code retro_shot/}) and hands them on: to the gallery, to another
 * app, or back to the chat. Pages with a GIF background become animated GIFs. Background thread for {@link #write}.
 */
final class ShotExport {

    /** Longest side of an animated page, px; GIF frames are big and many. */
    static final int GIF_MAX_SIDE = 720;
    /** Frame step and frame count of an animated page. */
    static final int GIF_FRAME_MS = 50;
    static final int GIF_MAX_FRAMES = 120;

    interface Progress {
        /** {@code done} of {@code total} steps; any thread. */
        void onProgress(int done, int total);
    }

    private ShotExport() {
    }

    static File dir() {
        File dir = new File(ApplicationLoader.applicationContext.getCacheDir(), "retro_shot");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /** Drops the files of earlier exports. */
    static void clean() {
        File[] files = dir().listFiles();
        if (files == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (File f : files) {
            if (now - f.lastModified() > 60_000) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    /** Writes every page; null on failure. */
    static ArrayList<File> write(List<ShotCompose.Page> pages, ShotSettings s, Drawable wallpaper, long seed, String baseName, Progress progress) {
        clean();
        ArrayList<File> files = new ArrayList<>();
        ShotBackground.GifFrames gif = s.isAnimated() ? ShotBackground.GifFrames.open(s.gifPath) : null;
        int total = 0;
        for (ShotCompose.Page page : pages) {
            total += gif != null && page.background ? frameCount(gif) : 1;
        }
        int[] done = {0};
        for (int i = 0; i < pages.size(); i++) {
            ShotCompose.Page page = pages.get(i);
            String name = baseName + (pages.size() > 1 ? "_" + (i + 1) : "");
            try {
                File file;
                if (gif != null && page.background) {
                    file = new File(dir(), name + ".gif");
                    writeGif(page, s, wallpaper, gif, seed, file, done, total, progress);
                } else {
                    String ext = page.format;
                    file = new File(dir(), name + "." + ext);
                    Bitmap bitmap = ShotCompose.draw(page, s, wallpaper, null, 0, seed, 1f);
                    try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file))) {
                        bitmap.compress(format(ext), 100, out);
                    }
                    bitmap.recycle();
                    done[0]++;
                    if (progress != null) {
                        progress.onProgress(done[0], total);
                    }
                }
                files.add(file);
            } catch (Throwable t) {
                FileLog.e(t);
                return null;
            }
        }
        return files;
    }

    @SuppressWarnings("deprecation")
    private static Bitmap.CompressFormat format(String ext) {
        if (ShotCompose.WEBP.equals(ext)) {
            return Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSLESS : Bitmap.CompressFormat.WEBP;
        }
        return Bitmap.CompressFormat.PNG;
    }

    private static int frameCount(ShotBackground.GifFrames gif) {
        int duration = gif.duration();
        if (duration <= 0) {
            return 1;
        }
        return Math.max(1, Math.min(GIF_MAX_FRAMES, duration / GIF_FRAME_MS));
    }

    private static void writeGif(ShotCompose.Page page, ShotSettings s, Drawable wallpaper, ShotBackground.GifFrames gif, long seed,
                                 File file, int[] done, int total, Progress progress) throws Exception {
        float scale = Math.min(1f, GIF_MAX_SIDE / (float) Math.max(page.width, page.height));
        int w = Math.max(1, Math.round(page.width * scale));
        int h = Math.max(1, Math.round(page.height * scale));
        int frames = frameCount(gif);
        int duration = Math.max(1, gif.duration());
        int delay = gif.duration() > 0 ? Math.max(20, duration / frames) : 100;
        Bitmap frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(frame);
        int[] pixels = new int[w * h];

        // one palette for the whole animation, from a few frames spread over it
        ArrayList<int[]> samples = new ArrayList<>();
        int sampleCount = Math.min(frames, 6);
        for (int i = 0; i < sampleCount; i++) {
            int t = (int) ((long) duration * i / sampleCount);
            renderFrame(canvas, frame, page, s, wallpaper, gif, t, seed, scale);
            int[] copy = new int[w * h];
            frame.getPixels(copy, 0, w, 0, 0, w, h);
            samples.add(copy);
        }
        int step = Math.max(1, (w * h * sampleCount) / 400_000);
        int[] palette = GifEncoder.buildPalette(samples, step, 256);
        samples.clear();

        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file), 1 << 16)) {
            GifEncoder encoder = new GifEncoder(out, w, h, palette, 0);
            for (int i = 0; i < frames; i++) {
                int t = gif.duration() > 0 ? i * delay : 0;
                renderFrame(canvas, frame, page, s, wallpaper, gif, t, seed, scale);
                frame.getPixels(pixels, 0, w, 0, 0, w, h);
                encoder.addFrame(pixels, delay);
                done[0]++;
                if (progress != null) {
                    progress.onProgress(done[0], total);
                }
            }
            encoder.finish();
        } finally {
            frame.recycle();
        }
    }

    private static void renderFrame(Canvas canvas, Bitmap frame, ShotCompose.Page page, ShotSettings s, Drawable wallpaper,
                                    ShotBackground.GifFrames gif, int timeMs, long seed, float scale) {
        frame.eraseColor(0xFF000000);
        ShotCompose.drawInto(canvas, page, s, wallpaper, gif, timeMs, seed, scale);
    }

    static String mime(File file) {
        String name = file.getName();
        if (name.endsWith(".gif")) {
            return "image/gif";
        } else if (name.endsWith(".webp")) {
            return "image/webp";
        }
        return "image/png";
    }

    /** Saves to the gallery (Pictures). */
    static void save(Activity activity, List<File> files) {
        for (File file : files) {
            MediaController.saveFile(file.getAbsolutePath(), activity, 0, file.getName(), mime(file));
        }
    }

    /** Opens the share sheet with the files. */
    static void share(Activity activity, List<File> files) {
        if (files.isEmpty()) {
            return;
        }
        try {
            ArrayList<Uri> uris = new ArrayList<>();
            for (File file : files) {
                uris.add(FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", file));
            }
            Intent intent;
            if (uris.size() == 1) {
                intent = new Intent(Intent.ACTION_SEND);
                intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
                intent.setType(mime(files.get(0)));
            } else {
                intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
                intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                intent.setType("image/*");
            }
            ClipData clip = ClipData.newRawUri(null, uris.get(0));
            for (int i = 1; i < uris.size(); i++) {
                clip.addItem(new ClipData.Item(uris.get(i)));
            }
            intent.setClipData(clip);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(intent, null));
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    static ArrayList<String> paths(List<File> files) {
        ArrayList<String> paths = new ArrayList<>();
        for (File file : files) {
            paths.add(file.getAbsolutePath());
        }
        return paths;
    }
}
