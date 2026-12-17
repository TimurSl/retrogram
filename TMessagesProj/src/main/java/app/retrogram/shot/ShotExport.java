package app.retrogram.shot;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;

import androidx.annotation.RequiresApi;
import androidx.core.content.FileProvider;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import tw.nekomimi.nekogram.NekoConfig;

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

    interface Saved {
        /** {@code saved} of {@code total} files are in the gallery; UI thread. */
        void onSaved(int saved, int total);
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
            String name = baseName + (pages.size() > 1 ? "_" + pageNumber(i, pages.size()) : "");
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

    /**
     * Page {@code index} (from 0) of {@code count}, from 1 and padded with zeros to the width of {@code count}, so the
     * files sort by name in page order: shot_01 ... shot_12, not shot_1, shot_10, shot_11, shot_12, shot_2.
     */
    static String pageNumber(int index, int count) {
        int digits = String.valueOf(Math.max(1, count)).length();
        return String.format(Locale.US, "%0" + digits + "d", index + 1);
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

    /**
     * Saves to the gallery (Pictures), one file after another in page order. Each file gets a time one second after
     * the one before it (the last one now), so galleries that sort by date show the pages in order, as if they had
     * been screenshotted one by one. Saving each file on a thread of its own, as {@code MediaController.saveFile}
     * does, let them land in whatever order the threads finished.
     */
    static void save(List<File> files, Saved saved) {
        ArrayList<File> list = new ArrayList<>(files);
        Utilities.globalQueue.postRunnable(() -> {
            int ok = 0;
            long base = System.currentTimeMillis() - (list.size() - 1) * 1000L;
            for (int i = 0; i < list.size(); i++) {
                if (saveOne(list.get(i), base + i * 1000L)) {
                    ok++;
                }
            }
            int count = ok;
            if (saved != null) {
                AndroidUtilities.runOnUIThread(() -> saved.onSaved(count, list.size()));
            }
        });
    }

    private static boolean saveOne(File file, long timeMs) {
        try {
            String folder = NekoConfig.customSavePath.String();
            if (Build.VERSION.SDK_INT >= 29) {
                return saveToMediaStore(file, folder, timeMs);
            }
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
            if (!TextUtils.isEmpty(folder)) {
                dir = new File(dir, folder);
            }
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File dest = new File(dir, file.getName());
            String name = file.getName();
            int dot = name.lastIndexOf('.');
            for (int n = 1; dest.exists() && n < 100; n++) {
                dest = new File(dir, dot > 0 ? name.substring(0, dot) + "(" + n + ")" + name.substring(dot) : name + "(" + n + ")");
            }
            try (InputStream in = new FileInputStream(file); OutputStream out = new FileOutputStream(dest)) {
                copy(in, out);
            }
            //noinspection ResultOfMethodCallIgnored
            dest.setLastModified(timeMs);
            AndroidUtilities.addMediaToGallery(dest);
            return true;
        } catch (Throwable t) {
            FileLog.e(t);
            return false;
        }
    }

    @RequiresApi(29)
    private static boolean saveToMediaStore(File file, String folder, long timeMs) {
        ContentResolver resolver = ApplicationLoader.applicationContext.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, file.getName());
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime(file));
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, new File(Environment.DIRECTORY_PICTURES, folder == null ? "" : folder) + File.separator);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        putTimes(values, timeMs);
        Uri uri = null;
        try {
            uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
            if (uri == null) {
                return false;
            }
            try (InputStream in = new FileInputStream(file); OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) {
                    throw new IllegalStateException("no output stream for " + uri);
                }
                copy(in, out);
            }
            ContentValues published = new ContentValues();
            published.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, published, null, null);
            // publishing rescans the file, which can reset its times; set them again
            ContentValues times = new ContentValues();
            putTimes(times, timeMs);
            try {
                resolver.update(uri, times, null, null);
            } catch (Throwable t) {
                FileLog.e(t);
            }
            return true;
        } catch (Throwable t) {
            FileLog.e(t);
            if (uri != null) {
                try {
                    resolver.delete(uri, null, null);
                } catch (Throwable ignore) {
                }
            }
            return false;
        }
    }

    private static void putTimes(ContentValues values, long timeMs) {
        values.put(MediaStore.Images.Media.DATE_TAKEN, timeMs);
        values.put(MediaStore.MediaColumns.DATE_ADDED, timeMs / 1000);
        values.put(MediaStore.MediaColumns.DATE_MODIFIED, timeMs / 1000);
    }

    private static void copy(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buffer = new byte[1 << 16];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
        }
        out.flush();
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
