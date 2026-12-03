package app.retrogram.unigif;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class UnigifMediaCacheTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private File write(String name, byte[] bytes, long modified) throws IOException {
        File file = new File(folder.getRoot(), name);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
        }
        assertTrue(file.setLastModified(modified));
        return file;
    }

    /** The start of an MP4 that ffmpeg writes: a box size, then "ftyp". */
    private static byte[] mp4(int length) {
        byte[] bytes = new byte[length];
        bytes[3] = 0x20;
        byte[] ftyp = "ftypisom".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(ftyp, 0, bytes, 4, ftyp.length);
        return bytes;
    }

    @Test
    public void mp4IsUsable() throws IOException {
        assertTrue(UnigifMediaCache.isUsable(write("a.mp4", mp4(1000), 1000)));
    }

    @Test
    public void missingEmptyAndShortFilesAreNotUsable() throws IOException {
        assertFalse(UnigifMediaCache.isUsable(null));
        assertFalse(UnigifMediaCache.isUsable(new File(folder.getRoot(), "missing.mp4")));
        assertFalse(UnigifMediaCache.isUsable(write("empty.mp4", new byte[0], 1000)));
        assertFalse(UnigifMediaCache.isUsable(write("short.mp4", new byte[]{0, 0, 0, 0x20, 'f', 't'}, 1000)));
        assertFalse(UnigifMediaCache.isUsable(folder.getRoot()));
    }

    @Test
    public void errorPageIsNotUsable() throws IOException {
        byte[] html = "<!doctype html><html><body>502 Bad Gateway</body></html>".getBytes(StandardCharsets.US_ASCII);
        assertFalse(UnigifMediaCache.isUsable(write("page.mp4", html, 1000)));
    }

    @Test
    public void trimDeletesLeastRecentlyUsedFirst() throws IOException {
        File oldest = write("1.mp4", mp4(100), 1_000_000);
        File middle = write("2.mp4", mp4(100), 2_000_000);
        File newest = write("3.mp4", mp4(100), 3_000_000);
        UnigifMediaCache.trim(folder.getRoot(), 200, null);
        assertFalse(oldest.exists());
        assertTrue(middle.exists());
        assertTrue(newest.exists());
    }

    @Test
    public void trimKeepsTheFileJustDownloaded() throws IOException {
        File kept = write("1.mp4", mp4(100), 1_000_000);
        File other = write("2.mp4", mp4(100), 2_000_000);
        UnigifMediaCache.trim(folder.getRoot(), 150, kept);
        assertTrue(kept.exists());
        assertFalse(other.exists());
    }

    @Test
    public void trimLeavesDownloadsInProgress() throws IOException {
        File partial = write("1.mp4.part", mp4(100), 1_000_000);
        File done = write("2.mp4", mp4(100), 2_000_000);
        UnigifMediaCache.trim(folder.getRoot(), 150, null);
        assertTrue(partial.exists());
        assertFalse(done.exists());
    }

    @Test
    public void trimUnderTheLimitDeletesNothing() throws IOException {
        File a = write("1.mp4", mp4(100), 1_000_000);
        File b = write("2.mp4", mp4(100), 2_000_000);
        UnigifMediaCache.trim(folder.getRoot(), 200, null);
        assertTrue(a.exists());
        assertTrue(b.exists());
    }
}
