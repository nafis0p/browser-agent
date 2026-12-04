package app.browseragent.browser

import android.content.Context
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.StorageController

/** Cookies and stored data of one site, and Firefox's own memory of what a site may do. */
class SiteData(private val runtime: GeckoRuntime) {
    /** The part of the host that cookies are shared by (example.com for www.example.com). */
    private fun baseDomain(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val second = parts[parts.size - 2]
        val twoPartEnding = parts.last().length == 2 &&
            second in setOf("co", "com", "org", "net", "gov", "edu", "ac", "or", "ne")
        return parts.takeLast(if (twoPartEnding) 3 else 2).joinToString(".")
    }

    /** Removes the cookies, stored data, caches and logins sessions of the site. */
    fun clearCookiesAndData(host: String, onDone: (Boolean) -> Unit) {
        val flags = StorageController.ClearFlags.COOKIES or
            StorageController.ClearFlags.DOM_STORAGES or
            StorageController.ClearFlags.ALL_CACHES or
            StorageController.ClearFlags.AUTH_SESSIONS
        try {
            runtime.storageController.clearDataFromBaseDomain(baseDomain(host), flags)
                .accept({ onDone(true) }, { onDone(false) })
        } catch (e: Exception) {
            onDone(false)
        }
    }

    /**
     * Firefox remembers an answer a site got once and then does not ask the app again. This makes
     * it forget the answers for the site, so the app's own decisions (SitePermissions) count.
     */
    fun forgetFirefoxPermissions(host: String) {
        runCatching {
            runtime.storageController.clearDataFromBaseDomain(baseDomain(host), StorageController.ClearFlags.PERMISSIONS)
        }
    }

    /** Done once after an update: old answers that Firefox kept (for example a refused notification). */
    fun forgetAllFirefoxPermissionsOnce(context: Context) {
        val sp = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        if (sp.getBoolean("gecko_perms_reset_1", false)) return
        runCatching { runtime.storageController.clearData(StorageController.ClearFlags.PERMISSIONS) }
        sp.edit().putBoolean("gecko_perms_reset_1", true).apply()
    }
}
