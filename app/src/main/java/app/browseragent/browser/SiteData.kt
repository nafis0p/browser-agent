package app.browseragent.browser

import android.content.Context
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.StorageController

/**
 * Cookies and stored data of sites, Firefox's own memory of what a site may do, and the settings of
 * the Firefox engine that the user can choose (cookie policy, https-only mode, privacy signal,
 * fingerprinting protection, text size).
 */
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

    private val dataFlags: Long
        get() = StorageController.ClearFlags.COOKIES or
            StorageController.ClearFlags.DOM_STORAGES or
            StorageController.ClearFlags.ALL_CACHES or
            StorageController.ClearFlags.AUTH_SESSIONS

    /** Removes the cookies, stored data, caches and logins sessions of the site. */
    fun clearCookiesAndData(host: String, onDone: (Boolean) -> Unit) {
        try {
            runtime.storageController.clearDataFromBaseDomain(baseDomain(host), dataFlags)
                .accept({ onDone(true) }, { onDone(false) })
        } catch (e: Exception) {
            onDone(false)
        }
    }

    /** Removes the cookies, stored data and caches of every site. */
    fun clearEverything(onDone: (Boolean) -> Unit) {
        try {
            runtime.storageController.clearData(dataFlags)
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

    /** Puts the settings of the user into the Firefox engine. Called at the start and after every change. */
    fun applySettings(context: Context) {
        val sp = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val settings = runtime.settings

        runCatching {
            val behavior = when (sp.getString("cookie_mode", "all")) {
                "third" -> ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY
                "none" -> ContentBlocking.CookieBehavior.ACCEPT_NONE
                else -> ContentBlocking.CookieBehavior.ACCEPT_ALL
            }
            settings.contentBlocking.setCookieBehavior(behavior)
        }
        runCatching {
            val level = when (sp.getString("https_mode", "off")) {
                "always" -> GeckoRuntimeSettings.HTTPS_ONLY
                "private" -> GeckoRuntimeSettings.HTTPS_ONLY_PRIVATE
                else -> GeckoRuntimeSettings.ALLOW_ALL
            }
            settings.setAllowInsecureConnections(level)
        }
        runCatching { settings.setGlobalPrivacyControl(sp.getBoolean("gpc", false)) }
        runCatching { settings.setFingerprintingProtection(sp.getBoolean("resist_fp", false)) }
        runCatching {
            settings.setAutomaticFontSizeAdjustment(false)
            settings.setFontSizeFactor(sp.getInt("text_size", 100) / 100f)
        }
    }
}
