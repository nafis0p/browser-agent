package app.browseragent.agent

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.browseragent.browser.BrowserTab
import org.json.JSONObject
import org.mozilla.geckoview.WebExtension

/**
 * Questions about videos. The page shows an Ask AI button on a video; tapping it reaches asked().
 * The screen then lets the user choose what to know, the captions of that one video are read,
 * and the AI gets the video's title, length and outline at once. current is the video the AI is
 * asked about; its tools (search, skim, read) work on it.
 */
object VideoHub {
    /** The video the user tapped the button on. port is the frame of the page that owns it. */
    class Target(
        val tab: BrowserTab,
        val port: WebExtension.Port,
        val key: String,
        val title: String,
        val desc: JSONObject,
        val page: String,
    )

    var asking by mutableStateOf<Target?>(null)
        private set

    /** The captions of the video the AI is asked about (set when the user asks). */
    var current: Transcript? = null

    /** Called by a tab when the user taps Ask AI on a video. */
    fun asked(tab: BrowserTab, port: WebExtension.Port, m: JSONObject) {
        val desc = m.optJSONObject("desc") ?: return
        asking = Target(tab, port, m.optString("key"), m.optString("title"), desc, m.optString("page"))
    }

    fun dismiss() {
        asking = null
    }
}
