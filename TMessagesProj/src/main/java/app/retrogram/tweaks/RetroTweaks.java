package app.retrogram.tweaks;

import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

import app.retrogram.RetroConfig;

/**
 * Small behaviour tweaks seen in other open-source clients (Inugram's feature list), written here from scratch:
 * remembered poll settings, gallery albums by size, a question before reacting in a chat you have not joined, and a
 * question before banning from the admin log. Each is one hook in a Telegram file.
 */
public final class RetroTweaks {

    private RetroTweaks() {
    }

    // ---- poll settings ----

    private static final String POLL_ANONYMOUS = "retro_poll_anonymous", POLL_MULTIPLE = "retro_poll_multiple", POLL_QUIZ = "retro_poll_quiz";

    /** Start values for a new poll's anonymous / multiple / quiz switches, or {@code null} to keep Telegram's. */
    public static boolean[] pollDefaults(TLRPC.Chat chat, Boolean forcedQuiz) {
        if (!RetroConfig.rememberPollSettings.Bool()) {
            return null;
        }
        SharedPreferences prefs = MessagesController.getGlobalMainSettings();
        boolean broadcast = ChatObject.isChannelAndNotMegaGroup(chat);
        return TweakRules.restorePoll(prefs.getBoolean(POLL_ANONYMOUS, true), prefs.getBoolean(POLL_MULTIPLE, false), prefs.getBoolean(POLL_QUIZ, false), broadcast, forcedQuiz);
    }

    /** Remembers the switches of a poll being sent; only the switches the screen showed. */
    public static void savePoll(boolean anonymous, boolean anonymousShown, boolean multiple, boolean multipleShown, boolean quiz, boolean quizShown) {
        if (!RetroConfig.rememberPollSettings.Bool()) {
            return;
        }
        SharedPreferences.Editor editor = MessagesController.getGlobalMainSettings().edit();
        if (anonymousShown) {
            editor.putBoolean(POLL_ANONYMOUS, anonymous);
        }
        if (multipleShown) {
            editor.putBoolean(POLL_MULTIPLE, multiple);
        }
        if (quizShown) {
            editor.putBoolean(POLL_QUIZ, quiz);
        }
        editor.apply();
    }

    // ---- gallery albums ----

    /** Albums in the attach menu, largest first, when "Sort albums by size" is on. "All ..." and camera albums stay first. */
    public static void sortAlbums(ArrayList<MediaController.AlbumEntry> albums, Integer cameraAlbumId) {
        if (!RetroConfig.sortAlbumsBySize.Bool() || albums == null) {
            return;
        }
        try {
            TweakRules.sortAlbums(albums, a -> a.bucketId == 0 || cameraAlbumId != null && a.bucketId == cameraAlbumId, a -> a.photos.size());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // ---- reactions in chats you have not joined ----

    private static final Set<Long> reactionConfirmed = new HashSet<>();

    /** Whether a reaction in {@code chat} should be asked about first (switch on, not a member, not asked yet). */
    public static boolean needsReactionConfirm(TLRPC.Chat chat) {
        return chat != null && RetroConfig.confirmReactionsNotJoined.Bool() && ChatObject.isNotInChat(chat) && !reactionConfirmed.contains(chat.id);
    }

    /** Asks once per chat (until the app restarts); {@code send} runs when the user agrees. */
    public static void confirmReaction(BaseFragment fragment, TLRPC.Chat chat, Theme.ResourcesProvider resourcesProvider, Runnable send) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), resourcesProvider);
        builder.setTitle(LocaleController.getString(R.string.RetroReactionConfirmTitle));
        builder.setMessage(AndroidUtilities.replaceTags(LocaleController.formatString(R.string.RetroReactionConfirmText, chat.title)));
        builder.setPositiveButton(LocaleController.getString(R.string.RetroReactionConfirmSend), (dialog, which) -> {
            reactionConfirmed.add(chat.id);
            send.run();
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    // ---- ban from the admin log ----

    /** Runs {@code ban} after "Ban ...?" when the switch is on, else at once. */
    public static void confirmBan(BaseFragment fragment, long peerId, TLRPC.Chat chat, Runnable ban) {
        if (!RetroConfig.confirmBanFromLog.Bool() || fragment == null || fragment.getParentActivity() == null) {
            ban.run();
            return;
        }
        String name = fragment.getMessagesController().getPeerName(peerId);
        AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.RetroBanConfirmTitle));
        builder.setMessage(AndroidUtilities.replaceTags(LocaleController.formatString(R.string.RetroBanConfirmText, name, chat != null ? chat.title : "")));
        builder.setPositiveButton(LocaleController.getString(R.string.RetroBanConfirmButton), (dialog, which) -> ban.run());
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        fragment.showDialog(dialog);
        android.widget.TextView button = (android.widget.TextView) dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        if (button != null) {
            button.setTextColor(Theme.getColor(Theme.key_text_RedBold, fragment.getResourceProvider()));
        }
    }
}
