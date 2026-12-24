package app.browseragent.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel
import app.browseragent.agent.PdfHub
import app.browseragent.browser.AppLinkHub
import app.browseragent.browser.Bookmarks
import app.browseragent.browser.BrowserController
import app.browseragent.browser.OfflinePages
import app.browseragent.data.Shortcut
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** One of the four round actions in the top row of the menu. */
@Composable
private fun TopAction(
    icon: String,
    fallback: String,
    label: String,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp)
            .alpha(if (enabled) 1f else 0.38f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(icon, size = 24.dp, tint = MaterialTheme.colorScheme.onSurface, fallback = fallback)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * A menu entry with its icon (the file icons/NAME.svg; the fallback sign is shown until the file
 * exists). A disabled entry is greyed out and can show a short hint. With [checked] not null it
 * shows a checkbox at the end (used for on/off actions such as the desktop site).
 */
@Composable
private fun SideRow(
    label: String,
    icon: String = "",
    fallback: String = "",
    enabled: Boolean = true,
    checked: Boolean? = null,
    hint: String = "",
    onClick: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val tint = if (enabled) cs.onSurface else cs.onSurface.copy(alpha = 0.38f)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon.isNotEmpty()) {
            AppIcon(icon, size = 22.dp, tint = tint, fallback = fallback)
            Spacer(Modifier.width(16.dp))
        }
        Text(label, Modifier.weight(1f), color = tint)
        if (hint.isNotEmpty()) {
            Text(hint, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant.copy(alpha = 0.7f))
        }
        if (checked != null) RowCheckbox(checked = checked, enabled = enabled)
    }
}

/** A menu entry that opens and closes a group of entries below it. */
@Composable
private fun SideAccordion(
    title: String,
    icon: String = "",
    fallback: String = "",
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { open = !open }
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon.isNotEmpty()) {
                AppIcon(icon, size = 22.dp, tint = cs.onSurface, fallback = fallback)
                Spacer(Modifier.width(16.dp))
            }
            Text(title, Modifier.weight(1f))
            AppIcon(
                if (open) "chevron-down" else "chevron-right",
                size = 18.dp,
                tint = cs.onSurfaceVariant,
                fallback = if (open) "\u25be" else "\u25b8",
            )
        }
        if (open) {
            Column(Modifier.padding(start = 16.dp)) { content() }
        }
    }
}

/**
 * The browser menu: a panel that slides in from the right (about 78 percent of the screen, at most
 * 340 dp wide).
 */
@Composable
internal fun SideMenu(
    open: Boolean,
    onClose: () -> Unit,
    vm: AgentViewModel,
    browser: BrowserController,
    aiOpen: Boolean,
    onToggleAi: () -> Unit,
    go: (Page) -> Unit,
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var zoomOpen by remember { mutableStateOf(false) }
    var translateOpen by remember { mutableStateOf(false) }

    // The list of extensions may have changed (for example one was added from the add-on site).
    LaunchedEffect(open) {
        if (open) browser.extensions.refresh()
    }

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible = open, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.4f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClose,
                    ),
            )
        }
        AnimatedVisibility(
            visible = open,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.78f)
                    .widthIn(max = 340.dp)
                    .pointerInput(Unit) {},
                tonalElevation = 6.dp,
            ) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    // Top row: back, forward, save the page for offline reading, reload or stop.
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                        TopAction("arrow-back", "\u2190", "Back", browser.canGoBack(), Modifier.weight(1f)) {
                            onClose()
                            browser.back()
                        }
                        TopAction("arrow-forward", "\u2192", "Forward", browser.canForward && !browser.isHome, Modifier.weight(1f)) {
                            onClose()
                            browser.forward()
                        }
                        TopAction(
                            "save",
                            "\ud83d\udcbe",
                            "Save",
                            !browser.isHome && browser.pageError == null,
                            Modifier.weight(1f),
                        ) {
                            onClose()
                            scope.launch { savePageOffline(ctx, browser) }
                        }
                        TopAction(
                            if (browser.isLoading) "close" else "refresh",
                            if (browser.isLoading) "\u2715" else "\u27f3",
                            if (browser.isLoading) "Stop" else "Reload",
                            !browser.isHome,
                            Modifier.weight(1f),
                        ) {
                            onClose()
                            if (browser.isLoading) browser.stopLoading() else browser.reload()
                        }
                    }
                    HorizontalDivider()

                    SideRow("Start page", icon = "home", fallback = "\u2302", enabled = !browser.isHome) {
                        onClose()
                        browser.showHome()
                    }
                    SideRow("New tab", icon = "new_tab", fallback = "+") {
                        onClose()
                        if (!browser.newTab()) {
                            Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                        }
                    }
                    SideRow("New private tab", icon = "incognito", fallback = "\ud83d\udd76\ufe0f") {
                        onClose()
                        if (!browser.newPrivateTab()) {
                            Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                        }
                    }
                    SideRow(
                        "Reopen closed tab",
                        icon = "history",
                        fallback = "\u21ba",
                        enabled = browser.canReopen,
                    ) {
                        onClose()
                        if (!browser.reopenClosedTab()) {
                            Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                        }
                    }
                    if (browser.current.isPrivate) {
                        SideRow("Move this tab to Normal tab", icon = "open_in_app", fallback = "\u2197") {
                            onClose()
                            browser.movePrivateTabToNormal()
                        }
                    }
                    val privateCount = browser.privateTabCount()
                    if (privateCount > 0) {
                        SideRow("Close private tabs (" + privateCount + ")", icon = "incognito", fallback = "\u2715") {
                            onClose()
                            browser.closeAllPrivateTabs()
                        }
                    }
                    SideRow("Tabs (" + browser.tabs.size + ")", icon = "tabs", fallback = "\u25a2") {
                        onClose()
                        go(Page.TABS)
                    }
                    HorizontalDivider()

                    // Bookmark or un-bookmark the page that is shown, and the list of bookmarks.
                    // Nothing from a private tab is bookmarked.
                    val marks = Bookmarks.get(ctx)
                    val inPrivate = browser.current.isPrivate
                    val canMark = !browser.isHome && browser.pageError == null && !inPrivate
                    val marked = canMark && marks.isBookmarked(browser.url)
                    SideRow(
                        when {
                            inPrivate -> "Bookmarks are off in private tabs"
                            marked -> "Remove bookmark"
                            else -> "Bookmark this page"
                        },
                        icon = if (marked) "star_filled" else "star",
                        fallback = if (marked) "\u2605" else "\u2606",
                        enabled = canMark,
                    ) {
                        onClose()
                        val now = marks.toggle(browser.current.title, browser.url)
                        Toast.makeText(ctx, if (now) "Bookmarked" else "Bookmark removed", Toast.LENGTH_SHORT).show()
                    }
                    SideRow(
                        if (marks.items.isNotEmpty()) "Bookmarks (" + marks.items.size + ")" else "Bookmarks",
                        icon = "bookmark",
                        fallback = "\ud83d\udcd1",
                    ) {
                        onClose()
                        go(Page.BOOKMARKS)
                    }
                    SideRow("Passwords", icon = "key", fallback = "\ud83d\udd11") {
                        onClose()
                        go(Page.PASSWORDS)
                    }
                    SideRow("History", icon = "history", fallback = "\ud83d\udd52") {
                        onClose()
                        go(Page.HISTORY)
                    }
                    val running = browser.downloads.runningCount()
                    SideRow(
                        if (running > 0) "Downloads (" + running + " running)" else "Downloads",
                        icon = "download",
                        fallback = "\u2193",
                    ) {
                        onClose()
                        go(Page.DOWNLOADS)
                    }
                    val saved = OfflinePages.get(ctx).items.size
                    SideRow(
                        if (saved > 0) "Offline pages (" + saved + ")" else "Offline pages",
                        icon = "offline",
                        fallback = "\ud83d\udcc4",
                    ) {
                        onClose()
                        go(Page.OFFLINE)
                    }
                    HorizontalDivider()

                    SideRow("Find in page", icon = "search_in_page", fallback = "\ud83d\udd0d", enabled = !browser.isHome) {
                        onClose()
                        browser.openFind()
                    }
                    SideRow(
                        "Translate page",
                        icon = "translate",
                        fallback = "\ud83c\udf10",
                        enabled = !browser.isHome && browser.pageError == null,
                        hint = if (!browser.isHome && browser.current.translationActive) "On" else "",
                    ) {
                        onClose()
                        translateOpen = true
                    }
                    val readablePage = !browser.isHome && browser.pageError == null
                    SideRow(
                        "Reader mode",
                        icon = "reader",
                        fallback = "\ud83d\udcd6",
                        enabled = readablePage,
                        checked = readablePage && browser.current.readerActive,
                    ) {
                        onClose()
                        scope.launch {
                            val err = browser.setReader(!browser.current.readerActive)
                            if (err != null) Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
                        }
                    }
                    SideRow(
                        "Picture-in-picture",
                        icon = "pip",
                        fallback = "\u25eb",
                        enabled = readablePage,
                    ) {
                        onClose()
                        scope.launch {
                            val err = browser.enterPictureInPicture()
                            if (err != null) Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
                        }
                    }
                    if (!browser.isHome && browser.pageError == null && browser.current.isPdf) {
                        val pdfTab = browser.current
                        val aiOk = vm.prefs.agentEnabled && (!pdfTab.isPrivate || vm.prefs.aiInPrivate)
                        SideRow(
                            "Ask about PDF",
                            icon = "pdf",
                            fallback = "\ud83d\udcc4",
                            enabled = aiOk,
                            hint = if (aiOk) "" else "AI off",
                        ) {
                            onClose()
                            PdfHub.ask(pdfTab)
                        }
                    }
                    SideRow(
                        "Print",
                        icon = "print",
                        fallback = "\ud83d\udda8\ufe0f",
                        enabled = !browser.isHome && browser.pageError == null,
                    ) {
                        onClose()
                        scope.launch { printCurrentPage(ctx, browser) }
                    }
                    SideRow("Share link", icon = "share", fallback = "\u2197", enabled = !browser.isHome) {
                        onClose()
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, browser.url)
                        }
                        ctx.startActivity(Intent.createChooser(send, "Share link"))
                    }
                    SideRow("Copy link", icon = "copy", fallback = "\ud83d\udccb", enabled = !browser.isHome) {
                        onClose()
                        clipboard.setText(AnnotatedString(browser.url))
                        Toast.makeText(ctx, "Link copied", Toast.LENGTH_SHORT).show()
                    }
                    // Enabled only when an installed app (not a browser) can open the page that is shown.
                    val appTarget = if (!browser.isHome && browser.pageError == null) AppLinkHub.targetFor(browser.url) else null
                    SideRow(
                        if (appTarget != null && appTarget.label.isNotBlank()) "Open in " + appTarget.label else "Open in app",
                        icon = "open_in_app",
                        fallback = "\u2197",
                        enabled = appTarget != null,
                    ) {
                        onClose()
                        if (appTarget != null) AppLinkHub.openNow(appTarget)
                    }
                    SideRow("Pin page to start page", icon = "pin", fallback = "\ud83d\udccc", enabled = !browser.isHome) {
                        onClose()
                        val u = browser.url
                        if (u.startsWith("http")) {
                            vm.saveShortcuts(vm.shortcuts + Shortcut(hostOf(u), u))
                            Toast.makeText(ctx, "Pinned", Toast.LENGTH_SHORT).show()
                        }
                    }
                    SideRow(
                        "Desktop site",
                        icon = "desktop",
                        fallback = "\ud83d\udda5\ufe0f",
                        enabled = !browser.isHome,
                        checked = browser.desktopMode,
                    ) {
                        onClose()
                        browser.setDesktop(!browser.desktopMode)
                    }
                    val zoomNow = (browser.current.zoom * 100).roundToInt()
                    SideRow(
                        if (zoomNow != 100) "Page zoom (" + zoomNow + "%)" else "Page zoom",
                        icon = "zoom",
                        fallback = "\ud83d\udd0e",
                        enabled = !browser.isHome,
                    ) {
                        onClose()
                        zoomOpen = true
                    }
                    HorizontalDivider()

                    val privateTab = browser.current.isPrivate
                    val aiHere = vm.prefs.agentEnabled && (!privateTab || vm.prefs.aiInPrivate)
                    if (aiHere) {
                        SideRow(
                            if (aiOpen) "Close AI chat" else "Open AI chat",
                            icon = "sparkles",
                            fallback = "\u2728",
                        ) {
                            onClose()
                            onToggleAi()
                        }
                        SideRow("New AI chat", icon = "new_chat", fallback = "\u2728") {
                            onClose()
                            vm.newChat()
                            if (!aiOpen) onToggleAi()
                        }
                        if (!privateTab) {
                            SideRow("AI chat history", icon = "chat_history", fallback = "\ud83d\udcac") {
                                onClose()
                                go(Page.CHATS)
                            }
                        }
                        HorizontalDivider()
                    }

                    // Each installed extension is listed here: tap it to open its own panel for the
                    // page you are on (for uBlock Origin: this site's switch, what was blocked, the
                    // element picker).
                    SideAccordion("Extensions", icon = "extension", fallback = "\ud83e\udde9") {
                        val active = browser.extensions.installed.filter {
                            it.enabled && (!privateTab || browser.extensions.allowsInPrivate(it.id))
                        }
                        if (active.isEmpty()) {
                            val blocked = privateTab && browser.extensions.installed.any { it.enabled }
                            SideRow(
                                if (blocked) "No extensions allowed in private tabs" else "No extensions yet",
                                icon = "extension",
                                fallback = "\ud83e\udde9",
                                enabled = false,
                            )
                        }
                        val tabId = browser.current.id
                        for (item in active) {
                            ExtensionMenuRow(item, browser.extensions.actionFor(tabId, item.id)) {
                                onClose()
                                if (!browser.extensions.openAction(tabId, item.id)) {
                                    if (!browser.openExtensionSettings(item.ext)) go(Page.EXTENSIONS)
                                }
                            }
                        }
                        SideRow("Manage extensions", icon = "extension", fallback = "\ud83e\udde9") {
                            onClose()
                            go(Page.EXTENSIONS)
                        }
                    }
                    HorizontalDivider()

                    SideRow("Settings", icon = "setting", fallback = "\u2699\ufe0f") {
                        onClose()
                        go(Page.SETTINGS)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }

        if (zoomOpen) ZoomDialog(browser) { zoomOpen = false }
        if (translateOpen) TranslateDialog(browser, vm.prefs) { translateOpen = false }
    }
}
