package app.retrogram.graph;

import android.os.Bundle;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.TopicsFragment;

/** UI entry points of locked and hidden chats (WP 6.1 / 6.2): chat menu items, the chat list title gesture, opening chats. */
public final class PrivateChatsUi {

    private PrivateChatsUi() {
    }

    public static String lockItemText(int account, long dialogId) {
        return LocaleController.getString(PrivateChats.lockedIds(account).contains(dialogId) ? R.string.RetroPrivateUnlockChat : R.string.RetroPrivateLockChat);
    }

    public static String hideItemText(int account, long dialogId) {
        return LocaleController.getString(PrivateChats.hiddenIds(account).contains(dialogId) ? R.string.RetroPrivateUnhideChat : R.string.RetroPrivateHideChat);
    }

    /** Chat menu → Lock / Remove lock. The chat is open (so already unlocked): no code is asked. */
    public static void toggleLock(ChatActivity chat, long dialogId, ActionBarMenuItem.Item item) {
        int account = chat.getCurrentAccount();
        boolean lock = !PrivateChats.lockedIds(account).contains(dialogId);
        PrivateChats.setLocked(account, dialogId, lock);
        if (lock) {
            // Keep this visit open: the lock applies from the next time the chat is opened.
            PrivateChats.unlock(account, dialogId);
            PrivateChats.onScreenShown(chat);
        }
        if (item != null) {
            item.setText(lockItemText(account, dialogId));
        }
        BulletinFactory.of(chat).createSimpleBulletin(lock ? R.raw.passcode_lock_close : R.raw.passcode_lock,
                LocaleController.getString(lock ? R.string.RetroPrivateChatLocked : R.string.RetroPrivateChatUnlocked)).show();
    }

    /** Chat menu → Hide / Unhide. */
    public static void toggleHidden(ChatActivity chat, long dialogId, ActionBarMenuItem.Item item) {
        toggleHidden(chat, dialogId);
        if (item != null) {
            item.setText(hideItemText(chat.getCurrentAccount(), dialogId));
        }
    }

    /** Chat or profile menu → Hide / Unhide, with its bulletin. Hiding a person also takes them out of contacts, calls and pickers. */
    public static void toggleHidden(BaseFragment fragment, long dialogId) {
        int account = fragment.getCurrentAccount();
        boolean hide = !PrivateChats.hiddenIds(account).contains(dialogId);
        PrivateChats.setHidden(account, dialogId, hide);
        String text = LocaleController.getString(hide
                ? (PrivateChats.titleGestureEnabled() ? R.string.RetroPrivateChatHiddenGesture : R.string.RetroPrivateChatHidden)
                : R.string.RetroPrivateChatUnhidden);
        BulletinFactory.of(fragment).createSimpleBulletin(hide ? R.raw.chats_hide : R.raw.chats_unhide, text).show();
    }

    /** Long-press on the chat list title. Returns false when the gesture is off, so the title keeps its own long-press. */
    public static boolean onChatListTitleLongPress(DialogsActivity dialogs) {
        if (!PrivateChats.isHiddenEnabled() || !PrivateChats.titleGestureEnabled()) {
            return false;
        }
        openHiddenChats(dialogs);
        return true;
    }

    /** Asks for the code, then shows the hidden chats in place of the code screen. */
    public static void openHiddenChats(BaseFragment from) {
        from.presentFragment(ChatLockGateActivity.verify(LocaleController.getString(R.string.RetroPrivateHiddenChats),
                gate -> gate.presentFragment(new PrivateChatsListActivity(PrivateChatsListActivity.MODE_HIDDEN), true)));
    }

    /** Opens a chat the way the chat list does (forums open their topic list). */
    public static void openChat(BaseFragment from, long dialogId) {
        Bundle args = new Bundle();
        if (DialogObject.isEncryptedDialog(dialogId)) {
            args.putInt("enc_id", DialogObject.getEncryptedChatId(dialogId));
        } else if (DialogObject.isUserDialog(dialogId)) {
            args.putLong("user_id", dialogId);
        } else {
            TLRPC.Chat chat = MessagesController.getInstance(from.getCurrentAccount()).getChat(-dialogId);
            args.putLong("chat_id", -dialogId);
            if (ChatObject.isForum(chat)) {
                from.presentFragment(new TopicsFragment(args));
                return;
            }
        }
        from.presentFragment(new ChatActivity(args));
    }
}
