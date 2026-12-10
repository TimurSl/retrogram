package app.retrogram.graph;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ChatCategoryRulesTest {

    private static List<Long> list(Long... ids) {
        return new ArrayList<>(Arrays.asList(ids));
    }

    @Test
    public void categoryTypesAreOutsideTheBuiltInFolders() {
        assertTrue(ChatCategoryRules.isCategoryType(ChatCategoryRules.TYPE_CATEGORY));
        assertTrue(ChatCategoryRules.isCategoryType(ChatCategoryRules.TYPE_FAVORITES));
        assertFalse(ChatCategoryRules.isCategoryType(0));
        // NagramX's built-in local folders (MessagesController.DIALOG_FILTER_TYPE_USERS .. UNMUTED), except FAVS = 26
        for (int type = 20; type <= 29; type++) {
            assertEquals(type == 26, ChatCategoryRules.isCategoryType(type));
        }
    }

    @Test
    public void idsDoNotCollideWithServerOrBuiltInFolders() {
        // server folders are 2..255, NagramX built-ins are 1000 + type (1020..1029); all local ids are >= 1000
        assertTrue(ChatCategoryRules.FAVORITES_ID >= 1000);
        assertTrue(ChatCategoryRules.FAVORITES_ID > 1029 && ChatCategoryRules.FAVORITES_ID < ChatCategoryRules.FIRST_CATEGORY_ID);
        assertTrue(ChatCategoryRules.FIRST_CATEGORY_ID > 1029);
    }

    @Test
    public void nextIdTakesTheFirstFreeOne() {
        Set<Integer> taken = new HashSet<>();
        assertEquals(2000, ChatCategoryRules.nextCategoryId(taken::contains));
        taken.add(2000);
        taken.add(2001);
        taken.add(2003);
        assertEquals(2002, ChatCategoryRules.nextCategoryId(taken::contains));
        assertEquals(-1, ChatCategoryRules.nextCategoryId(id -> true));
    }

    @Test
    public void addMovesTheChatFromExcludedToIncluded() {
        List<Long> always = list(1L);
        List<Long> never = list(5L);
        assertTrue(ChatCategoryRules.add(always, never, 5L));
        assertEquals(list(1L, 5L), always);
        assertTrue(never.isEmpty());
        // adding again changes nothing and does not duplicate
        assertFalse(ChatCategoryRules.add(always, never, 5L));
        assertEquals(list(1L, 5L), always);
    }

    @Test
    public void removeOnlyExcludesWhenTypesCouldStillMatch() {
        List<Long> always = list(1L, -100L);
        List<Long> never = list();
        assertTrue(ChatCategoryRules.remove(always, never, 0, -100L));
        assertEquals(list(1L), always);
        assertTrue("no chat types: leaving the include list is enough", never.isEmpty());

        // with chat types included (e.g. contacts), the chat must be excluded explicitly
        assertTrue(ChatCategoryRules.remove(always, never, 1, 1L));
        assertTrue(always.isEmpty());
        assertEquals(list(1L), never);
        assertFalse(ChatCategoryRules.remove(always, never, 1, 1L));
        assertEquals(list(1L), never);

        // removing a chat that is not there, no types: nothing to do
        assertFalse(ChatCategoryRules.remove(list(2L), list(), 0, 3L));
    }

    @Test
    public void emptyAndContainsAll() {
        assertTrue(ChatCategoryRules.isEmpty(list(), 0));
        assertFalse(ChatCategoryRules.isEmpty(list(), 1));
        assertFalse(ChatCategoryRules.isEmpty(list(4L), 0));

        assertTrue(ChatCategoryRules.containsAll(list(1L, 2L, 3L), list(3L, 1L)));
        assertFalse(ChatCategoryRules.containsAll(list(1L, 2L), list(1L, 9L)));
        assertFalse("an empty selection is not 'all favorites'", ChatCategoryRules.containsAll(list(1L), list()));
    }
}
