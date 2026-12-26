package app.browseragent.browser

import android.app.Activity
import android.view.MenuItem
import org.mozilla.geckoview.BasicSelectionActionDelegate
import org.mozilla.geckoview.GeckoSession

internal const val ACTION_SEARCH_WEB = "app.browseragent.action.SEARCH_WEB"
internal const val ACTION_ASK_AI = "app.browseragent.action.ASK_AI"

/**
 * The browser's text selection toolbar: the usual cut/copy/paste/select-all actions plus
 * "Search web" and "Ask AI" while text is selected on a page. Password selections get none of the
 * extra actions, so a password is never offered to a search engine or the AI.
 */
internal class AgentSelectionActionDelegate(
    activity: Activity,
    private val onSearch: (String) -> Unit,
    private val onAskAi: (String) -> Unit,
) : BasicSelectionActionDelegate(activity) {
    private fun selectedText(): String? {
        val sel = getSelection() ?: return null
        if (sel.flags and GeckoSession.SelectionActionDelegate.FLAG_IS_COLLAPSED != 0) return null
        if (sel.flags and GeckoSession.SelectionActionDelegate.FLAG_IS_PASSWORD != 0) return null
        return sel.text.trim().ifEmpty { null }
    }

    override fun getAllActions(): Array<String> =
        arrayOf(ACTION_SEARCH_WEB, ACTION_ASK_AI) + super.getAllActions()

    override fun isActionAvailable(id: String): Boolean = when (id) {
        ACTION_SEARCH_WEB, ACTION_ASK_AI -> selectedText() != null
        else -> super.isActionAvailable(id)
    }

    override fun isActionAvailable(): Boolean =
        selectedText() != null || super.isActionAvailable()

    override fun prepareAction(id: String, item: MenuItem) {
        when (id) {
            ACTION_SEARCH_WEB -> item.setTitle("Search web")
            ACTION_ASK_AI -> item.setTitle("Ask AI")
            else -> super.prepareAction(id, item)
        }
    }

    override fun performAction(id: String, item: MenuItem): Boolean {
        if (id == ACTION_SEARCH_WEB || id == ACTION_ASK_AI) {
            val text = selectedText() ?: return false
            if (id == ACTION_SEARCH_WEB) onSearch(text) else onAskAi(text)
            clearSelection()
            return true
        }
        return super.performAction(id, item)
    }
}
