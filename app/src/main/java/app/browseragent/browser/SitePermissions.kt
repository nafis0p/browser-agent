package app.browseragent.browser

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf

/**
 * What the user decided for each site: location, camera, microphone and notifications. A value is
 * allow or block; no value means ask. The decisions are kept on the phone and can be changed in the
 * site panel (the shield in the address bar) or in Settings > Permissions.
 */
class SitePermissions private constructor(context: Context) {
    private val sp = context.getSharedPreferences("site_permissions", Context.MODE_PRIVATE)
    private val map = mutableStateMapOf<String, String>()

    init {
        for ((k, v) in sp.all) {
            if (v is String) map[k] = v
        }
    }

    /** allow, block, or an empty text (ask). */
    fun get(site: String, kind: String): String = map[site + "|" + kind] ?: ""

    fun set(site: String, kind: String, value: String) {
        val key = site + "|" + kind
        if (value.isEmpty()) {
            map.remove(key)
            sp.edit().remove(key).apply()
        } else {
            map[key] = value
            sp.edit().putString(key, value).apply()
        }
    }

    /** Every decision for the site is forgotten, so the site asks again. */
    fun reset(site: String) {
        for (kind in KINDS) set(site, kind, "")
    }

    /** Every site that has at least one decision, alphabetically. */
    fun sites(): List<String> =
        map.keys.map { it.substringBefore('|') }.distinct().sorted()

    /** Forgets every decision, so every site asks again. */
    fun resetAll() {
        for (site in sites()) reset(site)
    }

    companion object {
        val KINDS = listOf("location", "camera", "microphone", "notifications")

        @Volatile
        private var instance: SitePermissions? = null

        fun get(context: Context): SitePermissions =
            instance ?: synchronized(this) {
                instance ?: SitePermissions(context.applicationContext).also { instance = it }
            }

        /** The site of an address: its host without www. */
        fun siteOf(url: String?): String {
            val u = url ?: return ""
            return u.substringAfter("://", u).substringBefore('/').substringBefore('?').substringBefore(':').lowercase().removePrefix("www.")
        }
    }
}
