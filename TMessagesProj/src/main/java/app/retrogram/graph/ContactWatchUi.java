package app.retrogram.graph;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;

/** The chat menu entry of WP 6.6. */
public final class ContactWatchUi {

    private ContactWatchUi() {
    }

    public static String itemText(int account, long userId) {
        return LocaleController.getString(ContactWatch.watchedIds(account).contains(userId) ? R.string.RetroWatchStop : R.string.RetroWatchStart);
    }

    /** Chat menu → Watch changes / Stop watching. */
    public static void toggle(ChatActivity chat, TLRPC.User user, ActionBarMenuItem.Item item) {
        if (user == null) {
            return;
        }
        int account = chat.getCurrentAccount();
        boolean watch = !ContactWatch.watchedIds(account).contains(user.id);
        ContactWatch.setWatched(account, user.id, watch);
        if (item != null) {
            item.setText(itemText(account, user.id));
        }
        if (watch) {
            BulletinFactory.of(chat).createSimpleBulletin(R.raw.contact_check, LocaleController.getString(R.string.RetroWatchStarted),
                    LocaleController.getString(R.string.RetroWatchLog), () -> chat.presentFragment(new ContactWatchActivity(user.id))).show();
        } else {
            BulletinFactory.of(chat).createSimpleBulletin(R.raw.contact_check, LocaleController.getString(R.string.RetroWatchStopped)).show();
        }
    }
}
