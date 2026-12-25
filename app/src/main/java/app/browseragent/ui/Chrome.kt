package app.browseragent.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.browseragent.agent.AgentViewModel
import app.browseragent.browser.BrowserController
import app.browseragent.browser.BrowserTab
import app.browseragent.data.SEARCH_ENGINES
import kotlinx.coroutines.launch

internal fun hostOf(u: String): String =
    u.substringAfter("://").substringBefore('/').removePrefix("www.")

internal fun shortUrl(u: String): String =
    u.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

/** Thin page-load progress line (keeps its height so the layout does not jump). */
@Composable
internal fun ProgressLine(browser: BrowserController) {
    if (browser.isLoading && !browser.isHome) {
        LinearProgressIndicator(
            progress = { browser.progress / 100f },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(2.dp),
        )
    } else {
        Spacer(Modifier.height(2.dp))
    }
}

/**
 * What the address bar is doing: whether the user is editing it and the text in it. The page
 * shows the suggestions under the bar from this, and a suggestion can put its text into it.
 */
class AddressState {
    var editing by mutableStateOf(false)
    var field by mutableStateOf(TextFieldValue(""))
    val focusRequester = FocusRequester()

    /** Puts the text into the bar with the cursor at its end, ready for more words. */
    fun fill(text: String) {
        field = TextFieldValue(text, TextRange(text.length))
        runCatching { focusRequester.requestFocus() }
    }

    /** Opens the bar for typing with the text selected, and shows the toolbar if it was hidden. */
    fun prepareEdit(text: String) {
        field = TextFieldValue(text, TextRange(0, text.length))
        editing = true
    }
}

/**
 * The rounded address field. The caller decides how wide it is through the modifier. While it is
 * edited it shows the address (or the search words on a results page), selected so typing replaces
 * it; otherwise a short form, or only the search words on a results page. The shield (or warning)
 * in front of the address opens the site panel.
 */
@Composable
internal fun AddressBar(
    browser: BrowserController,
    state: AddressState,
    searchTemplates: List<String>,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    val cs = MaterialTheme.colorScheme
    val editing = state.editing
    val searchQuery = if (browser.isHome) null else searchQueryFor(browser.url, searchTemplates)
    val shown = if (editing) {
        state.field
    } else {
        TextFieldValue(
            when {
                browser.isHome -> ""
                searchQuery != null -> searchQuery
                else -> shortUrl(browser.url)
            },
        )
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cs.surfaceContainerHighest.copy(alpha = 0.72f),
        border = if (editing) {
            BorderStroke(1.5.dp, cs.primary)
        } else {
            BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.28f))
        },
        modifier = modifier.padding(horizontal = 2.dp, vertical = 2.dp).height(40.dp),
    ) {
        Row(Modifier.padding(start = 2.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!editing && !browser.isHome) {
                val u = browser.url
                val secure = u.startsWith("https")
                val insecure = !secure && u.startsWith("http")
                BarIcon(
                    icon = if (secure) "sheild" else if (insecure) "warning" else "info",
                    fallback = if (secure) "\ud83d\udee1\ufe0f" else if (insecure) "\u26a0\ufe0f" else "\u24d8",
                    tint = if (insecure) cs.error else cs.onSurfaceVariant,
                    description = if (insecure) "Not secure, site information" else "Site information",
                    onClick = { SiteInfoState.open = true },
                )
            } else {
                Spacer(Modifier.width(10.dp))
            }
            BasicTextField(
                value = shown,
                onValueChange = { state.field = it },
                singleLine = true,
                textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
                cursorBrush = SolidColor(cs.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
                keyboardActions = KeyboardActions(
                    onGo = {
                        if (state.field.text.isNotBlank()) browser.load(state.field.text)
                        focus.clearFocus()
                    },
                ),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (shown.text.isEmpty()) {
                            Text("Search or type URL", color = cs.onSurfaceVariant, fontSize = 16.sp)
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(state.focusRequester)
                    .onFocusChanged { st ->
                        if (st.isFocused) {
                            if (!state.editing) {
                                state.editing = true
                                val t = when {
                                    browser.isHome -> ""
                                    searchQuery != null -> searchQuery
                                    else -> browser.url
                                }
                                state.field = TextFieldValue(t, TextRange(0, t.length))
                            }
                        } else {
                            state.editing = false
                        }
                    },
            )
            if (editing) {
                if (state.field.text.isNotEmpty()) {
                    BarIcon("close", "\u2715", cs.onSurfaceVariant, "Clear address") {
                        state.field = TextFieldValue("")
                    }
                }
            } else if (!browser.isHome) {
                BarIcon(
                    icon = if (browser.isLoading) "close" else "refresh",
                    fallback = if (browser.isLoading) "\u2715" else "\u27f3",
                    tint = cs.onSurfaceVariant,
                    description = if (browser.isLoading) "Stop loading" else "Reload page",
                ) {
                    if (browser.isLoading) browser.stopLoading() else browser.reload()
                }
            }
        }
    }
}

/** A round, comfortably tappable icon in the bar (shield, clear, reload). */
@Composable
private fun BarIcon(
    icon: String,
    fallback: String,
    tint: Color,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, size = 20.dp, tint = tint, fallback = fallback, contentDescription = description)
    }
}

@Composable
private fun NavButton(
    icon: String,
    fallback: String,
    enabled: Boolean,
    size: Dp = 46.dp,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(size).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(
            name = icon,
            modifier = Modifier.alpha(if (enabled) 1f else 0.35f),
            size = 22.dp,
            tint = MaterialTheme.colorScheme.onSurface,
            fallback = fallback,
            contentDescription = description,
        )
    }
}

@Composable
private fun TabButton(count: Int, size: Dp, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Tabs, " + count + " open" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(22.dp).border(2.dp, cs.onSurface, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(count.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AiButton(open: Boolean, busy: Boolean, size: Dp, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(size).clip(CircleShape).background(cs.primary).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            // While the AI works the spinner is the only content, so it stays clear on the
            // resized button: a thick arc on top of a faint full ring.
            Box(
                Modifier.size(size - 9.dp).border(2.dp, cs.onPrimary.copy(alpha = 0.25f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.fillMaxSize(),
                    color = cs.onPrimary,
                    strokeWidth = 2.dp,
                )
            }
        } else if (open) {
            AppIcon("close", size = 17.dp, tint = cs.onPrimary, fallback = "\u2715", contentDescription = "Close AI chat")
        } else {
            // The sparkles icon, with AI as the fallback if the file is missing.
            AppIcon("sparkles", size = 18.dp, tint = cs.onPrimary, fallback = "AI", contentDescription = "Open AI chat")
        }
    }
}

/** The toolbar action chosen in Settings, in the same slot as the AI button. */
@Composable
private fun ToolbarActionButton(
    action: ToolbarActionOption,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(cs.primaryContainer)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(
            action.icon,
            size = 19.dp,
            tint = if (enabled) cs.onPrimaryContainer else cs.onSurfaceVariant.copy(alpha = 0.45f),
            fallback = action.fallback,
            contentDescription = action.title,
        )
    }
}

/** A small checkbox at the end of a row. The row itself is the tap target; the box only shows state. */
@Composable
internal fun RowCheckbox(checked: Boolean, enabled: Boolean = true) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            modifier = Modifier.padding(start = 10.dp).size(22.dp),
        )
    }
}

/**
 * A menu entry. With [checked] not null it shows a checkbox at the end (the entry toggles it), which
 * is used for on/off actions such as sharing the activity with the AI.
 */
@Composable
internal fun MenuRow(
    label: String,
    checked: Boolean? = null,
    icon: String? = null,
    iconFallback: String = "",
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        leadingIcon = if (icon != null) {
            { AppIcon(icon, size = 18.dp, fallback = iconFallback) }
        } else {
            null
        },
        text = {
            if (checked == null) {
                Text(label)
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f))
                    RowCheckbox(checked)
                }
            }
        },
        onClick = onClick,
    )
}

/**
 * A Chrome-desktop-style row of tabs above the address bar: each tab has its favicon, a truncated
 * title and a close button. Tapping a tab switches to it; the selected tab scrolls into view. It
 * lives inside the toolbar block, so it hides together with the address bar when the page is
 * scrolled down (and in full screen), and it uses the dark bar colours in private tabs.
 */
@Composable
internal fun TabStrip(browser: BrowserController) {
    val tabs = browser.tabs
    if (tabs.isEmpty()) return
    val selected = browser.currentIndex.coerceIn(0, tabs.lastIndex)
    val listState = rememberLazyListState()
    LaunchedEffect(selected, tabs.size) {
        if (tabs.isNotEmpty()) listState.animateScrollToItem(selected.coerceIn(0, tabs.lastIndex))
    }
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 3.dp)) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = cs.surfaceContainer.copy(alpha = 0.88f),
            border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    // Fill the width while there are few tabs; with many tabs each keeps a usable
                    // width and the row scrolls sideways instead of squeezing titles away.
                    val per = maxWidth / tabs.size
                    val tabWidth = if (per < 128.dp) 128.dp else per
                    LazyRow(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().height(36.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        itemsIndexed(tabs, key = { _, t -> t.id }) { i, t ->
                            TabStripItem(
                                tab = t,
                                selected = i == selected,
                                width = tabWidth,
                                onClick = { browser.selectTab(i) },
                                onClose = { browser.closeTab(i) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabStripItem(
    tab: BrowserTab,
    selected: Boolean,
    width: Dp,
    onClick: () -> Unit,
    onClose: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val title = when {
        tab.isHome && tab.isPrivate -> "Private tab"
        tab.isHome -> "Start page"
        tab.title.isNotBlank() -> tab.title
        else -> hostOf(tab.url)
    }
    Row(
        Modifier
            .width(width)
            .height(32.dp)
            .padding(horizontal = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) cs.primary.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A start page has no site icon: skip the download attempt for about:blank.
        Favicon(if (tab.isHome) "" else tab.url, title, 16.dp)
        Spacer(Modifier.width(6.dp))
        Text(
            title,
            Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) cs.onSurface else cs.onSurfaceVariant,
        )
        Box(
            Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(
                "close",
                size = 14.dp,
                tint = if (selected) cs.onSurface else cs.onSurfaceVariant,
                fallback = "\u2715",
                contentDescription = "Close tab",
            )
        }
    }
}

/**
 * The one bar of the browser, at the top: home, address bar, AI button (or the chosen action),
 * tabs, menu. While the address bar is edited it takes the whole width: a back arrow appears and
 * the other buttons are hidden. The menu opens the side panel (which also has back, forward and
 * reload).
 */
@Composable
internal fun TopBar(
    vm: AgentViewModel,
    browser: BrowserController,
    aiOpen: Boolean,
    onToggleAi: () -> Unit,
    go: (Page) -> Unit,
    onMenu: () -> Unit,
    address: AddressState,
) {
    val focus = LocalFocusManager.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    // A floating capsule keeps the controls together instead of forming a full-width strip.
    Box(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 2.dp)) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cs.surfaceContainer,
            border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
            tonalElevation = 1.dp,
            shadowElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (address.editing) {
                    NavButton("arrow-back", "\u2190", true, 38.dp, "Back") { focus.clearFocus() }
                } else {
                    NavButton("home", "\u2302", !browser.isHome, 38.dp, "Start page") { browser.showHome() }
                }
                val searchTemplates = buildList {
                    add(browser.searchTemplate)
                    for (e in SEARCH_ENGINES) add(e.template)
                    for (c in vm.prefs.customEngines) if (c.template.isNotBlank()) add(c.template)
                }.distinct()
                AddressBar(browser, address, searchTemplates, Modifier.weight(1f))
                if (!address.editing) {
                    val action = toolbarActionOf(vm.prefs.toolbarAction)
                    val aiHere = vm.prefs.agentEnabled &&
                        (!browser.current.isPrivate || vm.prefs.aiInPrivate)
                    val hasPage = !browser.isHome && browser.pageError == null
                    when (action.key) {
                        "ai" -> if (aiHere) AiButton(aiOpen, vm.running, 36.dp, onToggleAi)
                        "none" -> {}
                        else -> {
                            val enabled = when (action.key) {
                                "new_tab", "new_private_tab", "downloads", "bookmarks" -> true
                                "share", "print", "find", "reader", "pip" -> hasPage
                                else -> false
                            }
                            ToolbarActionButton(action, enabled) {
                                when (action.key) {
                                    "new_tab" -> if (!browser.newTab()) {
                                        Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                                    }
                                    "new_private_tab" -> if (!browser.newPrivateTab()) {
                                        Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                                    }
                                    "share" -> {
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, browser.url)
                                        }
                                        ctx.startActivity(Intent.createChooser(send, "Share link"))
                                    }
                                    "print" -> scope.launch { printCurrentPage(ctx, browser) }
                                    "find" -> browser.openFind()
                                    "reader" -> scope.launch {
                                        val err = browser.setReader(!browser.current.readerActive)
                                        if (err != null) Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
                                    }
                                    "pip" -> scope.launch {
                                        val err = browser.enterPictureInPicture()
                                        if (err != null) Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
                                    }
                                    "downloads" -> go(Page.DOWNLOADS)
                                    "bookmarks" -> go(Page.BOOKMARKS)
                                }
                            }
                        }
                    }
                    TabButton(browser.tabs.size, 38.dp) { go(Page.TABS) }
                    NavButton("more-vertical", "\u22ee", true, 38.dp, "Menu") { onMenu() }
                }
            }
        }
    }
}
