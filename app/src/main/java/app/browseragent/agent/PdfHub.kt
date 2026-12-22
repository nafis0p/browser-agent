package app.browseragent.agent

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.browseragent.browser.BrowserTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Questions about PDFs. The browser shows an Ask about PDF action while a PDF is on screen; tapping
 * it opens a dialog, the original bytes are read through Firefox's PDF viewer and their text is
 * extracted into a PdfDoc. current is the PDF the AI answers about; it stays set after the dialog
 * closes (so the AI panel can keep showing which document the conversation is about) until cleared.
 * The extracted text stays in memory only and lives only while the chat does.
 */
object PdfHub {
    /** The PDF the user tapped Ask about PDF on. */
    class Target(
        val tab: BrowserTab,
        val url: String,
        val title: String,
    )

    var asking by mutableStateOf<Target?>(null)
        private set

    /** The PDF the AI is asked about (observable, so the AI panel can show it). */
    var current by mutableStateOf<PdfDoc?>(null)
        private set

    /** Called by the browser when the user taps Ask about PDF on a PDF page. */
    fun ask(tab: BrowserTab) {
        if (tab.isHome || tab.pageError != null) return
        asking = Target(tab, tab.url, tab.title)
    }

    fun dismiss() {
        asking = null
    }

    /** Makes the document the AI answers about from now on. */
    fun show(doc: PdfDoc) {
        current = doc
    }

    /** Forgets the chosen PDF (new chat, another chat, private-context switch or the user clears it). */
    fun clear() {
        current = null
    }

    /** True while the tab still shows the same page that was tapped. Main thread only. */
    private fun stillOn(t: Target): Boolean =
        !t.tab.isHome && t.tab.pageError == null && t.tab.url == t.url

    /** Reads a PDF's bytes from its tab and extracts its text. Returns null when that fails. */
    suspend fun load(t: Target): PdfDoc? {
        if (!withContext(Dispatchers.Main) { stillOn(t) }) return null
        val bytes = t.tab.readPdfBytes() ?: return null
        if (!withContext(Dispatchers.Main) { stillOn(t) }) return null
        val url = t.url.ifBlank { t.tab.url }
        val title = t.title.ifBlank { t.tab.title }
        val doc = withContext(Dispatchers.Default) { PdfText.extract(bytes, url, title) } ?: return null
        return if (withContext(Dispatchers.Main) { stillOn(t) }) doc else null
    }
}
