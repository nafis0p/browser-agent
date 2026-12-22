package app.browseragent.agent

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.browseragent.browser.BrowserTab
import org.json.JSONObject
import org.mozilla.geckoview.WebExtension
import java.util.Locale

/**
 * Questions about videos. The page shows an Ask AI button on a video; tapping it reaches asked().
 * The screen then lets the user choose what to know, the captions of that one video are read
 * (load), and the AI gets the video's title, length and outline at once. current is the video the
 * AI is asked about; its tools (search, skim, read) work on it. It stays set after the dialog closes
 * (so the AI panel can keep showing which video the conversation is about) until cleared.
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

    /** The captions of the video the AI is asked about (observable, so the AI panel can show it). */
    var current by mutableStateOf<Transcript?>(null)
        private set

    /** Called by a tab when the user taps Ask AI on a video. */
    fun asked(tab: BrowserTab, port: WebExtension.Port, m: JSONObject) {
        val desc = m.optJSONObject("desc") ?: return
        asking = Target(tab, port, m.optString("key"), m.optString("title"), desc, m.optString("page"))
    }

    fun dismiss() {
        asking = null
    }

    /** Makes the captions the video the AI answers about from now on. */
    fun show(t: Transcript) {
        current = t
    }

    /** Forgets the chosen video (new chat, another chat, private-context switch or the user clears it). */
    fun clear() {
        current = null
    }

    /**
     * Reads the captions of the video. A YouTube video is first asked for by the app itself (the way
     * the YouTube apps do it); when that fails, the page is asked (its own steps). The answer is ok
     * with segs, or not ok with msg (what failed) and fallback (the description of the video).
     */
    suspend fun load(t: Target): JSONObject {
        var native: JSONObject? = null
        if (t.desc.optString("kind") == "youtube") {
            val id = t.desc.optString("id")
            native = YoutubeCaptions.fetch(id, Locale.getDefault().language.ifBlank { "en" })
            if (native.optBoolean("ok")) return native
        }
        val page = try {
            t.tab.fetchTranscript(t.port, t.desc)
        } catch (e: Exception) {
            null
        }
        if (page != null && page.optBoolean("ok")) return page

        val parts = ArrayList<String>()
        native?.optString("msg")?.takeIf { it.isNotBlank() }?.let { parts.add("app: " + it) }
        page?.optString("msg")?.takeIf { it.isNotBlank() }?.let { parts.add("page: " + it) }
        if (page == null) parts.add("the page did not answer")
        val fallback = native?.optString("fallback").orEmpty().ifBlank { page?.optString("fallback").orEmpty() }
        return JSONObject()
            .put("ok", false)
            .put("msg", "No captions could be read (" + parts.joinToString(" | ") + ").")
            .put("fallback", fallback)
    }
}
