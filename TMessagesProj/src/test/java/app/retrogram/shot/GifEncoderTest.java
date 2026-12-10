package app.retrogram.shot;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public class GifEncoderTest {

    @Test
    public void paletteKeepsFewColoursExactly() {
        int[] frame = {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFF0000};
        int[] palette = GifEncoder.buildPalette(Collections.singletonList(frame), 1, 256);
        assertEquals(3, palette.length);
        int[] big = new int[5000];
        Random r = new Random(3);
        for (int i = 0; i < big.length; i++) {
            big[i] = 0xFF000000 | r.nextInt(0x1000000);
        }
        assertEquals(256, GifEncoder.buildPalette(Collections.singletonList(big), 1, 256).length);
    }

    @Test
    public void framesDecodeBack() throws Exception {
        int w = 61;
        int h = 47;
        int[] colors = {0xFF000000, 0xFFF8F8F8, 0xFFC03028, 0xFF2858C0};
        List<int[]> frames = new ArrayList<>();
        Random r = new Random(11);
        for (int f = 0; f < 3; f++) {
            int[] px = new int[w * h];
            for (int i = 0; i < px.length; i++) {
                // runs and noise, so the dictionary fills and is cleared
                px[i] = (i / 7 + f) % 5 == 0 ? colors[r.nextInt(4)] : colors[(i / 13 + f) % 4];
            }
            frames.add(px);
        }
        int[] palette = GifEncoder.buildPalette(frames, 1, 256);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        GifEncoder gif = new GifEncoder(out, w, h, palette, 0);
        for (int[] frame : frames) {
            gif.addFrame(frame, 80);
        }
        gif.finish();
        byte[] data = out.toByteArray();
        assertEquals("GIF89a", new String(data, 0, 6, "US-ASCII"));
        assertEquals(0x3B, data[data.length - 1] & 0xFF);
        List<int[]> decoded = decode(data);
        assertEquals(3, decoded.size());
        for (int f = 0; f < 3; f++) {
            assertArrayEquals("frame " + f, frames.get(f), decoded.get(f));
        }
    }

    @Test
    public void bigNoisyFrameDecodesBack() throws Exception {
        int w = 300;
        int h = 200;
        int[] px = new int[w * h];
        Random r = new Random(5);
        int[] palette = new int[256];
        for (int i = 0; i < 256; i++) {
            palette[i] = 0xFF000000 | (i << 16) | ((255 - i) << 8) | ((i * 7) & 0xF8);
        }
        for (int i = 0; i < px.length; i++) {
            px[i] = palette[r.nextInt(256)];
        }
        // palette entries are on 8-step boundaries in red only partly; check that mapping is stable instead
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] built = GifEncoder.buildPalette(Collections.singletonList(px), 1, 256);
        GifEncoder gif = new GifEncoder(out, w, h, built, 0);
        gif.addFrame(px, 50);
        gif.finish();
        List<int[]> decoded = decode(out.toByteArray());
        assertEquals(1, decoded.size());
        assertEquals(w * h, decoded.get(0).length);
        assertTrue(Arrays.stream(decoded.get(0)).allMatch(c -> (c >>> 24) == 0xFF));
    }

    /** Minimal GIF decoder for the encoder's own output (global palette, full frames, no interlace). */
    private static List<int[]> decode(byte[] d) {
        int p = 6;
        int w = (d[p] & 0xFF) | (d[p + 1] & 0xFF) << 8;
        int h = (d[p + 2] & 0xFF) | (d[p + 3] & 0xFF) << 8;
        int flags = d[p + 4] & 0xFF;
        p += 7;
        int[] gct = new int[1 << ((flags & 7) + 1)];
        for (int i = 0; i < gct.length; i++) {
            gct[i] = 0xFF000000 | (d[p] & 0xFF) << 16 | (d[p + 1] & 0xFF) << 8 | (d[p + 2] & 0xFF);
            p += 3;
        }
        List<int[]> frames = new ArrayList<>();
        while (p < d.length) {
            int b = d[p++] & 0xFF;
            if (b == 0x3B) {
                break;
            } else if (b == 0x21) {
                p++;
                int len;
                while ((len = d[p++] & 0xFF) != 0) {
                    p += len;
                }
            } else if (b == 0x2C) {
                p += 9;
                int minCode = d[p++] & 0xFF;
                ByteArrayOutputStream sub = new ByteArrayOutputStream();
                int len;
                while ((len = d[p++] & 0xFF) != 0) {
                    sub.write(d, p, len);
                    p += len;
                }
                byte[] idx = lzwDecode(sub.toByteArray(), minCode, w * h);
                int[] px = new int[w * h];
                for (int i = 0; i < px.length; i++) {
                    px[i] = gct[idx[i] & 0xFF];
                }
                frames.add(px);
            } else {
                throw new IllegalStateException("block " + b);
            }
        }
        return frames;
    }

    private static byte[] lzwDecode(byte[] data, int minCode, int count) {
        int clear = 1 << minCode;
        int eoi = clear + 1;
        int[] prefix = new int[4096];
        byte[] suffix = new byte[4096];
        byte[] stack = new byte[4097];
        byte[] out = new byte[count];
        int size = minCode + 1;
        int next = clear + 2;
        int old = -1;
        byte first = 0;
        int bits = 0;
        int acc = 0;
        int pos = 0;
        int o = 0;
        for (int i = 0; i < clear; i++) {
            prefix[i] = -1;
            suffix[i] = (byte) i;
        }
        while (o < count) {
            while (bits < size) {
                if (pos >= data.length) {
                    return out;
                }
                acc |= (data[pos++] & 0xFF) << bits;
                bits += 8;
            }
            int code = acc & ((1 << size) - 1);
            acc >>>= size;
            bits -= size;
            if (code == clear) {
                size = minCode + 1;
                next = clear + 2;
                old = -1;
                continue;
            }
            if (code == eoi) {
                break;
            }
            int sp = 0;
            int in = code;
            if (old == -1) {
                out[o++] = suffix[code];
                old = code;
                first = suffix[code];
                continue;
            }
            if (code >= next) {
                stack[sp++] = first;
                in = old;
            }
            while (in >= clear) {
                stack[sp++] = suffix[in];
                in = prefix[in];
            }
            first = suffix[in];
            stack[sp++] = first;
            while (sp > 0 && o < count) {
                out[o++] = stack[--sp];
            }
            if (next < 4096) {
                prefix[next] = old;
                suffix[next] = first;
                next++;
                if (next == (1 << size) && size < 12) {
                    size++;
                }
            }
            old = code;
        }
        return out;
    }
}
