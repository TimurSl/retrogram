package app.retrogram.tweaks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Pure rules behind the small tweaks in this package (no Android types, unit-tested in {@code TweakRulesTest}).
 */
public final class TweakRules {

    private TweakRules() {
    }

    /** Index of the anonymous / multiple-answers / quiz flags in {@link #restorePoll}'s result. */
    public static final int POLL_ANONYMOUS = 0, POLL_MULTIPLE = 1, POLL_QUIZ = 2;

    /**
     * The poll switches to start a new poll with, from the last poll's.
     *
     * @param broadcast  the poll goes to a channel, where votes cannot be public: anonymous stays on
     * @param forcedQuiz {@code TRUE} or {@code FALSE} when the caller asked for a quiz or a plain poll, else {@code null}
     */
    public static boolean[] restorePoll(boolean savedAnonymous, boolean savedMultiple, boolean savedQuiz, boolean broadcast, Boolean forcedQuiz) {
        boolean quiz = forcedQuiz != null ? forcedQuiz : savedQuiz;
        boolean multiple = !quiz && savedMultiple; // a quiz has one right answer
        boolean anonymous = broadcast || savedAnonymous;
        return new boolean[]{anonymous, multiple, quiz};
    }

    /**
     * Gallery albums by size, largest first. Pinned albums (all photos / all media, camera) move to the front in the
     * order they had; albums of the same size keep their order.
     */
    public static <T> void sortAlbums(List<T> albums, Predicate<T> pinned, ToIntFunction<T> count) {
        if (albums == null || albums.size() < 2) {
            return;
        }
        List<T> front = new ArrayList<>();
        List<T> rest = new ArrayList<>();
        for (T album : albums) {
            (pinned.test(album) ? front : rest).add(album);
        }
        Collections.sort(rest, (a, b) -> Integer.compare(count.applyAsInt(b), count.applyAsInt(a)));
        albums.clear();
        albums.addAll(front);
        albums.addAll(rest);
    }
}
