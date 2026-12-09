package app.retrogram.unigif;

import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * Turns a UniGif result into a Telegram document, for screens that only work with documents: the story editor's
 * sticker sheet (docs/plans/08-unigif.md, WP U.9). No message is sent:
 * <ol>
 * <li>a document made for the same media URL earlier in this process is reused;</li>
 * <li>else a document Telegram remembers from sending the GIF in a chat (the sent-file table) is reused;</li>
 * <li>else the MP4 is taken from {@link UnigifMediaCache} (downloaded first if needed), uploaded, and turned into a
 * document with {@code messages.uploadMedia}, as Telegram does for files in rich messages.</li>
 * </ol>
 * UI thread only. The callback gets the document, or null and a message to show.
 */
public final class UnigifDocuments {

    /** "account:url" → the document made or found for it. */
    private static final HashMap<String, TLRPC.Document> known = new HashMap<>();
    /** "account:url" → callers waiting for that document. */
    private static final HashMap<String, ArrayList<Utilities.Callback2<TLRPC.Document, String>>> waiting = new HashMap<>();

    private UnigifDocuments() {
    }

    public static void resolve(int account, TLRPC.BotInlineResult result, Utilities.Callback2<TLRPC.Document, String> done) {
        if (result == null || result.content == null || TextUtils.isEmpty(result.content.url)) {
            done.run(null, LocaleController.getString(R.string.ErrorOccurred));
            return;
        }
        if (result.document != null) {
            done.run(result.document, null);
            return;
        }
        final String url = result.content.url;
        final String key = account + ":" + url;
        TLRPC.Document doc = known.get(key);
        if (doc != null) {
            done.run(doc, null);
            UnigifClient.use(UnigifResults.gifId(result));
            return;
        }
        ArrayList<Utilities.Callback2<TLRPC.Document, String>> list = waiting.get(key);
        if (list != null) {
            list.add(done);
            return;
        }
        list = new ArrayList<>();
        list.add(done);
        waiting.put(key, list);

        Utilities.globalQueue.postRunnable(() -> {
            TLRPC.Document sent = null;
            try {
                Object[] data = MessagesStorage.getInstance(account).getSentFile(url, MessagesStorage.SENT_FILE_TYPE_VIDEO);
                if (data != null && data[0] instanceof TLRPC.TL_document) {
                    TLRPC.TL_document d = (TLRPC.TL_document) data[0];
                    if (MessageObject.isGifDocument(d) && !UnigifSender.staleDocuments.contains(d.id)) {
                        sent = d;
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            final TLRPC.Document found = sent;
            AndroidUtilities.runOnUIThread(() -> {
                if (found != null) {
                    finish(key, found, null, result);
                    return;
                }
                UnigifSender.fetch(url, result.content.size, false, (file, error) -> {
                    if (file == null) {
                        finish(key, null, UnigifErrors.message(error), result);
                        return;
                    }
                    upload(account, file, result, key);
                });
            });
        });
    }

    private static void upload(int account, File file, TLRPC.BotInlineResult result, String key) {
        final String path = file.getAbsolutePath();
        final NotificationCenter nc = NotificationCenter.getInstance(account);
        final NotificationCenter.NotificationCenterDelegate[] observer = new NotificationCenter.NotificationCenterDelegate[1];
        observer[0] = (id, acc, args) -> {
            if (args.length == 0 || !path.equals(args[0])) {
                return;
            }
            nc.removeObserver(observer[0], NotificationCenter.fileUploaded);
            nc.removeObserver(observer[0], NotificationCenter.fileUploadFailed);
            if (id == NotificationCenter.fileUploaded) {
                uploadMedia(account, (TLRPC.InputFile) args[1], result, key);
            } else {
                finish(key, null, LocaleController.getString(R.string.ErrorOccurred), result);
            }
        };
        nc.addObserver(observer[0], NotificationCenter.fileUploaded);
        nc.addObserver(observer[0], NotificationCenter.fileUploadFailed);
        FileLoader.getInstance(account).uploadFile(path, false, false, ConnectionsManager.FileTypeVideo);
    }

    /** The same shape as the GIF document {@link UnigifSender} uploads: an animated, silent MP4. */
    private static void uploadMedia(int account, TLRPC.InputFile inputFile, TLRPC.BotInlineResult result, String key) {
        TLRPC.TL_inputMediaUploadedDocument media = new TLRPC.TL_inputMediaUploadedDocument();
        media.file = inputFile;
        media.mime_type = "video/mp4";
        media.nosound_video = true;
        TLRPC.TL_documentAttributeVideo video = new TLRPC.TL_documentAttributeVideo();
        for (TLRPC.DocumentAttribute attribute : result.content.attributes) {
            if (attribute instanceof TLRPC.TL_documentAttributeVideo) {
                video.w = attribute.w;
                video.h = attribute.h;
                video.duration = attribute.duration;
                break;
            }
        }
        if (video.w <= 0 || video.h <= 0) {
            int[] wh = MessageObject.getInlineResultWidthAndHeight(result);
            video.w = wh[0];
            video.h = wh[1];
        }
        media.attributes.add(video);
        media.attributes.add(new TLRPC.TL_documentAttributeAnimated());
        TLRPC.TL_documentAttributeFilename name = new TLRPC.TL_documentAttributeFilename();
        name.file_name = "animation.gif";
        media.attributes.add(name);

        TLRPC.TL_messages_uploadMedia req = new TLRPC.TL_messages_uploadMedia();
        req.peer = new TLRPC.TL_inputPeerSelf();
        req.media = media;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLRPC.TL_messageMediaDocument && ((TLRPC.TL_messageMediaDocument) response).document != null) {
                finish(key, ((TLRPC.TL_messageMediaDocument) response).document, null, result);
            } else {
                if (error != null) {
                    FileLog.e("unigif: uploadMedia failed: " + error.text);
                }
                finish(key, null, LocaleController.getString(R.string.ErrorOccurred), result);
            }
        }));
    }

    private static void finish(String key, TLRPC.Document document, String error, TLRPC.BotInlineResult result) {
        if (document != null) {
            known.put(key, document);
            UnigifClient.use(UnigifResults.gifId(result));
        }
        ArrayList<Utilities.Callback2<TLRPC.Document, String>> list = waiting.remove(key);
        if (list == null) {
            return;
        }
        for (int a = 0; a < list.size(); a++) {
            // Only the first caller reports a failure; the rest would repeat the same message.
            if (document != null || a == 0) {
                list.get(a).run(document, error);
            }
        }
    }
}
