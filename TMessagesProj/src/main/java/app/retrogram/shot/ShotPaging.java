package app.retrogram.shot;

import java.util.ArrayList;
import java.util.List;

/** The arithmetic of Shot and Quote photo, without Android: pages, message runs and the size budget. */
public final class ShotPaging {

    /** The "messages per page" choices; 0 puts every message on one image. */
    public static final int[] PER_PAGE_CHOICES = {0, 1, 2, 3, 5, 10, 15, 20, 30, 50};

    /** Two messages this close (seconds) from the same sender on the same day are drawn as one run, like in the chat. */
    public static final int RUN_SECONDS = 5 * 60;

    /** Largest bitmap drawn for one page, in pixels (ARGB: 4 bytes each). Bigger pages are drawn at a smaller scale. */
    public static final long MAX_PAGE_PIXELS = 12_000_000L;

    private ShotPaging() {
    }

    /**
     * Splits units into pages of at most {@code perPage} messages. A unit is something that is never cut in two (an album
     * counts its photos); {@code sizes[i]} is how many messages unit i holds. A unit bigger than {@code perPage} gets a page
     * of its own. {@code perPage <= 0} gives one page. Returns {first unit, end unit (exclusive)} pairs.
     */
    public static List<int[]> pages(int[] sizes, int perPage) {
        List<int[]> out = new ArrayList<>();
        if (sizes == null || sizes.length == 0) {
            return out;
        }
        if (perPage <= 0) {
            out.add(new int[]{0, sizes.length});
            return out;
        }
        int start = 0;
        int count = 0;
        for (int i = 0; i < sizes.length; i++) {
            int size = Math.max(1, sizes[i]);
            if (count > 0 && count + size > perPage) {
                out.add(new int[]{start, i});
                start = i;
                count = 0;
            }
            count += size;
        }
        out.add(new int[]{start, sizes.length});
        return out;
    }

    /** Whether two messages are one run (the second hangs on the first: no repeated name, one avatar). */
    public static boolean sameRun(long senderA, int dateA, long senderB, int dateB, boolean sameDay) {
        return senderA == senderB && sameDay && Math.abs(dateB - dateA) <= RUN_SECONDS;
    }

    /**
     * The scale to draw a page of {@code width} x {@code height} (at scale 1) with, at most {@code wanted}, so the bitmap
     * stays within {@code maxPixels}. Never below 0.25.
     */
    public static float fitScale(int width, int height, float wanted, long maxPixels) {
        if (width <= 0 || height <= 0) {
            return wanted;
        }
        double pixels = (double) width * height * wanted * wanted;
        if (pixels <= maxPixels) {
            return wanted;
        }
        float fit = (float) Math.sqrt(maxPixels / ((double) width * height));
        return Math.max(0.25f, Math.min(wanted, fit));
    }

    /** "Page 2 of 5" numbers clamped to the page count; for an empty list {0, 0}. */
    public static int[] pageNumber(int index, int count) {
        if (count <= 0) {
            return new int[]{0, 0};
        }
        return new int[]{Math.max(0, Math.min(count - 1, index)) + 1, count};
    }
}
