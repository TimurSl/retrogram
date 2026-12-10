package app.retrogram.graph;

import java.util.List;
import java.util.function.IntPredicate;

/**
 * Pure rules behind chat categories (WP 6.8) and favorite chats: which local folders are categories, which ids they
 * get, and how a chat joins or leaves one. No Android or Telegram types, so it runs in plain JUnit.
 *
 * <p>A category is a NagramX local folder ({@code DialogFilter.local}) whose {@code type} is {@link #TYPE_CATEGORY} or
 * {@link #TYPE_FAVORITES}. Unlike the built-in local folders (users, groups, bots ...), which are rebuilt from a recipe,
 * a category is defined by what the user put in it, so it can be edited with Telegram's own folder editor. It is
 * never sent to the server, so neither the server's folder count nor its chats-per-folder cap applies.
 */
public final class ChatCategoryRules {

    /** {@code DialogFilter.type} of a user-made category. Outside NagramX's built-in range (20..29). */
    public static final int TYPE_CATEGORY = 40;
    /** {@code DialogFilter.type} of the favorite chats list; equal to {@code MessagesController.DIALOG_FILTER_TYPE_FAVS}. */
    public static final int TYPE_FAVORITES = 26;

    /** Fixed id of the favorites list: above the server's 2..255, below the categories, clear of NagramX's 1000 + type. */
    public static final int FAVORITES_ID = 1900;
    /** Ids handed to new categories, first free one wins. */
    public static final int FIRST_CATEGORY_ID = 2000;
    public static final int LAST_CATEGORY_ID = 9999;

    private ChatCategoryRules() {
    }

    public static boolean isCategoryType(int type) {
        return type == TYPE_CATEGORY || type == TYPE_FAVORITES;
    }

    /** The first id from {@link #FIRST_CATEGORY_ID} that {@code taken} rejects, or -1 when all are in use. */
    public static int nextCategoryId(IntPredicate taken) {
        for (int id = FIRST_CATEGORY_ID; id <= LAST_CATEGORY_ID; id++) {
            if (!taken.test(id)) {
                return id;
            }
        }
        return -1;
    }

    /**
     * Puts {@code dialogId} into a category: on the include list, off the exclude list.
     *
     * @return whether anything changed
     */
    public static boolean add(List<Long> alwaysShow, List<Long> neverShow, long dialogId) {
        boolean changed = neverShow.remove(Long.valueOf(dialogId));
        if (!alwaysShow.contains(dialogId)) {
            alwaysShow.add(dialogId);
            changed = true;
        }
        return changed;
    }

    /**
     * Takes {@code dialogId} out of a category. When the category also includes chat types ({@code flags != 0}) the
     * chat could still match one of them, so it goes on the exclude list too.
     *
     * @return whether anything changed
     */
    public static boolean remove(List<Long> alwaysShow, List<Long> neverShow, int flags, long dialogId) {
        boolean changed = alwaysShow.remove(Long.valueOf(dialogId));
        if (flags != 0 && !neverShow.contains(dialogId)) {
            neverShow.add(dialogId);
            changed = true;
        }
        return changed;
    }

    /** A category with no chats and no chat types shows nothing; the favorites list is dropped when it gets there. */
    public static boolean isEmpty(List<Long> alwaysShow, int flags) {
        return alwaysShow.isEmpty() && flags == 0;
    }

    /** Whether every one of {@code dialogIds} is on the include list (an empty selection is not). */
    public static boolean containsAll(List<Long> alwaysShow, List<Long> dialogIds) {
        if (dialogIds.isEmpty()) {
            return false;
        }
        for (Long id : dialogIds) {
            if (!alwaysShow.contains(id)) {
                return false;
            }
        }
        return true;
    }
}
