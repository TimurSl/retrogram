package app.retrogram

import tw.nekomimi.nekogram.config.ConfigItem

/**
 * Retrogram master switches.
 *
 * Items are plain NagramXF [ConfigItem]s, so they persist in the same
 * `nkmrcfg` preferences file and work with the existing settings cells.
 * Their `Bool()` value is live; [isRetroUi] is a cold-start snapshot.
 * Nothing registers them with `NaConfig`, which keeps the diff against NagramXF small.
 */
object RetroConfig {

    /** Old (pre-Liquid-Glass) UI. Default ON. Applied at next start only. */
    @JvmField
    val retroUi = ConfigItem("RetroUi", ConfigItem.configTypeBool, true)

    /** Debug-only escape hatch to the upstream UI. Hidden from settings. */
    @JvmField
    val upstreamUiDebug = ConfigItem("RetroUpstreamUiDebug", ConfigItem.configTypeBool, false)

    /** Remote update check / metadata-channel fetches (WP 0.2). Default OFF. */
    @JvmField
    val remoteMetadata = ConfigItem("RetroRemoteMetadata", ConfigItem.configTypeBool, false)

    /**
     * Open "Settings" as the classic profile-in-self-mode page of 12.1.1 instead of
     * `SettingsActivity`. On by default since the first device test; read live (no restart). Only has an effect in retro mode.
     */
    @JvmField
    val classicSettings = ConfigItem("RetroClassicSettings", ConfigItem.configTypeBool, true)

    /**
     * Experimental: the chat input bar as a flat, full-width bar flush with the bottom (12.1.1 geometry) instead of the
     * floating rounded "island". On by default (device-confirmed); read when a chat is created.
     */
    @JvmField
    val classicInput = ConfigItem("RetroClassicInput", ConfigItem.configTypeBool, true)

    /**
     * Experimental: the chat screen's top bar as the classic solid action bar (12.1.1) instead of the 12.4 floating glass pills,
     * and without the top/bottom fade overlay. On by default (device-confirmed); read when a chat is created.
     */
    @JvmField
    val classicChatHeader = ConfigItem("RetroClassicChatHeader", ConfigItem.configTypeBool, true)

    /**
     * Experimental: the emoji / GIF / sticker panel with its bottom tab strip as a full-width solid bar (12.1.1) instead of the
     * floating glass pills for the tabs, search and backspace buttons. On by default (device-confirmed); read when the panel is created.
     */
    @JvmField
    val classicEmojiPanel = ConfigItem("RetroClassicEmojiPanel", ConfigItem.configTypeBool, true)

    /**
     * Experimental: the page-down, mentions and reactions buttons (and the search up/down arrows) as the classic solid 42dp circles with the soft shadow
     * (12.1.1) instead of the 12.4 glass circles. On by default (not yet device-checked); read when the button is created and on theme change.
     */
    @JvmField
    val classicRoundButtons = ConfigItem("RetroClassicRoundButtons", ConfigItem.configTypeBool, true)

    /**
     * Experimental: the 12.1.1 default-theme palette (blue action bar, white icons, ...) for the keys whose default
     * changed in 13.1.1 (see [RetroThemeColors]). On by default (not yet device-checked); applied at process start, so it needs a restart.
     * `RetroThemeColors.enabled()` reads the stored value itself because `Theme` can load before [init].
     */
    @JvmField
    val classicColors = ConfigItem("RetroClassicColors", ConfigItem.configTypeBool, true)

    /**
     * A small round pencil button beside your own messages that you can still edit; tapping it starts editing. Off by default
     * (it is an option); read live.
     */
    @JvmField
    val editMessageButton = ConfigItem("RetroEditMessageButton", ConfigItem.configTypeBool, false)

    /**
     * A small round bookmark button beside other people's messages (where Telegram shows no forward arrow); tapping it forwards
     * the message to Telegram's own Saved Messages. Read live.
     */
    @JvmField
    val saveMessageButton = ConfigItem("RetroSaveMessageButton", ConfigItem.configTypeBool, true)

    /**
     * Copying several selected messages uses Telegram Desktop's format ("[date] Name in reply to Other:" headers and
     * "> " reply quotes, see [RetroCopyFormat]) instead of Android's "Name:" blocks. On by default; read live.
     */
    @JvmField
    val desktopCopyFormat = ConfigItem("RetroDesktopCopyFormat", ConfigItem.configTypeBool, true)

    /**
     * "Add to favorite chats" in the chat list's selection menu and in a chat's menu (app.retrogram.graph.ChatCategories).
     * The favorites list itself is a device-only folder that only exists while it holds a chat. On by default; read live.
     */
    @JvmField
    val chatFavorites = ConfigItem("RetroChatFavorites", ConfigItem.configTypeBool, true)

    /** Links in messages you send lose tracking parameters and redirect wrappers (app.retrogram.links.LinkCleaner). On by default; read live. */
    @JvmField
    val cleanLinksOnSend = ConfigItem("RetroCleanLinksOnSend", ConfigItem.configTypeBool, true)

    /** Links you open from Telegram lose tracking parameters and redirect wrappers before the browser gets them. On by default; read live. */
    @JvmField
    val cleanLinksOnOpen = ConfigItem("RetroCleanLinksOnOpen", ConfigItem.configTypeBool, true)

    /** A chat title too long for the header scrolls instead of ending in "..." (ChatAvatarContainer). Read when a chat opens. */
    @JvmField
    val scrollLongTitles = ConfigItem("RetroScrollLongTitles", ConfigItem.configTypeBool, false)

    /** A new poll starts with the last poll's anonymous / multiple answers / quiz switches (app.retrogram.tweaks). */
    @JvmField
    val rememberPollSettings = ConfigItem("RetroRememberPollSettings", ConfigItem.configTypeBool, true)

    /** Attach menu albums sorted by number of photos instead of recency; "All" and camera albums stay first. */
    @JvmField
    val sortAlbumsBySize = ConfigItem("RetroSortAlbumsBySize", ConfigItem.configTypeBool, false)

    /** Ask before the first reaction in a group or channel you have not joined (members and admins see it). */
    @JvmField
    val confirmReactionsNotJoined = ConfigItem("RetroConfirmReactionsNotJoined", ConfigItem.configTypeBool, false)

    /** "Snooze" in the chat list's selection menu: mute and archive for a while, then bring back (app.retrogram.tweaks.ChatSnooze). */
    @JvmField
    val chatSnooze = ConfigItem("RetroChatSnooze", ConfigItem.configTypeBool, true)

    /** "Shot" and "Quote photo" in a single message's menu (they are always in the selection menu); app.retrogram.shot. */
    @JvmField
    val shotInMessageMenu = ConfigItem("RetroShotInMessageMenu", ConfigItem.configTypeBool, true)

    /**
     * Hides the banner that Telegram's server sends above the chat list ("custom pending suggestion",
     * e.g. the notice about registering with Roskomnadzor). On by default; read live.
     */
    @JvmField
    val hideServerBanner = ConfigItem("RetroHideServerBanner", ConfigItem.configTypeBool, true)

    /** Ask before "Ban" in a group's recent actions (admin log). */
    @JvmField
    val confirmBanFromLog = ConfigItem("RetroConfirmBanFromLog", ConfigItem.configTypeBool, true)

    /** Fingerprint / device PIN prompt before deleting or clearing chats and before logging out (app.retrogram.RetroConfirm). Off by default; read live. */
    @JvmField
    val confirmDestructive = ConfigItem("RetroConfirmDestructive", ConfigItem.configTypeBool, false)

    /** GIF panel source: 0 = Telegram's GIF bot (KLIPY), 1 = UniGif over HTTP (docs/plans/08-unigif.md). Read live. */
    @JvmField
    val gifProvider = ConfigItem("RetroGifProvider", ConfigItem.configTypeInt, 0)

    /** UniGif server URL as entered (normalised on save). Empty = not set up. Read live. */
    @JvmField
    val unigifUrl = ConfigItem("RetroUnigifUrl", ConfigItem.configTypeString, "")

    /** UniGif API key. The name ends in "Key" on purpose: the settings export leaves such keys out unless asked. */
    @JvmField
    val unigifKey = ConfigItem("RetroUnigifKey", ConfigItem.configTypeString, "")

    /** File name (inside the app's private `retro_fonts` folder) of the font picked in settings. Empty = bundled font. See [RetroFont]. */
    @JvmField
    val fontFile = ConfigItem("RetroFontFile", ConfigItem.configTypeString, "")

    /** Original name of the picked font file, for display only. */
    @JvmField
    val fontName = ConfigItem("RetroFontName", ConfigItem.configTypeString, "")

    /**
     * "Quicker animations": 0 = normal speed, 1 = 1.5x, 2 = 2x, 3 = 3x (see [RetroAnimations]). Read live: a change applies at once.
     */
    @JvmField
    val animationSpeed = ConfigItem("RetroAnimationSpeed", ConfigItem.configTypeInt, 0)

    /**
     * How long a tap on a message waits before its context menu opens. Index into [MESSAGE_MENU_DELAYS_MS]:
     * 0 = instant, 1 = short, 2 = wait out the double tap timeout (stock behaviour). Read live by open chats.
     */
    @JvmField
    val messageMenuDelay = ConfigItem("RetroMessageMenuDelay", ConfigItem.configTypeInt, 0)

    const val MESSAGE_MENU_DELAY_INSTANT = 0
    const val MESSAGE_MENU_DELAY_SHORT = 1
    const val MESSAGE_MENU_DELAY_DOUBLE_TAP = 2

    /** Delay in ms for each [messageMenuDelay] choice. -1 waits for the double tap timeout to pass. */
    private val MESSAGE_MENU_DELAYS_MS = intArrayOf(0, 100, -1)

    private val items = listOf(retroUi, upstreamUiDebug, remoteMetadata, classicSettings, classicInput, classicChatHeader, classicEmojiPanel, classicRoundButtons, classicColors, editMessageButton, saveMessageButton, desktopCopyFormat, chatFavorites, cleanLinksOnSend, cleanLinksOnOpen, confirmDestructive, scrollLongTitles,
        rememberPollSettings, sortAlbumsBySize, confirmReactionsNotJoined, confirmBanFromLog, chatSnooze, shotInMessageMenu, hideServerBanner)

    const val GIF_PROVIDER_KLIPY = 0
    const val GIF_PROVIDER_UNIGIF = 1

    // Snapshot taken once per process. Until init() runs, behave like the defaults.
    @Volatile
    private var retroUiAtStart = true

    /** Whether the old UI is active in this process. Hook point for Phases 1-4. */
    @JvmStatic
    fun isRetroUi(): Boolean = retroUiAtStart

    /** Whether the emoji panel uses the classic full-width bottom tab bar. */
    @JvmStatic
    fun isClassicEmojiPanel(): Boolean = retroUiAtStart && classicEmojiPanel.Bool()

    /** Whether the chat's floating round buttons (page down, mentions, reactions, search arrows) use the classic solid circle. */
    @JvmStatic
    fun isClassicRoundButtons(): Boolean = retroUiAtStart && classicRoundButtons.Bool()

    /** Whether the chat screen uses the classic solid action bar. */
    @JvmStatic
    fun isClassicChatHeader(): Boolean = retroUiAtStart && classicChatHeader.Bool()

    /** Whether the chat input bar uses the flat full-width geometry. */
    @JvmStatic
    fun isClassicInput(): Boolean = retroUiAtStart && classicInput.Bool()

    /** Whether Settings should open the classic self-mode profile page. */
    @JvmStatic
    fun isClassicSettings(): Boolean = retroUiAtStart && classicSettings.Bool()

    /** Called once from `ApplicationLoader.onCreate`, after `NaConfig.init()`. */
    @JvmStatic
    fun init() {
        val prefs = tw.nekomimi.nekogram.NekoConfig.getPreferences()
        load { key, default -> prefs.getBoolean(key, default) }
        loadGif(
            { key, default -> prefs.getInt(key, default) },
            { key, default -> prefs.getString(key, default) ?: default },
        )
        loadAnimationSpeed { key, default -> prefs.getInt(key, default) }
        loadMessageMenuDelay { key, default -> prefs.getInt(key, default) }
        captureColdStart()
        RetroShell.applyForcedConfig()
    }

    /** Reads every item through [read]. Separate from [init] so it runs without Android. */
    @JvmStatic
    fun load(read: (key: String, default: Boolean) -> Boolean) {
        for (item in items) {
            item.value = read(item.key, item.defaultValue as Boolean)
        }
    }

    /** Reads the non-Boolean GIF provider items. Separate from [load] so that one keeps its Boolean-only signature. */
    @JvmStatic
    fun loadGif(readInt: (key: String, default: Int) -> Int, readString: (key: String, default: String) -> String) {
        val provider = readInt(gifProvider.key, gifProvider.defaultValue as Int)
        gifProvider.value = if (provider == GIF_PROVIDER_UNIGIF) GIF_PROVIDER_UNIGIF else GIF_PROVIDER_KLIPY
        unigifUrl.value = readString(unigifUrl.key, "")
        unigifKey.value = readString(unigifKey.key, "")
        fontFile.value = readString(fontFile.key, "")
        fontName.value = readString(fontName.key, "")
    }

    /** Reads [animationSpeed]; an unknown stored value means normal speed. */
    @JvmStatic
    fun loadAnimationSpeed(readInt: (key: String, default: Int) -> Int) {
        val speed = readInt(animationSpeed.key, animationSpeed.defaultValue as Int)
        animationSpeed.value = if (speed in 0..RetroAnimations.SPEED_MAX) speed else 0
    }

    /** Reads [messageMenuDelay]; an unknown stored value means instant. */
    @JvmStatic
    fun loadMessageMenuDelay(readInt: (key: String, default: Int) -> Int) {
        val delay = readInt(messageMenuDelay.key, messageMenuDelay.defaultValue as Int)
        messageMenuDelay.value = if (delay in MESSAGE_MENU_DELAYS_MS.indices) delay else MESSAGE_MENU_DELAY_INSTANT
    }

    /** The current message menu delay in ms, or -1 to wait for the double tap timeout. */
    @JvmStatic
    fun messageMenuDelayMs(): Int = MESSAGE_MENU_DELAYS_MS.getOrElse(messageMenuDelay.Int()) { 0 }

    /** Freezes [isRetroUi] to the current value of [retroUi]; [upstreamUiDebug] wins when set. */
    @JvmStatic
    fun captureColdStart() {
        retroUiAtStart = retroUi.Bool() && !upstreamUiDebug.Bool()
    }
}
