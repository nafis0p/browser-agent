package app.browseragent.browser

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Connects the password manager to the pages. A page reports that it has a login form and what was
 * submitted; this object decides whether to offer to save it or to fill a saved login, and keeps
 * the two questions the screen shows. A saved login is only ever filled into a page of exactly the
 * same site, and a private tab never offers to save.
 */
object LoginHub {
    /** After a login: save this password? (update is true when the site already has another one) */
    class SavePrompt(val tab: BrowserTab, val origin: String, val user: String, val pass: String, val update: Boolean)

    /** A page with a login form that has saved logins. */
    class FillOffer(val tab: BrowserTab, val origin: String, val logins: List<Login>)

    var savePrompt by mutableStateOf<SavePrompt?>(null)
        private set

    var fillOffer by mutableStateOf<FillOffer?>(null)
        private set

    private var appContext: Context? = null

    /** Called once by the screen, so the store and the settings can be reached. */
    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    private fun prefs() = appContext?.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    private fun store(): Passwords? = appContext?.let { Passwords.get(it) }

    /** The logins saved for the site of this address (empty when there are none). */
    fun loginsFor(url: String): List<Login> = store()?.forOrigin(url).orEmpty()

    /** A page submitted a login form. */
    fun submitted(tab: BrowserTab, origin: String, user: String, pass: String) {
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

    /** A page shows (present) or no longer shows a login form. */
    fun formSeen(tab: BrowserTab, origin: String, present: Boolean) {
        if (!present) {
            if (fillOffer?.tab === tab) fillOffer = null
            return
        }
        val p = prefs() ?: return
        val s = store() ?: return
        val mode = p.getString("pw_autofill", "ask") ?: "ask"
        if (mode == "off") return
        val logins = s.forOrigin(origin)
        if (logins.isEmpty()) return
        if (mode == "auto" && logins.size == 1) {
            fill(tab, logins[0])
            return
        }
        fillOffer = FillOffer(tab, origin, logins)
    }

    fun fill(tab: BrowserTab, login: Login) {
        tab.fillLogin(login.username, login.password)
        store()?.markUsed(login.id)
        fillOffer = null
    }

    fun dismissOffer() {
        fillOffer = null
    }

    /** A tab started loading another page. */
    fun tabNavigated(tab: BrowserTab) {
        if (fillOffer?.tab === tab) fillOffer = null
    }
}
