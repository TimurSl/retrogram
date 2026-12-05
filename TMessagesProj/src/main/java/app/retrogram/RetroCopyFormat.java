package app.retrogram;

import android.text.SpannableStringBuilder;
import android.text.TextUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Copying several selected messages in the format of Telegram Desktop:
 *
 * <pre>
 * [12/5/26 1:46 AM] Alice in reply to Bob:
 * &gt; ‎⁨quoted reply text⁩
 * message text
 * [12/5/26 2:29 AM] Bob: single line text
 * </pre>
 *
 * The header and its text share a line unless the message is a reply: then the quote of the replied message (or the
 * part the sender quoted) follows on its own "&gt; " line, wrapped in LRM + FSI ... PDI like Desktop does, and the text
 * starts on the next line. Messages are separated by a single line break.
 */
public final class RetroCopyFormat {

    /** U+200E LEFT-TO-RIGHT MARK + U+2068 FIRST STRONG ISOLATE: Desktop puts these in front of the quoted text. */
    static final String QUOTE_OPEN = "‎⁨";
    /** U+2069 POP DIRECTIONAL ISOLATE, closing the isolate when the quote is not cut short. */
    static final String QUOTE_CLOSE = "⁩";
    /** A quoted text longer than this is cut and ends in "..." (and, like Desktop's, loses its closing PDI). */
    static final int QUOTE_MAX_LENGTH = 100;

    private RetroCopyFormat() {
    }

    /** Whether copying several messages should use this format. */
    public static boolean enabled() {
        return RetroConfig.desktopCopyFormat.Bool();
    }

    /** Builds the clipboard text for the given messages, already in chat order (oldest first). */
    public static CharSequence format(List<MessageObject> messages) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        SimpleDateFormat dateFormat = dateFormat(LocaleController.is24HourFormat);
        for (MessageObject message : messages) {
            if (message == null || message.messageOwner == null) {
                continue;
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            String replyAuthor = null;
            String quote = null;
            TLRPC.MessageReplyHeader replyTo = message.messageOwner.reply_to;
            if (replyTo != null && !message.isReplyToStory()) {
                if (message.hasValidReplyMessageObject()) {
                    replyAuthor = authorName(message.replyMessageObject);
                    quote = String.valueOf(ChatActivity.getMessageContent(message.replyMessageObject, 0, false));
                } else if (replyTo.reply_from != null) {
                    replyAuthor = externalAuthorName(message, replyTo.reply_from);
                }
                if (replyTo.quote && !TextUtils.isEmpty(replyTo.quote_text)) {
                    quote = replyTo.quote_text;
                }
            }
            out.append(header(dateFormat.format(new Date(message.messageOwner.date * 1000L)), authorName(message), replyAuthor));
            if (replyAuthor != null) {
                out.append('\n');
                if (!TextUtils.isEmpty(quote)) {
                    out.append(quoteLine(quote)).append('\n');
                }
            } else {
                out.append(' ');
            }
            out.append(ChatActivity.getMessageContent(message, 0, false));
        }
        return out;
    }

    /** "M/d/yy h:mm AM" like Desktop with an English locale; 24-hour clocks get "M/d/yy H:mm". */
    static SimpleDateFormat dateFormat(boolean is24Hour) {
        return new SimpleDateFormat(is24Hour ? "M/d/yy H:mm" : "M/d/yy h:mm a", Locale.US);
    }

    /** "[date] Author:" or "[date] Author in reply to Other:". */
    static String header(String date, String author, String replyAuthor) {
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(date).append("] ").append(author == null ? "" : author);
        if (replyAuthor != null) {
            sb.append(" in reply to ").append(replyAuthor);
        }
        return sb.append(':').toString();
    }

    /**
     * The "&gt; " line for a quoted text: only its first line is kept, and a text that goes on (more lines, or more than
     * {@link #QUOTE_MAX_LENGTH} characters) is cut and ends in "...".
     */
    static String quoteLine(String quote) {
        String text = quote.trim();
        boolean cut = false;
        int newline = text.indexOf('\n');
        if (newline >= 0) {
            text = text.substring(0, newline).trim();
            cut = true;
        }
        if (text.length() > QUOTE_MAX_LENGTH) {
            int end = QUOTE_MAX_LENGTH;
            // Do not split a surrogate pair (emoji).
            if (Character.isHighSurrogate(text.charAt(end - 1))) {
                end--;
            }
            text = text.substring(0, end).trim();
            cut = true;
        }
        return "> " + QUOTE_OPEN + text + (cut ? "..." : QUOTE_CLOSE);
    }

    private static String authorName(MessageObject message) {
        if (message == null || message.messageOwner == null) {
            return "";
        }
        MessagesController controller = MessagesController.getInstance(message.currentAccount);
        long fromId = message.getFromChatId();
        if (fromId > 0) {
            TLRPC.User user = controller.getUser(fromId);
            if (user != null) {
                return UserObject.getUserName(user);
            }
        } else if (fromId < 0) {
            TLRPC.Chat chat = controller.getChat(-fromId);
            if (chat != null && chat.title != null) {
                return chat.title;
            }
        }
        if (message.messageOwner.fwd_from != null && message.messageOwner.fwd_from.from_name != null) {
            return message.messageOwner.fwd_from.from_name;
        }
        return message.messageOwner.post_author != null ? message.messageOwner.post_author : "";
    }

    /** Author of a reply to a message from another chat, whose message object is not loaded. */
    private static String externalAuthorName(MessageObject message, TLRPC.MessageFwdHeader from) {
        MessagesController controller = MessagesController.getInstance(message.currentAccount);
        if (from.from_id != null) {
            long peerId = org.telegram.messenger.DialogObject.getPeerDialogId(from.from_id);
            if (peerId > 0) {
                TLRPC.User user = controller.getUser(peerId);
                if (user != null) {
                    return UserObject.getUserName(user);
                }
            } else if (peerId < 0) {
                TLRPC.Chat chat = controller.getChat(-peerId);
                if (chat != null && chat.title != null) {
                    return chat.title;
                }
            }
        }
        return from.from_name != null ? from.from_name : "";
    }
}
