package app.retrogram;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class RetroConfigTest {

    private final Map<String, Boolean> store = new HashMap<>();

    private void reload() {
        RetroConfig.load((key, def) -> store.getOrDefault(key, def));
    }

    @Before
    public void setUp() {
        store.clear();
        reload();
        RetroConfig.captureColdStart();
    }

    @Test
    public void defaults() {
        assertTrue(RetroConfig.retroUi.Bool());
        assertFalse(RetroConfig.upstreamUiDebug.Bool());
        assertFalse(RetroConfig.remoteMetadata.Bool());
        assertTrue(RetroConfig.classicSettings.Bool());
        assertTrue(RetroConfig.isClassicSettings());
        assertTrue(RetroConfig.classicInput.Bool());
        assertTrue(RetroConfig.isClassicInput());
        assertTrue(RetroConfig.classicColors.Bool());
        assertTrue(RetroConfig.classicChatHeader.Bool());
        assertTrue(RetroConfig.isClassicChatHeader());
        assertTrue(RetroConfig.classicEmojiPanel.Bool());
        assertTrue(RetroConfig.classicRoundButtons.Bool());
        assertTrue(RetroConfig.isClassicRoundButtons());
        assertTrue(RetroConfig.isRetroUi());
        assertTrue(RetroConfig.chatFavorites.Bool());
        assertTrue(RetroConfig.cleanLinksOnSend.Bool());
        assertTrue(RetroConfig.cleanLinksOnOpen.Bool());
        assertFalse(RetroConfig.confirmDestructive.Bool());
        assertFalse(RetroConfig.scrollLongTitles.Bool());
        assertTrue(RetroConfig.rememberPollSettings.Bool());
        assertFalse(RetroConfig.sortAlbumsBySize.Bool());
        assertFalse(RetroConfig.confirmReactionsNotJoined.Bool());
        assertTrue(RetroConfig.confirmBanFromLog.Bool());
        assertTrue(RetroConfig.chatSnooze.Bool());
        assertTrue(RetroConfig.shotInMessageMenu.Bool());
        assertTrue(RetroConfig.hideServerBanner.Bool());
    }

    @Test
    public void gifDefaultsAndStoredValues() {
        RetroConfig.loadGif((key, def) -> def, (key, def) -> def);
        assertEquals(RetroConfig.GIF_PROVIDER_KLIPY, RetroConfig.gifProvider.Int());
        assertEquals("", RetroConfig.unigifUrl.String());
        assertEquals("", RetroConfig.unigifKey.String());

        RetroConfig.loadGif(
            (key, def) -> key.equals("RetroGifProvider") ? 1 : def,
            (key, def) -> key.equals("RetroUnigifUrl") ? "https://gifs.example.com" : key.equals("RetroUnigifKey") ? "k" : def);
        assertEquals(RetroConfig.GIF_PROVIDER_UNIGIF, RetroConfig.gifProvider.Int());
        assertEquals("https://gifs.example.com", RetroConfig.unigifUrl.String());
        assertEquals("k", RetroConfig.unigifKey.String());

        // An unknown stored provider falls back to KLIPY.
        RetroConfig.loadGif((key, def) -> 7, (key, def) -> def);
        assertEquals(RetroConfig.GIF_PROVIDER_KLIPY, RetroConfig.gifProvider.Int());
    }

    @Test
    public void animationSpeedDefaultsAndClamps() {
        RetroConfig.loadAnimationSpeed((key, def) -> def);
        assertEquals(RetroAnimations.SPEED_NORMAL, RetroConfig.animationSpeed.Int());

        RetroConfig.loadAnimationSpeed((key, def) -> key.equals("RetroAnimationSpeed") ? 2 : def);
        assertEquals(2, RetroConfig.animationSpeed.Int());

        // A value from a newer or broken build means normal speed.
        RetroConfig.loadAnimationSpeed((key, def) -> 9);
        assertEquals(RetroAnimations.SPEED_NORMAL, RetroConfig.animationSpeed.Int());
        RetroConfig.loadAnimationSpeed((key, def) -> -1);
        assertEquals(RetroAnimations.SPEED_NORMAL, RetroConfig.animationSpeed.Int());
    }

    @Test
    public void messageMenuDelayDefaultsAndClamps() {
        RetroConfig.loadMessageMenuDelay((key, def) -> def);
        assertEquals(RetroConfig.MESSAGE_MENU_DELAY_INSTANT, RetroConfig.messageMenuDelay.Int());
        assertEquals(0, RetroConfig.messageMenuDelayMs());

        RetroConfig.loadMessageMenuDelay((key, def) -> key.equals("RetroMessageMenuDelay") ? RetroConfig.MESSAGE_MENU_DELAY_SHORT : def);
        assertEquals(100, RetroConfig.messageMenuDelayMs());

        RetroConfig.loadMessageMenuDelay((key, def) -> RetroConfig.MESSAGE_MENU_DELAY_DOUBLE_TAP);
        assertEquals(-1, RetroConfig.messageMenuDelayMs());

        // A value from a newer or broken build means instant.
        RetroConfig.loadMessageMenuDelay((key, def) -> 9);
        assertEquals(RetroConfig.MESSAGE_MENU_DELAY_INSTANT, RetroConfig.messageMenuDelay.Int());
        RetroConfig.loadMessageMenuDelay((key, def) -> -1);
        assertEquals(RetroConfig.MESSAGE_MENU_DELAY_INSTANT, RetroConfig.messageMenuDelay.Int());
    }

    @Test
    public void storedValuesSurviveReload() {
        store.put(RetroConfig.retroUi.getKey(), false);
        store.put(RetroConfig.remoteMetadata.getKey(), true);
        reload();
        assertFalse(RetroConfig.retroUi.Bool());
        assertTrue(RetroConfig.remoteMetadata.Bool());
        RetroConfig.captureColdStart();
        assertFalse(RetroConfig.isRetroUi());
    }

    @Test
    public void uiModeChangesOnlyAfterRestart() {
        store.put(RetroConfig.retroUi.getKey(), false);
        reload();
        assertTrue("snapshot must not follow live changes", RetroConfig.isRetroUi());
        RetroConfig.captureColdStart();
        assertFalse(RetroConfig.isRetroUi());
    }

    @Test
    public void upstreamDebugOverridesRetroUi() {
        store.put(RetroConfig.upstreamUiDebug.getKey(), true);
        reload();
        RetroConfig.captureColdStart();
        assertFalse(RetroConfig.isRetroUi());
    }
}
