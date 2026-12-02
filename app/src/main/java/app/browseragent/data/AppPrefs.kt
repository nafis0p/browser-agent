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
 * Interface, tab and privacy preferences that the screens can observe. The browser engine reads
 * a few of them straight from the same file (ask_before_app, open_web_in_apps, sleep_minutes,
 * pw_offer, pw_autofill).
 */
class AppPrefs(context: Context) {
    private val sp = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val engineSer = ListSerializer(CustomEngine.serializer())

    // No longer used by the screens (the navigation bar is always at the top), kept so that
    // older saved settings still load.
    var navBarTop by mutableStateOf(sp.getBoolean("nav_top", true))
        private set

    var addressBarBottom by mutableStateOf(sp.getBoolean("addr_bottom", false))
        private set

    var customEngines by mutableStateOf(loadEngines())
        private set

    /** False: the AI assistant is switched off (nothing is sent to any AI provider). */
    var agentEnabled by mutableStateOf(sp.getBoolean("agent_enabled", true))
        private set

    /** False: what the user clicks, types and opens by hand is not reported to the AI. */
    var shareActivity by mutableStateOf(sp.getBoolean("share_activity", true))
        private set

    /** True: while typing in the address bar, the search engine is asked for suggestions. */
    var suggestionsOn by mutableStateOf(sp.getBoolean("suggestions_on", true))
        private set

    /** True: the toolbar hides while a page is scrolled down and comes back when scrolling up. */
    var hideBarOnScroll by mutableStateOf(sp.getBoolean("hide_bar_scroll", true))
        private set

    /** Minutes without use after which a background tab goes to sleep (0: never). */
    var sleepMinutes by mutableStateOf(sp.getInt("sleep_minutes", 10))
        private set

    /** True: the user is asked before a link is opened in another app. */
    var askBeforeApp by mutableStateOf(sp.getBoolean("ask_before_app", true))
        private set

    /** True: a web link that an installed app handles (such as a video link) opens in that app. */
    var openWebLinksInApps by mutableStateOf(sp.getBoolean("open_web_in_apps", false))
        private set

    /** True: private tabs cannot be captured in screenshots and are hidden in the app switcher. */
    var blockPrivateScreenshots by mutableStateOf(sp.getBoolean("private_secure", true))
        private set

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
    }

    fun chooseShareActivity(on: Boolean) {
        shareActivity = on
        sp.edit().putBoolean("share_activity", on).apply()
    }

    fun chooseSuggestions(on: Boolean) {
        suggestionsOn = on
        sp.edit().putBoolean("suggestions_on", on).apply()
    }

    fun chooseHideBarOnScroll(on: Boolean) {
        hideBarOnScroll = on
        sp.edit().putBoolean("hide_bar_scroll", on).apply()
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

    fun chooseOfferToSave(on: Boolean) {
        offerToSavePasswords = on
        sp.edit().putBoolean("pw_offer", on).apply()
    }

    fun chooseAutofillMode(mode: String) {
        autofillMode = mode
        sp.edit().putString("pw_autofill", mode).apply()
    }

    fun saveEngines(list: List<CustomEngine>) {
        customEngines = list
        sp.edit().putString("engines", json.encodeToString(engineSer, list)).apply()
    }

    private fun loadEngines(): List<CustomEngine> =
        runCatching { json.decodeFromString(engineSer, sp.getString("engines", "") ?: "") }
            .getOrDefault(emptyList())
}
