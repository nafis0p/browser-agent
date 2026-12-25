package app.browseragent.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * A search engine added by the user: the search address and, optionally, an address that returns
 * suggestions while typing. Both contain %s where the typed text goes.
 */
@Serializable
data class CustomEngine(val name: String, val template: String, val suggest: String = "")

/**
 * Interface, tab, gesture and privacy preferences that the screens can observe. The browser engine
 * reads a few of them straight from the same file (ask_before_app, open_web_in_apps, pw_offer,
 * pw_autofill, cookie_mode, https_mode, gpc, resist_fp, text_size, clear_on_exit).
 */
class AppPrefs(context: Context) {
    private val sp = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val engineSer = ListSerializer(CustomEngine.serializer())

    /** Set by the activity: tells the browser engine that one of its settings changed. */
    var onRuntimeChanged: (() -> Unit)? = null

    /** Set by the activity: removes the cookies, site data and caches of every site. */
    var onClearData: (((Boolean) -> Unit) -> Unit)? = null

    /** Set by the activity: makes Firefox forget the remembered answers for a site. */
    var onForgetPermissions: ((String) -> Unit)? = null

    // No longer used by the screens (the navigation bar is always at the top), kept so that
    // older saved settings still load.
    var navBarTop by mutableStateOf(sp.getBoolean("nav_top", true))
        private set

    var addressBarBottom by mutableStateOf(sp.getBoolean("addr_bottom", false))
        private set

    var customEngines by mutableStateOf(loadEngines())
        private set

    /**
     * True once the first-run welcome guide has been shown and dismissed. New installs start
     * false, so the guide opens the first time the browser does.
     */
    var welcomeSeen by mutableStateOf(sp.getBoolean("welcome_seen", false))
        private set

    fun chooseWelcomeSeen(seen: Boolean) {
        welcomeSeen = seen
        sp.edit().putBoolean("welcome_seen", seen).apply()
    }

    /** False: the AI assistant is switched off (nothing is sent to any AI provider). */
    var agentEnabled by mutableStateOf(sp.getBoolean("agent_enabled", true))
        private set

    /**
     * True: the AI also works in private tabs, but those chats are never saved to the AI chat
     * history. False: no AI button, AI chat or Ask AI on videos in private tabs.
     */
    var aiInPrivate by mutableStateOf(sp.getBoolean("ai_private", false))
        private set

    /**
     * True: the Ask AI button on videos remembers where it was dragged to and uses that place
     * again. False: every video starts with the button at its default corner.
     */
    var askAiRememberPosition by mutableStateOf(sp.getBoolean("ask_ai_remember_pos", true))
        private set

    /** True: the AI chat panel opens at the bottom of the page. False: it opens at the top. */
    var aiPanelAtBottom by mutableStateOf(sp.getBoolean("ai_panel_bottom", true))
        private set

    /** Set by the activity: tells open tabs to show or hide the Ask AI button. */
    var onAiAvailabilityChanged: (() -> Unit)? = null

    /**
     * True: audio and video keep playing when the app goes to the background or another tab is
     * shown, with a media notification to pause or stop them. False: media pauses when it leaves
     * the screen.
     */
    var backgroundPlayback by mutableStateOf(sp.getBoolean("bg_playback", true))
        private set

    /** Set by the activity: starts or stops the playback service and notification. */
    var onBackgroundPlaybackChanged: (() -> Unit)? = null

    /** False: what the user clicks, types and opens by hand is not reported to the AI. */
    var shareActivity by mutableStateOf(sp.getBoolean("share_activity", true))
        private set

    /**
     * True: models that support thinking are asked to think more deeply (DeepThink). Other models
     * ignore it safely. Reasoning is shown separately and never sent back in later requests.
     */
    var deepThink by mutableStateOf(sp.getBoolean("deep_think", false))
        private set

    /** True: while typing in the address bar, the search engine is asked for suggestions. */
    var suggestionsOn by mutableStateOf(sp.getBoolean("suggestions_on", true))
        private set

    // ---------------------------------------------------------------- appearance and layout

    /** True: dark mode uses true black backgrounds, which suits OLED screens. */
    var amoledBlack by mutableStateOf(sp.getBoolean("amoled_black", false))
        private set

    /** The ARGB colour of the custom accent (used when the chosen accent is "custom"). */
    var customAccentColor by mutableStateOf(sp.getInt("custom_accent_color", 0xFFFB542B.toInt()))
        private set

    /** True: show the row of tabs above the address bar. */
    var showTabStrip by mutableStateOf(sp.getBoolean("show_tab_strip", true))
        private set

    /**
     * What the toolbar button beside the address bar does: "ai" (the default), "new_tab",
     * "new_private_tab", "share", "print", "find", "reader", "pip", "downloads", "bookmarks"
     * or "none". Reads the old on/off AI-button switch when no choice has been saved yet.
     */
    var toolbarAction by mutableStateOf(
        sp.getString("toolbar_action", null)
            ?: if (sp.getBoolean("show_ai_button", true)) "ai" else "none",
    )
        private set

    // ---------------------------------------------------------------- start page

    /** True: show the time-of-day greeting on the start page. */
    var startGreeting by mutableStateOf(sp.getBoolean("start_greeting", true))
        private set

    /** Optional name added to the greeting ("Good morning, Alex"). */
    var startGreetingName by mutableStateOf(sp.getString("start_greeting_name", "") ?: "")
        private set

    /** True: show recently visited pages on the start page. */
    var startRecent by mutableStateOf(sp.getBoolean("start_recent", true))
        private set

    /** True: show the "Ask AI" card on the start page. */
    var startAiCard by mutableStateOf(sp.getBoolean("start_ai_card", true))
        private set

    /** How many shortcut tiles fit in a row on the start page (2, 3 or 4). */
    var startColumns by mutableStateOf(sp.getInt("start_columns", 3).coerceIn(2, 4))
        private set

    // ---------------------------------------------------------------- gestures

    /** True: pulling a page down at the very top reloads it. */
    var pullToRefresh by mutableStateOf(sp.getBoolean("pull_refresh", true))
        private set

    /** True: the toolbar hides while a page is scrolled down and comes back when scrolling up. */
    var hideBarOnScroll by mutableStateOf(sp.getBoolean("hide_bar_scroll", true))
        private set

    /** True: swiping left or right on the toolbar switches to the next or previous tab. */
    var swipeTabs by mutableStateOf(sp.getBoolean("swipe_tabs", true))
        private set

    /** Minutes without use after which a background tab goes to sleep (0: never). */
    var sleepMinutes by mutableStateOf(sp.getInt("sleep_minutes", 10))
        private set

    // ---------------------------------------------------------------- apps and private tabs

    /** True: the user is asked before a link is opened in another app. */
    var askBeforeApp by mutableStateOf(sp.getBoolean("ask_before_app", true))
        private set

    /** True: a web link that an installed app handles (such as a video link) opens in that app. */
    var openWebLinksInApps by mutableStateOf(sp.getBoolean("open_web_in_apps", false))
        private set

    /** True: private tabs cannot be captured in screenshots and are hidden in the app switcher. */
    var blockPrivateScreenshots by mutableStateOf(sp.getBoolean("private_secure", true))
        private set

    /** True: links and files opened from other apps start in a private tab. */
    var openLinksInPrivate by mutableStateOf(sp.getBoolean("open_links_private", false))
        private set

    /**
     * True: private tabs stay hidden until the user confirms with biometrics or the phone's screen
     * lock. Entering the private window and returning to the app both ask again.
     */
    var lockPrivateTabs by mutableStateOf(sp.getBoolean("lock_private_tabs", false))
        private set

    // ---------------------------------------------------------------- cookies and connections

    /** all (accept every cookie), third (block cookies of other sites) or none (block every cookie). */
    var cookieMode by mutableStateOf(sp.getString("cookie_mode", "all") ?: "all")
        private set

    /** True: cookies, site data and caches are removed when the app is closed (and at the next start). */
    var clearOnExit by mutableStateOf(sp.getBoolean("clear_on_exit", false))
        private set

    /** off, private (only private tabs) or always: refuse sites that cannot be reached with https. */
    var httpsMode by mutableStateOf(sp.getString("https_mode", "off") ?: "off")
        private set

    /** True: sites are told with the Global Privacy Control signal not to sell or share the data. */
    var privacySignal by mutableStateOf(sp.getBoolean("gpc", false))
        private set

    /** True: fingerprinting protection makes the browser look like other browsers. */
    var resistFingerprinting by mutableStateOf(sp.getBoolean("resist_fp", false))
        private set

    /** Size of the text of web pages in percent (100 is normal). */
    var textSize by mutableStateOf(sp.getInt("text_size", 100))
        private set

    // ---------------------------------------------------------------- passwords

    /** True: after a login the browser offers to save the password. */
    var offerToSavePasswords by mutableStateOf(sp.getBoolean("pw_offer", true))
        private set

    /** ask, auto or off: what the browser does when a page has a login form it knows. */
    var autofillMode by mutableStateOf(sp.getString("pw_autofill", "ask") ?: "ask")
        private set

    fun chooseNavTop(top: Boolean) {
        navBarTop = top
        sp.edit().putBoolean("nav_top", top).apply()
    }

    fun chooseAddressBottom(bottom: Boolean) {
        addressBarBottom = bottom
        sp.edit().putBoolean("addr_bottom", bottom).apply()
    }

    fun chooseAgentEnabled(on: Boolean) {
        agentEnabled = on
        sp.edit().putBoolean("agent_enabled", on).apply()
        onAiAvailabilityChanged?.invoke()
    }

    fun chooseAiInPrivate(on: Boolean) {
        aiInPrivate = on
        sp.edit().putBoolean("ai_private", on).apply()
        onAiAvailabilityChanged?.invoke()
    }

    fun chooseAskAiRememberPosition(on: Boolean) {
        askAiRememberPosition = on
        sp.edit().putBoolean("ask_ai_remember_pos", on).apply()
        onAiAvailabilityChanged?.invoke()
    }

    fun chooseAiPanelAtBottom(on: Boolean) {
        aiPanelAtBottom = on
        sp.edit().putBoolean("ai_panel_bottom", on).apply()
    }

    fun chooseBackgroundPlayback(on: Boolean) {
        backgroundPlayback = on
        sp.edit().putBoolean("bg_playback", on).apply()
        onBackgroundPlaybackChanged?.invoke()
    }

    fun chooseShareActivity(on: Boolean) {
        shareActivity = on
        sp.edit().putBoolean("share_activity", on).apply()
    }

    fun chooseDeepThink(on: Boolean) {
        deepThink = on
        sp.edit().putBoolean("deep_think", on).apply()
    }

    fun chooseSuggestions(on: Boolean) {
        suggestionsOn = on
        sp.edit().putBoolean("suggestions_on", on).apply()
    }

    fun chooseAmoledBlack(on: Boolean) {
        amoledBlack = on
        sp.edit().putBoolean("amoled_black", on).apply()
    }

    fun chooseCustomAccent(argb: Int) {
        customAccentColor = argb
        sp.edit().putInt("custom_accent_color", argb).apply()
    }

    fun chooseShowTabStrip(on: Boolean) {
        showTabStrip = on
        sp.edit().putBoolean("show_tab_strip", on).apply()
    }

    fun chooseToolbarAction(action: String) {
        toolbarAction = action
        sp.edit().putString("toolbar_action", action).apply()
    }

    fun chooseStartGreeting(on: Boolean) {
        startGreeting = on
        sp.edit().putBoolean("start_greeting", on).apply()
    }

    fun chooseStartGreetingName(name: String) {
        startGreetingName = name
        sp.edit().putString("start_greeting_name", name).apply()
    }

    fun chooseStartRecent(on: Boolean) {
        startRecent = on
        sp.edit().putBoolean("start_recent", on).apply()
    }

    fun chooseStartAiCard(on: Boolean) {
        startAiCard = on
        sp.edit().putBoolean("start_ai_card", on).apply()
    }

    fun chooseStartColumns(columns: Int) {
        startColumns = columns.coerceIn(2, 4)
        sp.edit().putInt("start_columns", startColumns).apply()
    }

    fun choosePullToRefresh(on: Boolean) {
        pullToRefresh = on
        sp.edit().putBoolean("pull_refresh", on).apply()
    }

    fun chooseHideBarOnScroll(on: Boolean) {
        hideBarOnScroll = on
        sp.edit().putBoolean("hide_bar_scroll", on).apply()
    }

    fun chooseSwipeTabs(on: Boolean) {
        swipeTabs = on
        sp.edit().putBoolean("swipe_tabs", on).apply()
    }

    fun chooseSleepMinutes(minutes: Int) {
        sleepMinutes = minutes
        sp.edit().putInt("sleep_minutes", minutes).apply()
    }

    fun chooseAskBeforeApp(on: Boolean) {
        askBeforeApp = on
        sp.edit().putBoolean("ask_before_app", on).apply()
    }

    fun chooseOpenWebLinksInApps(on: Boolean) {
        openWebLinksInApps = on
        sp.edit().putBoolean("open_web_in_apps", on).apply()
    }

    fun choosePrivateScreenshots(blocked: Boolean) {
        blockPrivateScreenshots = blocked
        sp.edit().putBoolean("private_secure", blocked).apply()
    }

    fun chooseOpenLinksInPrivate(on: Boolean) {
        openLinksInPrivate = on
        sp.edit().putBoolean("open_links_private", on).apply()
    }

    fun chooseLockPrivateTabs(on: Boolean) {
        lockPrivateTabs = on
        sp.edit().putBoolean("lock_private_tabs", on).apply()
    }

    fun chooseCookieMode(mode: String) {
        cookieMode = mode
        sp.edit().putString("cookie_mode", mode).apply()
        onRuntimeChanged?.invoke()
    }

    fun chooseClearOnExit(on: Boolean) {
        clearOnExit = on
        sp.edit().putBoolean("clear_on_exit", on).apply()
    }

    fun chooseHttpsMode(mode: String) {
        httpsMode = mode
        sp.edit().putString("https_mode", mode).apply()
        onRuntimeChanged?.invoke()
    }

    fun choosePrivacySignal(on: Boolean) {
        privacySignal = on
        sp.edit().putBoolean("gpc", on).apply()
        onRuntimeChanged?.invoke()
    }

    fun chooseResistFingerprinting(on: Boolean) {
        resistFingerprinting = on
        sp.edit().putBoolean("resist_fp", on).apply()
        onRuntimeChanged?.invoke()
    }

    fun chooseTextSize(percent: Int) {
        textSize = percent.coerceIn(50, 200)
        sp.edit().putInt("text_size", textSize).apply()
        onRuntimeChanged?.invoke()
    }

    fun chooseOfferToSave(on: Boolean) {
        offerToSavePasswords = on
        sp.edit().putBoolean("pw_offer", on).apply()
    }

    fun chooseAutofillMode(mode: String) {
        autofillMode = mode
        sp.edit().putString("pw_autofill", mode).apply()
    }

    // ---------------------------------------------------------------- translation

    /** BCP 47 code of the language the user last chose for page translation (empty: phone language). */
    var translateTarget by mutableStateOf(sp.getString("translate_target", "") ?: "")
        private set

    fun chooseTranslateTarget(code: String) {
        translateTarget = code
        sp.edit().putString("translate_target", code).apply()
    }

    // ---------------------------------------------------------------- homepage background

    /** default, color, gradient, radial or image: what is drawn behind the start page. */
    var homeBgKind by mutableStateOf(sp.getString("home_bg_kind", "default") ?: "default")
        private set

    /** Solid colour (ARGB) of the start page background, also the first gradient colour. */
    var homeBgColor by mutableStateOf(sp.getInt("home_bg_color", 0xFFFFFFFF.toInt()))
        private set

    /** Second colour (ARGB) of a gradient or radial start page background. */
    var homeBgColor2 by mutableStateOf(sp.getInt("home_bg_color2", 0xFFE0E7FF.toInt()))
        private set

    /** Content URI of the start page background image, or empty when none is chosen. */
    var homeBgImage by mutableStateOf(sp.getString("home_bg_image", "") ?: "")
        private set

    fun chooseHomeBgKind(kind: String) {
        homeBgKind = kind
        sp.edit().putString("home_bg_kind", kind).apply()
    }

    fun chooseHomeBgColor(argb: Int) {
        homeBgColor = argb
        homeBgKind = "color"
        sp.edit().putInt("home_bg_color", argb).putString("home_bg_kind", "color").apply()
    }

    fun chooseHomeBgGradient(first: Int, second: Int, radial: Boolean) {
        homeBgColor = first
        homeBgColor2 = second
        homeBgKind = if (radial) "radial" else "gradient"
        sp.edit()
            .putInt("home_bg_color", first)
            .putInt("home_bg_color2", second)
            .putString("home_bg_kind", homeBgKind)
            .apply()
    }

    /** Pass an empty uri to remove the image and go back to the theme background. */
    fun chooseHomeBgImage(uri: String) {
        homeBgImage = uri
        homeBgKind = if (uri.isEmpty()) "default" else "image"
        sp.edit().putString("home_bg_image", uri).putString("home_bg_kind", homeBgKind).apply()
    }

    fun saveEngines(list: List<CustomEngine>) {
        customEngines = list
        sp.edit().putString("engines", json.encodeToString(engineSer, list)).apply()
    }

    private fun loadEngines(): List<CustomEngine> =
        runCatching { json.decodeFromString(engineSer, sp.getString("engines", "") ?: "") }
            .getOrDefault(emptyList())
}
