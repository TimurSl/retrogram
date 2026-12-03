package app.retrogram.unigif;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Comparator;

/**
 * The device's own copy of the full MP4 of each UniGif GIF that was sent (WP U.6). Sending never depends on a file
 * that might be half-written, from another server, or gone: a file is only used when {@link #isUsable} says it is an
 * MP4, and the directory lives under the app's files directory, so Telegram's "keep media" cleanup and
 * "Clear cache" do not empty it. Its size is bounded by {@link #MAX_BYTES}; the least recently used files go first.
 *
 * Every method that touches the disk is meant for a background thread.
 */
public final class UnigifMediaCache {

    static final long MAX_BYTES = 200L * 1024 * 1024;
    private static final String DIR_NAME = "unigif_media";
    private static final String EXT = ".mp4";

    private UnigifMediaCache() {
    }

    private static File dir() {
        File dir = new File(ApplicationLoader.getFilesDirFixed(), DIR_NAME);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            FileLog.e("unigif: cannot create " + dir);
        }
        return dir;
    }

    /** Where the MP4 behind {@code url} is kept. It may not exist yet. */
    public static File file(String url) {
        return new File(dir(), Utilities.MD5(url) + EXT);
    }

    /**
     * The cached MP4 for {@code url} when it is usable, else null (a broken file is deleted). A copy that the GIF
     * panel's long-press preview already downloaded into Telegram's cache directory is adopted instead of being
     * downloaded again, but only when it has exactly the size the server announced ({@code expectedBytes} &gt; 0):
     * that copy is written by code that does not check for a short read.
     */
    public static File get(String url, long expectedBytes) {
        File file = file(url);
        if (isUsable(file)) {
            touch(file);
            return file;
        }
        if (file.exists() && !file.delete()) {
            FileLog.e("unigif: cannot delete " + file);
        }
        File preview = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), Utilities.MD5(url) + EXT);
        if (expectedBytes > 0 && preview.length() == expectedBytes && isUsable(preview) && copy(preview, file)) {
            if (isUsable(file)) {
                return file;
            }
            file.delete();
        }
        return null;
    }

    /** Marks a file as just used, for the least-recently-used order. */
    static void touch(File file) {
        file.setLastModified(System.currentTimeMillis());
    }

    /** Called after a download: brings the directory back under {@link #MAX_BYTES}, keeping {@code keep}. */
    static void trim(File keep) {
        trim(dir(), MAX_BYTES, keep);
    }

    /**
     * An MP4 as far as can be told cheaply: a file that starts with an ISO-BMFF {@code ftyp} box. An empty file
     * or an HTML error page saved under the MP4's name fails. A download cut short never gets here:
     * {@link UnigifClient#download} writes next to the target and renames only a complete body.
     */
    static boolean isUsable(File file) {
        if (file == null || !file.isFile() || file.length() < 8) {
            return false;
        }
        byte[] header = new byte[8];
        try (InputStream in = new FileInputStream(file)) {
            int read = 0;
            while (read < header.length) {
                int n = in.read(header, read, header.length - read);
                if (n < 0) {
                    return false;
                }
                read += n;
            }
        } catch (IOException e) {
            return false;
        }
        return header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p';
    }

    /** Deletes the least recently modified files in {@code dir} until their total is at most {@code maxBytes}. */
    static void trim(File dir, long maxBytes, File keep) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        long total = 0;
        for (File file : files) {
            total += file.length();
        }
        if (total <= maxBytes) {
            return;
        }
        final long[] modified = new long[files.length];
        Integer[] order = new Integer[files.length];
        for (int i = 0; i < files.length; i++) {
            modified[i] = files[i].lastModified();
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingLong(i -> modified[i]));
        for (Integer i : order) {
            if (total <= maxBytes) {
                break;
            }
            File file = files[i];
            // A ".part" file is a download still being written (a video can take minutes); it is not ours to delete.
            if (file.equals(keep) || file.getName().endsWith(".part")) {
                continue;
            }
            long length = file.length();
            if (file.delete()) {
                total -= length;
            }
        }
    }

    /** Copies through a temporary file, so {@code to} only ever appears complete. */
    private static boolean copy(File from, File to) {
        File part = new File(to.getPath() + ".part");
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(part)) {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
        } catch (IOException e) {
            part.delete();
            return false;
        }
        if (!part.renameTo(to)) {
            part.delete();
            return false;
        }
        return true;
    }
}
