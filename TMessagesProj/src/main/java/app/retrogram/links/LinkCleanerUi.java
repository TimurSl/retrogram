package app.retrogram.links;

import android.net.Uri;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;

import org.telegram.ui.Components.URLSpanReplacement;

import java.util.List;

import app.retrogram.RetroConfig;

/**
 * Where {@link LinkCleaner} meets the app: outgoing message text, links being opened and the link preview request.
 * Each entry point is one line in an upstream file.
 */
public final class LinkCleanerUi {

    private LinkCleanerUi() {
    }

    /**
     * The message text with its links cleaned, when "Clean links in sent messages" is on. A styled text keeps its
     * formatting: links are replaced in place, so spans move with the text, and hidden text links (formatting
     * "Link") get a cleaned URL too.
     */
    public static CharSequence cleanForSending(CharSequence text) {
        if (text == null || text.length() == 0 || !RetroConfig.cleanLinksOnSend.Bool()) {
            return text;
        }
        try {
            List<LinkCleaner.Replacement> changes = LinkCleaner.findChanges(text, LinkCleaner::cleanUrl);
            URLSpanReplacement[] textLinks = text instanceof Spanned
                    ? ((Spanned) text).getSpans(0, text.length(), URLSpanReplacement.class)
                    : new URLSpanReplacement[0];
            if (changes.isEmpty() && !anyCleanable(textLinks)) {
                return text;
            }
            if (!(text instanceof Spanned)) {
                return LinkCleaner.cleanText(text.toString());
            }
            SpannableStringBuilder builder = new SpannableStringBuilder(text);
            for (int i = changes.size() - 1; i >= 0; i--) {
                LinkCleaner.Replacement r = changes.get(i);
                builder.replace(r.start, r.end, r.replacement);
            }
            for (URLSpanReplacement span : builder.getSpans(0, builder.length(), URLSpanReplacement.class)) {
                String url = span.getURL();
                String cleaned = LinkCleaner.cleanUrl(url);
                if (cleaned == null || cleaned.equals(url)) {
                    continue;
                }
                int start = builder.getSpanStart(span);
                int end = builder.getSpanEnd(span);
                int flags = builder.getSpanFlags(span);
                builder.removeSpan(span);
                builder.setSpan(new URLSpanReplacement(cleaned, span.getTextStyleRun()), start, end, flags == 0 ? Spannable.SPAN_EXCLUSIVE_EXCLUSIVE : flags);
            }
            return builder;
        } catch (Exception e) {
            // never block a message because of the cleaner
            return text;
        }
    }

    private static boolean anyCleanable(URLSpanReplacement[] spans) {
        for (URLSpanReplacement span : spans) {
            String url = span.getURL();
            if (url != null && !url.equals(LinkCleaner.cleanUrl(url))) {
                return true;
            }
        }
        return false;
    }

    /** The link to open, cleaned when "Clean links you open" is on. Non-http links are returned unchanged. */
    public static Uri cleanForOpening(Uri uri) {
        if (uri == null || !RetroConfig.cleanLinksOnOpen.Bool()) {
            return uri;
        }
        try {
            String url = uri.toString();
            String cleaned = LinkCleaner.cleanUrl(url);
            return cleaned == null || cleaned.equals(url) ? uri : Uri.parse(cleaned);
        } catch (Exception e) {
            return uri;
        }
    }

    /** The text sent to Telegram's link preview request with X / Twitter post links pointed at fixupx.com. */
    public static String previewRequestText(String text) {
        try {
            return LinkCleaner.previewText(text);
        } catch (Exception e) {
            return text;
        }
    }
}
