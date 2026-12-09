package app.retrogram.unigif;

import android.content.Context;
import android.widget.Toast;

import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

/**
 * The story editor's sticker sheet, GIFs page, in UniGif mode (docs/plans/08-unigif.md, WP U.9). The editor needs a
 * Telegram document for a GIF sticker; a UniGif result has none, so it is made first ({@link UnigifDocuments}) behind
 * a spinner that Back cancels.
 */
public final class UnigifStorySheet {

    private UnigifStorySheet() {
    }

    /** A UniGif result without a document: the tap has to wait for {@link #resolve}. */
    public static boolean needsDocument(TLObject picked) {
        return picked instanceof TLRPC.BotInlineResult && UnigifResults.isUnigif((TLRPC.BotInlineResult) picked)
                && ((TLRPC.BotInlineResult) picked).document == null;
    }

    /** Calls {@code done} with the document on the UI thread, unless the spinner was cancelled or it failed (a toast says why). */
    public static void resolve(Context context, Theme.ResourcesProvider resourcesProvider, int account, TLRPC.BotInlineResult result,
                               Utilities.Callback<TLRPC.Document> done) {
        final boolean[] cancelled = new boolean[1];
        final AlertDialog progress = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER, resourcesProvider);
        progress.setCanCancel(true);
        progress.setOnCancelListener(d -> cancelled[0] = true);
        progress.showDelayed(250);
        UnigifDocuments.resolve(account, result, (document, error) -> {
            if (cancelled[0]) {
                return;
            }
            try {
                progress.dismiss();
            } catch (Exception ignore) {
            }
            if (document != null) {
                done.run(document);
            } else if (error != null) {
                Toast.makeText(context, error, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
