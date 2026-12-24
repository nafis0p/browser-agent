package app.browseragent.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** An app that can open a link. installed is false for an intent: link whose app is missing. */
class AppTarget(
    val label: String,
    val intent: Intent,
    val fallbackUrl: String?,
    val installed: Boolean = true,
)

/**
 * Opening links in other apps. Three cases:
 *  - links that belong to an app by design (intent: links, market: links, whatsapp: and so on) always
 *    open the app, after a question when Ask before opening in app is on (tel:, mailto: and the like
 *    open at once);
 *  - web links that an installed app handles (a video link, a social post) do the same when Open
 *    links in apps is on and the user tapped a link;
 *  - the menu entry Open in app opens the page that is shown in its app, whenever one exists.
 * The settings are read from the same file as the settings screen writes (ask_before_app,
 * open_web_in_apps).
 */
object AppLinkHub {
    /** The question shown to the user: open this link in the app? */
    class Request(
        val tab: BrowserTab,
        val label: String,
        val intent: Intent,
        val url: String,
        val fallback: String?,
        val web: Boolean,
    )

    var request by mutableStateOf<Request?>(null)
        private set

    private var appContext: Context? = null

    // A web address the user chose to keep in the browser: it is let through once.
    private var bypass: String? = null

    private var cacheUrl = ""
    private var cacheTarget: AppTarget? = null

    // Addresses that are never apps.
    private val notApp = setOf(
        "about", "content", "file", "data", "blob", "javascript", "moz-extension", "resource",
        "view-source", "ws", "wss", "ftp", "jar", "chrome", "moz-icon", "wyciwyg", "moz-safe-about",
        "gecko",
    )

    // Phone, mail and map links open their app at once.
    private val quiet = setOf("tel", "mailto", "sms", "smsto", "geo", "sip")

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    private fun prefs() = appContext?.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    private fun askFirst(): Boolean = prefs()?.getBoolean("ask_before_app", true) ?: true

    /** Called for every load of a tab. Returns true when the load is handled here (the page must not load). */
    fun intercept(tab: BrowserTab, uri: String, userGesture: Boolean, isRedirect: Boolean, direct: Boolean): Boolean {
        val ctx = appContext ?: return false
        if (uri == bypass) {
            bypass = null
            return false
        }
        val scheme = uri.substringBefore(':', "").lowercase()
        if (scheme.isEmpty()) return false

        // The site the link comes from may have its own choice (Site panel > App redirects).
        val sourceSite = SitePermissions.siteOf(tab.url).ifBlank { SitePermissions.siteOf(uri) }
        val siteMode = tab.siteSettings.appRedirect(sourceSite)

        if (scheme == "http" || scheme == "https") {
            // Typed addresses, private tabs and moves inside the same site stay in the browser.
            if (direct || tab.isPrivate) return false
            if (siteMode == "stop") return false
            if (siteMode.isEmpty() && prefs()?.getBoolean("open_web_in_apps", false) != true) return false
            if (!userGesture && !isRedirect) return false
            if (SitePermissions.siteOf(uri) == SitePermissions.siteOf(tab.url)) return false
            val target = webTarget(ctx, uri) ?: return false
            launch(tab, target, uri, web = true, noQuestion = siteMode == "open", forceQuestion = siteMode == "ask")
            return true
        }

        if (scheme in notApp) return false
        val target = externalTarget(ctx, uri) ?: return false
        if (!target.installed) {
            val fb = target.fallbackUrl
            if (fb != null) {
                tab.load(fb)
            } else {
                Toast.makeText(ctx, "The app for this link is not installed", Toast.LENGTH_SHORT).show()
            }
            return true
        }
        if (siteMode == "stop") {
            val fb = target.fallbackUrl
            if (fb != null) {
                tab.load(fb)
            } else {
                Toast.makeText(ctx, "App redirect stopped for this site", Toast.LENGTH_SHORT).show()
            }
            return true
        }
        launch(
            tab,
            target,
            uri,
            web = false,
            noQuestion = siteMode == "open" || (siteMode.isEmpty() && scheme in quiet),
            forceQuestion = siteMode == "ask",
        )
        return true
    }

    private fun launch(
        tab: BrowserTab,
        t: AppTarget,
        uri: String,
        web: Boolean,
        noQuestion: Boolean,
        forceQuestion: Boolean = false,
    ) {
        if (!forceQuestion && (noQuestion || !askFirst())) {
            start(t.intent)
            return
        }
        request = Request(tab, t.label, t.intent, uri, t.fallbackUrl, web)
    }

    private fun start(intent: Intent) {
        val ctx = appContext ?: return
        val i = Intent(intent)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(ctx, "Could not open the app", Toast.LENGTH_SHORT).show()
        }
    }

    /** The user's answer to the question: open it in the app, or stay in the browser. */
    fun answer(open: Boolean) {
        val r = request ?: return
        request = null
        if (open) {
            start(r.intent)
        } else if (r.web) {
            bypass = r.url
            r.tab.load(r.url)
        } else if (r.fallback != null) {
            r.tab.load(r.fallback)
        }
    }

    /** The app that can open this page, or null (used by the menu: Open in app). */
    fun targetFor(url: String): AppTarget? {
        val ctx = appContext ?: return null
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return null
        if (url == cacheUrl) return cacheTarget
        val t = try {
            webTarget(ctx, url)
        } catch (e: Exception) {
            null
        }
        cacheUrl = url
        cacheTarget = t
        return t
    }

    /** The menu entry: open at once, without a question (the user asked for it). */
    fun openNow(t: AppTarget) {
        start(t.intent)
    }

    private fun labelOf(ctx: Context, ri: android.content.pm.ResolveInfo): String {
        // When several apps could open it, Android answers with its own chooser: no name then.
        if (ri.activityInfo.packageName == "android") return ""
        return ri.loadLabel(ctx.packageManager).toString()
    }

    private fun externalTarget(ctx: Context, uri: String): AppTarget? {
        val pm = ctx.packageManager
        val scheme = uri.substringBefore(':', "").lowercase()
        if (scheme == "intent") {
            val intent = try {
                Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
            } catch (e: Exception) {
                return null
            }
            val fallback = intent.getStringExtra("browser_fallback_url")
            // A page must not pick the exact component or run a hidden second intent.
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            intent.component = null
            intent.selector = null
            val ri = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            return if (ri != null && ri.activityInfo.packageName != ctx.packageName) {
                AppTarget(labelOf(ctx, ri), intent, fallback)
            } else {
                AppTarget("", intent, fallback, installed = false)
            }
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
        val ri = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) ?: return null
        if (ri.activityInfo.packageName == ctx.packageName) return null
        return AppTarget(labelOf(ctx, ri), intent, null)
    }

    /**
     * An installed app (not a browser) that handles this web address. Browsers are the apps that
     * also handle an address nobody owns, so they are left out.
     */
    private fun webTarget(ctx: Context, url: String): AppTarget? {
        val pm = ctx.packageManager
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        val handlers = pm.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY)
        if (handlers.isEmpty()) return null
        val generic = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE)
        val browsers = pm.queryIntentActivities(generic, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()
        val app = handlers.firstOrNull {
            it.activityInfo.packageName != ctx.packageName && it.activityInfo.packageName !in browsers
        } ?: return null
        return AppTarget(labelOf(ctx, app), Intent(view).setPackage(app.activityInfo.packageName), null)
    }
}
