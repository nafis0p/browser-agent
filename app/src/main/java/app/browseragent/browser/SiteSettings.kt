package app.browseragent.browser

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf

/**
 * Choices that apply to one site only (not to the whole browser): whether its app redirects are
 * stopped or asked first, and whether its cookies are blocked. A site with no value follows the
 * global settings. Every change is kept on the phone and is observable by Compose.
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

    /** True when cookies and stored data of this site are removed after each load. */
    fun blockCookies(site: String): Boolean = map["cookies|" + site] == "block"

    fun chooseBlockCookies(site: String, block: Boolean) {
        put("cookies|" + site, if (block) "block" else null)
    }
}
