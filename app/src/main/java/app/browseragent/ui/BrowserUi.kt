package app.browseragent.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.browseragent.agent.AgentViewModel
import app.browseragent.agent.Kind
import app.browseragent.agent.PdfHub
import app.browseragent.browser.BrowserController
import app.browseragent.browser.BrowserUiAction
import app.browseragent.data.AppPrefs
import app.browseragent.data.SEARCH_ENGINES
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlinx.coroutines.delay

internal enum class Page {
    BROWSER, HISTORY, CHATS, SETTINGS, TABS, DOWNLOADS, EXTENSIONS, ADDONS, OFFLINE, BOOKMARKS, PASSWORDS,
}

private fun titleOf(p: Page): String = when (p) {
    Page.HISTORY -> "History"
    Page.CHATS -> "AI chats"
    Page.SETTINGS -> "Settings"
    Page.TABS -> "Tabs"
    Page.DOWNLOADS -> "Downloads"
    Page.EXTENSIONS -> "Manage extensions"
    Page.ADDONS -> "Find extensions"
    Page.OFFLINE -> "Offline pages"
    Page.BOOKMARKS -> "Bookmarks"
    Page.PASSWORDS -> "Passwords"
    Page.BROWSER -> ""
}

/** The activity that a context belongs to. */
private fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

// ==================================================================== root

@Composable
fun AppRoot(
    vm: AgentViewModel,
    browser: BrowserController,
    prefs: AppPrefs,
    appForeground: Boolean = true,
    lockEpoch: Int = 0,
    onRequestPrivateUnlock: ((Boolean) -> Unit) -> Unit = { it(false) },
) {
    val ctx = LocalContext.current
    var page by remember { mutableStateOf(Page.BROWSER) }
    var aiOpen by remember { mutableStateOf(false) }
    // A starter prompt from the Ask AI widget waits here until the AI panel opens and takes it.
    var aiDraft by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var settingsStart by remember { mutableStateOf(SettingsStart.HOME) }

    // Private tabs stay covered until biometrics or the screen lock confirms it is the user.
    var privateUnlocked by remember { mutableStateOf(!prefs.lockPrivateTabs) }
    var privatePrompted by remember { mutableStateOf(false) }
    var privateUnlockInFlight by remember { mutableStateOf(false) }
    fun unlockPrivate() {
        if (privateUnlockInFlight) return
        privateUnlockInFlight = true
        onRequestPrivateUnlock { ok ->
            privateUnlockInFlight = false
            if (ok && prefs.lockPrivateTabs && browser.privateWindow) {
                privateUnlocked = true
                privatePrompted = false
            }
        }
    }
    // Turning the lock on or off takes effect at once.
    LaunchedEffect(prefs.lockPrivateTabs) {
        privateUnlocked = !prefs.lockPrivateTabs
        privatePrompted = false
    }
    // Leaving the private window re-arms the lock for the next visit.
    LaunchedEffect(browser.privateWindow) {
        if (!browser.privateWindow) {
            privateUnlocked = false
            privatePrompted = false
        }
    }
    // Going to the background locks the private window again for when the app returns.
    LaunchedEffect(lockEpoch) {
        if (lockEpoch > 0) {
            privateUnlocked = false
            privatePrompted = false
        }
    }
    val privateLocked = prefs.lockPrivateTabs && browser.privateWindow && !privateUnlocked
    LaunchedEffect(privateLocked, appForeground, privatePrompted) {
        if (privateLocked && appForeground && !privatePrompted && !privateUnlockInFlight) {
            privatePrompted = true
            unlockPrivate()
        }
    }
    val openPage: (Page) -> Unit = { target ->
        if (target == Page.SETTINGS) settingsStart = SettingsStart.HOME
        page = target
    }

    // A tap on the home screen widget brings the app forward and performs its action once.
    val uiRequest = browser.uiRequest
    LaunchedEffect(uiRequest) {
        val request = uiRequest ?: return@LaunchedEffect
        browser.clearUiAction(request)
        menuOpen = false
        when (request.action) {
            BrowserUiAction.FOCUS_ADDRESS -> {
                page = Page.BROWSER
                if (browser.current.fullscreen) browser.current.exitFullscreen()
                browser.requestAddressFocus()
            }
            BrowserUiAction.OPEN_AI -> {
                if (vm.prefs.agentEnabled) {
                    val canUseHere = !browser.current.isPrivate || vm.prefs.aiInPrivate
                    page = Page.BROWSER
                    aiOpen = true
                    aiDraft = if (canUseHere) request.text.takeIf { it.isNotBlank() } else null
                } else {
                    aiDraft = null
                    settingsStart = SettingsStart.AI
                    page = Page.SETTINGS
                }
            }
            BrowserUiAction.OPEN_TABS -> page = Page.TABS
            BrowserUiAction.OPEN_BOOKMARKS -> page = Page.BOOKMARKS
            BrowserUiAction.NEW_TAB -> {
                if (!browser.newTab()) {
                    Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                }
                page = Page.BROWSER
            }
            BrowserUiAction.NEW_PRIVATE_TAB -> {
                if (!browser.newPrivateTab()) {
                    Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                }
                page = Page.BROWSER
            }
        }
    }

    // Back from the store goes to the list of installed extensions, from anywhere else to the browser.
    val backTo = if (page == Page.ADDONS) Page.EXTENSIONS else Page.BROWSER

    BackHandler(enabled = page != Page.BROWSER) { page = backTo }
    // Back closes the find bar first.
    BackHandler(enabled = browser.findOpen && page == Page.BROWSER) { browser.closeFind() }
    // Registered last, so Back closes the menu before everything else.
    BackHandler(enabled = menuOpen) { menuOpen = false }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // The browser stays composed so the Firefox view keeps its state. It is hidden while an
        // extension panel is open, because that panel has its own Firefox view.
        BrowserPage(
            vm = vm,
            browser = browser,
            visible = !privateLocked && page == Page.BROWSER && browser.extensions.popup == null,
            aiOpen = aiOpen,
            onToggleAi = { aiOpen = !aiOpen },
            aiDraft = aiDraft,
            onAiDraftConsumed = { aiDraft = null },
            go = openPage,
            onMenu = { menuOpen = true },
            onSetupAi = {
                settingsStart = SettingsStart.PROVIDERS
                page = Page.SETTINGS
            },
        )
        if (page != Page.BROWSER) {
            Surface(Modifier.fillMaxSize().pointerInput(Unit) {}) {
                when (page) {
                    Page.SETTINGS -> SettingsNav(
                        vm,
                        prefs,
                        onOpenUrl = { url ->
                            if (!browser.newTab(url)) browser.load(url)
                            page = Page.BROWSER
                        },
                        onExit = { page = Page.BROWSER },
                        start = settingsStart,
                    )
                    Page.TABS -> TabsScreen(browser) { page = Page.BROWSER }
                    else -> Column(Modifier.fillMaxSize()) {
                        SubBar(
                            titleOf(page),
                            info = if (page == Page.PASSWORDS) {
                                "Saved on this phone only, encrypted with a key of the Android Keystore. " +
                                    "Nothing is sent anywhere, and the AI never sees these passwords."
                            } else {
                                null
                            },
                        ) { page = backTo }
                        Box(Modifier.weight(1f)) {
                            when (page) {
                                Page.HISTORY -> HistoryScreen(vm, browser) { page = Page.BROWSER }
                                Page.CHATS -> ChatsScreen(vm) {
                                    page = Page.BROWSER
                                    aiOpen = true
                                }
                                Page.DOWNLOADS -> DownloadsScreen(browser) { page = Page.BROWSER }
                                Page.OFFLINE -> OfflineScreen(browser) { page = Page.BROWSER }
                                Page.BOOKMARKS -> BookmarksScreen(browser) { page = Page.BROWSER }
                                Page.PASSWORDS -> PasswordsScreen(prefs, browser) { page = Page.BROWSER }
                                Page.EXTENSIONS -> ExtensionsScreen(
                                    browser,
                                    onGetMore = { page = Page.ADDONS },
                                    onOpenTab = { page = Page.BROWSER },
                                )
                                Page.ADDONS -> ExtensionStoreScreen(browser)
                                else -> {}
                            }
                        }
                    }
                }
            }
        }

        SideMenu(
            open = menuOpen && page == Page.BROWSER,
            onClose = { menuOpen = false },
            vm = vm,
            browser = browser,
            aiOpen = aiOpen,
            onToggleAi = { aiOpen = !aiOpen },
            go = openPage,
        )

        // The panel of an extension's button (full screen, above everything).
        ExtensionPopupScreen(browser)

        if (privateLocked) {
            PrivateLockScreen(
                unlocking = privateUnlockInFlight,
                onUnlock = { unlockPrivate() },
                onUseNormalTabs = { browser.showWindow(false) },
            )
        }
    }

    // Back while locked goes back to normal tabs without touching the private pages.
    if (privateLocked) {
        BackHandler { browser.showWindow(false) }
    }

    // Pages cannot open dialogs over the lock screen.
    if (!privateLocked) {
        // First launch: a short welcome and guide (set up the optional AI, customize, default browser).
        if (!prefs.welcomeSeen) {
            WelcomeDialog(
                prefs = prefs,
                onSetupAi = {
                    settingsStart = SettingsStart.PROVIDERS
                    page = Page.SETTINGS
                },
                onCustomize = {
                    settingsStart = SettingsStart.APPEARANCE
                    page = Page.SETTINGS
                },
            )
        }

        // Every dialog that can appear on top of any screen. A question about a video opens the AI panel.
        GlobalDialogs(vm, browser) {
            page = Page.BROWSER
            aiOpen = true
        }
    }
}

@Composable
private fun SubBar(title: String, info: String? = null, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                AppIcon("arrow-back", size = 22.dp, fallback = "\u2190", contentDescription = "Back")
            }
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (info != null) {
                Spacer(Modifier.width(4.dp))
                InfoButton(info)
            }
        }
        HorizontalDivider()
    }
}

// ==================================================================== browser page

@Composable
private fun BrowserPage(
    vm: AgentViewModel,
    browser: BrowserController,
    visible: Boolean,
    aiOpen: Boolean,
    onToggleAi: () -> Unit,
    aiDraft: String?,
    onAiDraftConsumed: () -> Unit,
    go: (Page) -> Unit,
    onMenu: () -> Unit,
    onSetupAi: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val view = LocalView.current
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    val aiOn = vm.prefs.agentEnabled
    val tab = browser.current
    val home = browser.isHome
    val privateTab = tab.isPrivate
    val aiAvailable = aiOn && (!privateTab || vm.prefs.aiInPrivate)
    val fullscreen = tab.fullscreen
    val pip = browser.pipActive
    val showWeb = visible && !home && browser.pageError == null
    // Read in composition (not only in the AndroidView update below) so switching the setting
    // takes effect at once.
    val pullOn = vm.prefs.pullToRefresh && !pip && !fullscreen
    // The address bar: whether it is edited, and its text (the suggestions are built from it).
    val address = remember { AddressState() }
    // The widget's search button opens the bar ready for typing, even when the toolbar was hidden.
    val addressFocus = browser.addressFocusRequest
    LaunchedEffect(addressFocus) {
        if (addressFocus > 0 && visible) {
            if (!address.editing) {
                val templates = buildList {
                    add(browser.searchTemplate)
                    for (e in SEARCH_ENGINES) add(e.template)
                    for (c in vm.prefs.customEngines) if (c.template.isNotBlank()) add(c.template)
                }.distinct()
                val text = if (browser.isHome) "" else searchQueryFor(browser.url, templates) ?: browser.url
                address.prepareEdit(text)
            }
            delay(80)
            runCatching { address.focusRequester.requestFocus() }
        }
    }
    // Height of the floating AI chat panel as a part of the page area. Drag its bottom edge to change.
    var aiPanelFraction by remember { mutableFloatStateOf(0.62f) }
    // The toolbar hides while the page is scrolled down and comes back when scrolling up. Moving
    // the bar resizes the page and can produce one more scroll event, so a flip is only believed
    // once it has held for a moment; otherwise the bar would flash on every toggle.
    var smoothDown by remember(tab) { mutableStateOf(tab.scrollingDown) }
    LaunchedEffect(tab) {
        snapshotFlow { tab.scrollingDown }.collect { raw ->
            if (raw != smoothDown) {
                delay(200)
                if (tab.scrollingDown == raw) smoothDown = raw
            }
        }
    }
    val hideBar = fullscreen || pip ||
        (vm.prefs.hideBarOnScroll && smoothDown && !address.editing && !browser.findOpen && !home &&
            browser.pageError == null)
    val blockShots = privateTab && vm.prefs.blockPrivateScreenshots
    val showTabStrip = vm.prefs.showTabStrip
    // Swiping left or right on the toolbar switches to the next or previous tab.
    val swipeTabs = vm.prefs.swipeTabs && !address.editing

    // A private-tab chat is kept in memory only; switching between normal and private tabs
    // starts a fresh chat in the right mode so neither side leaks into the other.
    LaunchedEffect(privateTab) { vm.syncChatContext(privateTab) }

    // Back leaves the address bar before anything else, and full screen before that.
    BackHandler(enabled = address.editing) { focus.clearFocus() }
    BackHandler(enabled = fullscreen) { tab.exitFullscreen() }

    // Full screen video: the bars of the system are hidden.
    LaunchedEffect(fullscreen) {
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        if (fullscreen) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // A private tab cannot be captured in screenshots and its picture is hidden in the app switcher.
    LaunchedEffect(blockShots) {
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        if (blockShots) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (!hideBar) {
            // The only bar: address bar, AI, tabs, menu. A private tab has a dark bar.
            val barScheme = if (privateTab) darkColorScheme(primary = Color(0xFFB39DFF)) else cs
            MaterialTheme(colorScheme = barScheme) {
                Column {
                    // The tab strip is part of the toolbar block, so it also hides when the toolbar
                    // is hidden by scrolling (and in full screen).
                    if (showTabStrip) {
                        TabStrip(browser)
                    }
                    Column(
                        if (swipeTabs) {
                            // The gesture takes the pointer even when the touch starts on the
                            // address bar (its text field would otherwise swallow it) and only
                            // claims it when the movement is clearly horizontal, so taps and
                            // vertical drags still belong to the bar's own controls. The distance
                            // is in dp, so it feels the same on every screen.
                            Modifier.pointerInput(Unit) {
                                val threshold = 64.dp.toPx()
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val slop = viewConfiguration.touchSlop
                                    val startX = down.position.x
                                    var lastX = startX
                                    var drag = 0f
                                    var claimed = false
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            if (claimed) change.consume()
                                            break
                                        }
                                        val x = change.position.x
                                        if (!claimed) {
                                            val dx = x - startX
                                            val dy = change.position.y - down.position.y
                                            if (abs(dx) > slop && abs(dx) > abs(dy)) {
                                                claimed = true
                                                drag = dx
                                                change.consume()
                                            } else if (abs(dy) > slop) {
                                                break
                                            }
                                        } else {
                                            drag += x - lastX
                                            change.consume()
                                        }
                                        lastX = x
                                    }
                                    if (claimed) {
                                        val i = browser.currentIndex
                                        if (drag < -threshold && i < browser.tabs.lastIndex) {
                                            browser.selectTab(i + 1)
                                        } else if (drag > threshold && i > 0) {
                                            browser.selectTab(i - 1)
                                        }
                                    }
                                }
                            }
                        } else {
                            Modifier
                        },
                    ) {
                        TopBar(vm, browser, aiOpen && aiAvailable, onToggleAi, go, onMenu, address)
                        ProgressLine(browser)
                    }
                }
            }
        }

        if (!fullscreen && !pip) {
            // The AI works in another tab than the one that is shown.
            if (vm.running && browser.agentAway) {
                Surface(
                    color = cs.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth().clickable { browser.showAgentTab() },
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(
                            "sparkles",
                            size = 18.dp,
                            tint = cs.onTertiaryContainer,
                            fallback = "\u2726",
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "The AI is working in another tab",
                            Modifier.weight(1f),
                            color = cs.onTertiaryContainer,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Go there", color = cs.onTertiaryContainer, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(4.dp))
                            AppIcon("chevron-right", size = 16.dp, tint = cs.onTertiaryContainer, fallback = "\u25b8")
                        }
                    }
                }
            }

            if (browser.findOpen) FindBar(browser)
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // The Firefox view lives inside a pull-to-refresh layout (pull down at the top of a page).
            // Pull to refresh can be switched off in the settings, and is off in PiP and full screen.
            AndroidView(
                factory = { browser.container },
                update = { v ->
                    v.visibility = if (showWeb) View.VISIBLE else View.INVISIBLE
                    v.isEnabled = showWeb && pullOn
                },
                modifier = Modifier.fillMaxSize(),
            )
            val err = browser.pageError
            if (home) {
                if (privateTab) {
                    PrivateStartPage(
                        aiAvailable = aiAvailable,
                        onAskAi = { if (aiAvailable && !aiOpen) onToggleAi() },
                        onMoveToNormal = { browser.movePrivateTabToNormal() },
                    )
                } else {
                    StartPage(
                        vm,
                        browser,
                        showAi = aiOn,
                        onAskAi = { if (aiOn && !aiOpen) onToggleAi() },
                        onSetupAi = onSetupAi,
                        onNewPrivateTab = {
                            if (!browser.newPrivateTab()) {
                                Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onOpenTabs = { go(Page.TABS) },
                        onOpenBookmarks = { go(Page.BOOKMARKS) },
                    )
                }
            } else if (err != null) {
                ErrorPage(browser, err)
            }

            // While another tab's page is swapped in, cover the Firefox view until the new page
            // has painted, so the picture of the old tab is never seen.
            if (!home && err == null && browser.pageCovered) {
                Box(Modifier.fillMaxSize().background(cs.background))
            }

            // While the address bar is edited: the page you are on (with a copy button), then
            // bookmarks, pages from the history and ideas from the search engine. The arrow of a
            // row puts its text into the address bar so it can be extended. Under them a row of search
            // engines: one tap searches the typed text with that engine, this time only.
            if (address.editing) {
                val typed = address.field.text
                val pageUrl = if (home) "" else browser.url
                val showCurrent = pageUrl.isNotBlank() && (typed.isBlank() || typed == pageUrl)
                val suggestions = suggestionList(vm, if (showCurrent) "" else typed, true)
                val showEngines = typed.isNotBlank() && !showCurrent
                if (showCurrent || suggestions.isNotEmpty() || showEngines) {
                    Surface(
                        Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopStart)
                            .padding(horizontal = 12.dp)
                            .padding(top = 4.dp)
                            .zIndex(3f),
                        shape = RoundedCornerShape(22.dp),
                        tonalElevation = 6.dp,
                        shadowElevation = 8.dp,
                    ) {
                        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                            if (showCurrent) {
                                CurrentUrlRow(
                                    url = pageUrl,
                                    onOpen = {
                                        browser.load(pageUrl)
                                        focus.clearFocus()
                                    },
                                    onCopy = {
                                        clipboard.setText(AnnotatedString(pageUrl))
                                        Toast.makeText(ctx, "Link copied", Toast.LENGTH_SHORT).show()
                                        focus.clearFocus()
                                    },
                                )
                                if (suggestions.isNotEmpty() || showEngines) {
                                    HorizontalDivider(Modifier.padding(horizontal = 12.dp))
                                }
                            }
                            SuggestionRows(suggestions, onFill = { address.fill(it) }) { value ->
                                browser.load(value)
                                focus.clearFocus()
                            }
                            if (showEngines) {
                                HorizontalDivider(Modifier.padding(horizontal = 12.dp))
                                OneOffEngines(vm) { template ->
                                    browser.load(searchUrl(template, typed))
                                    focus.clearFocus()
                                }
                            }
                        }
                    }
                }
            }

            // A PDF is on screen: one tap opens the questions dialog for its text.
            if (!home && err == null && tab.isPdf && aiAvailable && !fullscreen && !pip) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(14.dp)
                        .zIndex(1.5f)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable { PdfHub.ask(tab) },
                    shape = RoundedCornerShape(24.dp),
                    color = cs.primary,
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon("sparkles", size = 18.dp, tint = cs.onPrimary, fallback = "\u2728")
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Ask about PDF",
                            color = cs.onPrimary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            // The AI chat is a resizable panel over the top of the page, so it never squeezes the
            // page into a tiny sliver next to it. Its bottom edge can be dragged up or down.
            val panelMaxHeight = (maxHeight - 8.dp).coerceAtLeast(1.dp)
            val panelMinHeight = minOf(200.dp, panelMaxHeight)
            val panelHeight = (maxHeight * aiPanelFraction).coerceIn(panelMinHeight, panelMaxHeight)
            if (aiOpen && aiOn && !fullscreen && !pip) {
                val panelAtBottom = vm.prefs.aiPanelAtBottom
                val panelAlign = if (panelAtBottom) Alignment.BottomCenter else Alignment.TopCenter
                val panelShape = if (panelAtBottom) {
                    RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                } else {
                    RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
                }
                val panelModifier = Modifier
                    .align(panelAlign)
                    .fillMaxWidth()
                    .height(panelHeight)
                    .zIndex(2f)
                if (privateTab && !vm.prefs.aiInPrivate) {
                    // The AI is switched off in private tabs; the panel says so instead of opening.
                    Surface(
                        modifier = panelModifier,
                        shape = panelShape,
                        color = cs.surface,
                        tonalElevation = 3.dp,
                        shadowElevation = 12.dp,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            // Taps on the empty panel do not reach the page beneath it.
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .pointerInput(Unit) { detectTapGestures { } },
                            )
                            Column(
                                Modifier.fillMaxSize().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                AppIcon("incognito", size = 44.dp, tint = cs.onSurfaceVariant)
                                Spacer(Modifier.height(12.dp))
                                Text("The AI is turned off in private tabs", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Turn on \"AI in private tabs\" in Settings > AI settings > Behaviour & privacy to use it here. Private-tab chats are not saved.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(12.dp))
                                TextButton(onClick = onToggleAi) {
                                    AppIcon("close", size = 18.dp, fallback = "\u2715")
                                    Spacer(Modifier.width(6.dp))
                                    Text("Close")
                                }
                            }
                        }
                    }
                } else {
                    AiPanel(
                        vm,
                        modifier = panelModifier,
                        onClose = onToggleAi,
                        onResize = { deltaDp ->
                            if (maxHeight.value > 0f) {
                                aiPanelFraction = (aiPanelFraction + deltaDp / maxHeight.value)
                                    .coerceIn(0.26f, 0.94f)
                            }
                        },
                        atBottom = panelAtBottom,
                        onSetupAi = onSetupAi,
                        initialInput = aiDraft,
                        onInitialInputConsumed = onAiDraftConsumed,
                    )
                }
            }
        }
    }
}

// ==================================================================== history screens

@Composable
private fun HistoryScreen(vm: AgentViewModel, browser: BrowserController, onOpen: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    val shown = vm.history.entries.filter {
        query.isBlank() || it.title.contains(query, ignoreCase = true) || it.url.contains(query, ignoreCase = true)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Search history") },
                leadingIcon = { AppIcon("search", size = 20.dp) },
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { confirmClear = true }) {
                AppIcon("delete_bin", size = 18.dp, fallback = "\ud83d\uddd1")
                Spacer(Modifier.width(6.dp))
                Text("Clear")
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (shown.isEmpty()) {
                item {
                    EmptyState(
                        icon = "history",
                        title = if (query.isNotBlank()) "No history matches" else "No history yet",
                        message = if (query.isNotBlank()) {
                            "Try a different page name or address."
                        } else {
                            "Pages you visit will appear here for quick access."
                        },
                    )
                }
            }
            items(shown) { h ->
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            browser.load(h.url)
                            onOpen()
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Favicon(h.url, h.title, 36.dp, Modifier.padding(end = 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(h.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(
                            hostOf(h.url) + "  \u00b7  " + fmt.format(Date(h.time)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = { vm.history.remove(h) }) {
                        AppIcon("delete_bin", size = 16.dp, fallback = "\ud83d\uddd1", contentDescription = "Remove from history")
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear browsing history?") },
            text = { Text("This removes all saved pages from the history.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.history.clear()
                        confirmClear = false
                    },
                ) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ChatsScreen(vm: AgentViewModel, onOpen: () -> Unit) {
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Button(
            onClick = {
                vm.newChat()
                onOpen()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            AppIcon("new_chat", size = 18.dp, fallback = "+")
            Spacer(Modifier.width(6.dp))
            Text("New AI chat")
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (vm.chats.chats.isEmpty()) {
                item {
                    EmptyState(
                        icon = "chat_history",
                        title = "No saved chats yet",
                        message = "Your AI chats are saved here automatically.",
                    )
                }
            }
            items(vm.chats.chats) { c ->
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            vm.openChat(c)
                            onOpen()
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            c.title.ifBlank { "(empty chat)" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Medium,
                        )
                        val n = c.entries.count { it.kind == Kind.USER.name }
                        Text(
                            fmt.format(Date(c.updated)) + "  \u00b7  " + n + " message(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { vm.deleteChat(c.id) }) {
                        AppIcon("delete_bin", size = 16.dp, fallback = "\ud83d\uddd1", contentDescription = "Delete chat")
                    }
                }
            }
        }
    }
}
