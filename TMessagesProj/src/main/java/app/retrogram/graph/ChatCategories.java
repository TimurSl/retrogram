package app.retrogram.graph;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.FilterCreateActivity;

import java.util.ArrayList;

import app.retrogram.RetroConfig;

/**
 * Chat categories (Graph Messenger, WP 6.8) and favorite chats (Plus Messenger): device-only chat folders.
 *
 * <p>Both are NagramX local folders ({@code DialogFilter.local}), so they already live in {@code dialog_filter_neko}
 * with their chat lists, show as tabs, count unread messages and are left alone by the server folder sync. What this
 * class adds: a type ({@link ChatCategoryRules#TYPE_CATEGORY} / {@link ChatCategoryRules#TYPE_FAVORITES}) that
 * NagramX's recipe rebuild does not touch, ids that never collide with server or built-in folders, and the one-tap
 * favorite toggle. A category is edited with Telegram's own {@link FilterCreateActivity}; nothing reaches the server
 * and no folder or chats-per-folder limit applies.
 *
 * <p>Not done: categories are per account and per device (no cloud copy); secret chats cannot be put in one, as with
 * server folders.
 */
public final class ChatCategories {

    private ChatCategories() {
    }

    /** A category or the favorites list (editable by the user, kept by the recipe rebuild). */
    public static boolean isCategory(MessagesController.DialogFilter filter) {
        return filter != null && filter.local && ChatCategoryRules.isCategoryType(filter.type);
    }

    /** A NagramX built-in local folder (users, groups, bots ...): defined by its type, so it cannot be edited. */
    public static boolean isBuiltInLocal(MessagesController.DialogFilter filter) {
        return filter != null && filter.local && !ChatCategoryRules.isCategoryType(filter.type);
    }

    /** A fresh, unsaved category for {@link FilterCreateActivity}; the editor saves it as new because its id is unused. */
    public static MessagesController.DialogFilter newCategory(int account) {
        final MessagesController controller = MessagesController.getInstance(account);
        final int id = ChatCategoryRules.nextCategoryId(i -> controller.dialogFiltersById.get(i) != null);
        if (id < 0) {
            return null;
        }
        MessagesController.DialogFilter filter = new MessagesController.DialogFilter();
        filter.id = id;
        filter.local = true;
        filter.type = ChatCategoryRules.TYPE_CATEGORY;
        filter.name = "";
        filter.color = -1;
        filter.unreadCount = -1;
        filter.pendingUnreadCount = -1;
        return filter;
    }

    /** Opens the folder editor on a new category. */
    public static void openNewCategory(BaseFragment fragment) {
        openNewCategory(fragment, null);
    }

    public static void openNewCategory(BaseFragment fragment, ArrayList<Long> chats) {
        if (fragment == null) {
            return;
        }
        MessagesController.DialogFilter filter = newCategory(fragment.getCurrentAccount());
        if (filter == null) {
            return;
        }
        fragment.presentFragment(new FilterCreateActivity(filter, chats));
    }

    /** "Only on this device" subtitle for the folder list; {@code info} is Telegram's own summary of the folder. */
    public static CharSequence subtitle(MessagesController.DialogFilter filter, CharSequence info) {
        final String prefix = LocaleController.getString(R.string.RetroCategoryLocal);
        if (filter.flags == 0) {
            if (filter.alwaysShow.isEmpty()) {
                return prefix + ", " + LocaleController.getString(R.string.FilterNoChats);
            }
            return prefix + ", " + LocaleController.formatPluralString("Chats", filter.alwaysShow.size());
        }
        return prefix + ", " + info;
    }

    // ---- favorite chats -------------------------------------------------------------------------------------------

    /** Whether the favorite toggle is shown in the chat list and chat menus. */
    public static boolean favoritesEnabled() {
        return RetroConfig.chatFavorites.Bool();
    }

    public static MessagesController.DialogFilter favorites(int account) {
        MessagesController.DialogFilter filter = MessagesController.getInstance(account).dialogFiltersById.get(ChatCategoryRules.FAVORITES_ID);
        return isCategory(filter) ? filter : null;
    }

    public static boolean isFavorite(int account, long dialogId) {
        MessagesController.DialogFilter filter = favorites(account);
        return filter != null && filter.alwaysShow.contains(dialogId);
    }

    /** Whether every chat in {@code dialogIds} is a favorite already, so the menu should offer "Remove". */
    public static boolean areFavorites(int account, ArrayList<Long> dialogIds) {
        MessagesController.DialogFilter filter = favorites(account);
        return filter != null && ChatCategoryRules.containsAll(filter.alwaysShow, usable(dialogIds));
    }

    /** Secret chats are left out: folders keep no secret chats (they are dropped when the folder is read back). */
    private static ArrayList<Long> usable(ArrayList<Long> dialogIds) {
        ArrayList<Long> result = new ArrayList<>(dialogIds.size());
        for (Long id : dialogIds) {
            if (id != null && id != 0 && !DialogObject.isEncryptedDialog(id)) {
                result.add(id);
            }
        }
        return result;
    }

    /** Toggles one chat and shows a bulletin on {@code fragment}. */
    public static void toggleFavorite(BaseFragment fragment, long dialogId) {
        ArrayList<Long> ids = new ArrayList<>(1);
        ids.add(dialogId);
        toggleFavorites(fragment, ids);
    }

    /** Adds all of {@code dialogIds} unless they all are favorites already, in which case it removes them. */
    public static void toggleFavorites(BaseFragment fragment, ArrayList<Long> dialogIds) {
        if (fragment == null || dialogIds == null) {
            return;
        }
        dialogIds = usable(dialogIds);
        if (dialogIds.isEmpty()) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final boolean add = !areFavorites(account, dialogIds);
        setFavorites(account, dialogIds, add);
        if (fragment.getParentActivity() != null) {
            final String text = dialogIds.size() == 1
                    ? LocaleController.getString(add ? R.string.RetroFavoriteChatAdded : R.string.RetroFavoriteChatRemoved)
                    : LocaleController.formatPluralString(add ? "RetroFavoriteChatsAdded" : "RetroFavoriteChatsRemoved", dialogIds.size());
            BulletinFactory.of(fragment).createSimpleBulletin(add ? R.raw.folder_in : R.raw.folder_out, text).show();
        }
    }

    /**
     * Adds or removes chats from the favorites list. The list is created on the first add and dropped when its last
     * chat leaves, so its tab is only there while it has something in it. Must run on the UI thread.
     */
    public static void setFavorites(int account, ArrayList<Long> dialogIds, boolean favorite) {
        final MessagesController controller = MessagesController.getInstance(account);
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        MessagesController.DialogFilter filter = favorites(account);
        boolean creating = false;
        if (filter == null) {
            if (!favorite) {
                return;
            }
            filter = new MessagesController.DialogFilter();
            filter.id = ChatCategoryRules.FAVORITES_ID;
            filter.local = true;
            filter.type = ChatCategoryRules.TYPE_FAVORITES;
            filter.name = LocaleController.getString(R.string.RetroFavoriteChatsFolder);
            filter.emoticon = "\u2B50"; // star
            filter.color = -1;
            creating = true;
        }
        boolean changed = false;
        for (Long id : usable(dialogIds)) {
            if (favorite) {
                changed |= ChatCategoryRules.add(filter.alwaysShow, filter.neverShow, id);
            } else {
                changed |= ChatCategoryRules.remove(filter.alwaysShow, filter.neverShow, filter.flags, id);
                filter.pinnedDialogs.delete(id);
            }
        }
        if (!changed && !creating) {
            return;
        }
        filter.unreadCount = -1;
        filter.pendingUnreadCount = -1;
        if (!creating && !favorite && ChatCategoryRules.isEmpty(filter.alwaysShow, filter.flags)) {
            // MessagesController.removeFilter posts dialogFiltersUpdated itself
            controller.removeFilter(filter);
            storage.deleteDialogFilter(filter);
            return;
        }
        if (creating) {
            controller.addFilter(filter, false);
        } else {
            controller.onFilterUpdate(filter);
        }
        storage.saveDialogFilter(filter, false, true);
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogFiltersUpdated);
    }
}
