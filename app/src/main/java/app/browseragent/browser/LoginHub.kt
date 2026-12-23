package app.browseragent.browser

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.mozilla.geckoview.WebExtension

/**
 * Connects the password manager to the pages. A page reports that it has a login form and what was
 * submitted; this object decides whether to offer to save it or to fill a saved login, and keeps
 * the two questions the screen shows. A saved login is only ever filled into a page of exactly the
 * same site, and a private tab never offers to save.
 */
object LoginHub {
    /** After a login: save this password? (update is true when the site already has another one) */
    class SavePrompt(val tab: BrowserTab, val origin: String, val user: String, val pass: String, val update: Boolean)

    /** A page (or one of its frames) with a login form that has saved logins. */
    class FillOffer internal constructor(
        val tab: BrowserTab,
        val origin: String,
        val logins: List<Login>,
        internal val port: WebExtension.Port?,
    )

    var savePrompt by mutableStateOf<SavePrompt?>(null)
        private set

    // One offer per tab: a login form that loads in a background tab must not replace the offer of
    // the tab on screen, and switching to the other tab must still show it.
    private val fillOffers = mutableStateMapOf<BrowserTab, FillOffer>()

    private var appContext: Context? = null

    /** Called once by the screen, so the store and the settings can be reached. */
    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    private fun prefs() = appContext?.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    private fun store(): Passwords? = appContext?.let { Passwords.get(it) }

    private fun isWebOrigin(origin: String): Boolean =
        origin.startsWith("http://") || origin.startsWith("https://")

    /** The logins saved for the site of this address (empty when there are none). */
    fun loginsFor(url: String): List<Login> = store()?.forOrigin(url).orEmpty()

    /** The fill question of the shown tab, when its page has a login form with saved logins. */
    fun offerFor(tab: BrowserTab): FillOffer? = fillOffers[tab]

    /** A page submitted a login form. */
    fun submitted(tab: BrowserTab, origin: String, user: String, pass: String) {
        if (!isWebOrigin(origin)) return
        val p = prefs() ?: return
        val s = store() ?: return
        if (!s.available || pass.isBlank() || !p.getBoolean("pw_offer", true)) return
        if (s.isNever(origin)) return
        val existing = s.forOrigin(origin).firstOrNull { it.username == user.trim() }
        if (existing != null && existing.password == pass) {
            s.markUsed(existing.id)
            return
        }
        savePrompt = SavePrompt(tab, origin, user.trim(), pass, existing != null)
    }

    fun acceptSave() {
        val sp = savePrompt ?: return
        savePrompt = null
        store()?.addOrUpdate(sp.origin, sp.user, sp.pass, sp.tab.title)
    }

    /** Not now, or (never) not for this site again. */
    fun declineSave(never: Boolean) {
        val sp = savePrompt ?: return
        savePrompt = null
        if (never) store()?.neverFor(sp.origin)
    }

    /**
     * A page shows (present) or no longer shows a login form. port is the frame that reported it,
     * so a form inside an iframe can be filled there too.
     */
    fun formSeen(
        tab: BrowserTab,
        origin: String,
        present: Boolean,
        port: WebExtension.Port? = null,
    ) {
        if (!isWebOrigin(origin)) return
        val active = fillOffers[tab]
        if (!present) {
            if (active != null && (port == null || active.port === null || active.port === port)) {
                fillOffers.remove(tab)
            }
            return
        }
        val p = prefs() ?: return
        val s = store() ?: return
        val mode = p.getString("pw_autofill", "ask") ?: "ask"
        if (mode == "off") {
            fillOffers.remove(tab)
            return
        }
        val logins = s.forOrigin(origin)
        if (logins.isEmpty()) {
            if (active != null && active.port === port) fillOffers.remove(tab)
            return
        }
        if (mode == "auto" && logins.size == 1) {
            fillOffers.remove(tab)
            if (fillOn(tab, logins[0], port)) return
            // Filling did not reach the page (for example it changed mid-report): offer it instead.
        }
        fillOffers[tab] = FillOffer(tab, origin, logins, port)
    }

    private fun fillOn(tab: BrowserTab, login: Login, port: WebExtension.Port?): Boolean {
        val ok = tab.fillLogin(login.username, login.password, port)
        if (ok) store()?.markUsed(login.id)
        return ok
    }

    /** Fills a login chosen from the page's fill question. False when the form could not be reached. */
    fun fill(offer: FillOffer, login: Login): Boolean {
        val ok = fillOn(offer.tab, login, offer.port)
        if (ok && fillOffers[offer.tab] === offer) fillOffers.remove(offer.tab)
        return ok
    }

    fun dismissOffer(offer: FillOffer) {
        if (fillOffers[offer.tab] === offer) fillOffers.remove(offer.tab)
    }

    /** A frame was removed from the page: its fill question is no longer valid. */
    fun frameGone(tab: BrowserTab, port: WebExtension.Port) {
        val active = fillOffers[tab]
        if (active != null && active.port === port) fillOffers.remove(tab)
    }

    /** A tab started loading another page. */
    fun tabNavigated(tab: BrowserTab) {
        fillOffers.remove(tab)
    }

    /** A tab was closed: forget its fill question too. */
    fun tabClosed(tab: BrowserTab) {
        fillOffers.remove(tab)
    }
}
