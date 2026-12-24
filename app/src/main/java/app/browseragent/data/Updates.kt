package app.browseragent.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** The newest GitHub release of Browser Agent. */
data class ReleaseInfo(
    val tag: String,
    val pageUrl: String,
    val apkUrl: String?,
)

/** Shared GitHub release lookup for the About page and the startup update notification. */
internal object Updates {
    private const val REPO = "nafis0p/browser-agent"
    private const val RELEASES_URL = "https://github.com/$REPO/releases/latest"
    private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    /** The installed version name and build code. */
    fun appVersion(ctx: Context): Pair<String, Long> {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.packageManager.getPackageInfo(
                    ctx.packageName,
                    PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            }
            val name = info.versionName?.trim()?.takeIf { it.isNotEmpty() } ?: "unknown"
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            name to code
        } catch (e: Exception) {
            "unknown" to 0L
        }
    }

    private fun versionParts(version: String): List<Int>? {
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
        val m = Regex("^(\\d+(?:\\.\\d+)*)").find(cleaned) ?: return null
        return m.groupValues[1].split('.').mapNotNull { it.toIntOrNull() }.ifEmpty { null }
    }

    /** True if latest is newer, false if the same/older, null if either is not a numeric version. */
    fun isNewerVersion(latest: String, installed: String): Boolean? {
        val a = versionParts(latest) ?: return null
        val b = versionParts(installed) ?: return null
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** A tag with a leading v, for showing in a notification ("v2.6.0"). */
    fun versionLabel(tag: String): String {
        val t = tag.trim()
        return when {
            t.isEmpty() -> "a new version"
            t.startsWith("v", ignoreCase = true) -> "v" + t.drop(1)
            else -> "v$t"
        }
    }

    /** Blocking network call: fetch the latest published release from GitHub. */
    fun fetchLatestRelease(): ReleaseInfo? {
        return try {
            val request = Request.Builder()
                .url(API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "BrowserAgent-Android")
                .build()
            http.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val o = Json.parseToJsonElement(body).jsonObject
                val tag = (o["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (tag.isEmpty()) return null
                val page = (o["html_url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                    .ifBlank { RELEASES_URL }
                val assets = o["assets"] as? JsonArray
                val apkUrl = assets?.asSequence()
                    ?.mapNotNull { it as? JsonObject }
                    ?.firstOrNull { asset ->
                        val name = (asset["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        name.endsWith(".apk", ignoreCase = true)
                    }
                    ?.let { (it["browser_download_url"] as? JsonPrimitive)?.contentOrNull?.trim() }
                    ?.takeIf { it.isNotEmpty() }
                ReleaseInfo(tag.ifBlank { "latest" }, page, apkUrl)
            }
        } catch (e: Exception) {
            null
        }
    }
}
