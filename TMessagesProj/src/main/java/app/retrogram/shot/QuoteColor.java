package app.retrogram.shot;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;

/**
 * Colours in the format of the Quotly bot (LyoSU/quote-bot, its renderer LyoSU/quote-api), with no Android code so
 * the unit tests run on the JVM. Colours are ARGB ints.
 *
 * <p>A background is one token:
 * <ul>
 *     <li>{@code #cbafff}, {@code cbafff}, {@code #abc}, {@code #rrggbbaa}, {@code rgb(1,2,3)}, {@code rgba(1,2,3,0.5)}
 *     or a CSS colour name: a solid colour;</li>
 *     <li>{@code red/#0000ff}: a two-colour gradient (either side may be {@code random});</li>
 *     <li>{@code //#292232}: an automatic gradient made from one colour (35% lighter to 15% darker), the bot's default;</li>
 *     <li>{@code random}: a gradient of two random colours; {@code transparent}: no background.</li>
 * </ul>
 * Anything else is not a colour ({@link #parse} returns null), so a typo never silently turns black.
 */
public final class QuoteColor {

    /** The renderer's default background (quote-bot {@code DEFAULT_BACKGROUND}). */
    public static final String DEFAULT_SPEC = "//#292232";

    public static final int KIND_TRANSPARENT = 0;
    public static final int KIND_SOLID = 1;
    public static final int KIND_AUTO_GRADIENT = 2;
    public static final int KIND_GRADIENT = 3;
    public static final int KIND_RANDOM = 4;

    /** Stands for "pick a random colour when drawing" in {@link Spec#from} / {@link Spec#to}. */
    public static final int RANDOM = 0x00ABCDEF;

    /** A parsed background token. For {@link #KIND_SOLID} and {@link #KIND_AUTO_GRADIENT} only {@link #from} is used. */
    public static final class Spec {
        public final int kind;
        public final int from;
        public final int to;
        public final boolean randomFrom;
        public final boolean randomTo;

        Spec(int kind, int from, int to, boolean randomFrom, boolean randomTo) {
            this.kind = kind;
            this.from = from;
            this.to = to;
            this.randomFrom = randomFrom;
            this.randomTo = randomTo;
        }

        public boolean isTransparent() {
            return kind == KIND_TRANSPARENT;
        }

        /** Whether drawing it again can give other colours. */
        public boolean isRandom() {
            return kind == KIND_RANDOM || randomFrom || randomTo;
        }
    }

    private static final Pattern HEX_RE = Pattern.compile("^#?([0-9a-f]{3}|[0-9a-f]{6}|[0-9a-f]{8})$");
    private static final Pattern RGB_RE = Pattern.compile("^rgba?\\((\\d{1,3}),(\\d{1,3}),(\\d{1,3})(,(0|1|0?\\.\\d+))?\\)$");

    // The 148 CSS named colours, as in quote-bot's color.ts (lowercase name → RGB).
    private static final Map<String, Integer> CSS = new HashMap<>();

    static {
        String table = "aliceblue f0f8ff antiquewhite faebd7 aqua 00ffff aquamarine 7fffd4 azure f0ffff beige f5f5dc bisque ffe4c4 "
                + "black 000000 blanchedalmond ffebcd blue 0000ff blueviolet 8a2be2 brown a52a2a burlywood deb887 cadetblue 5f9ea0 "
                + "chartreuse 7fff00 chocolate d2691e coral ff7f50 cornflowerblue 6495ed cornsilk fff8dc crimson dc143c cyan 00ffff "
                + "darkblue 00008b darkcyan 008b8b darkgoldenrod b8860b darkgray a9a9a9 darkgreen 006400 darkgrey a9a9a9 darkkhaki bdb76b "
                + "darkmagenta 8b008b darkolivegreen 556b2f darkorange ff8c00 darkorchid 9932cc darkred 8b0000 darksalmon e9967a "
                + "darkseagreen 8fbc8f darkslateblue 483d8b darkslategray 2f4f4f darkslategrey 2f4f4f darkturquoise 00ced1 "
                + "darkviolet 9400d3 deeppink ff1493 deepskyblue 00bfff dimgray 696969 dimgrey 696969 dodgerblue 1e90ff "
                + "firebrick b22222 floralwhite fffaf0 forestgreen 228b22 fuchsia ff00ff gainsboro dcdcdc ghostwhite f8f8ff gold ffd700 "
                + "goldenrod daa520 gray 808080 green 008000 greenyellow adff2f grey 808080 honeydew f0fff0 hotpink ff69b4 "
                + "indianred cd5c5c indigo 4b0082 ivory fffff0 khaki f0e68c lavender e6e6fa lavenderblush fff0f5 lawngreen 7cfc00 "
                + "lemonchiffon fffacd lightblue add8e6 lightcoral f08080 lightcyan e0ffff lightgoldenrodyellow fafad2 lightgray d3d3d3 "
                + "lightgreen 90ee90 lightgrey d3d3d3 lightpink ffb6c1 lightsalmon ffa07a lightseagreen 20b2aa lightskyblue 87cefa "
                + "lightslategray 778899 lightslategrey 778899 lightsteelblue b0c4de lightyellow ffffe0 lime 00ff00 limegreen 32cd32 "
                + "linen faf0e6 magenta ff00ff maroon 800000 mediumaquamarine 66cdaa mediumblue 0000cd mediumorchid ba55d3 "
                + "mediumpurple 9370db mediumseagreen 3cb371 mediumslateblue 7b68ee mediumspringgreen 00fa9a mediumturquoise 48d1cc "
                + "mediumvioletred c71585 midnightblue 191970 mintcream f5fffa mistyrose ffe4e1 moccasin ffe4b5 navajowhite ffdead "
                + "navy 000080 oldlace fdf5e6 olive 808000 olivedrab 6b8e23 orange ffa500 orangered ff4500 orchid da70d6 "
                + "palegoldenrod eee8aa palegreen 98fb98 paleturquoise afeeee palevioletred db7093 papayawhip ffefd5 peachpuff ffdab9 "
                + "peru cd853f pink ffc0cb plum dda0dd powderblue b0e0e6 purple 800080 rebeccapurple 663399 red ff0000 "
                + "rosybrown bc8f8f royalblue 4169e1 saddlebrown 8b4513 salmon fa8072 sandybrown f4a460 seagreen 2e8b57 seashell fff5ee "
                + "sienna a0522d silver c0c0c0 skyblue 87ceeb slateblue 6a5acd slategray 708090 slategrey 708090 snow fffafa "
                + "springgreen 00ff7f steelblue 4682b4 tan d2b48c teal 008080 thistle d8bfd8 tomato ff6347 turquoise 40e0d0 "
                + "violet ee82ee wheat f5deb3 white ffffff whitesmoke f5f5f5 yellow ffff00 yellowgreen 9acd32";
        String[] parts = table.split(" ");
        for (int i = 0; i + 1 < parts.length; i += 2) {
            CSS.put(parts[i], 0xFF000000 | Integer.parseInt(parts[i + 1], 16));
        }
    }

    private QuoteColor() {
    }

    // ---- parsing ----

    /** One colour token → ARGB, or null when it is not a colour. Does not accept {@code random}. */
    public static Integer parseOne(String token) {
        if (token == null) {
            return null;
        }
        String t = token.trim().toLowerCase(Locale.ROOT).replace(" ", "");
        if (t.isEmpty()) {
            return null;
        }
        if (HEX_RE.matcher(t).matches()) {
            String h = t.startsWith("#") ? t.substring(1) : t;
            if (h.length() == 3) {
                h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
            }
            if (h.length() == 6) {
                return 0xFF000000 | Integer.parseInt(h, 16);
            }
            int rgb = Integer.parseInt(h.substring(0, 6), 16);
            int a = Integer.parseInt(h.substring(6, 8), 16);
            return (a << 24) | rgb;
        }
        java.util.regex.Matcher m = RGB_RE.matcher(t);
        if (m.matches()) {
            int r = Integer.parseInt(m.group(1));
            int g = Integer.parseInt(m.group(2));
            int b = Integer.parseInt(m.group(3));
            if (r > 255 || g > 255 || b > 255) {
                return null;
            }
            int a = 255;
            if (m.group(5) != null) {
                a = Math.round(Float.parseFloat(m.group(5)) * 255f);
            }
            return (a << 24) | (r << 16) | (g << 8) | b;
        }
        return CSS.get(t);
    }

    /** A background token → spec, or null when it is not a colour (see the class comment). */
    public static Spec parse(String token) {
        if (token == null) {
            return null;
        }
        String t = token.trim();
        String lower = t.toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) {
            return null;
        }
        if (lower.equals("transparent")) {
            return new Spec(KIND_TRANSPARENT, 0, 0, false, false);
        }
        if (lower.equals("random")) {
            return new Spec(KIND_RANDOM, RANDOM, RANDOM, true, true);
        }
        if (lower.startsWith("//")) {
            String base = lower.substring(2);
            if (base.equals("random")) {
                return new Spec(KIND_AUTO_GRADIENT, RANDOM, RANDOM, true, false);
            }
            Integer c = parseOne(base);
            return c == null ? null : new Spec(KIND_AUTO_GRADIENT, c, c, false, false);
        }
        int slash = lower.indexOf('/');
        if (slash >= 0) {
            String a = lower.substring(0, slash);
            String b = lower.substring(slash + 1);
            if (b.indexOf('/') >= 0) {
                return null;
            }
            boolean ra = a.trim().equals("random");
            boolean rb = b.trim().equals("random");
            Integer ca = ra ? Integer.valueOf(RANDOM) : parseOne(a);
            Integer cb = rb ? Integer.valueOf(RANDOM) : parseOne(b);
            if (ca == null || cb == null) {
                return null;
            }
            return new Spec(KIND_GRADIENT, ca, cb, ra, rb);
        }
        Integer c = parseOne(lower);
        return c == null ? null : new Spec(KIND_SOLID, c, c, false, false);
    }

    /** {@link #parse}, falling back to the bot's default for an empty or broken token. */
    public static Spec parseOrDefault(String token) {
        Spec spec = parse(token);
        return spec != null ? spec : parse(DEFAULT_SPEC);
    }

    /** Whether the token is a valid background. */
    public static boolean isValid(String token) {
        return parse(token) != null;
    }

    /**
     * The two bubble / background colours of a spec (quote-api {@code parseBackgroundColor}): top-left and bottom-right
     * of the gradient. Both are 0 (transparent) for {@link #KIND_TRANSPARENT}.
     */
    public static int[] resolve(Spec spec, Random random) {
        if (spec == null) {
            spec = parse(DEFAULT_SPEC);
        }
        switch (spec.kind) {
            case KIND_TRANSPARENT:
                return new int[]{0, 0};
            case KIND_SOLID:
                return new int[]{spec.from, spec.from};
            case KIND_AUTO_GRADIENT: {
                int base = spec.randomFrom ? randomColor(random) : spec.from;
                return new int[]{luminance(base, 0.35f), luminance(base, -0.15f)};
            }
            case KIND_GRADIENT:
                return new int[]{spec.randomFrom ? randomColor(random) : spec.from, spec.randomTo ? randomColor(random) : spec.to};
            case KIND_RANDOM:
            default:
                return new int[]{randomColor(random), randomColor(random)};
        }
    }

    public static int randomColor(Random random) {
        return 0xFF000000 | random.nextInt(0x1000000);
    }

    /** "#rrggbb" (or "#rrggbbaa" when not opaque), for showing a colour in the settings. */
    public static String toHex(int color) {
        int a = color >>> 24;
        if (a == 255) {
            return String.format(Locale.ROOT, "#%06x", color & 0xFFFFFF);
        }
        return String.format(Locale.ROOT, "#%06x%02x", color & 0xFFFFFF, a);
    }

    // ---- colour maths (quote-api color.js) ----

    public static int red(int c) {
        return (c >> 16) & 0xFF;
    }

    public static int green(int c) {
        return (c >> 8) & 0xFF;
    }

    public static int blue(int c) {
        return c & 0xFF;
    }

    public static int rgb(int r, int g, int b) {
        return 0xFF000000 | (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }

    /** quote-api {@code colorLuminance}: every channel moved by {@code lum} of itself (0.35 = 35% lighter). Keeps alpha. */
    public static int luminance(int color, float lum) {
        int r = Math.round(Math.min(Math.max(0, red(color) + red(color) * lum), 255));
        int g = Math.round(Math.min(Math.max(0, green(color) + green(color) * lum), 255));
        int b = Math.round(Math.min(Math.max(0, blue(color) + blue(color) * lum), 255));
        return (color & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    /** quote-api {@code lightOrDark}: the HSP brightness above the middle. */
    public static boolean isLight(int color) {
        double r = red(color);
        double g = green(color);
        double b = blue(color);
        double hsp = Math.sqrt(0.299 * r * r + 0.587 * g * g + 0.114 * b * b);
        return hsp > 127.5;
    }

    /** {h 0..360, s 0..1, l 0..1}. */
    public static float[] toHsl(int color) {
        float r = red(color) / 255f;
        float g = green(color) / 255f;
        float b = blue(color) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2f;
        if (max == min) {
            return new float[]{0, 0, l};
        }
        float d = max - min;
        float s = l > 0.5f ? d / (2 - max - min) : d / (max + min);
        float h;
        if (max == r) {
            h = ((g - b) / d + (g < b ? 6 : 0)) / 6f;
        } else if (max == g) {
            h = ((b - r) / d + 2) / 6f;
        } else {
            h = ((r - g) / d + 4) / 6f;
        }
        return new float[]{h * 360f, s, l};
    }

    public static int fromHsl(float h, float s, float l) {
        float hh = (((h % 360f) + 360f) % 360f) / 360f;
        float r;
        float g;
        float b;
        if (s == 0) {
            r = g = b = l;
        } else {
            float q = l < 0.5f ? l * (1 + s) : l + s - l * s;
            float p = 2 * l - q;
            r = hue2rgb(p, q, hh + 1f / 3f);
            g = hue2rgb(p, q, hh);
            b = hue2rgb(p, q, hh - 1f / 3f);
        }
        return rgb(Math.round(r * 255), Math.round(g * 255), Math.round(b * 255));
    }

    private static float hue2rgb(float p, float q, float t) {
        if (t < 0) {
            t += 1;
        }
        if (t > 1) {
            t -= 1;
        }
        if (t < 1f / 6f) {
            return p + (q - p) * 6 * t;
        }
        if (t < 1f / 2f) {
            return q;
        }
        if (t < 2f / 3f) {
            return p + (q - p) * (2f / 3f - t) * 6;
        }
        return p;
    }

    /** WCAG relative luminance. */
    public static double relativeLuminance(int color) {
        return 0.2126 * lin(red(color)) + 0.7152 * lin(green(color)) + 0.0722 * lin(blue(color));
    }

    private static double lin(int c) {
        double v = c / 255.0;
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    public static double contrastRatio(int a, int b) {
        double x = relativeLuminance(a);
        double y = relativeLuminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    /**
     * quote-api {@code ensureContrast}: {@code fg} as is when it reads on every background, otherwise the same hue pushed
     * away from the backgrounds (darker on light, lighter on dark) just far enough to reach {@code min}.
     */
    public static int ensureContrast(int fg, int[] backgrounds, double min) {
        if (backgrounds == null || backgrounds.length == 0) {
            return fg;
        }
        if (worstContrast(fg, backgrounds) >= min) {
            return fg;
        }
        double bgLum = 0;
        for (int b : backgrounds) {
            bgLum += relativeLuminance(b);
        }
        bgLum /= backgrounds.length;
        int dir = bgLum > 0.35 ? -1 : 1;
        float[] hsl = toHsl(fg);
        float l = hsl[2];
        int best = fg;
        for (int i = 0; i < 50; i++) {
            l = Math.min(1, Math.max(0, l + dir * 0.02f));
            best = fromHsl(hsl[0], hsl[1], l);
            if (worstContrast(best, backgrounds) >= min || l <= 0 || l >= 1) {
                break;
            }
        }
        return best;
    }

    private static double worstContrast(int c, int[] backgrounds) {
        double worst = Double.MAX_VALUE;
        for (int b : backgrounds) {
            worst = Math.min(worst, contrastRatio(c, b));
        }
        return worst;
    }

    /** {@code a} over {@code b} with {@code alpha} of {@code a}, as a solid colour. */
    public static int mix(int a, int b, float alpha) {
        if (alpha >= 1f) {
            return a;
        }
        return rgb(Math.round(red(a) * alpha + red(b) * (1 - alpha)),
                Math.round(green(a) * alpha + green(b) * (1 - alpha)),
                Math.round(blue(a) * alpha + blue(b) * (1 - alpha)));
    }

    public static int withAlpha(int color, float alpha) {
        int a = Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f);
        return (a << 24) | (color & 0xFFFFFF);
    }

    // ---- Telegram colours used by the renderer ----

    /** Name colours by {@code peer id % 7} (quote-api constants.js), for a light and a dark bubble. */
    public static final int[] NAME_COLORS_LIGHT = {0xFFFC5C51, 0xFFFA790F, 0xFF895DD5, 0xFF0FB297, 0xFF0FC9D6, 0xFF3CA5EC, 0xFFD54FAF};
    public static final int[] NAME_COLORS_DARK = {0xFFFF8E86, 0xFFFFA357, 0xFFB18FFF, 0xFF4DD6BF, 0xFF45E8D1, 0xFF7AC9FF, 0xFFFF7FD5};

    /** Letter avatar gradients by {@code peer id % 7}: top, bottom. */
    public static final int[][] AVATAR_COLORS = {
            {0xFFFF885E, 0xFFFF516A}, {0xFFFFCD6A, 0xFFFFA85C}, {0xFFE0A2F3, 0xFFD669ED},
            {0xFFA0DE7E, 0xFF54CB68}, {0xFF53EDD6, 0xFF28C9B7}, {0xFF72D5FD, 0xFF2A9EF1}, {0xFFFFA8A8, 0xFFFF719A}};

    // Telegram profile accent colours 0-20 (quote-api accent-colors.js): name colour, then the stripe colours.
    private static final int[][] ACCENT_LIGHT = {
            {0xFFcc5049}, {0xFFd67722}, {0xFF955cdb}, {0xFF40a920}, {0xFF309eba}, {0xFF368ad1}, {0xFFc7508b},
            {0xFFe15052, 0xFFf9ae63}, {0xFFe0802b, 0xFFfac534}, {0xFFa05ff3, 0xFFf48fff},
            {0xFF27a910, 0xFFa7dc57}, {0xFF27acce, 0xFF82e8d6}, {0xFF3391d4, 0xFF7dd3f0}, {0xFFdd4371, 0xFFffbe9f},
            {0xFF247bed, 0xFFf04856, 0xFFffffff}, {0xFFd67722, 0xFF1ea011, 0xFFffffff}, {0xFF179e42, 0xFFe84a3f, 0xFFffffff},
            {0xFF2894af, 0xFF6fc456, 0xFFffffff}, {0xFF0c9ab3, 0xFFffad95, 0xFFffe6b5}, {0xFF7757d6, 0xFFf79610, 0xFFffde8e},
            {0xFF1585cf, 0xFFf2ab1d, 0xFFffffff}};
    private static final int[][] ACCENT_DARK = {
            {0xFFff8e86}, {0xFFffa357}, {0xFFb18fff}, {0xFF4dd6bf}, {0xFF45e8d1}, {0xFF7ac9ff}, {0xFFff7fd5},
            {0xFFff9380, 0xFF992f37}, {0xFFecb04e, 0xFFc35714}, {0xFFc697ff, 0xFF5e31c8},
            {0xFFa7eb6e, 0xFF167e2d}, {0xFF40d8d0, 0xFF045c7f}, {0xFF52bfff, 0xFF0b5494}, {0xFFff86a6, 0xFF8e366e},
            {0xFF3fa2fe, 0xFFe5424f, 0xFFffffff}, {0xFFff905e, 0xFF32a527, 0xFFffffff}, {0xFF66d364, 0xFFd5444f, 0xFFffffff},
            {0xFF22bce2, 0xFF3da240, 0xFFffffff}, {0xFF22bce2, 0xFFff9778, 0xFFffda6b}, {0xFF9791ff, 0xFFf2731d, 0xFFffdb59},
            {0xFF3da6eb, 0xFFeea51d, 0xFFffffff}};

    /**
     * The colours of accent id 0-20 for a light or dark bubble: the name colour first, then the stripe colours. A white
     * stripe vanishes on a light bubble, so it is dropped there. Null for an unknown id.
     */
    public static int[] accent(int id, boolean lightBubble) {
        if (id < 0 || id >= ACCENT_LIGHT.length) {
            return null;
        }
        int[] set = (lightBubble ? ACCENT_LIGHT : ACCENT_DARK)[id];
        if (!lightBubble) {
            return set.clone();
        }
        int n = 0;
        int[] out = new int[set.length];
        for (int i = 0; i < set.length; i++) {
            if (i == 0 || relativeLuminance(set[i]) < 0.9) {
                out[n++] = set[i];
            }
        }
        int[] trimmed = new int[n];
        System.arraycopy(out, 0, trimmed, 0, n);
        return trimmed;
    }

    /** Telegram's colour index of a peer id (bare id modulo 7). */
    public static int colorIndex(long peerId) {
        long n = Math.abs(peerId);
        return (int) (n % 7);
    }

    // ---- "Auto" backdrop (quote-api generate.js backdropPalette, mesh variant) ----

    /** Colours of the soft backdrop behind an image quote: base, edge, three blobs. */
    public static final class Backdrop {
        public final boolean dark;
        public final int base;
        public final int edge;
        public final int[] blobs;

        Backdrop(boolean dark, int base, int edge, int[] blobs) {
            this.dark = dark;
            this.base = base;
            this.edge = edge;
            this.blobs = blobs;
        }
    }

    /**
     * Only analogous hues (±14°), edges in a deeper shade of the same hue, dark bubbles on a deep tinted dark and light
     * bubbles on a pastel; near-grey bubbles fall back to blue.
     */
    public static Backdrop backdrop(int colorOne, int colorTwo) {
        boolean dark = !isLight(colorOne);
        float[] hsl = toHsl(colorOne);
        float h = hsl[0];
        float s = hsl[1];
        if (s < 0.1f) {
            h = dark ? 225 : 207;
            s = dark ? 0.3f : 0.45f;
        }
        float[] hsl2 = toHsl(colorTwo);
        float hueDist = Math.abs((((hsl2[0] - h + 540f) % 360f) + 360f) % 360f - 180f);
        float h2 = hsl2[1] >= 0.1f && hueDist >= 6 && hueDist <= 40 ? hsl2[0] : h + 14;
        if (isGreen(h2) && !isGreen(h)) {
            h2 = h - 28;
        }
        float h3 = h - 14;
        if (dark) {
            s = Math.max(0.3f, Math.min(0.5f, s));
            return new Backdrop(true, fromHsl(h, s, 0.15f), fromHsl(h, s, 0.08f),
                    new int[]{fromHsl(h, s, 0.27f), fromHsl(h2, s, 0.24f), fromHsl(h3, s, 0.21f)});
        }
        s = Math.max(0.35f, Math.min(0.8f, s * 1.6f));
        return new Backdrop(false, fromHsl(h, s, 0.8f), fromHsl(h, s, 0.68f),
                new int[]{fromHsl(h, s, 0.72f), fromHsl(h2, s, 0.88f), fromHsl(h3, s, 0.84f)});
    }

    private static boolean isGreen(float hue) {
        float x = ((hue % 360f) + 360f) % 360f;
        return x > 55 && x < 150;
    }
}
