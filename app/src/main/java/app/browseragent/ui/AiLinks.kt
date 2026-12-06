package app.browseragent.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.browseragent.browser.BrowserController

/**
 * What happens when a link in an AI answer is tapped. The choice is: ask each time, or always open
 * it in this tab, in a new tab or in a private tab. The choice is kept in the preferences file and
 * can be changed under Settings > Privacy & security.
 */
object AiLinks {
    /** The link that waits for the user's choice (shown as a question), or null. */
    var pending by mutableStateOf<String?>(null)
        private set

    /** ask, this, new or private. */
    var action by mutableStateOf("ask")
        private set

    private var browser: BrowserController? = null
    private var loaded = false

    fun attach(context: Context, b: BrowserController) {
        browser = b
        if (!loaded) {
            loaded = true
            action = context.applicationContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                .getString("ai_link_action", "ask") ?: "ask"
        }
        appContext = context.applicationContext
    }

    private var appContext: Context? = null

    fun chooseAction(value: String) {
        action = value
        appContext?.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)?.edit()?.putString("ai_link_action", value)?.apply()
    }

    /** A link of an AI answer was tapped. */
    fun tapped(url: String) {
        val u = url.trim()
        if (!(u.startsWith("http://") || u.startsWith("https://"))) return
        if (action == "ask") pending = u else open(u, action)
    }

    fun open(url: String, how: String) {
        pending = null
        val b = browser ?: return
        when (how) {
            "new" -> if (!b.newTab(url)) b.load(url)
            "private" -> if (!b.newPrivateTab(url)) b.load(url)
            else -> b.load(url)
        }
    }

    fun cancel() {
        pending = null
    }
}
