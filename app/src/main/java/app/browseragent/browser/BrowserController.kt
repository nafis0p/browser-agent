package app.browseragent.browser

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import app.browseragent.data.SavedGroup
import app.browseragent.data.SavedTab
import app.browseragent.data.SavedTabs
import app.browseragent.data.TabStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.OrientationController
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import java.io.InputStream
import java.net.URLEncoder

private const val TAG = "BrowserController"
private const val EXT_LOCATION = "resource://android/assets/agent/"
private const val EXT_ID = "agent@browseragent.app"
private const val MAX_TABS = 12

// At most this many tabs keep a running Firefox session; the longest unused ones go to sleep.
private const val MAX_AWAKE_TABS = 5

// Pull to refresh needs a long pull, so a quick scroll can never reload the page by accident.
private const val REFRESH_PULL_DP = 240

// Side of the small square picture kept for each tab (pixels).
private const val THUMB_SIDE = 300

// The selected text put into a web search (the address would otherwise be too long).
private const val MAX_SEARCH_SELECTION = 1000

// How long the cover may stay at most over the view when the shown tab changes (ms), and how long
// after the first frame of the new page it is kept to let the surface show that frame.
private const val SWITCH_COVER_MS = 800L
private const val PAINT_SETTLE_MS = 60L

// What the AI is told when it tries to work in a private tab while that is switched off.
private const val PRIVATE_NOTE =
    "ERROR: the AI is turned off in private tabs. Ask the user to enable AI in private tabs " +
        "in Settings > AI settings > Behaviour & privacy, or switch to a normal tab.\n"

private const val AGENT_TAB_GONE =
    "ERROR: the tab the AI worked in was closed. Use open_tab to open another tab.\n"

/** What the user long-pressed on a page: a link, an image, or both (an image inside a link). */
class ContextInfo(val linkUri: String?, val imageUri: String?, val label: String)

/** What the preview page is showing. */
enum class PreviewKind { LINK, IMAGE, SEARCH }

/** An open preview page: a link, an image, or a web search for selected text. */
data class PreviewRequest(
    val id: Long,
    val kind: PreviewKind,
    val url: String,
    val label: String = "",
    val query: String = "",
    val inPrivate: Boolean = false,
)

/** An action requested from outside the Compose UI, such as a tap on a home screen widget. */
enum class BrowserUiAction {
    FOCUS_ADDRESS, OPEN_AI, OPEN_TABS, NEW_TAB, NEW_PRIVATE_TAB, OPEN_BOOKMARKS,
}

/** [text] carries an optional AI starter prompt chosen on the Ask AI widget. */
data class BrowserUiRequest(val id: Long, val action: BrowserUiAction, val text: String = "")

/** A tab that was closed, kept so the user can undo it. An empty url means the start page. */
class ClosedTab(
    val url: String,
    val title: String,
    val index: Int,
    val isPrivate: Boolean,
    val groupId: Int = -1,
)

/**
 * Manages the browser tabs. One GeckoView shows the current tab; every tab has its own session.
 * The properties and functions below act on the current tab, so the rest of the app can treat
 * the controller like a single browser. The open tabs are remembered between app starts, except
 * the private ones.
 *
 * Tabs that are not shown go to sleep after a while (their Firefox session is closed to free
 * memory) and wake up when they are shown. Private tabs never sleep.
 *
 * Normal tabs and private tabs live in separate windows: each window has its own list of tabs,
 * its own shown tab and its own count. The private window only exists while it has tabs; closing
 * its last tab goes back to the normal window.
 *
 * While the AI works it is pinned to one tab of the window it started in (normal, or private when
 * the user allowed the AI in private tabs). If the user leaves that tab, the AI waits for the
 * user. The AI never reads or acts in a private tab unless "AI in private tabs" is on.
 */
class BrowserController(context: Context) {
    private val appContext: Context = context.applicationContext
    private val hostActivity: Activity? = context as? Activity

    /** The Firefox surface. It sits inside the container below. */
    val webView: GeckoView = GeckoView(context)

    /** What the UI hosts: the Firefox view wrapped in a pull-to-refresh layout. */
    val container: SwipeRefreshLayout = SwipeRefreshLayout(context).apply {
        addView(
            webView,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    /** Files the websites send as downloads. */
    val downloads = Downloads(context)

    private val runtime: GeckoRuntime = sharedRuntime(context)

    /** Fetches preview pages and images with the session's cookies (see PreviewNetwork.kt). */
    internal val previewExecutor: GeckoWebExecutor by lazy { GeckoWebExecutor(runtime) }

    private val tabStore = TabStore(context)

    // Chrome-like tab groups: tabs point at a group with BrowserTab.groupId.
    private val groups = mutableStateMapOf<Int, TabGroup>()
    private var nextGroupId = 1

    /** Every tab group that still has tabs, in the order the groups were made. */
    val tabGroups: List<TabGroup>
        get() = groups.values.sortedBy { it.id }

    /** The group of a tab, or null when the tab is in no group. */
    fun groupOf(tab: BrowserTab): TabGroup? = groups[tab.groupId]

    /** Add-ons (extensions) such as an ad blocker. */
    val extensions = Extensions(runtime, appContext)

    /** Choices that apply to one site only (app redirects, blocking cookies). */
    val siteSettings = SiteSettings(appContext)

    /** Called when the page asks to lock the screen orientation (or unlock it). Set by MainActivity. */
    var onOrientationLock: ((Int) -> Unit)? = null
    var onOrientationUnlock: (() -> Unit)? = null

    /** True while the setting "AI in private tabs" is on. Set by MainActivity. */
    var aiPrivateAllowed: () -> Boolean = { false }

    /** Whether a tab may show the Ask AI button on videos. Set by MainActivity. */
    var askAiAllowed: (BrowserTab) -> Boolean = { true }

    /** Whether the Ask AI button on videos keeps the place it was dragged to. Set by MainActivity. */
    var askAiRememberPosition: () -> Boolean = { true }

    /** Called with true while any private tab is open, and false when the last one closes. */
    var onPrivateTabsChanged: ((Boolean) -> Unit)? = null
    private var privateTabsOpen = false

    /** True while the "Play media in the background" setting is on. Set by MainActivity. */
    var backgroundPlaybackAllowed: () -> Boolean = { true }

    /** Called when a tab starts, pauses or stops playing media (or its media title changes). */
    var onMediaStateChanged: (() -> Unit)? = null

    /** Asks the activity to enter Android's picture-in-picture window with this video shape. */
    var onEnterPictureInPicture: ((Int, Int) -> Boolean)? = null

    /** True while the activity is in the picture-in-picture window (only the page is shown). */
    var pipActive by mutableStateOf(false)
        private set

    // The normal tabs and the private tabs are two separate windows, each with its own list.
    private val normalTabs = mutableStateListOf<BrowserTab>()
    private val privateTabs = mutableStateListOf<BrowserTab>()

    /** True while the private window is on screen; false for the normal window. */
    var privateWindow by mutableStateOf(false)
        private set

    /** The tabs of the window that is on screen (the normal tabs, or the private tabs). */
    val tabs: List<BrowserTab>
        get() = if (privateWindow) privateTabs else normalTabs

    /**
     * True for a moment after the shown tab changed (or was reloaded), until its page has painted
     * a frame. The UI covers the Firefox view then, because the surface of the view still holds
     * the picture of the tab that was shown before.
     */
    var pageCovered by mutableStateOf(false)
        private set
    private var coverTabId = -1
    private var coverSeq = 0
    private var coverTimeout: Runnable? = null

    /**
     * Small pictures of the pages, by tab id, for the tab grid. They live only in memory and are
     * never taken for private tabs.
     */
    val thumbs = mutableStateMapOf<Int, ImageBitmap>()

    /** The questions pages ask: alert, confirm, dropdowns, file pickers, permissions. */
    val prompts = Prompts(appContext) { s -> allTabs().firstOrNull { it.session === s }?.url }

    private var normalIndex by mutableStateOf(0)
    private var privateIndex by mutableStateOf(0)

    /** The shown tab of the current window. */
    var currentIndex: Int
        get() {
            val i = if (privateWindow) privateIndex else normalIndex
            val last = tabs.lastIndex
            return if (last < 0) 0 else i.coerceIn(0, last)
        }
        private set(value) {
            val last = tabs.lastIndex
            val i = if (last < 0) 0 else value.coerceIn(0, last)
            if (privateWindow) privateIndex = i else normalIndex = i
        }

    /** True when tabs from the last run were brought back (then the homepage is not opened). */
    var restoredTabs: Boolean = false
        private set

    /** Set while the user long-presses a link or an image (the screen shows a menu for it). */
    var contextMenu by mutableStateOf<ContextInfo?>(null)
        private set

    /** The open preview page (a link, an image or a selected-text web search). */
    var preview by mutableStateOf<PreviewRequest?>(null)
        private set
    private var previewSeq = 0L

    /** A one-shot action requested from outside the Compose UI (for example a home screen widget tap). */
    private var uiRequestId = 0L
    var uiRequest by mutableStateOf<BrowserUiRequest?>(null)
        private set

    fun requestUiAction(action: BrowserUiAction, text: String = "") {
        uiRequest = BrowserUiRequest(++uiRequestId, action, text)
    }

    fun clearUiAction(request: BrowserUiRequest) {
        if (uiRequest?.id == request.id) uiRequest = null
    }

    /** Incremented when the address bar should open for typing (the toolbar is shown first). */
    var addressFocusRequest by mutableStateOf(0)
        private set

    fun requestAddressFocus() {
        addressFocusRequest++
    }

    /** The id of the tab the AI works in right now (null when the AI is not running). */
    var agentTabId by mutableStateOf<Int?>(null)
        private set

    /** True while the AI is pinned to a tab of the private window. */
    private var agentPinnedPrivate = false
    private var agentRunning = false

    // Find in page: the bar is open, which match is selected, how many there are.
    var findOpen by mutableStateOf(false)
        private set
    var findCurrent by mutableStateOf(0)
        private set
    var findTotal by mutableStateOf(0)
        private set
    var findMissing by mutableStateOf(false)
        private set

    internal var extensionReady = false
    private var extension: WebExtension? = null
    private var attached = false
    private var shown: BrowserTab? = null
    private var nextTabId = 1
    private var lastRevive = 0L

    /** The tab that was closed last, so it can be reopened (undo). */
    private var lastClosed: ClosedTab? = null

    /** The most tabs that can be open at once. */
    val maxTabs: Int get() = MAX_TABS

    /** True when a tab was closed and can be reopened. */
    val canReopen: Boolean get() = lastClosed != null

    /** The tab of the last snapshot the AI took. Ids from a snapshot only work in that tab. */
    private var lastSnapTab = -1

    /** Search URL template; the placeholder is replaced by the search text. */
    var searchTemplate: String = "https://duckduckgo.com/?q=%s"

    /** Called with (url, title) when a page has loaded (for the browsing history). */
    var onPageLoaded: ((String, String) -> Unit)? = null

    /** Minutes without use after which a background tab goes to sleep (0: never). */
    var sleepAfterMinutes: () -> Int = { 10 }

    // What the user did by hand (not the agent), so the agent is never working blind.
    private val userEvents = ArrayList<String>()
    private var agentActive = false
    private var quietUntil = 0L

    private val sleepHandler = Handler(Looper.getMainLooper())
    private val sleepCheck = object : Runnable {
        override fun run() {
            sweepSleepyTabs()
            sleepHandler.postDelayed(this, 60_000)
        }
    }

    val current: BrowserTab
        get() = tabs[currentIndex]

    // State of the current tab, for the UI.
    val url: String get() = current.url
    val progress: Int get() = current.progress
    val isLoading: Boolean get() = current.isLoading
    val canBack: Boolean get() = current.canBack
    val canForward: Boolean get() = current.canForward
    val desktopMode: Boolean get() = current.desktopMode
    val isHome: Boolean get() = current.isHome
    val pageError: PageError? get() = current.pageError

    /**
     * True when Android reports an active connection with internet access. Used only to tell
     * "No internet connection" from "Site not found" when a host name cannot be resolved.
     */
    fun hasInternetConnection(): Boolean {
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (e: Exception) {
            true
        }
    }

    /** True while the AI works in a tab that the user is not looking at. */
    val agentAway: Boolean
        get() {
            val id = agentTabId ?: return false
            val t = allTabs().firstOrNull { it.id == id } ?: return false
            return t !== current
        }

    init {
        // The password manager needs the settings and the encrypted store before any page reports a
        // login form (a page can load before the first screen is composed).
        LoginHub.attach(appContext)

        // Pages may ask for an orientation (a video player locks landscape, a shorts player locks
        // portrait). The tab's page decides; the app does not force one orientation on every site.
        runCatching {
            runtime.orientationController.setDelegate(
                object : OrientationController.OrientationDelegate {
                    override fun onOrientationLock(aOrientation: Int): GeckoResult<AllowOrDeny> {
                        onOrientationLock?.invoke(aOrientation)
                        return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                    }

                    override fun onOrientationUnlock() {
                        onOrientationUnlock?.invoke()
                    }
                },
            )
        }

        // Bring back the tabs of the last run. They stay asleep until they are shown.
        val saved = tabStore.load()
        for (g in saved.groups) {
            groups[g.id] = TabGroup(g.id, g.name.trim().ifBlank { "Tab group" }, g.color.coerceIn(0, GROUP_COLOR_COUNT - 1))
            if (g.id >= nextGroupId) nextGroupId = g.id + 1
        }
        val list = saved.tabs.take(MAX_TABS)
        if (list.isEmpty()) {
            normalTabs.add(BrowserTab(nextTabId++, this, runtime))
            normalIndex = 0
        } else {
            for (s in list) {
                val gid = if (s.group >= 0 && groups.containsKey(s.group)) s.group else -1
                normalTabs.add(
                    BrowserTab(nextTabId++, this, runtime, s.url.ifBlank { null }, s.title, restoredGroup = gid),
                )
            }
            normalIndex = saved.current.coerceIn(0, normalTabs.lastIndex)
            restoredTabs = true
        }
        attach(normalTabs[normalIndex])

        // Pull to refresh: a long pull, only at the very top of a page that is not loading and
        // did not just finish loading. Everything else is a normal scroll. A load that hangs for
        // a long time does not block it. Reader mode scrolls in its own overlay, so its own top
        // state is used (the original page underneath stays at scroll 0). Full screen videos
        // never reload the page.
        val pull = (REFRESH_PULL_DP * context.resources.displayMetrics.density).toInt()
        container.setDistanceToTriggerSync(pull)
        container.setOnChildScrollUpCallback { _, _ ->
            val t = current
            val since = System.currentTimeMillis() - t.lastLoadAt
            val notAtTop = if (t.readerActive) !t.readerAtTop else t.scrollOffset > 0 || !t.domAtTop
            t.fullscreen ||
                notAtTop ||
                (t.isLoading && since < 10_000) ||
                since < 1500
        }
        container.setOnRefreshListener {
            current.reload()
            container.postDelayed({ container.isRefreshing = false }, 700)
        }

        sleepHandler.postDelayed(sleepCheck, 60_000)
        // When the list of add-ons changes, the buttons in the open tabs are updated too.
        extensions.openTabs = { allTabs().filter { it.isOpened() } }
        // Extension pages (tabs.create and runtime.openOptionsPage) open directly in browser tabs.
        extensions.newExtensionTab = { cookieStoreId, active ->
            createExtensionTab(cookieStoreId, active)?.session
        }
        extensions.openOptionsPage = { ext -> openExtensionSettings(ext) }
        extensions.refresh()

        // Pages are loaded only after the extension is installed, so its content script
        // is present from the first page on.
        runtime.webExtensionController
            .ensureBuiltIn(EXT_LOCATION, EXT_ID)
            .accept(
                { ext ->
                    if (ext != null) {
                        extension = ext
                        // The helper add-on must also run in private tabs (zoom, scrolling, saving).
                        runCatching { runtime.webExtensionController.setAllowedInPrivateBrowsing(ext, true) }
                        for (t in allTabs()) {
                            if (t.isOpened()) t.installBridge(ext)
                        }
                    }
                    markReady()
                },
                { err ->
                    Log.e(TAG, "bridge extension failed to install", err)
                    markReady()
                },
            )
    }

    private fun allTabs(): List<BrowserTab> = normalTabs + privateTabs

    /** Every open tab, in the normal and in the private window (used by tab selection). */
    fun allOpenTabs(): List<BrowserTab> = allTabs()

    /** Every tab in a group, in both the normal and the private window. */
    fun groupTabs(groupId: Int): List<BrowserTab> = allTabs().filter { it.groupId == groupId }

    /** Shows a specific tab, switching windows when it belongs to the other one. */
    fun selectTabObject(tab: BrowserTab): Boolean {
        val list = windowTabs(tab.isPrivate)
        val i = list.indexOf(tab)
        if (i < 0) return false
        if (privateWindow != tab.isPrivate) privateWindow = tab.isPrivate
        showTab(i)
        return true
    }

    /** Closes a specific tab, even when it is in the window that is not on screen. */
    fun closeTabObject(tab: BrowserTab): Boolean {
        val list = windowTabs(tab.isPrivate)
        val i = list.indexOf(tab)
        if (i < 0) return false
        if (tab.isPrivate == privateWindow) {
            closeTab(i)
            return true
        }
        // The tab is in the other window: keep the window that is on screen where it is.
        if (!tab.isPrivate && list.size == 1) {
            val fresh = BrowserTab(nextTabId++, this, runtime)
            list.clear()
            list.add(fresh)
            normalIndex = 0
            thumbs.remove(tab.id)
            tab.destroy()
            tabsChanged()
            return true
        }
        list.removeAt(i)
        thumbs.remove(tab.id)
        if (tab.isPrivate) {
            if (i < privateIndex) privateIndex -= 1
            if (privateIndex > list.lastIndex) privateIndex = list.lastIndex.coerceAtLeast(0)
        } else {
            if (i < normalIndex) normalIndex -= 1
            if (normalIndex > list.lastIndex) normalIndex = list.lastIndex.coerceAtLeast(0)
        }
        tab.destroy()
        tabsChanged()
        return true
    }

    private fun windowTabs(private: Boolean): SnapshotStateList<BrowserTab> =
        if (private) privateTabs else normalTabs

    /** Tells every open page whether it should show the Ask AI button on videos. */
    fun refreshAskAi() {
        for (t in allTabs()) {
            if (t.isOpened()) t.refreshAskAi()
        }
    }

    /** Tells every open page whether background playback is on (pages then stay visibly active). */
    fun refreshBackgroundPlayback() {
        for (t in allTabs()) {
            if (t.isOpened()) t.refreshBackgroundPlayback()
        }
    }

    /** The list of tabs of the window that is on screen. */
    private val windowList: SnapshotStateList<BrowserTab>
        get() = windowTabs(privateWindow)

    private fun markReady() {
        extensionReady = true
        for (t in allTabs()) {
            if (t.isOpened()) t.onExtensionReady()
        }
    }

    /** Tells the add-ons which tab is the active one (they use it for their per-page features). */
    private fun notifyTabActive(tab: BrowserTab, active: Boolean) {
        if (!tab.isOpened()) return
        runCatching { runtime.webExtensionController.setTabActive(tab.session, active) }
    }

    /** Lets the tab show the questions its pages ask (alert, dropdowns, file pickers, permissions). */
    private fun wire(tab: BrowserTab) {
        tab.session.setPromptDelegate(prompts.promptDelegate)
        tab.session.setPermissionDelegate(prompts.permissionDelegate)
        // Add-on buttons show this tab's badge and title, so their session needs the delegates.
        extensions.watch(tab)
    }

    /**
     * Shows the tab in the Firefox view (and wakes it up if it was asleep). The tab that was shown
     * before becomes inactive and the new one active, otherwise Firefox may keep painting the
     * old tab. When another tab was shown before, the view is covered until the new page paints,
     * because the surface of the view still shows the old page for a moment.
     */
    private fun attach(tab: BrowserTab) {
        val now = System.currentTimeMillis()
        val old = shown
        old?.let {
            notifyTabActive(it, false)
            // With background playback off, a tab stops playing when it is not shown.
            if (it !== tab && it.mediaPlaying && !backgroundPlaybackAllowed()) it.pauseMedia()
        }
        old?.lastUsed = now
        old?.setActive(false)
        tab.lastUsed = now
        tab.ensureOpen(extension)
        wire(tab)
        if (attached) webView.releaseSession()
        webView.setSession(tab.session)
        tab.setActive(true)
        notifyTabActive(tab, true)
        shown = tab
        attached = true
        if (old != null && old !== tab) coverPage(tab) else clearCover()
    }

    /**
     * Covers the Firefox view until the page of [tab] has painted its first frame. Without it the
     * picture of the tab that was shown before flashes up after every tab switch, because the
     * surface of the view keeps it until the new session composites. A timer always clears the
     * cover, so it can never stay.
     */
    private fun coverPage(tab: BrowserTab) {
        coverSeq++
        val seq = coverSeq
        coverTimeout?.let { sleepHandler.removeCallbacks(it) }
        coverTabId = tab.id
        pageCovered = !tab.isHome && tab.pageError == null
        val timeout = Runnable { clearCoverIf(seq) }
        coverTimeout = timeout
        sleepHandler.postDelayed(timeout, SWITCH_COVER_MS)
    }

    private fun clearCover() {
        // A new number invalidates a clear that was waiting for a frame of an earlier switch.
        coverSeq++
        coverTimeout?.let { sleepHandler.removeCallbacks(it) }
        coverTimeout = null
        coverTabId = -1
        pageCovered = false
    }

    private fun clearCoverIf(seq: Int) {
        if (seq == coverSeq) clearCover()
    }

    /** Called by [tab]'s session when its page painted a frame: the old page can be uncovered. */
    internal fun pagePainted(tab: BrowserTab) {
        if (coverTabId != tab.id) return
        val seq = coverSeq
        // A moment after the first frame, so the surface has really swapped to it.
        sleepHandler.postDelayed({ clearCoverIf(seq) }, PAINT_SETTLE_MS)
    }

    /**
     * A page stopped responding, or its process crashed or was ended by Android to free memory.
     * The tab gets a fresh Firefox session and loads its page again. Returns false when this
     * already happened a moment ago (so a page that keeps failing cannot cause a loop).
     */
    internal fun reviveTab(tab: BrowserTab): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastRevive < 15_000) return false
        lastRevive = now
        val visible = tab === shown
        if (visible) {
            webView.releaseSession()
            attached = false
        }
        tab.resetSession()
        if (visible) {
            attach(tab)
            coverPage(tab)
            Toast.makeText(appContext, "The page stopped responding and was reloaded", Toast.LENGTH_SHORT).show()
        } else if (tab.id == agentTabId) {
            tab.ensureOpen(extension)
            wire(tab)
        }
        return true
    }

    internal fun recordPage(url: String, title: String) {
        onPageLoaded?.invoke(url, title)
        // A moment after a page has loaded, take its picture for the tab grid.
        val t = shown
        if (t != null && !t.isPrivate) {
            sleepHandler.postDelayed({ if (shown === t) captureThumb() }, 1500)
        }
    }

    // ---------------------------------------------------------------- tab pictures

    /**
     * Takes a small square picture (the top of the page) of the shown tab for the tab grid. Private
     * tabs, the start page and a view that is not on the screen get none. done is always called,
     * also when the picture failed, so a screen can wait for it without hanging.
     */
    fun captureThumb(done: () -> Unit = {}) {
        val tab = shown
        if (tab == null || tab.isPrivate || tab.isHome || tab.pageError != null || !attached || !container.isShown) {
            done()
            return
        }
        var finished = false
        fun finish() {
            if (!finished) {
                finished = true
                done()
            }
        }
        // Never wait for long.
        sleepHandler.postDelayed({ finish() }, 800)
        try {
            webView.capturePixels().accept(
                { bmp ->
                    try {
                        // The user may have switched tabs while the picture was made.
                        if (bmp != null && shown === tab && bmp.width > 0 && bmp.height > 0) {
                            val side = minOf(bmp.width, bmp.height)
                            val square = Bitmap.createBitmap(bmp, 0, 0, side, side)
                            val small = Bitmap.createScaledBitmap(square, THUMB_SIDE, THUMB_SIDE, true)
                            thumbs[tab.id] = small.asImageBitmap()
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "thumbnail failed", e)
                    }
                    finish()
                },
                { err ->
                    Log.w(TAG, "thumbnail capture failed", err)
                    finish()
                },
            )
        } catch (e: Throwable) {
            Log.w(TAG, "thumbnail capture failed", e)
            finish()
        }
    }

    /** Moves a tab to a new place in the list of its window (the shown tab stays the shown one). */
    fun moveTab(from: Int, to: Int) {
        val list = windowList
        if (from !in list.indices || to !in list.indices || from == to) return
        val cur = list[currentIndex.coerceIn(0, list.lastIndex)]
        val moved = list.removeAt(from)
        list.add(to, moved)
        currentIndex = list.indexOf(cur).coerceAtLeast(0)
        tabsChanged()
    }

    /** A tab received a file that Firefox cannot show: save it as a download. */
    internal fun startDownload(uri: String, headers: Map<String, String>, body: InputStream?) {
        val name = downloads.start(uri, headers, body)
        Toast.makeText(appContext, "Downloading " + name, Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- popups (window.open)

    /**
     * A page opened a new window (a sign-in popup, for example). It becomes a new tab, which is shown
     * as soon as Firefox has attached the session of the window. Returns null when there are too
     * many tabs (the page is then told that the popup was blocked).
     */
    internal fun createPopupTab(parent: BrowserTab): BrowserTab? {
        val list = windowTabs(parent.isPrivate)
        if (list.size >= MAX_TABS) return null
        val tab = BrowserTab(nextTabId++, this, runtime, null, "", parent.isPrivate, true, parent.id)
        list.add(tab)
        showWhenAttached(tab, 0)
        return tab
    }

    private fun showWhenAttached(tab: BrowserTab, tries: Int) {
        if (tab.session.isOpen || tries >= 40) {
            val list = windowTabs(tab.isPrivate)
            val i = list.indexOf(tab)
            if (i >= 0) {
                if (privateWindow != tab.isPrivate) privateWindow = tab.isPrivate
                showTab(i)
            }
        } else {
            sleepHandler.postDelayed({ showWhenAttached(tab, tries + 1) }, 50)
        }
    }

    /** Wires a tab whose unopened session Firefox starts itself (tabs.create with active=false). */
    private fun prepareWhenAttached(tab: BrowserTab, tries: Int) {
        if (allTabs().none { it === tab }) return
        if (tab.session.isOpen || tries >= 40) {
            tab.ensureOpen(extension)
            wire(tab)
            tabsChanged()
        } else {
            sleepHandler.postDelayed({ prepareWhenAttached(tab, tries + 1) }, 50)
        }
    }

    /**
     * A page of an extension asked for a tab (tabs.create). Firefox opens the returned session
     * itself, so the tab must stay unopened until then. The new tab follows the window the user
     * is in, unless the extension named a private cookie store.
     */
    private fun createExtensionTab(cookieStoreId: String?, active: Boolean): BrowserTab? {
        val private = privateWindow || cookieStoreId?.contains("private", ignoreCase = true) == true
        val list = windowTabs(private)
        if (list.size >= MAX_TABS) return null
        val opener = if (privateWindow == private) current.id else -1
        val tab = BrowserTab(nextTabId++, this, runtime, null, "", private, isPopup = true, openerId = opener)
        list.add(tab)
        tabsChanged()
        if (active) showWhenAttached(tab, 0) else prepareWhenAttached(tab, 0)
        return tab
    }

    /**
     * Opens an add-on's own settings (options) page directly in a browser tab. It uses the
     * private window only when that add-on is allowed in private tabs; otherwise a normal tab is
     * opened. Returns false when the add-on has no settings page or the tab limit is reached.
     */
    fun openExtensionSettings(ext: WebExtension): Boolean {
        val url = extensions.optionsPageUrl(ext)
        if (url == null) {
            Toast.makeText(appContext, "This extension has no settings page", Toast.LENGTH_SHORT).show()
            return false
        }
        val private = privateWindow && extensions.allowsInPrivate(ext.id)
        if (newTab(url, private)) return true
        Toast.makeText(appContext, "Tab limit reached", Toast.LENGTH_SHORT).show()
        return false
    }

    /** A page closes its own window (window.close). A popup returns to the page that opened it. */
    internal fun closeRequested(tab: BrowserTab) {
        if (tab.isPrivate != privateWindow) {
            // A popup in the window that is not on screen: it only closes.
            val list = windowTabs(tab.isPrivate)
            if (!list.remove(tab)) return
            thumbs.remove(tab.id)
            tab.destroy()
            tabsChanged()
            return
        }
        val i = tabs.indexOf(tab)
        if (i < 0) return
        val wasShown = tab === current
        val openerId = tab.openerId
        closeTab(i)
        if (wasShown && openerId >= 0) {
            val o = tabs.indexOfFirst { it.id == openerId }
            if (o >= 0) showTab(o)
        }
    }

    // ---------------------------------------------------------------- tab sleep

    /**
     * Puts tabs to sleep: first those unused for longer than the set time, then the longest unused
     * ones when more than a few tabs are awake. The shown tab, the tab of the AI and private tabs
     * never sleep.
     */
    private fun sweepSleepyTabs() {
        val all = allTabs()
        val minutes = sleepAfterMinutes()
        val now = System.currentTimeMillis()
        if (minutes > 0) {
            for (t in all) {
                if (t === shown || t.isPrivate || t.id == agentTabId || !t.isOpened() || keepsPlaying(t)) continue
                if (now - t.lastUsed > minutes * 60_000L) t.sleep()
            }
        }
        var extra = all.count { it.isOpened() } - MAX_AWAKE_TABS
        if (extra > 0) {
            val candidates = all
                .filter { it !== shown && !it.isPrivate && it.id != agentTabId && it.isOpened() && !keepsPlaying(it) }
                .sortedBy { it.lastUsed }
            for (t in candidates) {
                if (extra <= 0) break
                t.sleep()
                extra--
            }
        }
    }

    /** Puts every tab that is not in use to sleep (used when the phone is low on memory). */
    fun sleepBackgroundTabs() {
        for (t in allTabs()) {
            if (t !== shown && !t.isPrivate && t.id != agentTabId && !keepsPlaying(t)) t.sleep()
        }
    }

    // ---------------------------------------------------------------- long press menu

    internal fun showContextMenu(info: ContextInfo) {
        contextMenu = info
    }

    fun dismissContextMenu() {
        contextMenu = null
    }

    // ---------------------------------------------------------------- selection actions and previews

    /** A text selection toolbar for a new session, with Search web and Ask AI on selected text. */
    internal fun newSelectionDelegate(): GeckoSession.SelectionActionDelegate? {
        val activity = hostActivity ?: return null
        return AgentSelectionActionDelegate(
            activity,
            onSearch = { previewSearch(it) },
            onAskAi = { requestUiAction(BrowserUiAction.OPEN_AI, it) },
        )
    }

    private fun showPreview(
        kind: PreviewKind,
        url: String,
        label: String = "",
        query: String = "",
        inPrivate: Boolean = current.isPrivate,
    ) {
        if (url.isBlank()) return
        preview = PreviewRequest(
            id = ++previewSeq,
            kind = kind,
            url = url,
            label = label.trim().take(300),
            query = query.trim(),
            inPrivate = inPrivate,
        )
    }

    /** Opens the preview page for a link; the page loads its title, description and image. */
    internal fun previewLink(uri: String, label: String) {
        showPreview(PreviewKind.LINK, uri, label)
    }

    /** Opens the preview page for an image; the image is loaded with the tab session's cookies. */
    internal fun previewImage(uri: String, label: String) {
        showPreview(PreviewKind.IMAGE, uri, label)
    }

    /**
     * Shows the same preview page for a web search of the selected text, with the chosen search
     * engine. Nothing is sent until the user opens it in a tab.
     */
    internal fun previewSearch(text: String) {
        val query = text.trim().replace(Regex("\\s+"), " ").take(MAX_SEARCH_SELECTION)
        if (query.isEmpty()) return
        val url = searchTemplate.replace("%s", URLEncoder.encode(query, "UTF-8"))
        showPreview(PreviewKind.SEARCH, url, label = query, query = query)
    }

    fun dismissPreview() {
        preview = null
    }

    // ---------------------------------------------------------------- find in page

    fun openFind() {
        if (current.isHome) return
        findOpen = true
        findCurrent = 0
        findTotal = 0
        findMissing = false
    }

    fun closeFind() {
        if (findOpen) current.clearFind()
        findOpen = false
        findCurrent = 0
        findTotal = 0
        findMissing = false
    }

    /** Starts a new search for the text (an empty text clears the matches). */
    fun find(query: String) {
        if (query.isBlank()) {
            current.clearFind()
            findCurrent = 0
            findTotal = 0
            findMissing = false
            return
        }
        current.findInPage(query, false) { found, cur, total ->
            findMissing = !found
            findCurrent = cur
            findTotal = total
        }
    }

    /** Goes to the next or the previous match of the last search. */
    fun findStep(backwards: Boolean) {
        current.findInPage(null, backwards) { found, cur, total ->
            findMissing = !found
            findCurrent = cur
            findTotal = total
        }
    }

    // ---------------------------------------------------------------- remembering tabs

    /** Private tabs and private groups are not remembered: they are gone when the app is closed. */
    private fun tabsState(): SavedTabs {
        val index = if (normalTabs.isEmpty()) 0 else normalIndex.coerceIn(0, normalTabs.lastIndex)
        val used = normalTabs.map { it.groupId }.filter { it >= 0 }.toSet()
        return SavedTabs(
            normalTabs.map { SavedTab(if (it.isHome) "" else it.url, it.title, it.groupId) },
            index,
            groups.values.filter { it.id in used }.sortedBy { it.id }.map { SavedGroup(it.id, it.name, it.color) },
        )
    }

    /** Removes groups whose last tab is gone. */
    private fun pruneGroups() {
        val used = allTabs().map { it.groupId }.toSet()
        for (id in groups.keys.toList()) {
            if (id !in used) groups.remove(id)
        }
    }

    /** Called by tabs when something worth remembering changed. */
    internal fun tabsChanged() {
        pruneGroups()
        if (normalTabs.isNotEmpty()) tabStore.save(tabsState())
        val open = privateTabs.isNotEmpty()
        if (open != privateTabsOpen) {
            privateTabsOpen = open
            onPrivateTabsChanged?.invoke(open)
        }
    }

    // ---------------------------------------------------------------- media playback

    /** A tab started, paused or stopped playing media, or its media title changed. */
    internal fun onMediaChanged(tab: BrowserTab) {
        // With background playback off, media only plays in the tab that is on screen in the foreground.
        val shownTab = runCatching { current }.getOrNull()
        if (!backgroundPlaybackAllowed() && tab.mediaPlaying && (tab !== shownTab || !appVisible)) {
            tab.pauseMedia()
        }
        onMediaStateChanged?.invoke()
    }

    /** A tab that must stay awake because it is playing media and background playback is allowed. */
    private fun keepsPlaying(t: BrowserTab): Boolean = t.mediaPlaying && backgroundPlaybackAllowed()

    /** The tab whose media is playing now (the one shown in the playback notification). */
    fun playingMediaTab(): BrowserTab? = allTabs().lastOrNull { it.mediaPlaying }

    /** Pauses media that is playing in any tab. */
    fun pausePlayingMedia() {
        for (t in allTabs()) {
            if (t.mediaPlaying) t.pauseMedia()
        }
    }

    /** Stops media in any tab that still has a media session. */
    fun stopPlayingMedia() {
        for (t in allTabs()) {
            if (t.mediaPlaying || t.hasMediaSession()) t.stopMedia()
        }
    }

    /** Pauses playing media in tabs that are not shown (used when background playback is turned off). */
    fun pauseBackgroundMedia() {
        for (t in allTabs()) {
            if (t !== current && t.mediaPlaying) t.pauseMedia()
        }
    }

    private var appVisible = true

    /** The activity tells whether the app is on screen; with background playback off, media pauses on leaving. */
    fun setAppVisible(visible: Boolean) {
        appVisible = visible
        if (!visible && !backgroundPlaybackAllowed()) pausePlayingMedia()
    }

    // ---------------------------------------------------------------- tab groups

    private fun cleanGroupName(raw: String): String = raw.trim().ifBlank { "Tab group" }.take(40)

    /** Makes a group and puts the tab in it. Returns the new group id. */
    fun createGroup(tab: BrowserTab, name: String = "", color: Int = -1): Int {
        val id = nextGroupId++
        val chosen = if (color >= 0) color.coerceIn(0, GROUP_COLOR_COUNT - 1) else groups.size % GROUP_COLOR_COUNT
        groups[id] = TabGroup(id, cleanGroupName(name), chosen)
        tab.setGroup(id)
        tabsChanged()
        return id
    }

    /** Puts a tab in an existing group. */
    fun addToGroup(tab: BrowserTab, groupId: Int): Boolean {
        if (!groups.containsKey(groupId)) return false
        if (tab.groupId != groupId) {
            tab.setGroup(groupId)
            tabsChanged()
        }
        return true
    }

    /** Takes a tab out of its group (the group stays while it has other tabs). */
    fun removeFromGroup(tab: BrowserTab) {
        if (tab.groupId < 0) return
        tab.setGroup(-1)
        tabsChanged()
    }

    fun renameGroup(groupId: Int, name: String) {
        val g = groups[groupId] ?: return
        groups[groupId] = g.copy(name = cleanGroupName(name))
        tabsChanged()
    }

    fun recolorGroup(groupId: Int, color: Int) {
        val g = groups[groupId] ?: return
        groups[groupId] = g.copy(color = color.coerceIn(0, GROUP_COLOR_COUNT - 1))
        tabsChanged()
    }

    /** Frees every tab of the group; they stay open and ungrouped. */
    fun ungroup(groupId: Int) {
        if (!groups.containsKey(groupId)) return
        for (t in allTabs()) {
            if (t.groupId == groupId) t.setGroup(-1)
        }
        groups.remove(groupId)
        tabsChanged()
    }

    /**
     * Bookmarks the real pages of the given tabs. Private tabs and internal pages are skipped so
     * private browsing never leaks into the saved bookmarks. Returns how many new bookmarks were added.
     */
    fun bookmarkTabs(tabs: List<BrowserTab>): Int {
        val marks = Bookmarks.get(appContext)
        var added = 0
        for (t in tabs) {
            if (t.isPrivate || t.isHome) continue
            val u = t.url.trim()
            if (u.isBlank() || u == "about:blank" || u.startsWith("about:") || u.startsWith("moz-extension://")) continue
            if (marks.isBookmarked(u)) continue
            marks.add(t.title, u)
            added++
        }
        return added
    }

    /** Bookmarks every page of a tab group (all normal tabs, both windows). */
    fun bookmarkGroup(groupId: Int): Int {
        if (!groups.containsKey(groupId)) return 0
        return bookmarkTabs(groupTabs(groupId))
    }

    /** Closes every tab of the group (in both windows). The group goes with them. */
    fun closeGroup(groupId: Int) {
        if (!groups.containsKey(groupId)) return
        val victims = allTabs().filter { it.groupId == groupId }
        if (victims.isEmpty()) {
            groups.remove(groupId)
            tabsChanged()
            return
        }
        for (v in victims) closeTabObject(v)
        groups.remove(groupId)
        tabsChanged()
    }

    /** Opens a new tab directly inside the group in the shown window. */
    fun newTabInGroup(groupId: Int, raw: String? = null): Boolean {
        if (!groups.containsKey(groupId)) return false
        val list = windowList
        if (list.size >= MAX_TABS) return false
        val tab = BrowserTab(
            nextTabId++, this, runtime, null, "", privateWindow,
            restoredGroup = groupId,
        )
        list.add(tab)
        showTab(list.lastIndex)
        if (raw != null) tab.load(normalize(raw))
        if (!privateWindow) noteUser("opened a new tab in a tab group")
        return true
    }

    /** Saves the tabs immediately (the app is going to the background). */
    fun persistTabs() {
        if (normalTabs.isNotEmpty()) tabStore.saveNow(tabsState())
    }

    // ---------------------------------------------------------------- tabs

    private fun tabLabel(t: BrowserTab): String =
        if (t.isPrivate) {
            "private tab"
        } else {
            t.title.ifBlank { if (t.isHome) "Start page" else t.url }.take(40)
        }

    /** Shows a tab without telling the AI about it. */
    private fun showTab(index: Int) {
        closeFind()
        currentIndex = index
        attach(tabs[currentIndex])
        tabsChanged()
    }

    /**
     * Shows the normal window or the private window. The private window starts with a fresh
     * private tab when there is none yet. False when that window is already on screen.
     */
    fun showWindow(private: Boolean): Boolean {
        if (privateWindow == private) return false
        val list = windowTabs(private)
        if (list.isEmpty()) list.add(BrowserTab(nextTabId++, this, runtime, null, "", private))
        privateWindow = private
        showTab(currentIndex)
        return true
    }

    /**
     * Opens a new tab in its window (normal, or private) and shows it, switching the window when
     * needed. False when the window already has as many tabs as allowed.
     */
    fun newTab(raw: String? = null, private: Boolean = false): Boolean {
        val list = windowTabs(private)
        if (list.size >= MAX_TABS) return false
        val tab = BrowserTab(nextTabId++, this, runtime, null, "", private)
        list.add(tab)
        if (privateWindow != private) privateWindow = private
        showTab(list.lastIndex)
        if (raw != null) tab.load(normalize(raw))
        if (!private) noteUser("opened a new tab")
        return true
    }

    /**
     * Moves the private tab that is shown to the normal window: a fresh normal tab opens the same
     * address and the private tab is closed, because a private Firefox session (and its data) must
     * never become a normal one. The normal tab is shown. False when the shown tab is not private
     * or the normal window already has as many tabs as allowed.
     */
    fun movePrivateTabToNormal(): Boolean {
        if (!privateWindow) return false
        val list = privateTabs
        val index = currentIndex
        if (index !in list.indices) return false
        val src = list[index]
        if (!src.isPrivate) return false
        if (normalTabs.size >= MAX_TABS) {
            Toast.makeText(appContext, "Tab limit reached", Toast.LENGTH_SHORT).show()
            return false
        }
        val group = if (src.groupId >= 0 && groups.containsKey(src.groupId)) src.groupId else -1
        val tab = BrowserTab(
            nextTabId++, this, runtime,
            if (src.isHome) null else src.url,
            src.title,
            restoredGroup = group,
        )
        normalTabs.add(tab)
        normalIndex = normalTabs.lastIndex
        list.removeAt(index)
        thumbs.remove(src.id)
        if (privateIndex > list.lastIndex) privateIndex = list.lastIndex.coerceAtLeast(0)
        privateWindow = false
        showTab(normalIndex)
        src.destroy()
        noteUser("moved a tab from private to normal")
        return true
    }

    /** Opens a new private tab (the private start page, or the given address). */
    fun newPrivateTab(raw: String? = null): Boolean = newTab(raw, true)

    /** Opens an address in a new tab behind the current one (like a long press on a link). */
    fun openInBackground(raw: String, private: Boolean = false): Boolean {
        val list = windowTabs(private)
        if (list.size >= MAX_TABS) return false
        val tab = BrowserTab(nextTabId++, this, runtime, null, "", private)
        list.add(tab)
        tab.ensureOpen(extension)
        wire(tab)
        tab.load(normalize(raw))
        tabsChanged()
        return true
    }

    /** Adds a tab without showing it or leaving the current window (used by the AI). */
    private fun addTabInBackground(raw: String?, private: Boolean): BrowserTab? {
        val list = windowTabs(private)
        if (list.size >= MAX_TABS) return null
        val tab = BrowserTab(nextTabId++, this, runtime, null, "", private)
        list.add(tab)
        tab.ensureOpen(extension)
        wire(tab)
        if (raw != null) tab.load(normalize(raw))
        tabsChanged()
        return tab
    }

    fun selectTab(index: Int) {
        if (index !in tabs.indices) return
        val changed = index != currentIndex
        showTab(index)
        if (changed && !tabs[index].isPrivate) {
            noteUser("switched to tab " + (index + 1) + " of " + tabs.size + " ('" + tabLabel(tabs[index]) + "')")
        }
    }

    fun closeTab(index: Int) {
        val list = windowList
        if (index !in list.indices) return
        val victim = list[index]
        // Closing the only private tab closes the private window and goes back to the normal one.
        if (victim.isPrivate && privateTabs.size == 1) {
            lastClosed = ClosedTab(if (victim.isHome) "" else victim.url, victim.title, index, true, victim.groupId)
            thumbs.remove(victim.id)
            privateTabs.removeAt(index)
            privateIndex = 0
            privateWindow = false
            showTab(currentIndex)
            victim.destroy()
            return
        }
        if (list.size == 1) {
            closeAllTabs()
            return
        }
        lastClosed = ClosedTab(if (victim.isHome) "" else victim.url, victim.title, index, victim.isPrivate, victim.groupId)
        val cur = list[currentIndex.coerceIn(0, list.lastIndex)]
        list.removeAt(index)
        thumbs.remove(victim.id)
        if (victim === cur) {
            showTab(minOf(index, list.size - 1))
        } else {
            currentIndex = list.indexOf(cur)
            tabsChanged()
        }
        victim.destroy()
        if (!victim.isPrivate) noteUser("closed a tab")
    }

    /**
     * Closes every tab of the window on screen and leaves one fresh tab with the start page. In
     * the private window this closes the private tabs and goes back to the normal window.
     */
    fun closeAllTabs() {
        if (privateWindow) {
            closeAllPrivateTabs()
            return
        }
        findOpen = false
        lastClosed = null
        val old = normalTabs.toList()
        val fresh = BrowserTab(nextTabId++, this, runtime)
        normalTabs.clear()
        thumbs.clear()
        normalTabs.add(fresh)
        normalIndex = 0
        attach(fresh)
        for (t in old) t.destroy()
        tabsChanged()
        noteUser("closed all tabs")
    }

    /** Closes every private tab. The data of private browsing goes with them. */
    fun closeAllPrivateTabs() {
        if (privateTabs.isEmpty()) return
        val priv = privateTabs.toList()
        privateTabs.clear()
        privateIndex = 0
        if (privateWindow) {
            privateWindow = false
            showTab(currentIndex)
        } else {
            tabsChanged()
        }
        for (t in priv) {
            thumbs.remove(t.id)
            t.destroy()
        }
    }

    fun normalTabCount(): Int = normalTabs.size

    fun privateTabCount(): Int = privateTabs.size

    /** Reopens the tab that was closed last, at its old place (and in its window). */
    fun reopenClosedTab(): Boolean {
        val closed = lastClosed ?: return false
        val list = windowTabs(closed.isPrivate)
        if (list.size >= MAX_TABS) return false
        val reopenedGroup = if (closed.groupId >= 0 && groups.containsKey(closed.groupId)) closed.groupId else -1
        val tab = BrowserTab(
            nextTabId++, this, runtime,
            closed.url.ifBlank { null }, closed.title, closed.isPrivate,
            restoredGroup = reopenedGroup,
        )
        val at = closed.index.coerceIn(0, list.size)
        list.add(at, tab)
        if (privateWindow != closed.isPrivate) privateWindow = closed.isPrivate
        showTab(at)
        lastClosed = null
        if (!closed.isPrivate) noteUser("reopened a closed tab")
        return true
    }

    /** Opens a copy of the tab at index right after it and shows it. False at the tab limit. */
    fun duplicateTab(index: Int): Boolean {
        val list = windowList
        if (index !in list.indices || list.size >= MAX_TABS) return false
        val src = list[index]
        val copiedGroup = if (src.groupId >= 0 && groups.containsKey(src.groupId)) src.groupId else -1
        val tab = BrowserTab(
            nextTabId++, this, runtime,
            if (src.isHome) null else src.url, src.title, src.isPrivate,
            restoredGroup = copiedGroup,
        )
        val at = index + 1
        list.add(at, tab)
        showTab(at)
        if (!src.isPrivate) noteUser("duplicated a tab")
        return true
    }

    /** Closes every tab of the window except the one at index. */
    fun closeOtherTabs(index: Int) {
        val list = windowList
        if (index !in list.indices || list.size <= 1) return
        val kept = list[index]
        val victims = list.filter { it !== kept }
        val shownWasKept = shown === kept
        for (v in victims) list.remove(v)
        currentIndex = 0
        if (!shownWasKept) {
            closeFind()
            attach(kept)
        }
        for (v in victims) {
            thumbs.remove(v.id)
            v.destroy()
        }
        tabsChanged()
        if (!kept.isPrivate) noteUser("closed the other tabs")
    }

    /** Closes all tabs of the window to the right of the one at index. */
    fun closeTabsToRight(index: Int) {
        val list = windowList
        if (index !in list.indices || index >= list.lastIndex) return
        val victims = list.subList(index + 1, list.size).toList()
        val currentTab = list[currentIndex.coerceIn(0, list.lastIndex)]
        val shownIsVictim = shown != null && victims.any { it === shown }
        for (v in victims) list.remove(v)
        if (shownIsVictim) {
            closeFind()
            currentIndex = index
            attach(list[index])
        } else {
            currentIndex = list.indexOf(currentTab).coerceAtLeast(0)
        }
        for (v in victims) {
            thumbs.remove(v.id)
            v.destroy()
        }
        tabsChanged()
    }

    // ---------------------------------------------------------------- navigation (current tab)

    fun normalize(raw: String): String = normalizeAddress(raw, searchTemplate)

    /** Main thread only. Opens the address, or searches for the text. */
    fun load(raw: String) {
        current.load(normalize(raw))
    }

    /** Shows the start page (the open page stays loaded underneath). */
    fun showHome() {
        closeFind()
        current.showHome()
    }

    fun canGoBack(): Boolean = current.canBack || (current.isHome && current.url != "about:blank")

    fun back() {
        current.back()
    }

    fun forward() {
        current.forward()
    }

    fun reload() {
        current.reload()
    }

    fun stopLoading() {
        current.stop()
    }

    fun setDesktop(enabled: Boolean) {
        current.setDesktop(enabled)
    }

    /** Hides the error page and shows the page the site sent anyway. */
    fun dismissError() {
        current.dismissError()
    }

    // ---------------------------------------------------------------- reader mode and PiP

    /**
     * Turns Reader mode on or off in the shown tab. Returns null on success, or a message for the
     * user when there is no readable article (or the page did not answer).
     */
    suspend fun setReader(enabled: Boolean): String? {
        val t = current
        if (t.isHome || t.pageError != null) return "Open a page with an article first."
        val data = t.setReader(enabled) ?: return "The page did not respond. Try again."
        if (data.optBoolean("ok")) return null
        return data.optString("msg").ifBlank { "No readable article found on this page." }
    }

    /**
     * Puts the shown tab's video into Android's picture-in-picture window. Returns null when the
     * window opened, or a short message when it could not (for example when there is no video).
     */
    suspend fun enterPictureInPicture(): String? {
        if (pipActive) return null
        val t = current
        if (t.isHome || t.pageError != null) return "Open a page with a video first."
        val data = t.preparePip() ?: return "The page did not respond. Try again."
        if (!data.optBoolean("ok")) {
            return data.optString("msg").ifBlank { "No video found on this page." }
        }
        val width = data.optInt("width", 16).coerceAtLeast(1)
        val height = data.optInt("height", 9).coerceAtLeast(1)
        val entered = onEnterPictureInPicture?.invoke(width, height) ?: false
        if (!entered) {
            t.exitPip()
            return "Picture-in-picture is not available right now."
        }
        pipActive = true
        return null
    }

    /** Called by the activity when its picture-in-picture state changes. */
    fun setPipMode(active: Boolean) {
        if (pipActive == active) return
        pipActive = active
        if (!active) {
            for (t in allTabs()) t.exitPip()
        }
    }

    fun destroy() {
        sleepHandler.removeCallbacks(sleepCheck)
        clearCover()
        persistTabs()
        for (t in allTabs()) t.destroy()
        if (privateTabsOpen) {
            privateTabsOpen = false
            onPrivateTabsChanged?.invoke(false)
        }
    }

    // ---------------------------------------------------------------- user activity

    internal fun noteUser(text: String) {
        if (agentActive || System.currentTimeMillis() < quietUntil) return
        if (userEvents.lastOrNull() == text) return
        if (userEvents.size >= 40) userEvents.removeAt(0)
        userEvents.add(text)
    }

    /** Things the user did by hand since the last call (cleared when read). */
    fun drainUserEvents(): List<String> {
        val out = ArrayList(userEvents)
        userEvents.clear()
        return out
    }

    /** Runs an agent action; browser events caused by it are not reported as user activity. */
    private suspend fun <T> asAgent(block: suspend () -> T): T {
        agentActive = true
        try {
            return block()
        } finally {
            agentActive = false
            quietUntil = System.currentTimeMillis() + 1500
        }
    }

    // ---------------------------------------------------------------- the AI's tab

    /**
     * The AI starts working: it is pinned to the tab that is shown now (normal, or private when
     * the user allowed the AI in private tabs). Returns false when the shown tab is private and
     * that setting is off.
     */
    fun beginAgent(allowPrivate: Boolean): Boolean {
        val t = current
        if (t.isPrivate && !allowPrivate) return false
        agentRunning = true
        agentPinnedPrivate = t.isPrivate
        agentTabId = t.id
        lastSnapTab = -1
        return true
    }

    /** The AI is done. */
    fun endAgent() {
        agentRunning = false
        agentPinnedPrivate = false
        agentTabId = null
    }

    /** The tab of the normal window that is shown. */
    private fun normalCurrent(): BrowserTab =
        normalTabs[normalIndex.coerceIn(0, normalTabs.lastIndex)]

    /** True when the AI is not allowed to read or act in this tab. */
    private fun aiBlocked(t: BrowserTab): Boolean = t.isPrivate && !aiPrivateAllowed()

    /**
     * The tab the AI works in. During a run it stays in the window it started in (normal or
     * private), so a private run never sees normal tabs and the other way around. Null when the
     * private tab it worked in was closed and no private tab remains.
     */
    private fun agentTab(): BrowserTab? {
        if (!agentRunning) {
            val t = current
            return t
        }
        val list = windowTabs(agentPinnedPrivate)
        val id = agentTabId
        if (id != null) {
            val t = list.firstOrNull { it.id == id }
            if (t != null) return t
        }
        val fallback = list.getOrNull(if (agentPinnedPrivate) privateIndex else normalIndex)
            ?: list.lastOrNull()
        if (fallback != null) {
            agentTabId = fallback.id
            return fallback
        }
        return null
    }

    fun agentTabVisible(): Boolean = !agentAway

    /** Brings the tab of the AI to the front (switching windows when needed). */
    fun showAgentTab() {
        val id = agentTabId ?: return
        val t = allTabs().firstOrNull { it.id == id } ?: return
        val list = windowTabs(t.isPrivate)
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        if (privateWindow != t.isPrivate) privateWindow = t.isPrivate
        showTab(i)
    }

    // ---------------------------------------------------------------- agent API

    private fun footer(t: BrowserTab): String {
        val list = windowTabs(t.isPrivate)
        return "Tab: t" + t.id + " (" + (list.indexOf(t) + 1) + " of " + list.size + ")\n"
    }

    private suspend fun snapshotOf(t: BrowserTab): String {
        if (aiBlocked(t)) return PRIVATE_NOTE
        lastSnapTab = t.id
        return t.snapshot() + footer(t)
    }

    suspend fun navigate(raw: String): String = asAgent {
        val t = agentTab() ?: return@asAgent AGENT_TAB_GONE
        if (aiBlocked(t)) return@asAgent PRIVATE_NOTE
        withContext(Dispatchers.Main) { t.load(normalize(raw)) }
        t.settle()
        snapshotOf(t)
    }

    suspend fun goBack(): String = asAgent {
        val t = agentTab() ?: return@asAgent AGENT_TAB_GONE
        if (aiBlocked(t)) return@asAgent PRIVATE_NOTE
        val ok = withContext(Dispatchers.Main) {
            if (t.canBack) {
                t.goBackNow()
                true
            } else {
                false
            }
        }
        if (!ok) return@asAgent "Cannot go back: no history in this tab.\n" + footer(t)
        t.settle()
        snapshotOf(t)
    }

    suspend fun snapshot(): String {
        val t = agentTab() ?: return AGENT_TAB_GONE
        return snapshotOf(t)
    }

    suspend fun act(op: String, id: String, arg: String): String = asAgent {
        val t = agentTab() ?: return@asAgent AGENT_TAB_GONE
        if (aiBlocked(t)) return@asAgent PRIVATE_NOTE
        if (lastSnapTab != t.id) {
            return@asAgent "ERROR: the ids you have belong to another tab. Call snapshot first.\n" + footer(t)
        }
        val out = t.act(op, id, arg)
        lastSnapTab = t.id
        out + footer(t)
    }

    // ---- tab tools for the AI (it only sees the window it started in)

    fun listTabs(): String {
        if (agentPinnedPrivate && !aiPrivateAllowed()) return PRIVATE_NOTE
        val visible = windowTabs(if (agentRunning) agentPinnedPrivate else current.isPrivate)
        val sb = StringBuilder("Open tabs (" + visible.size + "):\n")
        for (t in visible) {
            val name = t.title.ifBlank { if (t.isHome) "Start page" else t.url }.take(60)
            val where = if (t.isHome) "start page" else t.url.take(80)
            sb.append("[t").append(t.id).append("] ").append(name).append(" - ").append(where)
            if (t === current) sb.append("  (shown)")
            if (t.id == agentTabId) sb.append("  (your tab)")
            sb.append('\n')
        }
        return sb.toString()
    }

    private fun parseTabId(text: String): Int? =
        text.trim().removePrefix("t").removePrefix("T").toIntOrNull()

    suspend fun openTabForAgent(raw: String?): String = asAgent {
        val address = raw?.takeIf { it.isNotBlank() }
        val private = agentPinnedPrivate
        if (private && !aiPrivateAllowed()) return@asAgent PRIVATE_NOTE
        // Open in the window of the AI. A new tab is shown when that window is on screen;
        // otherwise it stays in the background, so the user's current window is left alone.
        val t = withContext(Dispatchers.Main) {
            val list = windowTabs(private)
            if (privateWindow == private) {
                if (newTab(address, private)) list.last() else null
            } else {
                addTabInBackground(address, private)
            }
        }
        if (t == null) {
            return@asAgent "ERROR: too many tabs are open (the limit is 12). Close one with close_tab first."
        }
        agentTabId = t.id
        if (address != null) t.settle()
        snapshotOf(t)
    }

    suspend fun switchTabForAgent(idText: String): String = asAgent {
        val id = parseTabId(idText)
            ?: return@asAgent "ERROR: use a tab id like t3.\n" + listTabs()
        val private = agentPinnedPrivate
        if (private && !aiPrivateAllowed()) return@asAgent PRIVATE_NOTE
        val list = windowTabs(private)
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return@asAgent "ERROR: there is no tab t" + id + ".\n" + listTabs()
        val t = list[i]
        withContext(Dispatchers.Main) {
            if (privateWindow != t.isPrivate) privateWindow = t.isPrivate
            showTab(i)
        }
        agentTabId = id
        t.settle()
        snapshotOf(t)
    }

    suspend fun closeTabForAgent(idText: String): String = asAgent {
        val id = parseTabId(idText)
            ?: return@asAgent "ERROR: use a tab id like t3.\n" + listTabs()
        val private = agentPinnedPrivate
        if (private && !aiPrivateAllowed()) return@asAgent PRIVATE_NOTE
        val list = windowTabs(private)
        val t = list.firstOrNull { it.id == id }
            ?: return@asAgent "ERROR: there is no tab t" + id + ".\n" + listTabs()
        withContext(Dispatchers.Main) {
            val currentList = windowTabs(t.isPrivate)
            val i = currentList.indexOf(t)
            if (i >= 0) {
                if (privateWindow == t.isPrivate) {
                    closeTab(i)
                } else {
                    // The user is in the other window: close the tab quietly.
                    thumbs.remove(t.id)
                    currentList.removeAt(i)
                    if (!t.isPrivate) {
                        if (currentList.isEmpty()) {
                            currentList.add(BrowserTab(nextTabId++, this@BrowserController, runtime))
                            normalIndex = 0
                        } else if (i < normalIndex) {
                            normalIndex -= 1
                        }
                        if (normalIndex > currentList.lastIndex) {
                            normalIndex = currentList.lastIndex.coerceAtLeast(0)
                        }
                    } else {
                        if (i < privateIndex) privateIndex -= 1
                        if (privateIndex > currentList.lastIndex) {
                            privateIndex = currentList.lastIndex.coerceAtLeast(0)
                        }
                    }
                    t.destroy()
                    tabsChanged()
                }
            }
        }
        val nowList = windowTabs(if (agentRunning) agentPinnedPrivate else current.isPrivate)
        if (agentTabId == id || nowList.none { it.id == agentTabId }) {
            agentTabId = nowList.getOrNull(if (agentPinnedPrivate) privateIndex else normalIndex)?.id
        }
        lastSnapTab = -1
        val now = nowList.firstOrNull { it.id == agentTabId }
            ?: return@asAgent "Closed tab t" + id + ".\n" + listTabs()
        "Closed tab t" + id + ".\n" + listTabs() +
            "You are now in tab t" + now.id + ". Call snapshot to see it.\n"
    }

    companion object {
        private var sharedRuntimeInstance: GeckoRuntime? = null

        /** GeckoRuntime must be created once per process. */
        private fun sharedRuntime(context: Context): GeckoRuntime {
            val existing = sharedRuntimeInstance
            if (existing != null) return existing
            // The web API lets the add-on site (addons.mozilla.org) install add-ons directly.
            val settings = GeckoRuntimeSettings.Builder()
                .extensionsWebAPIEnabled(true)
                .build()
            val created = GeckoRuntime.create(context.applicationContext, settings)
            sharedRuntimeInstance = created
            return created
        }
    }
}
