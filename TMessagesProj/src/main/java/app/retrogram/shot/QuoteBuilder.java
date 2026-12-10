package app.retrogram.shot;

import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;

import java.util.ArrayList;
import java.util.List;

/** Turns chat messages into what {@link QuoteRenderer} draws, the way quote-bot builds its quote-api request. */
final class QuoteBuilder {

    private final int account;
    private final long chatId;
    private final ShotSettings settings;
    private final ShotImages images = new ShotImages();
    private final ArrayList<Item> items = new ArrayList<>();

    private static final class Item {
        QuoteRenderer.Msg msg;
        ShotImages.Slot avatar;
        ShotImages.Slot media;
        ShotImages.Slot replyThumb;
    }

    /** {@code chatId}: the group the messages are in (for admin titles), or 0. */
    QuoteBuilder(int account, long chatId, ShotSettings settings) {
        this.account = account;
        this.chatId = chatId;
        this.settings = settings;
    }

    /** Builds the messages and starts loading their pictures; {@code done} runs when they are in (or after a while). */
    void build(List<MessageObject> messages, Runnable done) {
        items.clear();
        for (MessageObject message : messages) {
            if (message == null || message.messageOwner == null) {
                continue;
            }
            items.add(item(message));
        }
        images.whenLoaded(8000, () -> {
            for (Item item : items) {
                fill(item);
            }
            done.run();
        });
    }

    List<QuoteRenderer.Msg> messages() {
        ArrayList<QuoteRenderer.Msg> out = new ArrayList<>();
        for (Item item : items) {
            out.add(item.msg);
        }
        return out;
    }

    /** Message counts for the paging (each item is one message here). */
    int count() {
        return items.size();
    }

    void release() {
        images.release();
    }

    private void fill(Item item) {
        QuoteRenderer.Msg m = item.msg;
        if (item.avatar != null) {
            m.avatar = item.avatar.bitmap;
        }
        if (item.media != null) {
            m.media = item.media.bitmap;
            if (m.media != null && (m.mediaWidth <= 0 || m.mediaHeight <= 0 || m.mediaKind == QuoteRenderer.MEDIA_STICKER)) {
                m.mediaWidth = m.media.getWidth();
                m.mediaHeight = m.media.getHeight();
            }
        }
        if (m.mediaKind != QuoteRenderer.MEDIA_NONE && m.media == null && (m.mediaWidth <= 0 || m.mediaHeight <= 0)) {
            m.mediaKind = QuoteRenderer.MEDIA_NONE;
        }
        if (item.replyThumb != null && m.reply != null) {
            m.reply.thumb = item.replyThumb.bitmap;
        }
    }

    private Item item(MessageObject message) {
        Item item = new Item();
        QuoteRenderer.Msg m = new QuoteRenderer.Msg();
        item.msg = m;
        MessagesController mc = MessagesController.getInstance(account);

        long senderId = message.getFromChatId();
        TLRPC.MessageFwdHeader fwd = message.messageOwner.fwd_from;
        String forwardName = null;
        long forwardId = 0;
        if (fwd != null) {
            if (fwd.from_id != null) {
                forwardId = MessageObject.getPeerId(fwd.from_id);
                forwardName = name(peer(forwardId));
            }
            if (TextUtils.isEmpty(forwardName)) {
                forwardName = fwd.from_name;
            }
        }
        TLObject sender;
        if (fwd != null && settings.forwardAsAuthor && (forwardId != 0 || !TextUtils.isEmpty(forwardName))) {
            // quote-bot: a forwarded message is quoted as its original author's
            senderId = forwardId != 0 ? forwardId : syntheticId(forwardName);
            sender = forwardId != 0 ? peer(forwardId) : null;
            m.name = forwardId != 0 && sender != null ? name(sender) : forwardName;
        } else {
            sender = peer(senderId);
            m.name = sender != null ? name(sender) : "";
            if (fwd != null && !TextUtils.isEmpty(forwardName)) {
                m.forwardLabel = LocaleController.getString(R.string.ForwardedFrom) + " " + forwardName;
            }
        }
        if (TextUtils.isEmpty(m.name)) {
            m.name = forwardName != null ? forwardName : "";
        }
        m.senderId = senderId;
        int colorId = sender instanceof TLRPC.User ? UserObject.getColorId((TLRPC.User) sender)
                : sender instanceof TLRPC.Chat ? ChatObject.getColorId((TLRPC.Chat) sender) : QuoteColor.colorIndex(senderId);
        int[][] accents = accents(colorId);
        m.accentLight = accents[0];
        m.accentDark = accents[1];
        m.colorIndex = colorId >= 0 && colorId < 7 ? colorId : QuoteColor.colorIndex(senderId);
        if (settings.showAvatars && sender != null) {
            item.avatar = images.add(ImageLocation.getForUserOrChat(sender, ImageLocation.TYPE_SMALL), "100_100", null, null, sender, null);
        }
        if (settings.showAdminTitles && chatId != 0 && senderId > 0 && fwd == null) {
            try {
                String rank = mc.getAdminRank(chatId, senderId);
                if (!TextUtils.isEmpty(rank)) {
                    m.tag = rank;
                }
            } catch (Throwable ignore) {
            }
        }

        // text and media
        boolean media = false;
        int type = message.type;
        if (type == MessageObject.TYPE_PHOTO) {
            media = photo(item, message, QuoteRenderer.MEDIA_PHOTO, 800);
        } else if (type == MessageObject.TYPE_VIDEO || type == MessageObject.TYPE_GIF) {
            media = photo(item, message, QuoteRenderer.MEDIA_PHOTO, 640);
        } else if (type == MessageObject.TYPE_ROUND_VIDEO) {
            media = photo(item, message, QuoteRenderer.MEDIA_ROUND, 400);
        } else if (type == MessageObject.TYPE_STICKER || type == MessageObject.TYPE_ANIMATED_STICKER) {
            media = sticker(item, message);
        } else if (message.isVoice()) {
            m.row = QuoteRenderer.ROW_VOICE;
            m.waveform = waveform(message.getDocument());
            m.rowSubtitle = AndroidUtilities.formatShortDuration((int) message.getDuration());
            media = true;
        } else if (message.isMusic()) {
            m.row = QuoteRenderer.ROW_AUDIO;
            m.rowTitle = message.getMusicTitle();
            m.rowSubtitle = message.getMusicAuthor();
            media = true;
        } else if (type == MessageObject.TYPE_FILE) {
            m.row = QuoteRenderer.ROW_FILE;
            m.rowTitle = message.getDocumentName();
            m.rowSubtitle = AndroidUtilities.formatFileSize(message.getSize());
            media = true;
        }
        if (media) {
            m.text = message.caption;
        } else if (type == MessageObject.TYPE_TEXT || type == MessageObject.TYPE_EMOJIS || message.contentType == 1) {
            m.text = message.messageText;
        } else {
            m.text = ChatActivity.getMessageContent(message, 0, false);
        }
        if (TextUtils.isEmpty(m.text)) {
            m.text = null;
        }
        if (settings.media == ShotSettings.MEDIA_HIDE && m.text != null && m.mediaKind != QuoteRenderer.MEDIA_NONE) {
            // quote-bot's "t" flag: the text only, when there is text
            m.mediaKind = QuoteRenderer.MEDIA_NONE;
            item.media = null;
        }

        if (settings.includeReply) {
            m.reply = reply(item, message);
        }
        return item;
    }

    private boolean photo(Item item, MessageObject message, int kind, int side) {
        QuoteRenderer.Msg m = item.msg;
        if (message.photoThumbs == null || message.photoThumbs.isEmpty()) {
            return false;
        }
        TLRPC.PhotoSize big = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, side);
        TLRPC.PhotoSize small = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, 40);
        if (big == null) {
            return false;
        }
        m.mediaKind = kind;
        m.mediaWidth = big.w;
        m.mediaHeight = big.h;
        item.media = images.add(ImageLocation.getForObject(big, message.photoThumbsObject), null,
                small != null && small != big ? ImageLocation.getForObject(small, message.photoThumbsObject) : null, null, message, null);
        return true;
    }

    private boolean sticker(Item item, MessageObject message) {
        QuoteRenderer.Msg m = item.msg;
        TLRPC.Document document = message.getDocument();
        if (document == null) {
            return false;
        }
        m.mediaKind = QuoteRenderer.MEDIA_STICKER;
        m.mediaWidth = 512;
        m.mediaHeight = 512;
        for (TLRPC.DocumentAttribute attribute : document.attributes) {
            if (attribute instanceof TLRPC.TL_documentAttributeImageSize || attribute instanceof TLRPC.TL_documentAttributeVideo) {
                if (attribute.w > 0 && attribute.h > 0) {
                    m.mediaWidth = attribute.w;
                    m.mediaHeight = attribute.h;
                }
            }
        }
        TLRPC.PhotoSize thumb = message.photoThumbs != null ? FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, 320) : null;
        ImageLocation thumbLocation = thumb != null ? ImageLocation.getForDocument(thumb, document) : null;
        if (message.isSticker() && !message.isAnimatedSticker() && !message.isVideoSticker()) {
            item.media = images.add(ImageLocation.getForDocument(document), null, thumbLocation, null, message, "webp");
        } else {
            // animated and video stickers: their still preview
            item.media = images.add(thumbLocation, null, null, null, message, null);
        }
        return true;
    }

    private QuoteRenderer.Reply reply(Item item, MessageObject message) {
        TLRPC.MessageReplyHeader header = message.messageOwner.reply_to;
        if (header == null || message.isReplyToStory()) {
            return null;
        }
        QuoteRenderer.Reply reply = new QuoteRenderer.Reply();
        MessageObject replied = message.replyMessageObject;
        long replyId = 0;
        if (replied != null && replied.messageOwner != null) {
            replyId = replied.getFromChatId();
            TLObject p = peer(replyId);
            reply.name = p != null ? name(p) : "";
            if (replied.type == MessageObject.TYPE_TEXT || replied.type == MessageObject.TYPE_EMOJIS) {
                reply.text = replied.messageText;
            } else if (!TextUtils.isEmpty(replied.caption)) {
                reply.text = replied.caption;
            } else {
                reply.text = ChatActivity.getMessageContent(replied, 0, false);
            }
            if (replied.photoThumbs != null && !replied.photoThumbs.isEmpty() && replied.type != MessageObject.TYPE_STICKER) {
                TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(replied.photoThumbs, 160);
                if (size != null) {
                    item.replyThumb = images.add(ImageLocation.getForObject(size, replied.photoThumbsObject), "80_80", null, null, replied, null);
                }
            }
        } else if (header.reply_from != null) {
            if (header.reply_from.from_id != null) {
                replyId = MessageObject.getPeerId(header.reply_from.from_id);
                reply.name = name(peer(replyId));
            }
            if (TextUtils.isEmpty(reply.name)) {
                reply.name = header.reply_from.from_name;
            }
        } else {
            return null;
        }
        if (header.quote && !TextUtils.isEmpty(header.quote_text)) {
            reply.text = header.quote_text;
        }
        if (TextUtils.isEmpty(reply.name)) {
            reply.name = "…";
        }
        TLObject p = replyId != 0 ? peer(replyId) : null;
        int colorId = p instanceof TLRPC.User ? UserObject.getColorId((TLRPC.User) p)
                : p instanceof TLRPC.Chat ? ChatObject.getColorId((TLRPC.Chat) p) : QuoteColor.colorIndex(replyId);
        int[][] accents = accents(colorId);
        reply.accentLight = accents[0];
        reply.accentDark = accents[1];
        reply.colorIndex = colorId >= 0 && colorId < 7 ? colorId : QuoteColor.colorIndex(replyId);
        return reply;
    }

    /** Telegram accent colours of a peer colour id, {light, dark}; ids past 20 come from the server's colour list. */
    private int[][] accents(int colorId) {
        int[] light = QuoteColor.accent(colorId, true);
        int[] dark = QuoteColor.accent(colorId, false);
        if (light == null || dark == null) {
            try {
                MessagesController.PeerColors colors = MessagesController.getInstance(account).peerColors;
                MessagesController.PeerColor color = colors != null ? colors.getColor(colorId) : null;
                if (color != null) {
                    light = new int[]{color.getColor1(false), color.getColor2(false), color.getColor3(false)};
                    dark = new int[]{color.getColor1(true), color.getColor2(true), color.getColor3(true)};
                }
            } catch (Throwable ignore) {
            }
        }
        return new int[][]{light, dark};
    }

    private TLObject peer(long id) {
        MessagesController mc = MessagesController.getInstance(account);
        if (id > 0) {
            return mc.getUser(id);
        } else if (id < 0) {
            return mc.getChat(-id);
        }
        return null;
    }

    private static String name(TLObject peer) {
        if (peer instanceof TLRPC.User) {
            return UserObject.getUserName((TLRPC.User) peer);
        } else if (peer instanceof TLRPC.Chat) {
            return ((TLRPC.Chat) peer).title;
        }
        return null;
    }

    /** A stable pseudo id for a sender known only by name (hidden forwards), so runs and colours stay together. */
    private static long syntheticId(String name) {
        return name == null ? 1 : 1_000_000_000_000L + (name.hashCode() & 0x7fffffffL);
    }

    private static byte[] waveform(TLRPC.Document document) {
        if (document == null) {
            return null;
        }
        for (TLRPC.DocumentAttribute attribute : document.attributes) {
            if (attribute instanceof TLRPC.TL_documentAttributeAudio && attribute.waveform != null) {
                return attribute.waveform;
            }
        }
        return null;
    }
}
