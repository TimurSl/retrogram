package app.retrogram.shot;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.Components.TextStyleSpan;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Draws quotes the way the Quotly bot (LyoSU/quote-bot with its renderer LyoSU/quote-api) draws them: a round avatar
 * beside a bubble filled with the background gradient, the sender's name in their Telegram colour, the text with its
 * formatting, a reply block, media, and voice or file rows. Two looks, as the renderer's styles: "glass" (tail under the
 * avatar at the bottom, grouped corners, soft shadow, gradient name) and "classic" (avatar at the top, flat bubble).
 *
 * <p>Sizes are the renderer's logical pixels (a 512 px wide sticker with 24 px text) times the scale. The result is a
 * transparent bitmap with the bubbles; {@link ShotCompose} trims it and puts it on a sticker, a picture or a story.
 */
final class QuoteRenderer {

    static final int MEDIA_NONE = 0;
    static final int MEDIA_PHOTO = 1;
    static final int MEDIA_STICKER = 2;
    static final int MEDIA_ROUND = 3;

    static final int ROW_NONE = 0;
    static final int ROW_VOICE = 1;
    static final int ROW_FILE = 2;
    static final int ROW_AUDIO = 3;

    /** Logical layout width of a sticker; pictures, PNGs and stories use 1.2 times this (quote-bot render.ts). */
    static final int BASE_WIDTH = 512;
    /** Message text is cut with "…" after this many lines on a sticker (styles.js maxLines). */
    static final int STICKER_MAX_LINES = 16;

    /** One message as the renderer needs it. Filled by {@link QuoteBuilder}. */
    static final class Msg {
        long senderId;
        String name = "";
        /** Accent colours of the sender (name colour first), already chosen for a light or dark bubble, or null. */
        int[] accentLight;
        int[] accentDark;
        int colorIndex;
        Bitmap avatar;
        String tag;
        CharSequence text;
        String forwardLabel;
        Reply reply;
        int mediaKind = MEDIA_NONE;
        Bitmap media;
        int mediaWidth;
        int mediaHeight;
        int row = ROW_NONE;
        String rowTitle;
        String rowSubtitle;
        byte[] waveform;
    }

    static final class Reply {
        String name = "";
        CharSequence text;
        int[] accentLight;
        int[] accentDark;
        int colorIndex;
        Bitmap thumb;
    }

    /** A look (styles.js). Logical px. */
    static final class Style {
        final boolean glass;
        final float radius = 25;
        final float radiusGrouped;
        final float padX = 16;
        final float padY = 12;
        final float stackTight = 6; // name → text, measured between text boxes (their line spacing adds the rest)
        final float stack = 10;
        final float inline = 8;
        final float minWidth;
        final float avatar = 50;
        final float avatarGap = 10;
        final float avatarTop;
        final float tailSize;
        final float shadowPad = 12;
        final float shadowPadTop = 4;
        final float textSize = 24;
        final float nameSize;
        final float replySize;
        final float microSize = 15;
        final float blockPadY;
        final float blockPadL = 12;
        final float blockPadR;
        final float blockBar = 4;
        final float blockRadius;
        final float blockTint;
        final float blockGap = 4;
        final float replyThumb = 40;
        final float secondary;
        final float secondaryLight;
        final float tertiary;
        final float tertiaryLight;
        final boolean nameGradient;
        final boolean shadow;
        final boolean groupCorners;
        final boolean avatarTopAligned;
        final boolean accentMeta;

        Style(boolean glass, boolean picture) {
            this.glass = glass;
            radiusGrouped = glass ? 7 : 25;
            minWidth = glass ? 100 : 0;
            avatarTop = glass ? 0 : 4;
            tailSize = glass ? 14 : 0;
            nameSize = glass ? 20 : 22;
            replySize = glass ? 19 : 20;
            blockPadY = glass ? 8 : 4;
            blockPadR = glass ? 12 : 4;
            blockRadius = glass ? 9 : 0;
            blockTint = glass ? 0.1f : 0f;
            secondary = glass ? 0.78f : 1f;
            secondaryLight = glass ? 0.74f : 1f;
            tertiary = glass ? 0.6f : 0.65f;
            tertiaryLight = glass ? 0.56f : 0.65f;
            nameGradient = glass;
            shadow = glass;
            groupCorners = glass;
            // Pictures (image, stories) put the avatar at the top next to the name, like a post.
            avatarTopAligned = !glass || picture;
            accentMeta = !glass;
        }
    }

    private static final class Block {
        Msg m;
        boolean showName;
        boolean showAvatar;
        boolean first;
        boolean last;
        boolean sticker;
        StaticLayout name;
        StaticLayout tag;
        StaticLayout forward;
        StaticLayout replyName;
        StaticLayout replyText;
        float replyW;
        float replyH;
        StaticLayout text;
        ArrayList<int[]> spoilers;
        float mediaW;
        float mediaH;
        StaticLayout rowTitle;
        StaticLayout rowSub;
        float rowW;
        float rowH;
        float contentW;
        float bubbleW;
        float bubbleH;
        float top;
        int nameColor;
        int nameColorTo;
        int replyColor;
    }

    private QuoteRenderer() {
    }

    /**
     * Draws the messages. {@code bubble} is {colour one, colour two} of the bubble gradient (both 0: a dark default);
     * {@code layoutWidth} is the logical width; {@code k} the scale.
     */
    static Bitmap render(List<Msg> messages, boolean glass, boolean picture, int[] bubble, float k, int layoutWidth,
                         boolean capLines, boolean revealSpoilers, boolean showAvatars, int mediaMode) {
        Style P = new Style(glass, picture);
        int colorOne = bubble[0] == 0 ? 0xFF372E44 : bubble[0] | 0xFF000000;
        int colorTwo = bubble[1] == 0 ? colorOne : bubble[1] | 0xFF000000;
        boolean light = QuoteColor.isLight(colorOne);
        int textColor = light ? 0xFF000000 : 0xFFFFFFFF;
        int secondary = QuoteColor.mix(textColor, colorOne, light ? P.secondaryLight : P.secondary);
        int tertiary = QuoteColor.mix(textColor, colorOne, light ? P.tertiaryLight : P.tertiary);
        int[] bubbles = {colorOne, colorTwo};

        float avatarCol = showAvatars ? (P.avatar + P.avatarGap) * k : 0;
        float maxContent = Math.max(120 * k, (layoutWidth - (showAvatars ? P.avatar + P.avatarGap : 0) - P.shadowPad - 2 * P.padX - P.tailSize) * k);

        TextPaint textPaint = paint(P.textSize * k, false, textColor);
        TextPaint namePaint = paint(P.nameSize * k, true, textColor);
        TextPaint replyNamePaint = paint(P.replySize * k, true, textColor);
        TextPaint replyTextPaint = paint(P.replySize * k, false, secondary);
        TextPaint microPaint = paint(P.microSize * k, false, secondary);
        TextPaint rowTitlePaint = paint(18 * k, true, textColor);

        ArrayList<Block> blocks = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            Msg m = messages.get(i);
            Block b = new Block();
            b.m = m;
            long prev = i > 0 ? messages.get(i - 1).senderId : Long.MIN_VALUE;
            long next = i + 1 < messages.size() ? messages.get(i + 1).senderId : Long.MIN_VALUE;
            b.first = prev != m.senderId;
            b.last = next != m.senderId;
            b.sticker = m.mediaKind == MEDIA_STICKER || m.mediaKind == MEDIA_ROUND;
            if (m.mediaKind != MEDIA_NONE && mediaMode == ShotSettings.MEDIA_HIDE && !TextUtils.isEmpty(m.text)) {
                b.sticker = false;
            }
            b.showName = b.first && !b.sticker;
            b.showAvatar = showAvatars && (P.avatarTopAligned ? b.first : b.last);
            measure(b, P, k, maxContent, light, textColor, bubbles, textPaint, namePaint, replyNamePaint, replyTextPaint, microPaint, rowTitlePaint,
                    capLines, revealSpoilers, mediaMode);
            blocks.add(b);
        }

        float y = P.shadowPadTop * k;
        float maxRight = 0;
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            if (i > 0) {
                y += (b.first ? 8 : 4) * k;
            }
            b.top = y;
            float h = b.bubbleH;
            if (b.showAvatar) {
                h = Math.max(h, P.avatarTopAligned ? (P.avatarTop + P.avatar) * k : (P.avatar + 2) * k);
            }
            y += h;
            maxRight = Math.max(maxRight, avatarCol + b.bubbleW);
        }
        int width = (int) Math.ceil(maxRight + P.shadowPad * k);
        int height = (int) Math.ceil(y + P.shadowPad * k);
        width = Math.max(1, width);
        height = Math.max(1, height);
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);

        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            String pos;
            if (b.first && b.last) {
                pos = "single";
            } else if (b.first) {
                pos = "first";
            } else if (b.last) {
                pos = "last";
            } else {
                pos = "middle";
            }
            drawBlock(canvas, b, P, k, avatarCol, bubbles, light, textColor, secondary, tertiary, textPaint, pos, revealSpoilers, mediaMode);
            if (b.showAvatar) {
                float size = P.avatar * k;
                float ay = P.avatarTopAligned ? b.top + P.avatarTop * k : b.top + Math.max(b.bubbleH, (P.avatar + 2) * k) - size - 2 * k;
                drawAvatar(canvas, b.m, 0, ay, size);
            }
        }
        return out;
    }

    // ---- measuring ----

    private static void measure(Block b, Style P, float k, float maxContent, boolean light, int textColor, int[] bubbles,
                                TextPaint textPaint, TextPaint namePaint, TextPaint replyNamePaint, TextPaint replyTextPaint,
                                TextPaint microPaint, TextPaint rowTitlePaint, boolean capLines, boolean revealSpoilers, int mediaMode) {
        Msg m = b.m;
        int[] accent = light ? m.accentLight : m.accentDark;
        int nameColor = accent != null && accent.length > 0 ? accent[0] : (light ? QuoteColor.NAME_COLORS_LIGHT : QuoteColor.NAME_COLORS_DARK)[Math.floorMod(m.colorIndex, 7)];
        b.nameColor = QuoteColor.ensureContrast(nameColor, bubbles, 3);
        b.nameColorTo = QuoteColor.luminance(b.nameColor, light ? -0.14f : 0.25f);

        float w = 0;
        if (b.showName) {
            float tagW = 0;
            if (!TextUtils.isEmpty(m.tag)) {
                TextPaint tagPaint = paint(P.microSize * k, false, QuoteColor.mix(textColor, bubbles[0], light ? P.tertiaryLight : P.tertiary));
                b.tag = line(m.tag, tagPaint, maxContent / 3f);
                tagW = lineWidth(b.tag) + P.inline * k;
            }
            TextPaint np = new TextPaint(namePaint);
            np.setColor(b.nameColor);
            b.name = line(TextUtils.isEmpty(m.name) ? "?" : m.name, np, maxContent - tagW);
            w = Math.max(w, lineWidth(b.name) + tagW);
        }
        if (!TextUtils.isEmpty(m.forwardLabel) && !b.sticker) {
            TextPaint fwd = new TextPaint(microPaint);
            if (P.accentMeta) {
                fwd.setColor(b.nameColor);
                fwd.setTypeface(AndroidUtilities.bold());
            }
            b.forward = line(m.forwardLabel, fwd, maxContent);
            w = Math.max(w, lineWidth(b.forward));
        }
        if (m.reply != null) {
            int[] ra = light ? m.reply.accentLight : m.reply.accentDark;
            int rc = ra != null && ra.length > 0 ? ra[0] : (light ? QuoteColor.NAME_COLORS_LIGHT : QuoteColor.NAME_COLORS_DARK)[Math.floorMod(m.reply.colorIndex, 7)];
            b.replyColor = QuoteColor.ensureContrast(rc, bubbles, 3);
            float thumb = m.reply.thumb != null ? (P.replyThumb + 8) * k : 0;
            float inner = maxContent - (P.blockBar + P.blockPadL + P.blockPadR) * k - thumb;
            TextPaint rn = new TextPaint(replyNamePaint);
            rn.setColor(b.replyColor);
            b.replyName = line(m.reply.name, rn, inner);
            if (!TextUtils.isEmpty(m.reply.text)) {
                b.replyText = line(flatten(m.reply.text), new TextPaint(replyTextPaint), inner);
            }
            float textW = Math.max(lineWidth(b.replyName), b.replyText != null ? lineWidth(b.replyText) : 0);
            float textH = b.replyName.getHeight() + (b.replyText != null ? P.blockGap * k + b.replyText.getHeight() : 0);
            b.replyW = (P.blockBar + P.blockPadL + P.blockPadR) * k + thumb + textW;
            b.replyH = Math.max(textH, m.reply.thumb != null ? P.replyThumb * k : 0) + 2 * P.blockPadY * k;
            w = Math.max(w, b.replyW);
        }
        boolean hasMedia = m.mediaKind != MEDIA_NONE && mediaMode != ShotSettings.MEDIA_HIDE && m.mediaWidth > 0 && m.mediaHeight > 0;
        if (hasMedia) {
            float max = b.sticker ? 200 * k : Math.min(maxContent + 2 * P.padX * k, 420 * k);
            float mw = m.mediaWidth;
            float mh = m.mediaHeight;
            if (mediaMode == ShotSettings.MEDIA_CROP || m.mediaKind == MEDIA_ROUND) {
                mw = mh = Math.min(mw, mh);
            }
            float scale = Math.min(max / mw, max / mh);
            if (!b.sticker) {
                // photos fill the bubble width when it is wider than they are tall enough to allow
                scale = Math.min(max / mw, (max * 1.25f) / mh);
            }
            b.mediaW = mw * scale;
            b.mediaH = mh * scale;
        }
        if (m.row != ROW_NONE && !b.sticker) {
            float disc = 44 * k;
            float textMax = maxContent - disc - 12 * k;
            if (m.row == ROW_VOICE) {
                int bars = m.waveform != null ? Math.min(64, Math.max(16, waveCount(m.waveform))) : 32;
                b.rowW = disc + 12 * k + Math.min(textMax, bars * 5 * k);
                b.rowSub = line(m.rowSubtitle == null ? "" : m.rowSubtitle, rowSubPaint(microPaint, textColor, bubbles, light, P), textMax);
                b.rowH = Math.max(disc, 28 * k + 4 * k + b.rowSub.getHeight());
            } else {
                TextPaint title = new TextPaint(rowTitlePaint);
                b.rowTitle = line(m.rowTitle == null ? "" : m.rowTitle, title, textMax);
                b.rowSub = line(m.rowSubtitle == null ? "" : m.rowSubtitle, rowSubPaint(microPaint, textColor, bubbles, light, P), textMax);
                b.rowW = disc + 12 * k + Math.max(lineWidth(b.rowTitle), lineWidth(b.rowSub));
                b.rowH = Math.max(disc, b.rowTitle.getHeight() + 2 * k + b.rowSub.getHeight());
            }
            w = Math.max(w, b.rowW);
        }
        if (!TextUtils.isEmpty(m.text)) {
            TextPaint tp = new TextPaint(textPaint);
            tp.linkColor = b.nameColor;
            CharSequence text = prepare(m.text, tp);
            b.spoilers = revealSpoilers ? null : hideSpoilers(text);
            if (b.spoilers != null && !b.spoilers.isEmpty() && !(text instanceof SpannableStringBuilder)) {
                text = new SpannableStringBuilder(text);
            }
            if (b.spoilers != null) {
                for (int[] r : b.spoilers) {
                    ((SpannableStringBuilder) text).setSpan(new ForegroundColorSpan(0x00000000), r[0], r[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    for (Emoji.EmojiSpan e : ((SpannableStringBuilder) text).getSpans(r[0], r[1], Emoji.EmojiSpan.class)) {
                        ((SpannableStringBuilder) text).removeSpan(e);
                    }
                }
            }
            int lines = capLines ? STICKER_MAX_LINES : Integer.MAX_VALUE;
            StaticLayout layout = layout(text, tp, (int) maxContent, lines);
            float tw = 0;
            for (int i = 0; i < layout.getLineCount(); i++) {
                tw = Math.max(tw, layout.getLineWidth(i));
            }
            int fit = (int) Math.ceil(Math.min(maxContent, Math.max(tw, P.minWidth * k - 2 * P.padX * k)));
            if (fit < (int) maxContent) {
                layout = layout(text, tp, Math.max(1, fit), lines);
            }
            b.text = layout;
            w = Math.max(w, layout.getWidth());
        }

        if (b.sticker) {
            b.contentW = Math.max(b.mediaW, 1);
            b.bubbleW = b.contentW;
            b.bubbleH = Math.max(b.mediaH, 1);
            return;
        }
        boolean mediaOnly = hasMedia && b.name == null && b.text == null && b.forward == null && m.reply == null && m.row == ROW_NONE;
        if (mediaOnly) {
            b.contentW = b.mediaW;
            b.bubbleW = b.mediaW;
            b.bubbleH = b.mediaH;
            return;
        }
        float minContent = P.minWidth * k - 2 * P.padX * k;
        b.contentW = Math.max(Math.max(w, minContent), 0);
        b.bubbleW = Math.max(b.contentW + 2 * P.padX * k, hasMedia ? b.mediaW : 0);
        b.contentW = b.bubbleW - 2 * P.padX * k;
        float h = 0;
        int parts = 0;
        if (b.name != null) {
            h += b.name.getHeight();
            parts++;
        }
        if (b.forward != null) {
            h += (parts > 0 ? P.blockGap * k : 0) + b.forward.getHeight();
            parts++;
        }
        if (m.reply != null) {
            h += (parts > 0 ? P.stack * k : 0) + b.replyH;
            parts++;
        }
        boolean mediaFlushTop = hasMedia && parts == 0;
        if (hasMedia) {
            h += (parts > 0 ? P.stack * k : 0) + b.mediaH;
            parts++;
        }
        if (m.row != ROW_NONE) {
            h += (parts > 0 ? P.stack * k : 0) + b.rowH;
            parts++;
        }
        if (b.text != null) {
            boolean afterName = parts == 1 && b.name != null || parts == 2 && b.name != null && b.forward != null;
            h += (parts > 0 ? (afterName ? P.stackTight : P.stack) * k : 0) + b.text.getHeight();
            parts++;
        }
        boolean mediaFlushBottom = hasMedia && b.text == null && m.row == ROW_NONE;
        h += (mediaFlushTop ? 0 : P.padY * k) + (mediaFlushBottom ? 0 : P.padY * k);
        b.bubbleH = h;
    }

    // ---- drawing ----

    private static void drawBlock(Canvas canvas, Block b, Style P, float k, float x0, int[] bubbles, boolean light, int textColor,
                                  int secondary, int tertiary, TextPaint textPaint, String groupPos, boolean revealSpoilers, int mediaMode) {
        Msg m = b.m;
        float left = x0;
        float top = b.top;
        boolean hasMedia = m.mediaKind != MEDIA_NONE && mediaMode != ShotSettings.MEDIA_HIDE && b.mediaW > 0;
        if (b.sticker) {
            RectF r = new RectF(left, top, left + b.mediaW, top + b.mediaH);
            if (m.mediaKind == MEDIA_ROUND) {
                Path circle = new Path();
                circle.addOval(r, Path.Direction.CW);
                drawCover(canvas, m.media, r, circle, true);
            } else if (m.media != null) {
                canvas.drawBitmap(m.media, null, r, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
            }
            return;
        }
        float R = P.radius * k;
        float rSmall = P.groupCorners ? P.radiusGrouped * k : R;
        float tl = "middle".equals(groupPos) || "last".equals(groupPos) ? rSmall : R;
        float bl = "first".equals(groupPos) || "middle".equals(groupPos) ? rSmall : R;
        float tail = b.showAvatar ? P.tailSize * k : 0;
        boolean tailTop = P.avatarTopAligned;
        Path bubblePath = bubblePath(left, top, b.bubbleW, b.bubbleH, tl, R, R, bl, tail, tailTop);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (bubbles[0] == bubbles[1]) {
            fill.setColor(bubbles[0]);
        } else {
            fill.setShader(new LinearGradient(left, top, left + b.bubbleW, top + b.bubbleH, bubbles[0], bubbles[1], Shader.TileMode.CLAMP));
        }
        if (P.shadow) {
            fill.setShadowLayer(6 * k, 0, 2 * k, light ? 0x1F000000 : 0x3D000000);
        }
        canvas.drawPath(bubblePath, fill);
        fill.clearShadowLayer();
        if (P.glass) {
            // frosted rim: a hairline and a soft highlight from the top-left
            canvas.save();
            canvas.clipPath(bubblePath);
            Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(2 * 2 * k);
            rim.setColor(light ? 0x12000000 : 0x0FFFFFFF);
            canvas.drawPath(bubblePath, rim);
            if (!light) {
                rim.setStrokeWidth(2 * 3 * k);
                rim.setColor(0xFFFFFFFF);
                rim.setShader(new LinearGradient(left, top, left + Math.min(b.bubbleW, 3 * b.bubbleW / 4f), top + Math.min(b.bubbleH, R * 1.2f),
                        0x73FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawPath(bubblePath, rim);
            }
            canvas.restore();
        }

        boolean mediaOnly = hasMedia && b.name == null && b.text == null && b.forward == null && m.reply == null && m.row == ROW_NONE;
        if (mediaOnly) {
            drawCover(canvas, m.media, new RectF(left, top, left + b.mediaW, top + b.mediaH), bubblePath, true);
            return;
        }

        float cx = left + P.padX * k;
        float y = top;
        int parts = 0;
        boolean mediaFlushTop = hasMedia && b.name == null && b.forward == null && m.reply == null;
        if (!mediaFlushTop) {
            y += P.padY * k;
        }
        if (b.name != null) {
            canvas.save();
            canvas.translate(cx, y);
            if (P.nameGradient && b.nameColor != b.nameColorTo) {
                b.name.getPaint().setShader(new LinearGradient(0, 0, Math.max(1, lineWidth(b.name)), 0, b.nameColor, b.nameColorTo, Shader.TileMode.CLAMP));
            }
            b.name.draw(canvas);
            b.name.getPaint().setShader(null);
            canvas.restore();
            if (b.tag != null) {
                canvas.save();
                float tagX = left + b.bubbleW - P.padX * k - lineWidth(b.tag);
                canvas.translate(tagX, y + (b.name.getHeight() - b.tag.getHeight()) / 2f);
                b.tag.draw(canvas);
                canvas.restore();
            }
            y += b.name.getHeight();
            parts++;
        }
        if (b.forward != null) {
            if (parts > 0) {
                y += P.blockGap * k;
            }
            canvas.save();
            canvas.translate(cx, y);
            b.forward.draw(canvas);
            canvas.restore();
            y += b.forward.getHeight();
            parts++;
        }
        if (m.reply != null) {
            if (parts > 0) {
                y += P.stack * k;
            }
            drawReply(canvas, b, P, k, cx, y, Math.min(b.contentW, Math.max(b.replyW, b.contentW)));
            y += b.replyH;
            parts++;
        }
        if (hasMedia) {
            if (parts > 0) {
                y += P.stack * k;
            }
            float mx = left + (b.bubbleW - b.mediaW) / 2f;
            RectF r = new RectF(mx, y, mx + b.mediaW, y + b.mediaH);
            canvas.save();
            canvas.clipPath(bubblePath);
            Path clip = new Path();
            boolean flushSides = b.mediaW >= b.bubbleW - 1;
            float mr = flushSides ? 0 : 4 * k;
            clip.addRoundRect(r, mr, mr, Path.Direction.CW);
            drawCover(canvas, m.media, r, clip, true);
            canvas.restore();
            y += b.mediaH;
            parts++;
        }
        if (m.row != ROW_NONE) {
            if (parts > 0) {
                y += P.stack * k;
            }
            drawRow(canvas, b, k, cx, y, b.nameColor, textColor, secondary, tertiary);
            y += b.rowH;
            parts++;
        }
        if (b.text != null) {
            boolean afterName = parts == 1 && b.name != null || parts == 2 && b.name != null && b.forward != null;
            if (parts > 0) {
                y += (afterName ? P.stackTight : P.stack) * k;
            }
            canvas.save();
            canvas.translate(cx, y);
            b.text.draw(canvas);
            if (b.spoilers != null && !b.spoilers.isEmpty()) {
                drawSpoilers(canvas, b.text, b.spoilers, textColor, k);
            }
            canvas.restore();
        }
    }

    private static void drawReply(Canvas canvas, Block b, Style P, float k, float x, float y, float width) {
        float w = Math.max(b.replyW, Math.min(width, b.contentW));
        RectF r = new RectF(x, y, x + w, y + b.replyH);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float radius = P.blockRadius * k;
        Path clip = new Path();
        clip.addRoundRect(r, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        if (P.blockTint > 0) {
            paint.setColor(QuoteColor.withAlpha(b.replyColor, P.blockTint));
            canvas.drawRect(r, paint);
        }
        paint.setColor(b.replyColor);
        canvas.drawRect(r.left, r.top, r.left + P.blockBar * k, r.bottom, paint);
        canvas.restore();
        float tx = r.left + (P.blockBar + P.blockPadL) * k;
        if (b.m.reply.thumb != null) {
            float size = P.replyThumb * k;
            RectF tr = new RectF(tx, r.centerY() - size / 2f, tx + size, r.centerY() + size / 2f);
            Path tp = new Path();
            float tr2 = Math.max(4 * k, radius - P.blockPadY * k);
            tp.addRoundRect(tr, tr2, tr2, Path.Direction.CW);
            drawCover(canvas, b.m.reply.thumb, tr, tp, true);
            tx += size + 8 * k;
        }
        float textH = b.replyName.getHeight() + (b.replyText != null ? P.blockGap * k + b.replyText.getHeight() : 0);
        float ty = r.top + (b.replyH - textH) / 2f;
        canvas.save();
        canvas.translate(tx, ty);
        b.replyName.draw(canvas);
        canvas.restore();
        if (b.replyText != null) {
            canvas.save();
            canvas.translate(tx, ty + b.replyName.getHeight() + P.blockGap * k);
            b.replyText.draw(canvas);
            canvas.restore();
        }
    }

    private static void drawRow(Canvas canvas, Block b, float k, float x, float y, int accent, int textColor, int secondary, int tertiary) {
        Msg m = b.m;
        float disc = 44 * k;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(accent);
        float cy = y + b.rowH / 2f;
        canvas.drawCircle(x + disc / 2f, cy, disc / 2f, paint);
        boolean light = QuoteColor.isLight(accent);
        paint.setColor(light ? 0xFF000000 : 0xFFFFFFFF);
        if (m.row == ROW_FILE) {
            // a sheet with a folded corner
            float w = 14 * k;
            float h = 18 * k;
            float fx = x + disc / 2f - w / 2f;
            float fy = cy - h / 2f;
            Path doc = new Path();
            doc.moveTo(fx, fy);
            doc.lineTo(fx + w * 0.62f, fy);
            doc.lineTo(fx + w, fy + w * 0.38f);
            doc.lineTo(fx + w, fy + h);
            doc.lineTo(fx, fy + h);
            doc.close();
            canvas.drawPath(doc, paint);
        } else {
            // play triangle
            float s = 14 * k;
            float px = x + disc / 2f - s * 0.35f;
            Path play = new Path();
            play.moveTo(px, cy - s / 2f);
            play.lineTo(px + s * 0.9f, cy);
            play.lineTo(px, cy + s / 2f);
            play.close();
            canvas.drawPath(play, paint);
        }
        float tx = x + disc + 12 * k;
        if (m.row == ROW_VOICE) {
            int[] bars = waveBars(m.waveform, Math.max(8, (int) ((b.rowW - disc - 12 * k) / (5 * k))));
            float barW = 3 * k;
            float top = y + (b.rowH - (28 * k + 4 * k + b.rowSub.getHeight())) / 2f;
            float mid = top + 14 * k;
            Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
            bar.setColor(accent);
            for (int i = 0; i < bars.length; i++) {
                float hgt = Math.max(4 * k, 28 * k * bars[i] / 31f);
                float bx = tx + i * 5 * k;
                canvas.drawRoundRect(new RectF(bx, mid - hgt / 2f, bx + barW, mid + hgt / 2f), barW / 2f, barW / 2f, bar);
            }
            canvas.save();
            canvas.translate(tx, top + 28 * k + 4 * k);
            b.rowSub.draw(canvas);
            canvas.restore();
        } else {
            float th = b.rowTitle.getHeight() + 2 * k + b.rowSub.getHeight();
            float ty = y + (b.rowH - th) / 2f;
            canvas.save();
            canvas.translate(tx, ty);
            b.rowTitle.draw(canvas);
            canvas.translate(0, b.rowTitle.getHeight() + 2 * k);
            b.rowSub.draw(canvas);
            canvas.restore();
        }
    }

    private static TextPaint rowSubPaint(TextPaint micro, int textColor, int[] bubbles, boolean light, Style P) {
        TextPaint p = new TextPaint(micro);
        p.setColor(QuoteColor.mix(textColor, bubbles[0], light ? P.tertiaryLight : P.tertiary));
        return p;
    }

    private static void drawAvatar(Canvas canvas, Msg m, float x, float y, float size) {
        RectF r = new RectF(x, y, x + size, y + size);
        if (m.avatar != null && !m.avatar.isRecycled()) {
            Path circle = new Path();
            circle.addOval(r, Path.Direction.CW);
            drawCover(canvas, m.avatar, r, circle, true);
            return;
        }
        int[] colors = QuoteColor.AVATAR_COLORS[Math.floorMod(m.colorIndex, 7)];
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, r.top, 0, r.bottom, colors[0], colors[1], Shader.TileMode.CLAMP));
        canvas.drawOval(r, paint);
        String initials = initials(m.name);
        if (!initials.isEmpty()) {
            TextPaint tp = paint(size * 0.4f, true, 0xFFFFFFFF);
            float tw = tp.measureText(initials);
            Paint.FontMetrics fm = tp.getFontMetrics();
            canvas.drawText(initials, r.centerX() - tw / 2f, r.centerY() - (fm.ascent + fm.descent) / 2f, tp);
        }
    }

    static String initials(String name) {
        if (name == null) {
            return "";
        }
        String[] words = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            int cp = word.codePointAt(0);
            if (Character.isLetterOrDigit(cp)) {
                sb.appendCodePoint(Character.toUpperCase(cp));
            }
            if (sb.length() >= 2) {
                break;
            }
        }
        return sb.toString();
    }

    /** Spoilers as the renderer shows them: a cloud of dots over the hidden text. */
    private static void drawSpoilers(Canvas canvas, StaticLayout layout, List<int[]> ranges, int textColor, float k) {
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random random = new Random(42);
        Path path = new Path();
        RectF bounds = new RectF();
        for (int[] range : ranges) {
            path.reset();
            int end = Math.min(range[1], layout.getText().length());
            if (range[0] >= end) {
                continue;
            }
            layout.getSelectionPath(range[0], end, path);
            path.computeBounds(bounds, true);
            canvas.save();
            canvas.clipPath(path);
            int count = (int) Math.min(4000, bounds.width() * bounds.height() / (6 * k * 6 * k) * 1.6f);
            for (int i = 0; i < count; i++) {
                dot.setColor(QuoteColor.withAlpha(textColor, 0.35f + random.nextFloat() * 0.55f));
                float dx = bounds.left + random.nextFloat() * bounds.width();
                float dy = bounds.top + random.nextFloat() * bounds.height();
                canvas.drawCircle(dx, dy, (0.6f + random.nextFloat() * 0.6f) * k, dot);
            }
            canvas.restore();
        }
    }

    // ---- helpers ----

    /** The bubble outline (canvas-utils bubblePath): rounded corners and, with an avatar, a tail on its side. */
    static Path bubblePath(float x, float y, float w, float h, float tl, float tr, float br, float bl, float tail, boolean tailTop) {
        float cap = Math.min(w / 2f, h / 2f);
        tl = Math.min(tl, cap);
        tr = Math.min(tr, cap);
        br = Math.min(br, cap);
        bl = Math.min(bl, cap);
        Path p = new Path();
        if (tail > 0 && tailTop) {
            p.moveTo(x - tail, y);
            p.lineTo(x + w - tr, y);
            p.quadTo(x + w, y, x + w, y + tr);
            p.lineTo(x + w, y + h - br);
            p.quadTo(x + w, y + h, x + w - br, y + h);
            p.lineTo(x + bl, y + h);
            p.quadTo(x, y + h, x, y + h - bl);
            p.lineTo(x, y + tl);
            p.cubicTo(x, y + tl * 0.3f, x - tail * 0.4f, y, x - tail, y);
            p.close();
            return p;
        }
        p.moveTo(x + tl, y);
        p.lineTo(x + w - tr, y);
        p.quadTo(x + w, y, x + w, y + tr);
        p.lineTo(x + w, y + h - br);
        p.quadTo(x + w, y + h, x + w - br, y + h);
        if (tail > 0) {
            p.lineTo(x - tail, y + h);
            p.cubicTo(x - tail * 0.4f, y + h, x, y + h - bl * 0.3f, x, y + h - bl);
        } else {
            p.lineTo(x + bl, y + h);
            p.quadTo(x, y + h, x, y + h - bl);
        }
        p.lineTo(x, y + tl);
        p.quadTo(x, y, x + tl, y);
        p.close();
        return p;
    }

    /** The bitmap scaled to cover {@code dst}, clipped to {@code clip}. A missing bitmap leaves a soft grey. */
    static void drawCover(Canvas canvas, Bitmap bitmap, RectF dst, Path clip, boolean cover) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (bitmap == null || bitmap.isRecycled()) {
            paint.setColor(0x33808080);
            if (clip != null) {
                canvas.drawPath(clip, paint);
            } else {
                canvas.drawRect(dst, paint);
            }
            return;
        }
        BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float scale = cover
                ? Math.max(dst.width() / bitmap.getWidth(), dst.height() / bitmap.getHeight())
                : Math.min(dst.width() / bitmap.getWidth(), dst.height() / bitmap.getHeight());
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate(dst.centerX() - bitmap.getWidth() * scale / 2f, dst.centerY() - bitmap.getHeight() * scale / 2f);
        shader.setLocalMatrix(matrix);
        paint.setShader(shader);
        if (clip != null) {
            canvas.drawPath(clip, paint);
        } else {
            canvas.drawRect(dst, paint);
        }
    }

    static TextPaint paint(float size, boolean bold, int color) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(size);
        p.setColor(color);
        p.setTypeface(bold ? AndroidUtilities.bold() : Typeface.DEFAULT);
        return p;
    }

    /** Telegram's text with the emoji redrawn at this size: custom emoji fall back to their plain emoji. */
    static CharSequence prepare(CharSequence src, TextPaint paint) {
        if (src == null) {
            return "";
        }
        SpannableStringBuilder sb = new SpannableStringBuilder(src);
        for (Emoji.EmojiSpan e : sb.getSpans(0, sb.length(), Emoji.EmojiSpan.class)) {
            sb.removeSpan(e);
        }
        for (AnimatedEmojiSpan e : sb.getSpans(0, sb.length(), AnimatedEmojiSpan.class)) {
            sb.removeSpan(e);
        }
        CharSequence out = Emoji.replaceEmoji(sb, paint.getFontMetricsInt(), false);
        return out != null ? out : sb;
    }

    /** One line, newlines as spaces. */
    static CharSequence flatten(CharSequence text) {
        if (text == null) {
            return "";
        }
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        for (int i = 0; i < sb.length(); i++) {
            char c = sb.charAt(i);
            if (c == '\n' || c == '\r') {
                sb.replace(i, i + 1, " ");
            }
        }
        return sb;
    }

    /** Ranges of spoiler spans in the text. */
    private static ArrayList<int[]> hideSpoilers(CharSequence text) {
        if (!(text instanceof Spanned)) {
            return null;
        }
        Spanned spanned = (Spanned) text;
        ArrayList<int[]> out = null;
        for (TextStyleSpan span : spanned.getSpans(0, spanned.length(), TextStyleSpan.class)) {
            if (span.isSpoiler()) {
                if (out == null) {
                    out = new ArrayList<>();
                }
                out.add(new int[]{spanned.getSpanStart(span), spanned.getSpanEnd(span)});
            }
        }
        return out;
    }

    static StaticLayout layout(CharSequence text, TextPaint paint, int width, int maxLines) {
        StaticLayout.Builder builder = StaticLayout.Builder.obtain(text, 0, text.length(), paint, Math.max(1, width))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0, 1.1f)
                .setIncludePad(false);
        if (maxLines != Integer.MAX_VALUE) {
            builder.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END);
        }
        return builder.build();
    }

    /** One line, cut with "…". */
    static StaticLayout line(CharSequence text, TextPaint paint, float maxWidth) {
        CharSequence prepared = prepare(flatten(text), paint);
        int width = (int) Math.ceil(Math.max(1, Math.min(maxWidth, paint.measureText(prepared, 0, prepared.length()) + 2)));
        CharSequence cut = TextUtils.ellipsize(prepared, paint, Math.max(1, maxWidth), TextUtils.TruncateAt.END);
        return StaticLayout.Builder.obtain(cut, 0, cut.length(), paint, Math.max(1, Math.min(width, (int) Math.ceil(maxWidth))))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setMaxLines(1)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build();
    }

    static float lineWidth(StaticLayout layout) {
        if (layout == null) {
            return 0;
        }
        float w = 0;
        for (int i = 0; i < layout.getLineCount(); i++) {
            w = Math.max(w, layout.getLineWidth(i));
        }
        return (float) Math.ceil(w);
    }

    /** Number of 5-bit samples in a Telegram waveform. */
    static int waveCount(byte[] waveform) {
        return waveform == null ? 0 : waveform.length * 8 / 5;
    }

    /** Telegram's waveform (5-bit samples, packed little-endian) resampled to {@code count} bars of 0..31. */
    static int[] waveBars(byte[] waveform, int count) {
        int[] bars = new int[Math.max(1, count)];
        int samples = waveCount(waveform);
        if (samples == 0) {
            for (int i = 0; i < bars.length; i++) {
                bars[i] = 6 + (int) (Math.abs(Math.sin(i * 0.9)) * 18);
            }
            return bars;
        }
        for (int i = 0; i < bars.length; i++) {
            int from = i * samples / bars.length;
            int to = Math.max(from + 1, (i + 1) * samples / bars.length);
            int max = 0;
            for (int s = from; s < to && s < samples; s++) {
                int bit = s * 5;
                int byteIndex = bit / 8;
                int shift = bit % 8;
                int value = waveform[byteIndex] & 0xFF;
                if (byteIndex + 1 < waveform.length) {
                    value |= (waveform[byteIndex + 1] & 0xFF) << 8;
                }
                max = Math.max(max, (value >> shift) & 31);
            }
            bars[i] = max;
        }
        return bars;
    }
}
