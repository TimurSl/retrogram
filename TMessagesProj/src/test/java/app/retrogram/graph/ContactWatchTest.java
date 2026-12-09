package app.retrogram.graph;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class ContactWatchTest {

    private static ContactWatchState.Observation obs() {
        return new ContactWatchState.Observation();
    }

    @Test
    public void firstSightIsBaseline() {
        ContactWatchState s = new ContactWatchState();
        assertTrue(s.observe(1, obs().name("Ann").username("ann").photo(5).phone("123").online(true)).isEmpty());
        assertTrue(s.observe(1, obs().name("Ann").username("ann").photo(5).phone("123").online(true)).isEmpty());
    }

    @Test
    public void eachFieldChangeIsReportedWithOldAndNew() {
        ContactWatchState s = new ContactWatchState();
        s.observe(1, obs().name("Ann").username("ann").photo(5).phone("123"));
        List<ContactWatchState.Change> c = s.observe(1, obs().name("Anna B").username("anna").photo(6).phone("456"));
        assertEquals(4, c.size());
        assertEquals(ContactWatchState.NAME, c.get(0).type);
        assertEquals("Ann", c.get(0).oldValue);
        assertEquals("Anna B", c.get(0).newValue);
        assertEquals(ContactWatchState.USERNAME, c.get(1).type);
        assertEquals(ContactWatchState.PHOTO, c.get(2).type);
        assertEquals("5", c.get(2).oldValue);
        assertEquals("6", c.get(2).newValue);
        assertEquals(ContactWatchState.PHONE, c.get(3).type);
    }

    @Test
    public void unknownFieldsChangeNothing() {
        ContactWatchState s = new ContactWatchState();
        s.observe(1, obs().name("Ann").photo(5));
        assertTrue(s.observe(1, obs().online(true)).isEmpty()); // status-only update
        assertTrue(s.observe(1, obs().name("  ")).isEmpty());    // empty name = unknown
        assertTrue(s.observe(1, obs().phone("")).isEmpty());     // hidden phone = unknown
        assertEquals(1, s.observe(1, obs().name("Bob")).size());
    }

    @Test
    public void photoRemovedAndUsernameDropped() {
        ContactWatchState s = new ContactWatchState();
        s.observe(1, obs().photo(5).username("ann"));
        List<ContactWatchState.Change> c = s.observe(1, obs().photo(0).username(""));
        assertEquals(2, c.size());
        assertEquals(ContactWatchState.USERNAME, c.get(0).type);
        assertEquals("", c.get(0).newValue);
        assertEquals(ContactWatchState.PHOTO, c.get(1).type);
        assertEquals("0", c.get(1).newValue);
    }

    @Test
    public void usernameCaseIsIgnored() {
        ContactWatchState s = new ContactWatchState();
        s.observe(1, obs().username("Ann"));
        assertTrue(s.observe(1, obs().username("ann")).isEmpty());
    }

    @Test
    public void onlineTransitionsOnly() {
        ContactWatchState s = new ContactWatchState();
        assertTrue(s.observe(1, obs().online(false)).isEmpty());
        List<ContactWatchState.Change> c = s.observe(1, obs().online(true));
        assertEquals(1, c.size());
        assertEquals(ContactWatchState.ONLINE, c.get(0).type);
        assertTrue(s.observe(1, obs().online(true)).isEmpty());
        assertEquals(ContactWatchState.OFFLINE, s.observe(1, obs().online(false)).get(0).type);
    }

    @Test
    public void peopleAreSeparate() {
        ContactWatchState s = new ContactWatchState();
        s.observe(1, obs().name("Ann"));
        assertTrue(s.observe(2, obs().name("Bob")).isEmpty());
        s.forget(1);
        assertTrue(s.observe(1, obs().name("Zed")).isEmpty());
    }

    @Test
    public void stateSurvivesStorageExceptOnline() {
        ContactWatchState s = new ContactWatchState();
        s.observe(1, obs().name("A|n\\n\nx").username("").photo(7).phone("+1").online(true));
        s.observe(2, obs().online(false));
        ContactWatchState back = new ContactWatchState();
        back.load(s.serialize() + "garbage\ns1|x|||||\n");
        assertEquals(2, back.size());
        assertTrue(back.observe(1, obs().name("A|n\\n\nx").username("").photo(7).phone("+1")).isEmpty());
        assertEquals(1, back.observe(1, obs().username("new")).size());  // "" survived as a known empty username
        assertTrue(back.observe(1, obs().online(false)).isEmpty());      // online is a new baseline
        assertTrue(back.observe(2, obs().name("Bob")).isEmpty());        // unknown name stayed unknown
    }

    @Test
    public void logKeepsOrderFiltersAndRoundTrips() {
        ContactWatchLog log = new ContactWatchLog();
        log.add(new ContactWatchLog.Entry(10, 1, ContactWatchState.NAME, "a|b", "c\nd"));
        log.add(new ContactWatchLog.Entry(20, 2, ContactWatchState.ONLINE, null, null));
        log.add(new ContactWatchLog.Entry(30, 1, ContactWatchState.PHOTO, "1", "2"));
        List<ContactWatchLog.Entry> all = log.newestFirst(0);
        assertEquals(3, all.size());
        assertEquals(30, all.get(0).timeMs);
        assertEquals(2, log.newestFirst(1).size());

        ContactWatchLog back = new ContactWatchLog();
        // Out of order and with junk: loading sorts by time and skips damaged lines.
        String stored = log.newestFirst(0).get(0).toLine() + "\njunk\n" + log.serialize();
        back.load(stored);
        assertEquals(4, back.size());
        ContactWatchLog.Entry first = back.newestFirst(0).get(3);
        assertEquals(10, first.timeMs);
        assertEquals("a|b", first.oldValue);
        assertEquals("c\nd", first.newValue);
        back.removeUser(1);
        assertEquals(1, back.size());
        assertNull(ContactWatchLog.Entry.fromLine("e1|x|1|1||"));
    }

    @Test
    public void logIsCapped() {
        ContactWatchLog log = new ContactWatchLog();
        boolean trimmed = false;
        for (int i = 0; i < ContactWatchLog.MAX_ENTRIES * 2; i++) {
            trimmed |= log.add(new ContactWatchLog.Entry(i, 1, ContactWatchState.ONLINE, "", ""));
        }
        assertTrue(trimmed);
        assertTrue(log.size() <= ContactWatchLog.MAX_ENTRIES + ContactWatchLog.MAX_ENTRIES / 10);
        assertEquals(ContactWatchLog.MAX_ENTRIES * 2 - 1, log.newestFirst(0).get(0).timeMs);
        ContactWatchLog back = new ContactWatchLog();
        back.load(log.serialize());
        assertEquals(ContactWatchLog.MAX_ENTRIES, back.size());
        assertFalse(back.newestFirst(0).isEmpty());
    }
}
