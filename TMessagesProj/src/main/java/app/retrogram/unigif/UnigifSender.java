package app.retrogram.unigif;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.provider.MediaStore;
import android.text.TextUtils;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessageSuggestionParams;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.SendMessageChatArguments;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.ContentPreviewViewer;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import app.retrogram.unigif.UnigifModels.UnigifError;

/**
 * Sends a GIF picked from the UniGif library (docs/plans/08-unigif.md, WP U.6), or a video with sound from the
 * panel's Videos page (WP U.11), which goes out the same way but as a normal video instead of a GIF.
 *
 * A UniGif result has no {@code query_id}, so it cannot go out as an inline-bot result. Instead:
 * <ul>
 * <li>A GIF that was sent before is sent again as the Telegram document it became (no upload). That document is
 * only a shortcut: when Telegram refuses it (typically an expired file reference that can no longer be renewed
 * because the message it was first sent in is gone), {@link #retryFailedSend} removes the failed message and the
 * GIF is uploaded again, once, without the user doing anything.</li>
 * <li>Otherwise the MP4 is taken from {@link UnigifMediaCache} (downloaded from the UniGif server first if needed)
 * and uploaded as a normal GIF. Telegram then remembers the uploaded document under the media URL.</li>
 * </ul>
 */
public final class UnigifSender {

    /** Message param that marks a send of a remembered document; the value is a key into {@link #retries}. */
    static final String PARAM_RETRY = "ugf_retry";
    private static final int MAX_RETRIES = 64;

    /** Content URL → sends waiting for that file. UI thread only. More than one entry = taps during the download. */
    private static final HashMap<String, ArrayList<Utilities.Callback2<File, UnigifError>>> downloads = new HashMap<>();
    /** Retry key → the send to upload instead if that remembered document fails. UI thread only. */
    private static final LinkedHashMap<String, Send> retries = new LinkedHashMap<String, Send>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Send> eldest) {
            return size() > MAX_RETRIES;
        }
    };
    /** Ids of remembered documents Telegram refused; not offered again until an upload replaces them. */
    private static final Set<Long> staleDocuments = Collections.synchronizedSet(new HashSet<>());
    private static int lastRetryKey;

    private UnigifSender() {
    }

    /** Everything one tap on a GIF needs, kept so that a failed send can be redone as an upload. */
    private static final class Send {
        /** Weak: a pending retry must not keep a closed chat screen alive. */
        WeakReference<BaseFragment> fragment;
        AccountInstance account;
        TLRPC.BotInlineResult result;
        String gifId;
        String url;
        long dialogId;
        MessageObject replyToMsg;
        MessageObject replyToTopMsg;
        TL_stories.StoryItem storyItem;
        ChatActivity.ReplyQuote quote;
        boolean notify;
        int scheduleDate;
        int scheduleRepeatPeriod;
        SendMessageChatArguments chatArguments;
        long stars;
        long monoForumPeerId;
        MessageSuggestionParams suggestionParams;
        boolean spoiler;
        /** A UniGif video with sound: sent as a video document, not as a GIF. */
        boolean video;

        boolean encrypted() {
            return DialogObject.isEncryptedDialog(dialogId);
        }

        long expectedBytes() {
            return result.content.size;
        }

        BulletinFactory bulletins() {
            BaseFragment f = fragment.get();
            return f != null ? BulletinFactory.of(f) : BulletinFactory.global();
        }
    }

    /** Call on the UI thread, where the generic inline-result branch would have run. */
    public static void send(BaseFragment fragment, AccountInstance accountInstance, TLRPC.BotInlineResult result, String query,
                            long dialogId, MessageObject replyToMsg, MessageObject replyToTopMsg, TL_stories.StoryItem storyItem,
                            ChatActivity.ReplyQuote quote, boolean notify, int scheduleDate, int scheduleRepeatPeriod,
                            SendMessageChatArguments sendMessageChatArguments, long stars, long monoForumPeerId,
                            MessageSuggestionParams suggestionParams) {
        final String gifId = UnigifResults.gifId(result);
        if (gifId == null || accountInstance == null || result.content == null || TextUtils.isEmpty(result.content.url)) {
            return;
        }
        final Send send = new Send();
        send.fragment = new WeakReference<>(fragment);
        send.account = accountInstance;
        send.result = result;
        send.gifId = gifId;
        send.url = result.content.url;
        send.video = UnigifResults.isVideo(result);
        send.dialogId = dialogId;
        send.replyToMsg = replyToMsg;
        send.replyToTopMsg = replyToTopMsg;
        send.storyItem = storyItem;
        send.quote = quote;
        send.notify = notify;
        send.scheduleDate = scheduleDate;
        send.scheduleRepeatPeriod = scheduleRepeatPeriod;
        send.chatArguments = sendMessageChatArguments;
        send.stars = stars;
        send.monoForumPeerId = monoForumPeerId;
        send.suggestionParams = suggestionParams;
        // Set by the long-press preview's "send with spoiler"; read now, as sendSticker does, so it is not lost.
        send.spoiler = ContentPreviewViewer.nkbtn_hasMediaSpoilers;
        ContentPreviewViewer.nkbtn_hasMediaSpoilers = false;

        if (send.encrypted()) {
            // Sent documents are not remembered for secret chats; the file is encrypted and uploaded each time.
            upload(send, true);
            return;
        }
        // getSentFile waits for the storage queue, and the cache check reads the disk, so both stay off the UI thread.
        Utilities.globalQueue.postRunnable(() -> {
            Object[] sent = null;
            try {
                sent = accountInstance.getMessagesStorage().getSentFile(send.url, MessagesStorage.SENT_FILE_TYPE_VIDEO);
            } catch (Exception e) {
                FileLog.e(e);
            }
            TLRPC.TL_document found = sent != null && sent[0] instanceof TLRPC.TL_document ? (TLRPC.TL_document) sent[0] : null;
            if (found != null && (!isSameKind(send, found) || staleDocuments.contains(found.id))) {
                found = null;
            }
            final TLRPC.TL_document document = found;
            // "sent_<channel>_<message>_…": lets FileRefController renew an expired file reference from that message.
            final Object parent = document != null ? sent[1] : null;
            final File cached = document != null ? UnigifMediaCache.get(send.url, send.expectedBytes()) : null;
            AndroidUtilities.runOnUIThread(() -> {
                if (document == null) {
                    upload(send, true);
                    return;
                }
                sendRemembered(send, document, parent, cached);
                UnigifClient.use(gifId);
                if (cached == null) {
                    // Have the MP4 on the device in case Telegram refuses the remembered document.
                    fetch(send.url, send.expectedBytes(), send.video, null);
                }
            });
        });
    }

    /**
     * Hook in {@code SendMessagesHelper.performSendMessageRequest}, on the UI thread, when the server refused a
     * message. True = handled: the message was a remembered UniGif document that Telegram no longer accepts, so it
     * has been removed and the GIF is being uploaded again; the caller must not mark it as failed. Each send is
     * redone at most once.
     */
    public static boolean retryFailedSend(int account, MessageObject message, TLRPC.TL_error error) {
        if (error == null || message == null || message.messageOwner == null || message.messageOwner.params == null) {
            return false;
        }
        String key = message.messageOwner.params.get(PARAM_RETRY);
        Send send = key == null ? null : retries.remove(key);
        if (send == null || !shouldUploadInstead(error.text, error.code)) {
            return false;
        }
        TLRPC.Document document = message.getDocument();
        if (document != null) {
            staleDocuments.add(document.id);
        }
        FileLog.d("unigif: remembered document for " + send.gifId + " refused (" + error.text + "), uploading again");
        AccountInstance.getInstance(account).getSendMessagesHelper().cancelSendingMessage(message);
        upload(send, false);
        return true;
    }

    /**
     * Errors after which an upload can succeed where the remembered document failed: the document itself is the
     * problem (file reference, unknown or broken media) or the server had an internal error. Not permission, flood
     * or slow-mode errors, which an upload would hit again.
     */
    static boolean shouldUploadInstead(String errorText, int code) {
        if (code >= 500) {
            return true;
        }
        return errorText != null && (errorText.startsWith("FILE_") || errorText.startsWith("FILEREF_")
                || errorText.startsWith("MEDIA_") || errorText.startsWith("DOCUMENT_"));
    }

    /** Sends a document Telegram already has, as {@code SendMessagesHelper.sendSticker} does for a recent GIF. */
    private static void sendRemembered(Send send, TLRPC.TL_document document, Object parent, File cached) {
        final String key = String.valueOf(++lastRetryKey);
        retries.put(key, send);
        final HashMap<String, String> params = new HashMap<>();
        params.put(PARAM_RETRY, key);
        Utilities.globalQueue.postRunnable(() -> {
            // A thumbnail in the image cache, so the bubble is not blank while the message is sent.
            if (cached != null) {
                ArrayList<TLRPC.PhotoSize> thumbs = new ArrayList<>(document.thumbs);
                try {
                    SendMessagesHelper.ensureMediaThumbExists(send.account, false, document, cached.getAbsolutePath(), null, 0);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                if (document.thumbs.contains(null)) {
                    document.thumbs = thumbs;
                }
            }
            final Bitmap[] bitmap = new Bitmap[1];
            final String thumbKey = SendMessagesHelper.getKeyForPhotoSize(send.account, FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 320), bitmap, true, true);
            AndroidUtilities.runOnUIThread(() -> {
                if (bitmap[0] != null && thumbKey != null) {
                    ImageLoader.getInstance().putImageToCache(new BitmapDrawable(bitmap[0]), thumbKey, false);
                }
                // No path: with one, SendMessagesHelper would prepare its own upload fallback; retryFailedSend is ours.
                sendMessage(send, document, null, params, parent);
            });
        });
    }

    /** Gets the MP4 onto the device if needed, then uploads it as a new GIF document. */
    private static void upload(Send send, boolean countUse) {
        fetch(send.url, send.expectedBytes(), send.video, (file, error) -> {
            if (file == null) {
                send.bulletins().createErrorBulletin(UnigifErrors.message(error)).show();
                return;
            }
            Utilities.globalQueue.postRunnable(() -> {
                final boolean encrypted = send.encrypted();
                final TLRPC.TL_document document = newDocument(send, file, encrypted);
                final Bitmap[] bitmap = new Bitmap[1];
                final String thumbKey = SendMessagesHelper.getKeyForPhotoSize(send.account, FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 320), bitmap, true, true);
                AndroidUtilities.runOnUIThread(() -> {
                    if (bitmap[0] != null && thumbKey != null) {
                        ImageLoader.getInstance().putImageToCache(new BitmapDrawable(bitmap[0]), thumbKey, false);
                    }
                    // "originalPath": the key under which Telegram remembers the uploaded document for the next send.
                    // No "id"/"query_id": those would turn the send into messages.sendInlineBotResult.
                    HashMap<String, String> params = new HashMap<>();
                    params.put("originalPath", send.url);
                    sendMessage(send, document, file.getAbsolutePath(), params, null);
                    if (countUse) {
                        UnigifClient.use(send.gifId);
                    }
                });
            });
        });
    }

    /** A remembered document is only reused for the same kind of send: a GIF as a GIF, a video as a video. */
    private static boolean isSameKind(Send send, TLRPC.Document document) {
        return send.video ? MessageObject.isVideoDocument(document) && !MessageObject.isGifDocument(document) : MessageObject.isGifDocument(document);
    }

    /**
     * A GIF document for the local MP4, the same shape Telegram gives an animated MP4 it uploads itself. For a video
     * with sound, a plain streamable video document: no "animated" attribute, so Telegram shows a video player with
     * sound instead of a looping GIF.
     */
    private static TLRPC.TL_document newDocument(Send send, File file, boolean encrypted) {
        TLRPC.TL_document document = new TLRPC.TL_document();
        document.id = 0;
        document.dc_id = 0;
        document.mime_type = "video/mp4";
        document.file_reference = new byte[0];
        document.date = send.account.getConnectionsManager().getCurrentTime();
        document.size = file.length();

        TLRPC.TL_documentAttributeFilename fileName = new TLRPC.TL_documentAttributeFilename();
        fileName.file_name = send.video ? "video.mp4" : "animation.gif";
        document.attributes.add(fileName);

        TLRPC.TL_documentAttributeVideo video = encrypted ? new TLRPC.TL_documentAttributeVideo_layer159() : new TLRPC.TL_documentAttributeVideo();
        for (TLRPC.DocumentAttribute attribute : send.result.content.attributes) {
            if (attribute instanceof TLRPC.TL_documentAttributeVideo) {
                video.w = attribute.w;
                video.h = attribute.h;
                video.duration = attribute.duration;
                break;
            }
        }
        if (video.w <= 0 || video.h <= 0) {
            int[] wh = MessageObject.getInlineResultWidthAndHeight(send.result);
            video.w = wh[0];
            video.h = wh[1];
        }
        if (send.video) {
            video.supports_streaming = !encrypted;
        }
        document.attributes.add(video);
        if (!send.video) {
            document.attributes.add(new TLRPC.TL_documentAttributeAnimated());
        }

        int side = encrypted ? 90 : 320;
        try {
            Bitmap bitmap = SendMessagesHelper.createVideoThumbnail(file.getAbsolutePath(), MediaStore.Video.Thumbnails.MINI_KIND);
            if (bitmap != null) {
                TLRPC.PhotoSize thumb = ImageLoader.scaleAndSaveImage(bitmap, side, side, side > 90 ? 80 : 55, false);
                if (thumb != null) {
                    document.thumbs.add(thumb);
                    document.flags |= 1;
                }
                bitmap.recycle();
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        if (document.thumbs.isEmpty()) {
            TLRPC.PhotoSize thumb = new TLRPC.TL_photoSize();
            thumb.w = video.w;
            thumb.h = video.h;
            thumb.size = 0;
            thumb.location = new TLRPC.TL_fileLocationUnavailable();
            thumb.type = "x";
            document.thumbs.add(thumb);
            document.flags |= 1;
        }
        return document;
    }

    private static void sendMessage(Send send, TLRPC.TL_document document, String path, HashMap<String, String> params, Object parent) {
        SendMessagesHelper.SendMessageParams message = SendMessagesHelper.SendMessageParams.of(document, null, path, send.dialogId,
                send.replyToMsg, send.replyToTopMsg, null, null, null, params, send.notify, send.scheduleDate,
                send.scheduleRepeatPeriod, 0, parent, null, false);
        message.replyToStoryItem = send.storyItem;
        message.replyQuote = send.quote;
        message.sendMessageChatArguments = send.chatArguments;
        message.payStars = send.stars;
        message.monoForumPeer = send.monoForumPeerId;
        message.suggestionParams = send.suggestionParams;
        message.hasMediaSpoilers = send.spoiler;
        send.account.getSendMessagesHelper().sendMessage(message);
    }

    /**
     * Runs {@code done} (may be null: just warm the cache) with the local MP4 once it is in {@link UnigifMediaCache},
     * or with null and the error. One download per URL at a time. UI thread.
     */
    private static void fetch(String url, long expectedBytes, boolean large, Utilities.Callback2<File, UnigifError> done) {
        ArrayList<Utilities.Callback2<File, UnigifError>> waiting = downloads.get(url);
        if (waiting != null) {
            if (done != null) {
                waiting.add(done);
            }
            return;
        }
        waiting = new ArrayList<>();
        if (done != null) {
            waiting.add(done);
        }
        downloads.put(url, waiting);
        Utilities.globalQueue.postRunnable(() -> {
            final File cached = UnigifMediaCache.get(url, expectedBytes);
            final File target = cached != null ? cached : UnigifMediaCache.file(url);
            AndroidUtilities.runOnUIThread(() -> {
                if (cached != null) {
                    finishFetch(url, cached, null);
                    return;
                }
                UnigifClient.download(url, target, large, (downloaded, error) -> {
                    if (error != null) {
                        finishFetch(url, null, error);
                        return;
                    }
                    Utilities.globalQueue.postRunnable(() -> {
                        final boolean usable = UnigifMediaCache.isUsable(target);
                        if (usable) {
                            UnigifMediaCache.trim(target);
                        } else {
                            // Whatever the server sent is not an MP4 (an error page from a proxy, say).
                            target.delete();
                        }
                        AndroidUtilities.runOnUIThread(() -> finishFetch(url, usable ? target : null,
                                usable ? null : new UnigifError(UnigifError.KIND_BAD_RESPONSE, 200, null, null)));
                    });
                });
            });
        });
    }

    private static void finishFetch(String url, File file, UnigifError error) {
        ArrayList<Utilities.Callback2<File, UnigifError>> finished = downloads.remove(url);
        if (finished == null) {
            return;
        }
        for (int a = 0; a < finished.size(); a++) {
            // Only the first waiting send reports a failure; the rest would repeat the same bulletin.
            if (file != null || a == 0) {
                finished.get(a).run(file, error);
            }
        }
    }
}
