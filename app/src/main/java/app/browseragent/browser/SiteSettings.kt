package app.browseragent.browser

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf

/**
 * Choices that apply to one site only (not to the whole browser): whether its app redirects are
 * stopped or asked first, its cookie handling and whether its data is forgotten when the site is
 * closed. A site with no value follows the global settings. Every change is kept on the phone
 * and is observable by Compose.
 */
class SiteSettings(context: Context) {
    private val sp = context.getSharedPreferences("site_settings", Context.MODE_PRIVATE)
    private val map = mutableStateMapOf<String, String>()

    init {
        for ((k, v) in sp.all) {
            if (v is String) map[k] = v
        }
    }

    private fun put(key: String, value: String?) {
        if (value.isNullOrEmpty()) {
            map.remove(key)
            sp.edit().remove(key).apply()
        } else {
            map[key] = value
            sp.edit().putString(key, value).apply()
        }
    }

    /** "", "stop", "ask" or "open"; empty means use the global setting. */
    fun appRedirect(site: String): String = map["redirect|" + site] ?: ""

    fun chooseAppRedirect(site: String, mode: String) {
        put("redirect|" + site, mode)
    }

    /**
     * "", "all", "third" or "allow"; empty means follow the browser's cookie setting.
     * Older versions stored "block" under cookies|site, which now means block all cookies.
     */
    fun cookieMode(site: String): String {
        when (map["cookie|" + site]) {
            "all", "third", "allow" -> return map["cookie|" + site]!!
        }
        if (map["cookies|" + site] == "block") return "all"
        return ""
    }

    fun chooseCookieMode(site: String, mode: String) {
        put("cookie|" + site, when (mode) {
            "all", "third", "allow" -> mode
            else -> null
        })
        // The old boolean key is no longer needed once a new choice is made.
        put("cookies|" + site, null)
    }

    /**
     * True when cookies and stored data of this site are removed after each load and when the
     * site is left. Blocking is done by clearing the data (not by refusing cookies in the engine),
     * so a few pages may start logged out after their first load.
     */
    fun blockCookies(site: String): Boolean = cookieMode(site) == "all" || cookieMode(site) == "third"

    /** True when cookies and site data of this site are removed when the site is closed. */
    fun forgetOnClose(site: String): Boolean = map["forget|" + site] == "true"

    fun chooseForgetOnClose(site: String, forget: Boolean) {
        put("forget|" + site, if (forget) "true" else null)
    }

    /** Sites that should be forgotten once when a new browser session starts. */
    fun forgetSites(): List<String> =
        map.keys.filter { it.startsWith("forget|") && map[it] == "true" }
            .map { it.removePrefix("forget|") }
            .filter { it.isNotBlank() }
}
