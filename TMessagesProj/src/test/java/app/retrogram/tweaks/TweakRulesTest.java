package app.retrogram.tweaks;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class TweakRulesTest {

    @Test
    public void pollRestoresLastChoices() {
        assertArrayEquals(new boolean[]{false, true, false}, TweakRules.restorePoll(false, true, false, false, null));
        assertArrayEquals(new boolean[]{true, false, true}, TweakRules.restorePoll(true, false, true, false, null));
    }

    @Test
    public void pollQuizNeverMultiple() {
        assertArrayEquals(new boolean[]{false, false, true}, TweakRules.restorePoll(false, true, true, false, null));
    }

    @Test
    public void pollChannelStaysAnonymous() {
        assertArrayEquals(new boolean[]{true, true, false}, TweakRules.restorePoll(false, true, false, true, null));
    }

    @Test
    public void pollForcedQuizWins() {
        assertArrayEquals(new boolean[]{false, false, true}, TweakRules.restorePoll(false, true, false, false, Boolean.TRUE));
        assertArrayEquals(new boolean[]{false, true, false}, TweakRules.restorePoll(false, true, true, false, Boolean.FALSE));
    }

    @Test
    public void albumsLargestFirstPinnedStay() {
        // name:count; "All" and "Camera" are pinned
        List<String> albums = new ArrayList<>(Arrays.asList("All:100", "Camera:10", "Screens:40", "Downloads:5", "WhatsApp:40", "Telegram:70"));
        TweakRules.sortAlbums(albums, a -> a.startsWith("All") || a.startsWith("Camera"), a -> Integer.parseInt(a.substring(a.indexOf(':') + 1)));
        assertEquals(Arrays.asList("All:100", "Camera:10", "Telegram:70", "Screens:40", "WhatsApp:40", "Downloads:5"), albums);
    }

    @Test
    public void albumsPinnedMovedToFront() {
        List<String> albums = new ArrayList<>(Arrays.asList("A:1", "Camera:3", "B:2"));
        TweakRules.sortAlbums(albums, a -> a.startsWith("Camera"), a -> Integer.parseInt(a.substring(a.indexOf(':') + 1)));
        assertEquals(Arrays.asList("Camera:3", "B:2", "A:1"), albums);
    }
}
