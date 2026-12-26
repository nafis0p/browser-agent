package app.browseragent.browser

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.browseragent.agent.VideoHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.TranslationsController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.coroutines.resume

internal const val NATIVE_APP = "browser"
private const val MAX_PDF_BYTES = 64 * 1024 * 1024
private const val MAX_PDF_CHECK_TRIES = 5

/**
 * Why a page is not shown normally. The kind is "network" (offline or connection failed),
 * "notfound" (the site answered HTTP 404) or "site" (the address itself does not exist).
 */
class PageError(val kind: String, val url: String)

private fun JsonObject.str(k: String): String = (this[k] as? JsonPrimitive)?.contentOrNull ?: ""

/**
 * One browser tab: its own Firefox session and its own connection to the page scripts.
 * The BrowserController keeps the list of tabs and decides which one is shown.
 *
 * A tab that is asleep has no Firefox session running (it was restored from the last run, or
 * it was not used for a while) and keeps only its address. It wakes up when it is shown.
 *
 * A private tab (isPrivate) uses a private Firefox session: its cookies, cache and site data
 * live in memory only and are gone when it closes. It is never added to the browsing history,
 * never saved for the next start and never put to sleep.
 *
 * A popup tab (isPopup) was opened by a page with window.open (for example a sign-in window). Its
 * session is attached by Firefox itself, and the page that opened it (openerId) can close it again.
 */
class BrowserTab internal constructor(
    val id: Int,
    private val owner: BrowserController,
    private val runtime: GeckoRuntime,
    restoredUrl: String? = null,
    restoredTitle: String = "",
    val isPrivate: Boolean = false,
    isPopup: Boolean = false,
    val openerId: Int = -1,
    restoredGroup: Int = -1,
) {
    private fun newSession(): GeckoSession = GeckoSession(
        GeckoSessionSettings.Builder()
            .usePrivateMode(isPrivate)
            // Media keeps running when another tab is shown or the app is in the background;
            // the background playback setting decides when the browser pauses it instead.
            .suspendMediaWhenInactive(false)
            .build(),
    )

    /** The Firefox session. A tab that went to sleep gets a fresh one for its next wake-up. */
    var session = newSession()
        private set

    var url by mutableStateOf("about:blank")
    var title by mutableStateOf("")
    var progress by mutableStateOf(0)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var canBack by mutableStateOf(false)
        private set
    var canForward by mutableStateOf(false)
        private set
    var desktopMode by mutableStateOf(false)
        private set

    /** True while this tab shows the start page instead of a web page. */
    var isHome by mutableStateOf(true)
        private set

    /** The tab group this tab belongs to, or -1 when it is in no group. */
    var groupId by mutableStateOf(restoredGroup)
        private set

    internal fun setGroup(id: Int) {
        groupId = id
    }

    /** Set when the page could not be loaded or does not exist (404). */
    var pageError by mutableStateOf<PageError?>(null)
        private set

    /** The zoom of the page in this tab (1.0 is normal). It is remembered per site. */
    var zoom by mutableStateOf(1.0)
        private set

    /** True while the user scrolls down (the toolbar hides) and false when scrolling up. */
    var scrollingDown by mutableStateOf(false)
        private set

    /** True while a video or page of this tab is shown full screen. */
    var fullscreen by mutableStateOf(false)
        private set

    /** True while the page shows a video (a watch page, or a page with a video element). */
    var hasVideo by mutableStateOf(false)
        private set

    /** True while the page is shown in Reader mode. */
    var readerActive by mutableStateOf(false)
        private set

    /** True while Reader mode's article is scrolled to its top (its own scroll container). */
    var readerAtTop by mutableStateOf(true)
        private set

    /** True while the page shows a PDF in Firefox's built-in PDF.js viewer. */
    var isPdf by mutableStateOf(false)
        private set

    /** True while Firefox's on-device translation is showing the page in another language. */
    var translationActive by mutableStateOf(false)
        private set

    /** True while the translation engine is preparing or downloading its language model. */
    var translationBusy by mutableStateOf(false)
        private set

    /** The language pair currently requested or shown (BCP 47 codes). */
    var translationFrom by mutableStateOf("")
        private set
    var translationTo by mutableStateOf("")
        private set

    /** Language tag Firefox detected for the page (used to pick the "from" language). */
    var translationDetected by mutableStateOf("")
        private set

    /** A short explanation shown in the translate dialog when something failed. */
    var translationError by mutableStateOf("")
        private set

    /** True while this tab is playing audio or video (used for background playback). */
    var mediaPlaying by mutableStateOf(false)
        private set

    /** Title and artist reported by the page's media session (shown in the media notification). */
    var mediaTitle by mutableStateOf("")
        private set
    var mediaArtist by mutableStateOf("")
        private set

    /** The page's media session, kept so the media notification can pause or stop playback. */
    private var mediaSession: MediaSession? = null

    /** How far the page is scrolled down, in pixels (reported by Firefox). */
    @Volatile
    internal var scrollOffset = 0

    /** False as soon as the page is scrolled down (reported by the page script). */
    @Volatile
    internal var domAtTop = true

    /** The last time the tab was shown or left. Tabs that stay unused go to sleep. */
    @Volatile
    internal var lastUsed = System.currentTimeMillis()

    /** The last time a page started or finished loading in this tab. */
    @Volatile
    internal var lastLoadAt = 0L

    private val json = Json { ignoreUnknownKeys = true }
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var loading = false
    private var opened = false
    private var navigationSeq = 0
    private var pdfCheckSeq = 0

    // A popup session is attached by Firefox itself, so it must not be opened a second time.
    private var openedByEngine = isPopup
    private var pendingUrl: String? = null
    private var cookieSite = ""

    // When Firefox last reported that a page could not be loaded.
    private var lastErrorAt = 0L

    // Where the pieces of an offline copy of the page are written while it is being saved.
    private var captureOut: OutputStream? = null

    /** One content-script connection (the top page or an iframe). */
    private class Frame(val port: WebExtension.Port) {
        var ready = false
        var isTop = false
        var url = ""
    }

    private fun isTopOrTopFrame(port: WebExtension.Port): Boolean =
        frames.firstOrNull { it.port === port }?.isTop == true

    private val frames = ArrayList<Frame>()
    private var subFrames: List<Frame> = emptyList()
    private val replies = HashMap<Int, CompletableDeferred<JSONObject>>()
    private val replyFrames = HashMap<Int, Frame>()
    private var nextRid = 1

    private val portDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            val m = message as? JSONObject ?: return
            when (m.optString("type")) {
                "hello" -> {
                    val f = frames.firstOrNull { it.port === port }
                    if (f != null) {
                        f.ready = true
                        f.isTop = m.optBoolean("top")
                        f.url = m.optString("url")
                    }
                    sendAskAiState(port)
                    sendBackgroundPlaybackState(port)
                }
                "reply" -> {
                    replies[m.optInt("rid")]?.complete(m.optJSONObject("data") ?: JSONObject())
                }
                "capchunk" -> {
                    runCatching { captureOut?.write(m.optString("part").toByteArray(Charsets.UTF_8)) }
                }
                "zoom" -> {
                    zoom = m.optDouble("value", 1.0)
                }
                // The page shows a video, or no longer does.
                "video" -> {
                    hasVideo = m.optBoolean("present")
                }
                // Reader mode was turned on or off from the page's own Exit button.
                "reader" -> {
                    if (isTopOrTopFrame(port)) {
                        val on = m.optBoolean("active")
                        readerActive = on
                        readerAtTop = if (on) m.optBoolean("top", true) else true
                    }
                }
                // The Reader mode article scrolled to or away from its top.
                "readerscroll" -> {
                    if (isTopOrTopFrame(port)) readerAtTop = m.optBoolean("top", true)
                }
                // The user tapped the Ask AI button on a video (the port is the frame that owns it).
                "askvideo" -> {
                    if (owner.askAiAllowed(this@BrowserTab)) {
                        VideoHub.asked(this@BrowserTab, port, m)
                    } else {
                        sendAskAiState(port)
                    }
                }
                // The page has a login form (or no longer has one).
                "loginform" -> {
                    LoginHub.formSeen(this@BrowserTab, m.optString("origin"), m.optBoolean("present"), port)
                }
                // The user submitted a login. A private tab never offers to save it.
                "login" -> {
                    if (!isPrivate) {
                        LoginHub.submitted(this@BrowserTab, m.optString("origin"), m.optString("user"), m.optString("pass"))
                    }
                }
                "page" -> {
                    val pageUrl = m.optString("url")
                    val pageTitle = m.optString("title")
                    if (pageTitle.isNotEmpty()) title = pageTitle
                    // The address the page really has now (after redirects).
                    if (pageUrl.isNotBlank() && pageUrl != "about:blank") url = pageUrl
                    if (m.optInt("status", 0) == 404) {
                        pageError = PageError("notfound", pageUrl)
                    } else if (!isPrivate) {
                        // What is read in a private tab never goes into the history.
                        owner.recordPage(pageUrl, pageTitle)
                    }
                    owner.tabsChanged()
                }
                "scroll" -> {
                    domAtTop = m.optBoolean("top", true)
                }
                "scrolldir" -> {
                    scrollingDown = m.optBoolean("down", false)
                }
                "user" -> {
                    val label = m.optString("label")
                    val text = when (m.optString("kind")) {
                        "click" -> "clicked '" + label + "'"
                        "changed" -> "changed '" + label + "' to '" + m.optString("value") + "'"
                        "typed" -> "typed in '" + label + "' (hidden)"
                        "submit" -> "submitted a form ('" + label + "')"
                        else -> m.optString("kind") + " '" + label + "'"
                    }
                    if (owner.current === this@BrowserTab && !isPrivate) owner.noteUser(text)
                }
            }
        }

        override fun onDisconnect(port: WebExtension.Port) {
            LoginHub.frameGone(this@BrowserTab, port)
            val gone = frames.filter { it.port === port }
            frames.removeAll { it.port === port }
            // A question this page was asked will never be answered now: fail it at once instead
            // of letting the caller wait for the timeout.
            for ((rid, f) in replyFrames.toList()) {
                if (gone.any { it === f }) {
                    replyFrames.remove(rid)
                    replies.remove(rid)?.completeExceptionally(IllegalStateException("The page changed."))
                }
            }
        }
    }

    internal val messageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            frames.add(Frame(port))
            port.setDelegate(portDelegate)
        }
    }

    /** Connects a Firefox session to this tab (done for the first session and after every reset). */
    private fun wireSession(s: GeckoSession) {
        owner.newSelectionDelegate()?.let { s.setSelectionActionDelegate(it) }
        s.setContentDelegate(
            object : GeckoSession.ContentDelegate {
                // The page painted its first frame: the cover over the old page can go.
                override fun onFirstComposite(session: GeckoSession) {
                    owner.pagePainted(this@BrowserTab)
                }

                // A response Firefox cannot show (a ZIP, an APK, an attachment) is a download.
                override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                    owner.startDownload(response.uri, response.headers, response.body)
                }

                // The page asks to be shown full screen (usually a video), or leaves full screen.
                override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                    fullscreen = fullScreen
                }

                // The page closes its own window (window.close, for example after a sign-in popup is done).
                override fun onCloseRequest(session: GeckoSession) {
                    owner.closeRequested(this@BrowserTab)
                }

                // The process of the page crashed, or Android ended it to free memory: without a
                // new session the page stays frozen for good.
                override fun onCrash(session: GeckoSession) {
                    owner.reviveTab(this@BrowserTab)
                }

                override fun onKill(session: GeckoSession) {
                    owner.reviveTab(this@BrowserTab)
                }

                // Long press on a link or an image: the screen shows a menu for it.
                override fun onContextMenu(
                    session: GeckoSession,
                    screenX: Int,
                    screenY: Int,
                    element: GeckoSession.ContentDelegate.ContextElement,
                ) {
                    val link = element.linkUri?.takeIf { it.isNotBlank() }
                    val image = if (element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE) {
                        element.srcUri?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                    if (link == null && image == null) return
                    val label = (element.title ?: element.altText ?: "").ifBlank { link ?: image ?: "" }
                    owner.showContextMenu(ContextInfo(link, image, label))
                }
            },
        )

        s.setProgressDelegate(
            object : GeckoSession.ProgressDelegate {
                override fun onPageStart(session: GeckoSession, url: String) {
                    loading = true
                    isLoading = true
                    progress = 0
                    // Firefox may start its own error page right after reporting a failed load.
                    if (System.currentTimeMillis() - lastErrorAt > 1000) pageError = null
                    scrollOffset = 0
                    domAtTop = true
                    scrollingDown = false
                    hasVideo = false
                    readerActive = false
                    readerAtTop = true
                    isPdf = false
                    resetTranslation()
                    navigationSeq++
                    pdfCheckSeq++
                    zoom = 1.0
                    lastLoadAt = System.currentTimeMillis()
                    this@BrowserTab.url = url
                    val newCookieSite = SitePermissions.siteOf(url)
                    if (newCookieSite != cookieSite) {
                        clearIfCookiesBlocked(cookieSite)
                        clearIfForgetOnClose(cookieSite)
                    }
                    cookieSite = newCookieSite
                    LoginHub.tabNavigated(this@BrowserTab)
                    if (owner.current === this@BrowserTab && !isPrivate) owner.noteUser("opened " + url.take(100))
                }

                override fun onPageStop(session: GeckoSession, success: Boolean) {
                    loading = false
                    isLoading = false
                    progress = 100
                    lastLoadAt = System.currentTimeMillis()
                    if (success) clearIfCookiesBlocked(SitePermissions.siteOf(this@BrowserTab.url).ifBlank { cookieSite })
                    if (success) schedulePdfCheck(session)
                    owner.tabsChanged()
                }

                override fun onProgressChange(session: GeckoSession, value: Int) {
                    progress = value
                }
            },
        )
        s.setNavigationDelegate(
            object : GeckoSession.NavigationDelegate {
                // Every load request passes here first: links that belong to another app (intent:,
                // market:, whatsapp: ...) and, when allowed, web links that an app handles are given
                // to that app instead of loading.
                override fun onLoadRequest(
                    session: GeckoSession,
                    request: GeckoSession.NavigationDelegate.LoadRequest,
                ): GeckoResult<AllowOrDeny>? {
                    val handled = AppLinkHub.intercept(
                        this@BrowserTab,
                        request.uri,
                        request.hasUserGesture,
                        request.isRedirect,
                        request.isDirectNavigation,
                    )
                    return if (handled) GeckoResult.fromValue(AllowOrDeny.DENY) else null
                }

                // A page opens a new window (window.open, a sign-in popup): it becomes a new tab.
                override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                    val popup = owner.createPopupTab(this@BrowserTab)
                    return GeckoResult.fromValue(popup?.session)
                }

                // The address of the page changed. This also reports redirects and pages that
                // change their own address, so the address bar shows where the page really is.
                override fun onLocationChange(
                    session: GeckoSession,
                    url: String?,
                    perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                    hasUserGesture: Boolean,
                ) {
                    if (!url.isNullOrBlank() && url != "about:blank") {
                        this@BrowserTab.url = url
                        owner.tabsChanged()
                    }
                }

                override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                    canBack = canGoBack
                }

                override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                    canForward = canGoForward
                }

                // Only a load that really failed (no connection, unknown site, bad certificate)
                // shows the error page. A page that merely ended oddly, such as an image, does not.
                override fun onLoadError(
                    session: GeckoSession,
                    uri: String?,
                    error: WebRequestError,
                ): GeckoResult<String> {
                    lastErrorAt = System.currentTimeMillis()
                    val kind = when (error.code) {
                        // The host name could not be resolved. If the phone has no working internet
                        // connection that is the cause; otherwise the site itself does not exist
                        // (or the address has a typo), which is not the same as being offline.
                        WebRequestError.ERROR_UNKNOWN_HOST ->
                            if (owner.hasInternetConnection()) "site" else "network"
                        else -> "network"
                    }
                    pageError = PageError(kind, uri ?: this@BrowserTab.url)
                    return GeckoResult.fromValue<String>(null)
                }
            },
        )
        s.setScrollDelegate(
            object : GeckoSession.ScrollDelegate {
                override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                    scrollOffset = scrollY
                }
            },
        )
        // Firefox Translations reports the detected page language and the progress of the
        // on-device translation here. The page text never leaves the phone.
        s.setTranslationsSessionDelegate(
            object : TranslationsController.SessionTranslation.Delegate {
                override fun onTranslationStateChange(
                    session: GeckoSession,
                    translationState: TranslationsController.SessionTranslation.TranslationState?,
                ) {
                    handler.post {
                        if (session === this@BrowserTab.session) applyTranslationState(translationState)
                    }
                }
            },
        )
        s.setMediaSessionDelegate(
            object : MediaSession.Delegate {
                override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
                    this@BrowserTab.mediaSession = mediaSession
                }

                override fun onMetadata(
                    session: GeckoSession,
                    mediaSession: MediaSession,
                    meta: MediaSession.Metadata,
                ) {
                    this@BrowserTab.mediaSession = mediaSession
                    mediaTitle = (meta.title ?: "").trim()
                    mediaArtist = (meta.artist ?: "").trim()
                    if (mediaPlaying) owner.onMediaChanged(this@BrowserTab)
                }

                override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
                    this@BrowserTab.mediaSession = mediaSession
                    updateMediaPlaying(true)
                }

                override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
                    this@BrowserTab.mediaSession = mediaSession
                    updateMediaPlaying(false)
                }

                override fun onStop(session: GeckoSession, mediaSession: MediaSession) {
                    if (this@BrowserTab.mediaSession === mediaSession) this@BrowserTab.mediaSession = null
                    mediaTitle = ""
                    mediaArtist = ""
                    updateMediaPlaying(false)
                }

                override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
                    if (this@BrowserTab.mediaSession === mediaSession) {
                        this@BrowserTab.mediaSession = null
                        mediaTitle = ""
                        mediaArtist = ""
                    }
                    updateMediaPlaying(false)
                }
            },
        )
    }

    /** Records whether this tab is playing media and tells the controller (for the notification). */
    private fun updateMediaPlaying(playing: Boolean) {
        if (mediaPlaying == playing) return
        mediaPlaying = playing
        owner.onMediaChanged(this)
    }

    // ---------------------------------------------------------------- on-device translation

    private fun resetTranslation() {
        translationActive = false
        translationBusy = false
        translationFrom = ""
        translationTo = ""
        translationDetected = ""
        translationError = ""
    }

    private fun applyTranslationState(state: TranslationsController.SessionTranslation.TranslationState?) {
        if (state == null) return
        val detected = state.detectedLanguages?.docLangTag
        if (!detected.isNullOrBlank()) translationDetected = detected

        val pair = state.requestedTranslationPair
        val from = pair?.fromLanguage
        val to = pair?.toLanguage
        val hasPair = !from.isNullOrBlank() && !to.isNullOrBlank()
        if (hasPair) {
            translationFrom = from.orEmpty()
            translationTo = to.orEmpty()
        }

        val err = state.error
        if (!err.isNullOrBlank()) {
            translationError = translationStateErrorText(err)
            translationBusy = false
        }

        val changed = state.hasVisibleChange == true
        translationActive = changed
        translationBusy = when {
            changed -> false
            !err.isNullOrBlank() -> false
            hasPair -> {
                translationError = ""
                true
            }
            else -> false
        }
    }

    private fun translationStateErrorText(raw: String): String = when {
        raw.contains("download", true) || raw.contains("network", true) ->
            "Could not download the language model. Check your connection and try again."
        raw.contains("support", true) ->
            "This page's language cannot be translated on this device."
        else -> "Could not translate this page. Try again."
    }

    private fun translationExceptionText(error: Throwable): String =
        when ((error as? TranslationsController.TranslationsException)?.code) {
            TranslationsController.TranslationsException.ERROR_ENGINE_NOT_SUPPORTED ->
                "Translation is not supported on this device."
            TranslationsController.TranslationsException.ERROR_ENGINE_DEACTIVATED ->
                "Translation is not available."
            TranslationsController.TranslationsException.ERROR_LANGUAGE_NOT_SUPPORTED ->
                "This language pair is not supported."
            TranslationsController.TranslationsException.ERROR_MODEL_DOWNLOAD_REQUIRED ->
                "The language model needs to be downloaded first."
            TranslationsController.TranslationsException.ERROR_MODEL_COULD_NOT_RETRIEVE ->
                "Could not load the language model. Try again."
            TranslationsController.TranslationsException.ERROR_MODEL_COULD_NOT_DOWNLOAD ->
                "Could not download the language model. Check your connection and try again."
            TranslationsController.TranslationsException.ERROR_COULD_NOT_RESTORE ->
                "Could not show the original page."
            TranslationsController.TranslationsException.ERROR_COULD_NOT_TRANSLATE ->
                "Could not translate this page."
            else -> "Could not translate this page. Check your connection and try again."
        }

    /**
     * Translates the current page on the phone with Firefox Translations (Mozilla Bergamot).
     * A missing language model is downloaded once; the page text itself is never uploaded.
     */
    fun translatePage(from: String, to: String) {
        if (isHome || pageError != null || !opened) return
        val translation = session.sessionTranslation
        if (translation == null) {
            translationError = "Translation is not available in this tab."
            return
        }
        translationError = ""
        translationBusy = true
        translationFrom = from
        translationTo = to
        val options = TranslationsController.SessionTranslation.TranslationOptions.Builder()
            .downloadModel(true)
            .build()
        try {
            translation.translate(from, to, options).accept(
                { _ -> },
                { error ->
                    handler.post {
                        if (session === this@BrowserTab.session) {
                            translationBusy = false
                            translationError = translationExceptionText(error ?: RuntimeException())
                        }
                    }
                },
            )
        } catch (e: Exception) {
            translationBusy = false
            translationError = translationExceptionText(e)
        }
    }

    /** Puts the original, untranslated page back. */
    fun restoreOriginalPage() {
        if (!opened) return
        val translation = session.sessionTranslation ?: return
        translationError = ""
        translationBusy = true
        try {
            translation.restoreOriginalPage().accept(
                { _ ->
                    handler.post {
                        if (session === this@BrowserTab.session) {
                            translationBusy = false
                            translationActive = false
                            translationFrom = ""
                            translationTo = ""
                        }
                    }
                },
                { error ->
                    handler.post {
                        if (session === this@BrowserTab.session) {
                            translationBusy = false
                            translationError = translationExceptionText(error ?: RuntimeException())
                        }
                    }
                },
            )
        } catch (e: Exception) {
            translationBusy = false
            translationError = translationExceptionText(e)
        }
    }

    /** Pauses the page's media (used by the media notification and when leaving the app). */
    internal fun pauseMedia() {
        val ms = mediaSession ?: return
        runCatching { ms.pause() }
    }

    /** Stops the page's media (used by the media notification). */
    internal fun stopMedia() {
        val ms = mediaSession ?: return
        runCatching { if (ms.isActive) ms.stop() }
    }

    internal fun hasMediaSession(): Boolean = mediaSession != null

    /** Forgets the media state when the page (its session) is gone. */
    private fun clearMedia() {
        val wasPlaying = mediaPlaying
        mediaPlaying = false
        mediaTitle = ""
        mediaArtist = ""
        mediaSession = null
        if (wasPlaying) owner.onMediaChanged(this)
    }

    init {
        wireSession(session)

        if (isPopup) {
            // The engine loads the page of a popup by itself.
            isHome = false
        } else if (!restoredUrl.isNullOrBlank()) {
            // A tab restored from the last run: it shows its old address and loads when it is opened.
            url = restoredUrl
            title = restoredTitle
            isHome = false
            pendingUrl = restoredUrl
        }
    }

    // ---------------------------------------------------------------- setup and navigation

    internal fun isOpened(): Boolean = opened

    /** True while the tab has no running Firefox session (it wakes up when it is shown). */
    fun isAsleep(): Boolean = !opened

    /** Starts the Firefox session of a tab that was asleep. Called when the tab is shown. */
    internal fun ensureOpen(ext: WebExtension?) {
        if (opened) return
        opened = true
        if (openedByEngine) {
            openedByEngine = false
        } else {
            session.open(runtime)
        }
        if (ext != null) installBridge(ext)
        if (owner.extensionReady) onExtensionReady()
    }

    /**
     * Throws the Firefox session away and prepares a fresh one. The tab keeps its address and
     * loads it again when it is opened. Used to free memory and to recover a frozen page. If the
     * tab is shown, the screen must let go of the old session before this is called.
     */
    internal fun resetSession() {
        val keep = if (isHome) "" else url
        clearMedia()
        clearClosedSiteData()
        handler.removeCallbacksAndMessages(null)
        if (opened) runCatching { session.close() }
        frames.clear()
        subFrames = emptyList()
        for (d in replies.values.toList()) {
            d.completeExceptionally(IllegalStateException("The page was thrown away."))
        }
        replies.clear()
        replyFrames.clear()
        opened = false
        openedByEngine = false
        loading = false
        owner.extensions.forget(id)
        session = newSession()
        wireSession(session)
        canBack = false
        canForward = false
        isLoading = false
        progress = 0
        pageError = null
        scrollOffset = 0
        domAtTop = true
        scrollingDown = false
        fullscreen = false
        hasVideo = false
        readerActive = false
        readerAtTop = true
        isPdf = false
        resetTranslation()
        navigationSeq++
        pdfCheckSeq++
        zoom = 1.0
        LoginHub.tabNavigated(this)
        pendingUrl = if (keep.isBlank() || keep == "about:blank") null else keep
    }

    /**
     * Frees the memory of a tab that is not shown: the Firefox session is closed and the tab keeps
     * only its address and title. It loads the page again when it is shown. Never call this for
     * the tab that is shown. A private tab never sleeps (its cookies would be lost).
     */
    internal fun sleep() {
        if (!opened || isPrivate) return
        // A load that has hung for a long time does not keep the tab awake.
        if (loading && System.currentTimeMillis() - lastLoadAt < 30_000) return
        resetSession()
    }

    /** The tab that is shown is active, every other tab is inactive. */
    internal fun setActive(active: Boolean) {
        if (opened) session.setActive(active)
    }

    private fun sendAskAiState(port: WebExtension.Port) {
        runCatching {
            port.postMessage(
                JSONObject()
                    .put("op", "ask_ai")
                    .put("enabled", owner.askAiAllowed(this@BrowserTab))
                    .put("remember", owner.askAiRememberPosition()),
            )
        }
    }

    /** Tells the page scripts of this tab whether the Ask AI button on videos is allowed now. */
    internal fun refreshAskAi() {
        if (!opened) return
        for (f in frames.toList()) sendAskAiState(f.port)
    }

    /** Tells the page of this tab whether background playback is on (it keeps the page visible). */
    private fun sendBackgroundPlaybackState(port: WebExtension.Port) {
        runCatching {
            port.postMessage(
                JSONObject()
                    .put("op", "background_playback")
                    .put("enabled", owner.backgroundPlaybackAllowed()),
            )
        }
    }

    /** Tells the page scripts of this tab whether background playback changed. */
    internal fun refreshBackgroundPlayback() {
        if (!opened) return
        for (f in frames.toList()) sendBackgroundPlaybackState(f.port)
    }

    /**
     * Asks Firefox whether the document now shown is a PDF. PDF.js starts its viewer a moment
     * after the page reports that it stopped loading, so a negative answer is tried again for a
     * few seconds.
     */
    private fun schedulePdfCheck(s: GeckoSession) {
        val seq = ++pdfCheckSeq
        fun attempt(tries: Int) {
            handler.post {
                if (seq != pdfCheckSeq || s !== session || !opened || isHome || pageError != null) return@post
                try {
                    s.isPdfJs().accept(
                        { yes ->
                            handler.post {
                                if (seq != pdfCheckSeq || s !== session) return@post
                                if (yes == true) {
                                    isPdf = true
                                } else if (tries < MAX_PDF_CHECK_TRIES) {
                                    handler.postDelayed({ attempt(tries + 1) }, 350L * (tries + 1))
                                } else {
                                    isPdf = false
                                }
                            }
                        },
                        {
                            handler.post {
                                if (seq == pdfCheckSeq && s === session) isPdf = false
                            }
                        },
                    )
                } catch (e: Exception) {
                    if (seq == pdfCheckSeq && s === session) isPdf = false
                }
            }
        }
        attempt(0)
    }

    internal fun installBridge(ext: WebExtension) {
        session.webExtensionController.setMessageDelegate(ext, messageDelegate, NATIVE_APP)
    }

    /** Called when the page-script extension is installed: starts a load that was waiting. */
    internal fun onExtensionReady() {
        val u = pendingUrl
        pendingUrl = null
        if (u != null) session.loadUri(u)
    }

    /** Main thread only. The address must already be normalized. */
    fun load(target: String) {
        isHome = false
        isPdf = false
        navigationSeq++
        pdfCheckSeq++
        pageError = null
        if (opened && owner.extensionReady) session.loadUri(target) else pendingUrl = target
    }

    fun showHome() {
        isHome = true
        isPdf = false
        readerActive = false
        readerAtTop = true
        stopReader()
        resetTranslation()
        navigationSeq++
        pdfCheckSeq++
        owner.tabsChanged()
    }

    /** Takes Reader mode off the page without reloading it (used when going to the start page). */
    private fun stopReader() {
        val top = frames.lastOrNull { it.ready && it.isTop } ?: return
        runCatching { top.port.postMessage(JSONObject().put("op", "reader").put("on", false).put("rid", 0)) }
    }

    fun dismissError() {
        pageError = null
    }

    fun back() {
        if (isHome && url != "about:blank") {
            isHome = false
        } else {
            navigationSeq++
            session.goBack()
        }
    }

    /** Goes back in the session history only (used by the agent). */
    fun goBackNow() {
        navigationSeq++
        session.goBack()
    }

    fun forward() {
        navigationSeq++
        session.goForward()
    }

    /**
     * Reloads the page. A load that has only just begun (for example a link that was just tapped)
     * is not interrupted. If the reload does not make anything happen, the page process is stuck
     * and a fresh session is started.
     */
    fun reload() {
        val now = System.currentTimeMillis()
        if (loading && now - lastLoadAt < 2000) return
        pageError = null
        navigationSeq++
        val before = lastLoadAt
        session.reload()
        handler.postDelayed(
            {
                if (opened && lastLoadAt == before) owner.reviveTab(this)
            },
            4000,
        )
    }

    fun stop() {
        session.stop()
    }

    /** Leaves full screen (the back button does this). */
    fun exitFullscreen() {
        if (opened) session.exitFullScreen()
        fullscreen = false
    }

    fun setDesktop(enabled: Boolean) {
        desktopMode = enabled
        val s = session.settings
        s.setUserAgentMode(
            if (enabled) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE,
        )
        s.setViewportMode(
            if (enabled) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE,
        )
        navigationSeq++
        session.reload()
    }

    fun destroy() {
        LoginHub.tabClosed(this)
        clearMedia()
        clearClosedSiteData()
        handler.removeCallbacksAndMessages(null)
        owner.extensions.forget(id)
        if (opened) session.close()
    }

    internal val siteSettings get() = owner.siteSettings

    private fun clearSiteData(site: String) {
        if (site.isNotBlank()) owner.extensions.siteData.clearCookiesAndData(site) {}
    }

    /** Removes the cookies and stored data of the site when the user chose to block them there. */
    private fun clearIfCookiesBlocked(site: String) {
        if (site.isNotBlank() && owner.siteSettings.blockCookies(site)) clearSiteData(site)
    }

    /** Removes the site's data when the user chose "Forget me when I close the site". */
    private fun clearIfForgetOnClose(site: String) {
        if (site.isNotBlank() && owner.siteSettings.forgetOnClose(site)) clearSiteData(site)
    }

    /** The tab (and its site) is going away: clear its data if the user asked to block or forget it. */
    internal fun clearClosedSiteData() {
        val site = cookieSite
        if (site.isBlank()) return
        if (owner.siteSettings.blockCookies(site) || owner.siteSettings.forgetOnClose(site)) {
            clearSiteData(site)
        }
    }

    // ---------------------------------------------------------------- page zoom

    /**
     * Zooms the page (1.0 is normal, between 0.3 and 3.0). The page script applies it and
     * remembers it for the whole site.
     */
    fun chooseZoom(value: Double) {
        val v = value.coerceIn(0.3, 3.0)
        zoom = v
        val top = frames.firstOrNull { it.ready && it.isTop } ?: return
        runCatching { top.port.postMessage(JSONObject().put("op", "zoom").put("value", v).put("rid", 0)) }
    }

    // ---------------------------------------------------------------- reader mode and PiP

    /**
     * Turns Reader mode on or off on the page. Returns the page script's answer (ok, active, msg),
     * or null when the page cannot be read.
     */
    suspend fun setReader(enabled: Boolean): JSONObject? {
        if (isHome || pageError != null) return null
        val top = topFrame() ?: return null
        val data = ask(top, JSONObject().put("op", "reader").put("on", enabled), 8000) ?: return null
        if (data.optBoolean("ok")) {
            readerActive = data.optBoolean("active", enabled)
            readerAtTop = if (readerActive) data.optBoolean("top", true) else true
        }
        return data
    }

    /**
     * Prepares the page's video for Android's picture-in-picture window. The answer has ok, width
     * and height (the video's shape) when a video was found.
     */
    suspend fun preparePip(): JSONObject? {
        if (isHome || pageError != null) return null
        val top = topFrame() ?: return null
        return ask(top, JSONObject().put("op", "pip").put("on", true), 8000)
    }

    /** Puts the page back the way it was after leaving the picture-in-picture window. */
    fun exitPip() {
        val top = frames.lastOrNull { it.ready && it.isTop } ?: return
        runCatching { top.port.postMessage(JSONObject().put("op", "pip").put("on", false).put("rid", 0)) }
    }

    // ---------------------------------------------------------------- saved logins

    /**
     * Puts a saved login into the login form of the page. The page never keeps it. port is the
     * frame with the form (when it came from an iframe); without it the top frame is used.
     */
    fun fillLogin(user: String, pass: String, port: WebExtension.Port? = null): Boolean {
        val target = if (port != null) {
            frames.firstOrNull { it.ready && it.port === port }
        } else {
            frames.lastOrNull { it.ready && it.isTop } ?: frames.lastOrNull { it.ready }
        } ?: return false
        return runCatching {
            target.port.postMessage(JSONObject().put("op", "fill_login").put("user", user).put("pass", pass).put("rid", 0))
            true
        }.getOrDefault(false)
    }

    // ---------------------------------------------------------------- video captions

    /**
     * Reads the captions of a video. target says which one ({kind: youtube, id} or {kind: dom, n});
     * from is the frame of the page that owns the video (the one that sent the Ask AI tap). Without
     * them the main video of the page is read. The answer holds ok, title, lang, auto (true for
     * automatic captions), duration, source and segs, a list of [seconds, text]. Null when the page
     * does not answer.
     */
    suspend fun fetchTranscript(from: WebExtension.Port? = null, target: JSONObject? = null): JSONObject? {
        if (isHome || pageError != null) return null
        val frame = (if (from != null) frames.firstOrNull { it.port === from } else null) ?: topFrame() ?: return null
        val msg = JSONObject().put("op", "transcript")
        if (target != null) msg.put("target", target)
        return ask(frame, msg, 60_000)
    }

    // ---------------------------------------------------------------- PDF text for the AI

    /**
     * Reads the original bytes of the PDF shown in this tab through Firefox's PDF.js saver. The
     * response body is closed here. Returns null when the tab is not showing a PDF, the document
     * cannot be read, or it is larger than the limit.
     */
    suspend fun readPdfBytes(): ByteArray? {
        val start = withContext(Dispatchers.Main) {
            if (isHome || pageError != null || !opened) null else session to navigationSeq
        } ?: return null
        val s = start.first
        val nav = start.second
        fun same(): Boolean =
            s === session && nav == navigationSeq && opened && !isHome && pageError == null

        val pdf = withContext(Dispatchers.Main) {
            if (!same()) return@withContext false
            try {
                s.isPdfJs().awaitOrNull() == true && same()
            } catch (e: Exception) {
                false
            }
        }
        if (!pdf) return null
        val response = withContext(Dispatchers.Main) {
            if (!same()) return@withContext null
            try {
                s.getPdfFileSaver().save().awaitOrNull()
            } catch (e: Exception) {
                null
            }
        } ?: return null
        val body = response.body ?: return null
        return try {
            if (!withContext(Dispatchers.Main) { same() }) return null
            val bytes = withContext(Dispatchers.IO) {
                runCatching { response.setReadTimeoutMillis(60_000) }
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                var total = 0
                var tooBig = false
                body.use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_PDF_BYTES) {
                            tooBig = true
                            break
                        }
                        out.write(buf, 0, n)
                    }
                }
                if (tooBig) null else out.toByteArray()
            } ?: return null
            if (withContext(Dispatchers.Main) { same() }) bytes else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            runCatching { body.close() }
        }
    }

    /** Waits for a GeckoResult, or null when it fails or the caller is cancelled. */
    private suspend fun <T> GeckoResult<T>.awaitOrNull(): T? = suspendCancellableCoroutine { cont ->
        try {
            accept(
                { value -> if (cont.isActive) cont.resume(value) },
                { if (cont.isActive) cont.resume(null) },
            )
        } catch (e: Exception) {
            if (cont.isActive) cont.resume(null)
        }
    }

    // ---------------------------------------------------------------- find in page

    /**
     * Searches the page. A null query repeats the last search (next or previous match).
     * The callback gets (found, number of the current match, total number of matches).
     */
    internal fun findInPage(query: String?, backwards: Boolean, onResult: (Boolean, Int, Int) -> Unit) {
        if (!opened) return
        val flags = if (backwards) GeckoSession.FINDER_FIND_BACKWARDS else 0
        session.finder.find(query, flags).accept(
            { r -> if (r != null) onResult(r.found, r.current, r.total) },
            { },
        )
    }

    /** Removes the highlighted matches. */
    internal fun clearFind() {
        if (opened) session.finder.clear()
    }

    // ---------------------------------------------------------------- offline copy

    /**
     * Makes a self-contained copy of the page (style sheets, images and fonts included) and
     * writes it to the file. Returns the answer of the page script (ok, title, url, resources,
     * skipped) or null when the page cannot be saved.
     */
    suspend fun captureOffline(target: File): JSONObject? {
        if (isHome || pageError != null) return null
        val top = topFrame() ?: return null
        val out = withContext(Dispatchers.IO) { FileOutputStream(target) }
        captureOut = out
        try {
            return ask(top, JSONObject().put("op", "capture"), 150_000)
        } finally {
            captureOut = null
            runCatching { out.close() }
        }
    }

    // ---------------------------------------------------------------- agent API

    /** Text snapshot of the top page plus up to 6 iframes. */
    suspend fun snapshot(): String {
        if (isHome) {
            return "URL: about:home\nTitle: Start page\n<page_text untrusted>\n" +
                "The browser start page is showing; no web page is open. Use navigate to open a site.\n" +
                "</page_text>\nInteractive elements (use these ids):\n"
        }
        val err = pageError
        if (err != null) {
            val what = when (err.kind) {
                "notfound" -> "404 Not Found: this page does not exist."
                "site" -> "Site not found: this site's address does not exist."
                else -> "The page could not be loaded (network error)."
            }
            return "URL: " + err.url + "\nTitle: Error\n<page_text untrusted>\n" + what +
                " Open another address with navigate.\n</page_text>\nInteractive elements (use these ids):\n"
        }
        // The content script can miss one call while a page is still starting or while a
        // navigation is swapping the old page for the new one; the page itself is fine a moment
        // later, so try again before reporting a failure.
        val started = System.currentTimeMillis()
        var gotFrame: Frame? = null
        var gotData: JSONObject? = null
        var failure = "ERROR: the page did not respond. Try again."
        for (attempt in 0 until 3) {
            if (attempt > 0) delay(300L * attempt)
            // A navigation in progress: give it a moment to finish and connect its script.
            while (loading && System.currentTimeMillis() - started < 5000) delay(150)
            val left = 20_000L - (System.currentTimeMillis() - started)
            if (left <= 0) break
            val f = topFrame(minOf(if (attempt == 0) 6000L else 3000L, left))
            if (f == null) {
                failure = "ERROR: the page is not ready (browser bridge not connected yet). Wait a moment and call snapshot again."
                continue
            }
            val d = ask(f, JSONObject().put("op", "snapshot").put("prefix", ""), maxOf(1000L, minOf(8000L, left)))
            if (d == null) continue
            if (!d.optBoolean("ok", true)) {
                failure = "ERROR: " + d.optString("msg", "The page could not be read.")
                continue
            }
            gotFrame = f
            gotData = d
            break
        }
        val top = gotFrame ?: return failure
        val data = gotData ?: return failure

        val subs = frames.filter { it.ready && !it.isTop }.take(6)
        subFrames = subs
        val elements = data.optJSONArray("elements") ?: JSONArray()
        for ((i, f) in subs.withIndex()) {
            val d = ask(f, JSONObject().put("op", "snapshot").put("prefix", "f" + (i + 1)), 1500) ?: continue
            val els = d.optJSONArray("elements") ?: continue
            for (k in 0 until els.length()) {
                val o = els.optJSONObject(k) ?: continue
                o.put("frame", f.url.take(60))
                elements.put(o)
            }
        }
        data.put("elements", elements)

        val pageUrl = data.optString("url")
        if (pageUrl.isNotEmpty()) url = pageUrl
        return try {
            format(json.parseToJsonElement(data.toString()).jsonObject)
        } catch (e: Exception) {
            "ERROR: could not read the page."
        }
    }

    /** op: click, fill, select, enter or scroll. Returns the result plus a fresh snapshot. */
    suspend fun act(op: String, id: String, arg: String): String {
        if (isHome) return "ERROR: the start page is showing; open a site with navigate first."
        if (pageError != null) return "ERROR: this page failed to load; open another address with navigate."
        val frame: Frame? = if (op != "scroll" && id.startsWith("f")) {
            val n = id.drop(1).takeWhile { it.isDigit() }.toIntOrNull()
            if (n == null) null else subFrames.getOrNull(n - 1)
        } else {
            topFrame()
        }
        if (frame == null) return "ERROR: that element's frame is gone. Call snapshot and use fresh ids."

        val res = ask(frame, JSONObject().put("op", op).put("id", id).put("arg", arg), 8000)
            ?: return "ERROR: the page did not respond.\n\n" + snapshot()
        if (!res.optBoolean("ok")) return "ERROR: " + res.optString("msg") + "\n\n" + snapshot()
        settle()
        return "OK: " + res.optString("msg") + "\n\n" + snapshot()
    }

    /** Waits until the page has finished loading (at most about 15 seconds). */
    suspend fun settle() {
        delay(500)
        val start = System.currentTimeMillis()
        while (loading && System.currentTimeMillis() - start < 15_000) delay(150)
        delay(300)
    }

    // ---------------------------------------------------------------- internals

    private suspend fun topFrame(waitMs: Long = 6000): Frame? {
        val start = System.currentTimeMillis()
        while (true) {
            // The newest top frame: right after a navigation the old document's connection can
            // still linger for a moment, and its script can no longer answer.
            val f = frames.lastOrNull { it.ready && it.isTop }
            if (f != null) return f
            if (System.currentTimeMillis() - start >= waitMs) return null
            delay(150)
        }
    }

    private suspend fun ask(frame: Frame, msg: JSONObject, timeoutMs: Long): JSONObject? =
        withContext(Dispatchers.Main) {
            val rid = nextRid++
            msg.put("rid", rid)
            val d = CompletableDeferred<JSONObject>()
            replies[rid] = d
            replyFrames[rid] = frame
            try {
                frame.port.postMessage(msg)
                withTimeoutOrNull(timeoutMs) { d.await() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } finally {
                replies.remove(rid)
                replyFrames.remove(rid)
            }
        }

    private fun format(o: JsonObject): String {
        val sb = StringBuilder()
        sb.append("URL: ").append(o.str("url")).append('\n')
        sb.append("Title: ").append(o.str("title")).append('\n')
        sb.append("Scroll: ").append(o.str("scrollY")).append(" / ").append(o.str("scrollMax")).append('\n')
        sb.append("<page_text untrusted>\n").append(o.str("text")).append("\n</page_text>\n")
        sb.append("Interactive elements (use these ids):\n")
        val els = (o["elements"] as? JsonArray) ?: JsonArray(emptyList())
        for (el in els) {
            val e = el.jsonObject
            sb.append('[').append(e.str("id")).append("] ").append(e.str("role"))
            val label = e.str("label")
            if (label.isNotEmpty()) sb.append(' ').append('"').append(label).append('"')
            if (e.containsKey("value")) sb.append(" value=").append('"').append(e.str("value")).append('"')
            (e["checked"] as? JsonPrimitive)?.booleanOrNull?.let { sb.append(if (it) " checked" else " unchecked") }
            if (e.containsKey("disabled")) sb.append(" disabled")
            if (e.containsKey("href")) sb.append(" href=").append(e.str("href"))
            (e["options"] as? JsonArray)?.let { arr ->
                sb.append(" options=[")
                    .append(arr.joinToString(" | ") { (it as? JsonPrimitive)?.contentOrNull ?: "" })
                    .append(']')
            }
            if (e.containsKey("frame")) sb.append(" (iframe ").append(e.str("frame")).append(')')
            if (e.containsKey("off")) sb.append(" (offscreen)")
            sb.append('\n')
        }
        if ((o["truncated"] as? JsonPrimitive)?.booleanOrNull == true) {
            sb.append("(more elements omitted; scroll or act to reveal them)\n")
        }
        return sb.toString().take(16000)
    }
}
