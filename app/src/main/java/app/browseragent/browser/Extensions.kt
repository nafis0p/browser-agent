package app.browseragent.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.Image
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** An installed add-on, as the screens show it. */
class ExtItem(
    val ext: WebExtension,
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val enabled: Boolean,
    val optionsUrl: String?,
    val homepageUrl: String?,
    val amoUrl: String?,
    val creator: String,
    val permissions: List<String>,
    val origins: List<String>,
    val allowedInPrivate: Boolean,
    val blocklisted: Boolean,
    val icon: Image?,
    /** True for a plugin made by Browser Agent (shown with an Official badge). */
    val official: Boolean,
)

/** A question to the user: this add-on wants to be installed, updated or given more access. */
class ExtPrompt(
    val title: String,
    val icon: Image?,
    /** True for a plugin made by Browser Agent (shown with an Official badge). */
    val official: Boolean,
    val permissions: List<String>,
    val origins: List<String>,
    val allowLabel: String,
    val answer: (Boolean) -> Unit,
)

/** The page of an add-on's toolbar button (for example the uBlock Origin panel) while it is open. */
class PopupInfo(val extensionId: String, val name: String, val icon: Image?, val session: GeckoSession)

/**
 * The add-ons (extensions) of the browser: install from the Mozilla add-on site, turn on and off,
 * remove, update, and use their toolbar button. Firefox on Android runs them, so ad blockers such
 * as uBlock Origin work. Each add-on has its own "Allow in private tabs" choice (off by default),
 * so the user decides whether it also runs in private tabs.
 *
 * Each toolbar button has this tab's own state, such as the number uBlock Origin shows for what it
 * blocked on the page, and a title that the add-on may change while it works. That is why the
 * actions of a button are kept per tab and not only once for the browser.
 *
 * It also holds the site tools that need the Firefox runtime: clearing the data of a site and
 * showing web notifications.
 */
class Extensions(private val runtime: GeckoRuntime, context: Context) {
    private val controller: WebExtensionController get() = runtime.webExtensionController
    private val main = Handler(Looper.getMainLooper())
    private var notifications: WebNotifications? = null
    private val appContext = context.applicationContext
    private val sp = appContext.getSharedPreferences("extension_settings", Context.MODE_PRIVATE)

    /** Whether each add-on may run in private tabs. Kept here so the switch updates at once. */
    private val privateAllowed = mutableStateMapOf<String, Boolean>()

    init {
        for ((k, v) in sp.all) {
            if (v is Boolean && k.startsWith("private|")) privateAllowed[k.removePrefix("private|")] = v
        }
    }

    /** Cookies and stored data of a site, and Firefox's memory of permissions. */
    val siteData = SiteData(runtime)

    /** The add-ons the user installed (the app's own helper add-on is not listed). */
    val installed = mutableStateListOf<ExtItem>()

    /** The default toolbar button of each add-on, by add-on id. */
    val actions = mutableStateMapOf<String, WebExtension.Action>()

    /** This tab's version of a toolbar button (badge, title, icon), by tab id and add-on id. */
    private val tabActions = mutableStateMapOf<String, WebExtension.Action>()

    /** The tabs whose sessions get the add-on button delegates. Set by the browser. */
    internal var openTabs: (() -> List<BrowserTab>)? = null

    /** Set while Firefox waits for the user to allow an installation or an update. */
    var prompt by mutableStateOf<ExtPrompt?>(null)
        private set

    /** What the app is doing with an add-on right now ("Adding...", "Updating..."). */
    var busy by mutableStateOf<String?>(null)
        private set

    /** Set while the panel of an add-on's button is shown. */
    var popup by mutableStateOf<PopupInfo?>(null)
        private set

    /** Set by the browser: opens a tab created by an extension and returns its fresh session. */
    internal var newExtensionTab: ((cookieStoreId: String?, active: Boolean) -> GeckoSession?)? = null

    /** Set by the browser: opens an add-on's own settings (options) page in a tab. */
    internal var openOptionsPage: ((WebExtension) -> Unit)? = null

    /** True when the user allowed this add-on to run in private tabs. */
    fun allowsInPrivate(id: String): Boolean = privateAllowed[id] == true

    /**
     * The add-on's settings page, from its metadata or from the cached list (some callbacks carry
     * an extension object whose metadata is not filled in yet).
     */
    fun optionsPageUrl(ext: WebExtension): String? =
        ext.metaData?.optionsPageUrl?.takeIf { it.isNotBlank() }
            ?: installed.firstOrNull { it.id == ext.id }?.optionsUrl?.takeIf { it.isNotBlank() }

    /** Turns "Allow in private tabs" on or off for one add-on and saves the choice. */
    fun setAllowedInPrivate(item: ExtItem, allow: Boolean) {
        if (allowsInPrivate(item.id) == allow) return
        saveAllowedPrivate(item.id, allow)
        controller.setAllowedInPrivateBrowsing(item.ext, allow).accept(
            { refresh() },
            {
                // The engine refused it: keep the switch in step with what is really on.
                saveAllowedPrivate(item.id, !allow)
                refresh()
            },
        )
    }

    private fun saveAllowedPrivate(id: String, allow: Boolean) {
        if (allow) privateAllowed[id] = true else privateAllowed.remove(id)
        val e = sp.edit()
        if (allow) e.putBoolean("private|" + id, true) else e.remove("private|" + id)
        e.apply()
    }

    private fun key(tabId: Int, id: String): String = tabId.toString() + ":" + id

    /**
     * The button of an add-on on one tab. A tab's action may only carry the fields that tab
     * changed (say the blocked count), so the parts it left out come from the add-on's default
     * button.
     */
    fun actionFor(tabId: Int, id: String): WebExtension.Action? {
        val tab = tabActions[key(tabId, id)]
        val default = actions[id]
        if (tab == null) return default
        if (default == null || tab === default) return tab
        return runCatching { tab.withDefault(default) }.getOrDefault(tab)
    }

    private fun promptFor(
        extension: WebExtension,
        permissions: Array<String>,
        origins: Array<String>,
        title: String,
        allowLabel: String,
        answer: (Boolean) -> Unit,
    ): ExtPrompt {
        val p = ExtPrompt(
            title = title,
            icon = extension.metaData?.icon,
            official = OfficialPlugins.isOfficial(extension.id),
            permissions = permissions.toList(),
            origins = origins.toList(),
            allowLabel = allowLabel,
            answer = answer,
        )
        prompt = p
        return p
    }

    private fun nameOf(extension: WebExtension): String =
        extension.metaData?.name?.takeIf { it.isNotBlank() } ?: extension.id

    private val promptDelegate = object : WebExtensionController.PromptDelegate {
        override fun onInstallPromptRequest(
            extension: WebExtension,
            permissions: Array<String>,
            origins: Array<String>,
            dataCollectionPermissions: Array<String>,
        ): GeckoResult<WebExtension.PermissionPromptResponse>? {
            val result = GeckoResult<WebExtension.PermissionPromptResponse>()
            promptFor(extension, permissions, origins, "Add " + nameOf(extension) + "?", "Add") { allow ->
                result.complete(WebExtension.PermissionPromptResponse(allow, allow, allow))
            }
            return result
        }

        override fun onUpdatePrompt(
            extension: WebExtension,
            newPermissions: Array<String>,
            newOrigins: Array<String>,
            newDataCollectionPermissions: Array<String>,
        ): GeckoResult<AllowOrDeny>? {
            val result = GeckoResult<AllowOrDeny>()
            promptFor(extension, newPermissions, newOrigins, "Update " + nameOf(extension) + "?", "Update") { allow ->
                result.complete(if (allow) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
            }
            return result
        }

        override fun onOptionalPrompt(
            extension: WebExtension,
            permissions: Array<String>,
            origins: Array<String>,
            dataCollectionPermissions: Array<String>,
        ): GeckoResult<AllowOrDeny>? {
            val result = GeckoResult<AllowOrDeny>()
            promptFor(
                extension,
                permissions,
                origins,
                "Allow " + nameOf(extension) + " more access?",
                "Allow",
            ) { allow ->
                result.complete(if (allow) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
            }
            return result
        }
    }

    // Extensions use tabs.create (for example to open their dashboard) and runtime.openOptionsPage
    // (the gear button in their panel). Both open the requested page directly in a browser tab.
    private val tabDelegate = object : WebExtension.TabDelegate {
        override fun onNewTab(
            source: WebExtension,
            createDetails: WebExtension.CreateTabDetails,
        ): GeckoResult<GeckoSession>? {
            if (popup?.extensionId == source.id) closePopup()
            val session = newExtensionTab?.invoke(createDetails.cookieStoreId, createDetails.active != false)
                ?: return GeckoResult.fromValue<GeckoSession>(null)
            return GeckoResult.fromValue(session)
        }

        override fun onOpenOptionsPage(source: WebExtension) {
            if (popup?.extensionId == source.id) closePopup()
            openOptionsPage?.invoke(source)
        }
    }

    private val actionDelegate = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            if (session == null) actions[extension.id] = action
        }

        override fun onPageAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            if (session == null) actions[extension.id] = action
        }

        override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? =
            showPopup(extension)

        override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? =
            showPopup(extension)
    }

    // Firefox tells us when an add-on is ready, installed, removed or switched on and off. The
    // pages are kept in step with it (for example the options page exists only once it is ready).
    private val addonDelegate = object : WebExtensionController.AddonManagerDelegate {
        override fun onReady(extension: WebExtension) { refresh() }
        override fun onInstalled(extension: WebExtension) { refresh() }
        override fun onUninstalled(extension: WebExtension) { refresh() }
        override fun onEnabled(extension: WebExtension) { refresh() }
        override fun onDisabled(extension: WebExtension) { refresh() }
        override fun onOptionalPermissionsChanged(extension: WebExtension) { refresh() }
    }

    init {
        controller.setPromptDelegate(promptDelegate)
        controller.setAddonManagerDelegate(addonDelegate)
    }

    /**
     * Called once by the screen: website notifications become Android notifications, and the
     * answers Firefox kept from earlier versions are forgotten once (the app keeps its own).
     */
    fun enableWebNotifications(context: Context) {
        if (notifications != null) return
        val n = WebNotifications(context.applicationContext)
        notifications = n
        runtime.setWebNotificationDelegate(n)
        siteData.forgetAllFirefoxPermissionsOnce(context.applicationContext)
    }

    /** The add-on wants to show its panel: Firefox gets a session to load it in. */
    private fun showPopup(extension: WebExtension): GeckoResult<GeckoSession> {
        closePopup()
        val session = GeckoSession()
        // A panel that closes itself (window.close) or crashes must not leave a dead panel on screen.
        session.setContentDelegate(
            object : GeckoSession.ContentDelegate {
                override fun onCloseRequest(s: GeckoSession) { closePopupFor(s) }
                override fun onCrash(s: GeckoSession) { closePopupFor(s) }
                override fun onKill(s: GeckoSession) { closePopupFor(s) }
            },
        )
        // A panel may open its settings page (or another page) with window.open or a target=_blank
        // link. Without this delegate that request has nowhere to go and the button seems dead.
        session.setNavigationDelegate(
            object : GeckoSession.NavigationDelegate {
                override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                    if (popup?.session === s) closePopup()
                    val next = newExtensionTab?.invoke(null, true)
                        ?: return GeckoResult.fromValue<GeckoSession>(null)
                    return GeckoResult.fromValue(next)
                }
            },
        )
        // Set it before opening so a very fast page cannot close itself before it is tracked.
        popup = PopupInfo(extension.id, nameOf(extension), extension.metaData?.icon, session)
        session.open(runtime)
        return GeckoResult.fromValue(session)
    }

    /** Presses the toolbar button of an add-on on a tab. False when it has no button there. */
    fun openAction(tabId: Int, id: String): Boolean {
        val a = actionFor(tabId, id) ?: return false
        if (a.enabled == false) return false
        return runCatching {
            a.click()
            true
        }.getOrDefault(false)
    }

    /** Hides the panel. The session is closed a moment later, after the screen let go of it. */
    fun closePopup() {
        val p = popup ?: return
        popup = null
        main.postDelayed({ runCatching { p.session.close() } }, 400)
    }

    /** Closes the panel that asked to close (or crashed), without touching a newer panel. */
    private fun closePopupFor(session: GeckoSession) {
        if (popup?.session === session) closePopup() else runCatching { session.close() }
    }

    /** The user's answer to the installation, update or access question. */
    fun answerPrompt(allow: Boolean) {
        val p = prompt ?: return
        prompt = null
        runCatching { p.answer(allow) }
    }

    private fun toItem(e: WebExtension): ExtItem {
        val m = e.metaData
        val permissions = m?.requiredPermissions?.toList().orEmpty() +
            m?.grantedOptionalPermissions?.toList().orEmpty()
        val origins = m?.requiredOrigins?.toList().orEmpty() +
            m?.grantedOptionalOrigins?.toList().orEmpty()
        return ExtItem(
            ext = e,
            id = e.id,
            name = nameOf(e),
            description = m?.description.orEmpty(),
            version = m?.version.orEmpty(),
            enabled = m?.enabled ?: true,
            optionsUrl = m?.optionsPageUrl,
            homepageUrl = m?.homepageUrl,
            amoUrl = m?.amoListingUrl,
            creator = m?.creatorName.orEmpty(),
            permissions = permissions.distinct(),
            origins = origins.distinct(),
            allowedInPrivate = allowsInPrivate(e.id),
            blocklisted = m?.blocklistState == WebExtension.BlocklistStateFlags.BLOCKED ||
                m?.blocklistState == WebExtension.BlocklistStateFlags.SOFTBLOCKED,
            icon = m?.icon,
            official = OfficialPlugins.isOfficial(e.id),
        )
    }

    /** Reads the list of installed add-ons again and updates their buttons in the open tabs. */
    fun refresh() {
        controller.list().accept(
            { list ->
                // Official plugins are bundled built-in extensions, shown once the user adds them.
                val exts = (list ?: emptyList()).filter {
                    !it.isBuiltIn || OfficialPlugins.isOfficial(it.id)
                }
                for (e in exts) {
                    e.setActionDelegate(actionDelegate)
                    e.setTabDelegate(tabDelegate)
                    val allowPrivate = allowsInPrivate(e.id)
                    if ((e.metaData?.allowedInPrivateBrowsing ?: false) != allowPrivate) {
                        runCatching { controller.setAllowedInPrivateBrowsing(e, allowPrivate) }
                    }
                }
                val items = exts.map { toItem(it) }
                installed.clear()
                installed.addAll(items)
                val ids = items.map { it.id }.toSet()
                for (id in actions.keys.filter { it !in ids }) actions.remove(id)
                for (k in tabActions.keys.filter { it.substringAfter(':') !in ids }) tabActions.remove(k)
                openTabs?.invoke()?.forEach { watchTab(it.id, it.session) }
            },
            { },
        )
    }

    /** Lets the add-ons put this tab's badge, title and icon on their buttons. */
    internal fun watch(tab: BrowserTab) {
        watchTab(tab.id, tab.session)
    }

    /** The tab is gone: its buttons' state goes with it. */
    internal fun forget(tabId: Int) {
        val prefix = tabId.toString() + ":"
        for (k in tabActions.keys.filter { it.startsWith(prefix) }) tabActions.remove(k)
    }

    private fun watchTab(tabId: Int, session: GeckoSession) {
        for (item in installed) {
            val delegate = object : WebExtension.ActionDelegate {
                override fun onBrowserAction(
                    extension: WebExtension,
                    s: GeckoSession?,
                    action: WebExtension.Action,
                ) {
                    tabActions[key(tabId, extension.id)] = action
                }

                override fun onPageAction(
                    extension: WebExtension,
                    s: GeckoSession?,
                    action: WebExtension.Action,
                ) {
                    tabActions[key(tabId, extension.id)] = action
                }

                override fun onTogglePopup(
                    extension: WebExtension,
                    action: WebExtension.Action,
                ): GeckoResult<GeckoSession>? = showPopup(extension)

                override fun onOpenPopup(
                    extension: WebExtension,
                    action: WebExtension.Action,
                ): GeckoResult<GeckoSession>? = showPopup(extension)
            }
            runCatching { session.webExtensionController.setActionDelegate(item.ext, delegate) }
        }
    }

    /**
     * Adds one of the official Browser Agent plugins. It ships inside the app as a built-in
     * extension, so this works offline and needs no Mozilla signature; nothing is installed until
     * the user taps Download. onDone gets null on success, or a short reason.
     */
    fun installOfficial(plugin: OfficialPlugin, onDone: (String?) -> Unit) {
        if (isInstalled(plugin.id)) {
            onDone(null)
            return
        }
        if (busy != null) {
            onDone("Wait for the other add-on to finish")
            return
        }
        busy = "Downloading " + plugin.name + "\u2026"
        val location = "resource://android/assets/official/" + plugin.asset + "/"
        controller.ensureBuiltIn(location, plugin.id).accept(
            { _ ->
                busy = null
                refresh()
                onDone(null)
            },
            { err ->
                busy = null
                onDone(err?.message ?: "Could not install it")
            },
        )
    }

    /** Installs the add-on file at the address. onDone gets null on success, or a short reason. */
    fun install(xpiUrl: String, label: String, onDone: (String?) -> Unit) {
        if (busy != null) {
            onDone("Wait for the other add-on to finish")
            return
        }
        busy = "Adding " + label + "\u2026"
        controller.install(xpiUrl).accept(
            { _ ->
                busy = null
                refresh()
                onDone(null)
            },
            { err ->
                busy = null
                onDone(err?.message ?: "Could not install it")
            },
        )
    }

    /** Asks the add-on's own update address for a newer version. onDone gets a message. */
    fun update(item: ExtItem, onDone: (String) -> Unit) {
        if (busy != null) {
            onDone("Wait for the other add-on to finish")
            return
        }
        busy = "Updating " + item.name + "\u2026"
        controller.update(item.ext).accept(
            { updated ->
                busy = null
                refresh()
                onDone(if (updated == null) item.name + " is up to date" else item.name + " updated")
            },
            { err ->
                busy = null
                onDone("Could not update it: " + (err?.message ?: "unknown error"))
            },
        )
    }

    fun setEnabled(item: ExtItem, on: Boolean) {
        val source = WebExtensionController.EnableSource.USER
        val r = if (on) controller.enable(item.ext, source) else controller.disable(item.ext, source)
        r.accept({ refresh() }, { refresh() })
    }

    fun uninstall(item: ExtItem) {
        controller.uninstall(item.ext).accept({ refresh() }, { refresh() })
    }

    /** True when an add-on with this id is installed. */
    fun isInstalled(guid: String): Boolean = guid.isNotBlank() && installed.any { it.id == guid }
}
