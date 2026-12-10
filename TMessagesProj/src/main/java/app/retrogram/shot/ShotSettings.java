package app.retrogram.shot;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;

/**
 * The remembered choices of Shot and of Quote photo (one set each, in the {@code retro_shot} preferences). Both screens
 * change them live and keep them for next time; Settings → Retrogram → Shot and Quote photo shows the same values.
 */
public final class ShotSettings {

    private static final String PREFS = "retro_shot";

    public static final int MODE_SHOT = 0;
    public static final int MODE_QUOTE = 1;

    // Background behind the messages (Shot) or behind the quote picture (Quote photo, "image" and "stories" types).
    public static final int BG_CHAT = 0;
    public static final int BG_COLOR = 1;
    public static final int BG_PHOTO = 2;
    public static final int BG_GIF = 3;
    public static final int BG_TRANSPARENT = 4;
    /** Quote photo: the soft backdrop made from the bubble colours, like the Quotly bot's pictures. */
    public static final int BG_AUTO = 5;

    // Quote photo output, as the bot's flags: none (sticker), p (png), i (image), stories.
    public static final int TYPE_STICKER = 0;
    public static final int TYPE_PNG = 1;
    public static final int TYPE_IMAGE = 2;
    public static final int TYPE_STORIES = 3;

    public static final int STYLE_GLASS = 0;
    public static final int STYLE_CLASSIC = 1;

    public static final int MEDIA_SHOW = 0;
    public static final int MEDIA_CROP = 1;
    public static final int MEDIA_HIDE = 2;

    /** Shot scale choices (1 = the phone's own pixels). */
    public static final float[] SHOT_SCALES = {1f, 1.5f, 2f, 3f};
    /** Quote photo scale choices; 0 = the bot's own choice for the type (2 for stickers, 3 for pictures). */
    public static final float[] QUOTE_SCALES = {0f, 1f, 1.5f, 2f, 3f, 4f};
    /** Darkening of a photo or GIF background, percent. */
    public static final int[] DIM_CHOICES = {0, 10, 20, 30, 40, 50, 60};
    /** Empty space around the messages, dp (Shot) or logical px (Quote photo pictures). */
    public static final int[] PADDING_CHOICES = {0, 8, 16, 24, 32, 48, 64};

    public static final String DEFAULT_SHOT_BG = "#8fb1d3/#cfa8d6";
    public static final String DEFAULT_QUOTE_BG = "//#3d2f52";

    public final int mode;
    private final String p;

    // shared
    public int background;
    /** Quote photo: the bubble colour, in quote-bot's syntax. */
    public String color;
    /** The "Colour" background, in the same syntax (a/b gradients, //x auto gradients, names, random). */
    public String bgColor;
    public String photoPath;
    public String gifPath;
    public int dim;
    public int perPage;
    public int padding;
    public int scaleIndex;
    public boolean revealSpoilers;
    public boolean showAvatars;

    // Shot
    public boolean showTime;
    public boolean dateSeparators;
    public boolean showReactions;
    public boolean showAdminTitles;
    public boolean showReplies;

    // Quote photo
    public int type;
    public int style;
    public int media;
    public boolean includeReply;
    public boolean forwardAsAuthor;
    public String signature;

    private ShotSettings(int mode) {
        this.mode = mode;
        this.p = mode == MODE_SHOT ? "shot_" : "quote_";
        load();
    }

    public static ShotSettings shot() {
        return new ShotSettings(MODE_SHOT);
    }

    public static ShotSettings quote() {
        return new ShotSettings(MODE_QUOTE);
    }

    public static ShotSettings of(int mode) {
        return new ShotSettings(mode);
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public boolean isShot() {
        return mode == MODE_SHOT;
    }

    public void load() {
        SharedPreferences s = prefs();
        boolean shot = isShot();
        background = s.getInt(p + "background", shot ? BG_CHAT : BG_AUTO);
        color = s.getString(p + "color", QuoteColor.DEFAULT_SPEC);
        if (!QuoteColor.isValid(color)) {
            color = QuoteColor.DEFAULT_SPEC;
        }
        bgColor = s.getString(p + "bgColor", shot ? DEFAULT_SHOT_BG : DEFAULT_QUOTE_BG);
        if (!QuoteColor.isValid(bgColor)) {
            bgColor = shot ? DEFAULT_SHOT_BG : DEFAULT_QUOTE_BG;
        }
        photoPath = s.getString(p + "photo", "");
        gifPath = s.getString(p + "gif", "");
        dim = s.getInt(p + "dim", 0);
        perPage = s.getInt(p + "perPage", 0);
        padding = s.getInt(p + "padding", shot ? 16 : 48);
        scaleIndex = s.getInt(p + "scale", 0);
        revealSpoilers = s.getBoolean(p + "revealSpoilers", false);
        showAvatars = s.getBoolean(p + "avatars", true);

        showTime = s.getBoolean(p + "time", true);
        dateSeparators = s.getBoolean(p + "dates", true);
        showReactions = s.getBoolean(p + "reactions", true);
        showAdminTitles = s.getBoolean(p + "adminTitles", true);
        showReplies = s.getBoolean(p + "replies", true);

        type = s.getInt(p + "type", TYPE_STICKER);
        style = s.getInt(p + "style", STYLE_GLASS);
        media = s.getInt(p + "media", MEDIA_SHOW);
        includeReply = s.getBoolean(p + "reply", false);
        forwardAsAuthor = s.getBoolean(p + "forwardAsAuthor", true);
        signature = s.getString(p + "signature", "");
        clamp();
    }

    private void clamp() {
        if (background < BG_CHAT || background > BG_AUTO || (isShot() && background == BG_AUTO)) {
            background = isShot() ? BG_CHAT : BG_AUTO;
        }
        float[] scales = isShot() ? SHOT_SCALES : QUOTE_SCALES;
        scaleIndex = Math.max(0, Math.min(scales.length - 1, scaleIndex));
        type = Math.max(TYPE_STICKER, Math.min(TYPE_STORIES, type));
        style = Math.max(STYLE_GLASS, Math.min(STYLE_CLASSIC, style));
        media = Math.max(MEDIA_SHOW, Math.min(MEDIA_HIDE, media));
        dim = Math.max(0, Math.min(90, dim));
        perPage = Math.max(0, Math.min(500, perPage));
        padding = Math.max(0, Math.min(200, padding));
        if (signature == null) {
            signature = "";
        }
    }

    public void save() {
        clamp();
        prefs().edit()
                .putInt(p + "background", background)
                .putString(p + "color", color)
                .putString(p + "bgColor", bgColor)
                .putString(p + "photo", photoPath == null ? "" : photoPath)
                .putString(p + "gif", gifPath == null ? "" : gifPath)
                .putInt(p + "dim", dim)
                .putInt(p + "perPage", perPage)
                .putInt(p + "padding", padding)
                .putInt(p + "scale", scaleIndex)
                .putBoolean(p + "revealSpoilers", revealSpoilers)
                .putBoolean(p + "avatars", showAvatars)
                .putBoolean(p + "time", showTime)
                .putBoolean(p + "dates", dateSeparators)
                .putBoolean(p + "reactions", showReactions)
                .putBoolean(p + "adminTitles", showAdminTitles)
                .putBoolean(p + "replies", showReplies)
                .putInt(p + "type", type)
                .putInt(p + "style", style)
                .putInt(p + "media", media)
                .putBoolean(p + "reply", includeReply)
                .putBoolean(p + "forwardAsAuthor", forwardAsAuthor)
                .putString(p + "signature", signature)
                .apply();
    }

    /** Back to the defaults (the background photo and GIF files are kept). */
    public void reset() {
        SharedPreferences.Editor e = prefs().edit();
        for (String key : prefs().getAll().keySet()) {
            if (key.startsWith(p) && !key.equals(p + "photo") && !key.equals(p + "gif")) {
                e.remove(key);
            }
        }
        e.apply();
        // apply() updates the in-memory map at once, so load() reads the defaults
        load();
    }

    public float scale() {
        return (isShot() ? SHOT_SCALES : QUOTE_SCALES)[scaleIndex];
    }

    /** Whether the output is animated: a GIF background that is actually drawn. */
    public boolean isAnimated() {
        return background == BG_GIF && gifPath != null && !gifPath.isEmpty() && new java.io.File(gifPath).exists() && backgroundDrawn();
    }

    /** Quote photo stickers and PNGs are always transparent around the bubbles; the background is for pictures only. */
    public boolean backgroundDrawn() {
        return isShot() || type == TYPE_IMAGE || type == TYPE_STORIES;
    }
}
