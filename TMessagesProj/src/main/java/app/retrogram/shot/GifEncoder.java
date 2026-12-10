package app.retrogram.shot;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A small animated GIF (GIF89a) writer for Shot and Quote photo over a GIF background. One global palette of up to 256
 * colours is built by median cut from sample frames ({@link #buildPalette}); pixels map to it through a 15-bit lookup
 * table, without dithering, so text stays sharp. The LZW part follows the classic GIFEncoder by Jef Poskanzer and Kevin
 * Weiner. No Android code: frames are ARGB int arrays (alpha is ignored; frames are opaque).
 */
public final class GifEncoder {

    private final OutputStream out;
    private final int width;
    private final int height;
    private int[] palette;
    private int[] lookup;
    private boolean started;
    private final byte[] indexed;

    /** {@code loop} 0 repeats forever. */
    public GifEncoder(OutputStream out, int width, int height, int[] palette, int loop) throws IOException {
        if (width <= 0 || height <= 0 || width > 0xFFFF || height > 0xFFFF) {
            throw new IllegalArgumentException("bad size " + width + "x" + height);
        }
        this.out = out;
        this.width = width;
        this.height = height;
        this.indexed = new byte[width * height];
        setPalette(palette);
        writeHeader(loop);
    }

    private void setPalette(int[] colors) {
        if (colors == null || colors.length == 0) {
            colors = new int[]{0xFF000000, 0xFFFFFFFF};
        }
        palette = new int[256];
        int n = Math.min(256, colors.length);
        System.arraycopy(colors, 0, palette, 0, n);
        for (int i = n; i < 256; i++) {
            palette[i] = colors[n - 1];
        }
        lookup = new int[1 << 15];
        Arrays.fill(lookup, -1);
        paletteSize = n;
    }

    private int paletteSize;

    private void writeHeader(int loop) throws IOException {
        writeString("GIF89a");
        writeShort(width);
        writeShort(height);
        // global colour table, 8 bits colour resolution, 256 entries (size field 7)
        out.write(0x80 | 0x70 | 0x07);
        out.write(0); // background colour index
        out.write(0); // pixel aspect ratio
        for (int i = 0; i < 256; i++) {
            int c = palette[i];
            out.write((c >> 16) & 0xFF);
            out.write((c >> 8) & 0xFF);
            out.write(c & 0xFF);
        }
        // NETSCAPE2.0 loop extension
        out.write(0x21);
        out.write(0xFF);
        out.write(11);
        writeString("NETSCAPE2.0");
        out.write(3);
        out.write(1);
        writeShort(Math.max(0, loop));
        out.write(0);
        started = true;
    }

    /** Adds a frame shown for {@code delayMs} (rounded to 1/100 s, at least 2/100 s as browsers want). */
    public void addFrame(int[] argb, int delayMs) throws IOException {
        if (!started) {
            throw new IllegalStateException("closed");
        }
        if (argb.length < width * height) {
            throw new IllegalArgumentException("frame too small");
        }
        for (int i = 0, n = width * height; i < n; i++) {
            indexed[i] = (byte) map(argb[i]);
        }
        // graphic control extension: no transparency, disposal "do not dispose"
        out.write(0x21);
        out.write(0xF9);
        out.write(4);
        out.write(0x04);
        writeShort(Math.max(2, Math.round(delayMs / 10f)));
        out.write(0);
        out.write(0);
        // image descriptor, no local colour table
        out.write(0x2C);
        writeShort(0);
        writeShort(0);
        writeShort(width);
        writeShort(height);
        out.write(0);
        new Lzw(indexed, 8).encode(out);
    }

    /** Writes the trailer. The stream is not closed. */
    public void finish() throws IOException {
        if (started) {
            out.write(0x3B);
            out.flush();
            started = false;
        }
    }

    private int map(int argb) {
        int key = ((argb >> 9) & 0x7C00) | ((argb >> 6) & 0x03E0) | ((argb >> 3) & 0x001F);
        int index = lookup[key];
        if (index < 0) {
            int r = ((key >> 10) & 0x1F) << 3 | 4;
            int g = ((key >> 5) & 0x1F) << 3 | 4;
            int b = (key & 0x1F) << 3 | 4;
            int best = 0;
            int bestDist = Integer.MAX_VALUE;
            for (int i = 0; i < paletteSize; i++) {
                int c = palette[i];
                int dr = ((c >> 16) & 0xFF) - r;
                int dg = ((c >> 8) & 0xFF) - g;
                int db = (c & 0xFF) - b;
                int dist = 2 * dr * dr + 4 * dg * dg + 3 * db * db;
                if (dist < bestDist) {
                    bestDist = dist;
                    best = i;
                }
            }
            lookup[key] = index = best;
        }
        return index;
    }

    private void writeShort(int v) throws IOException {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
    }

    private void writeString(String s) throws IOException {
        for (int i = 0; i < s.length(); i++) {
            out.write((byte) s.charAt(i));
        }
    }

    // ---- palette ----

    /**
     * Median cut over a 15-bit histogram of the sample frames (each sampled every {@code step} pixels). Returns at most
     * {@code maxColors} opaque colours; fewer when the frames hold fewer distinct colours.
     */
    public static int[] buildPalette(List<int[]> frames, int step, int maxColors) {
        int[] hist = new int[1 << 15];
        // the real colours in each bin, so a picture with few colours keeps them exactly
        long[] sumR = new long[1 << 15];
        long[] sumG = new long[1 << 15];
        long[] sumB = new long[1 << 15];
        step = Math.max(1, step);
        for (int[] frame : frames) {
            if (frame == null) {
                continue;
            }
            for (int i = 0; i < frame.length; i += step) {
                int c = frame[i];
                int bin = ((c >> 9) & 0x7C00) | ((c >> 6) & 0x03E0) | ((c >> 3) & 0x001F);
                hist[bin]++;
                sumR[bin] += (c >> 16) & 0xFF;
                sumG[bin] += (c >> 8) & 0xFF;
                sumB[bin] += c & 0xFF;
            }
        }
        int distinct = 0;
        for (int h : hist) {
            if (h > 0) {
                distinct++;
            }
        }
        if (distinct == 0) {
            return new int[]{0xFF000000};
        }
        int[] bins = new int[distinct];
        int k = 0;
        for (int i = 0; i < hist.length; i++) {
            if (hist[i] > 0) {
                bins[k++] = i;
            }
        }
        List<int[]> boxes = new ArrayList<>(); // each: {from, to} into bins
        boxes.add(new int[]{0, distinct});
        maxColors = Math.max(1, Math.min(256, maxColors));
        while (boxes.size() < maxColors) {
            int pick = -1;
            long pickScore = -1;
            int pickChannel = 0;
            for (int bi = 0; bi < boxes.size(); bi++) {
                int[] box = boxes.get(bi);
                if (box[1] - box[0] < 2) {
                    continue;
                }
                int[] range = ranges(bins, box[0], box[1]);
                int channel = 0;
                int widest = range[0];
                if (range[1] > widest) {
                    widest = range[1];
                    channel = 1;
                }
                if (range[2] > widest) {
                    widest = range[2];
                    channel = 2;
                }
                long count = 0;
                for (int i = box[0]; i < box[1]; i++) {
                    count += hist[bins[i]];
                }
                long score = (long) widest * (long) Math.sqrt(count + 1);
                if (score > pickScore) {
                    pickScore = score;
                    pick = bi;
                    pickChannel = channel;
                }
            }
            if (pick < 0) {
                break;
            }
            int[] box = boxes.remove(pick);
            sortByChannel(bins, box[0], box[1], pickChannel);
            long total = 0;
            for (int i = box[0]; i < box[1]; i++) {
                total += hist[bins[i]];
            }
            long half = 0;
            int split = box[0] + 1;
            for (int i = box[0]; i < box[1] - 1; i++) {
                half += hist[bins[i]];
                if (half * 2 >= total) {
                    split = i + 1;
                    break;
                }
                split = i + 2;
            }
            split = Math.max(box[0] + 1, Math.min(box[1] - 1, split));
            boxes.add(new int[]{box[0], split});
            boxes.add(new int[]{split, box[1]});
        }
        int[] colors = new int[boxes.size()];
        for (int bi = 0; bi < boxes.size(); bi++) {
            int[] box = boxes.get(bi);
            long r = 0;
            long g = 0;
            long b = 0;
            long n = 0;
            for (int i = box[0]; i < box[1]; i++) {
                int bin = bins[i];
                r += sumR[bin];
                g += sumG[bin];
                b += sumB[bin];
                n += hist[bin];
            }
            colors[bi] = 0xFF000000 | (int) ((r + n / 2) / n) << 16 | (int) ((g + n / 2) / n) << 8 | (int) ((b + n / 2) / n);
        }
        return colors;
    }

    private static int[] ranges(int[] bins, int from, int to) {
        int minR = 31, minG = 31, minB = 31, maxR = 0, maxG = 0, maxB = 0;
        for (int i = from; i < to; i++) {
            int bin = bins[i];
            int r = (bin >> 10) & 0x1F;
            int g = (bin >> 5) & 0x1F;
            int b = bin & 0x1F;
            minR = Math.min(minR, r);
            maxR = Math.max(maxR, r);
            minG = Math.min(minG, g);
            maxG = Math.max(maxG, g);
            minB = Math.min(minB, b);
            maxB = Math.max(maxB, b);
        }
        return new int[]{maxR - minR, maxG - minG, maxB - minB};
    }

    private static void sortByChannel(int[] bins, int from, int to, int channel) {
        int shift = channel == 0 ? 10 : channel == 1 ? 5 : 0;
        Integer[] boxed = new Integer[to - from];
        for (int i = from; i < to; i++) {
            boxed[i - from] = bins[i];
        }
        Arrays.sort(boxed, (a, b) -> Integer.compare((a >> shift) & 0x1F, (b >> shift) & 0x1F));
        for (int i = from; i < to; i++) {
            bins[i] = boxed[i - from];
        }
    }

    // ---- LZW (GIFEncoder by Jef Poskanzer / LZWEncoder by Kevin Weiner, restructured) ----

    private static final class Lzw {
        private static final int BITS = 12;
        private static final int HSIZE = 5003;
        private static final int MAX_MAX_CODE = 1 << BITS;
        private static final int[] MASKS = {0x0000, 0x0001, 0x0003, 0x0007, 0x000F, 0x001F, 0x003F, 0x007F, 0x00FF,
                0x01FF, 0x03FF, 0x07FF, 0x0FFF, 0x1FFF, 0x3FFF, 0x7FFF, 0xFFFF};

        private final byte[] pixels;
        private final int initCodeSize;
        private int pos;

        private final int[] htab = new int[HSIZE];
        private final int[] codetab = new int[HSIZE];
        private int nBits;
        private int maxCode;
        private int freeEnt;
        private boolean clearFlag;
        private int initBits;
        private int clearCode;
        private int eofCode;
        private int curAccum;
        private int curBits;
        private int aCount;
        private final byte[] accum = new byte[256];

        Lzw(byte[] pixels, int colorDepth) {
            this.pixels = pixels;
            this.initCodeSize = Math.max(2, colorDepth);
        }

        void encode(OutputStream os) throws IOException {
            os.write(initCodeSize);
            pos = 0;
            compress(initCodeSize + 1, os);
            os.write(0);
        }

        private static int maxCodeFor(int bits) {
            return (1 << bits) - 1;
        }

        private int nextPixel() {
            if (pos >= pixels.length) {
                return -1;
            }
            return pixels[pos++] & 0xFF;
        }

        private void compress(int bits, OutputStream os) throws IOException {
            initBits = bits;
            clearFlag = false;
            nBits = initBits;
            maxCode = maxCodeFor(nBits);
            clearCode = 1 << (bits - 1);
            eofCode = clearCode + 1;
            freeEnt = clearCode + 2;
            aCount = 0;
            curAccum = 0;
            curBits = 0;

            int ent = nextPixel();
            int hshift = 0;
            for (int fcode = HSIZE; fcode < 65536; fcode *= 2) {
                ++hshift;
            }
            hshift = 8 - hshift;
            Arrays.fill(htab, -1);
            output(clearCode, os);

            int c;
            outer:
            while ((c = nextPixel()) != -1) {
                int fcode = (c << BITS) + ent;
                int i = (c << hshift) ^ ent;
                if (htab[i] == fcode) {
                    ent = codetab[i];
                    continue;
                } else if (htab[i] >= 0) {
                    int disp = HSIZE - i;
                    if (i == 0) {
                        disp = 1;
                    }
                    do {
                        if ((i -= disp) < 0) {
                            i += HSIZE;
                        }
                        if (htab[i] == fcode) {
                            ent = codetab[i];
                            continue outer;
                        }
                    } while (htab[i] >= 0);
                }
                output(ent, os);
                ent = c;
                if (freeEnt < MAX_MAX_CODE) {
                    codetab[i] = freeEnt++;
                    htab[i] = fcode;
                } else {
                    Arrays.fill(htab, -1);
                    freeEnt = clearCode + 2;
                    clearFlag = true;
                    output(clearCode, os);
                }
            }
            if (ent >= 0) {
                output(ent, os);
            }
            output(eofCode, os);
        }

        private void charOut(byte c, OutputStream os) throws IOException {
            accum[aCount++] = c;
            if (aCount >= 254) {
                flushChar(os);
            }
        }

        private void flushChar(OutputStream os) throws IOException {
            if (aCount > 0) {
                os.write(aCount);
                os.write(accum, 0, aCount);
                aCount = 0;
            }
        }

        private void output(int code, OutputStream os) throws IOException {
            curAccum &= MASKS[curBits];
            if (curBits > 0) {
                curAccum |= (code << curBits);
            } else {
                curAccum = code;
            }
            curBits += nBits;
            while (curBits >= 8) {
                charOut((byte) (curAccum & 0xFF), os);
                curAccum >>= 8;
                curBits -= 8;
            }
            if (freeEnt > maxCode || clearFlag) {
                if (clearFlag) {
                    nBits = initBits;
                    maxCode = maxCodeFor(nBits);
                    clearFlag = false;
                } else {
                    ++nBits;
                    if (nBits == BITS) {
                        maxCode = MAX_MAX_CODE;
                    } else {
                        maxCode = maxCodeFor(nBits);
                    }
                }
            }
            if (code == eofCode) {
                while (curBits > 0) {
                    charOut((byte) (curAccum & 0xFF), os);
                    curAccum >>= 8;
                    curBits -= 8;
                }
                flushChar(os);
            }
        }
    }
}
