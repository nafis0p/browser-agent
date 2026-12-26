package app.browseragent.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.browseragent.browser.BrowserController
import app.browseragent.browser.BrowserTab
import app.browseragent.browser.TabGroup
import kotlinx.coroutines.launch
import kotlin.math.abs

private val GROUP_COLORS = listOf(
    Color(0xFF1A73E8),
    Color(0xFF188038),
    Color(0xFFD93025),
    Color(0xFFF9AB00),
    Color(0xFFD01884),
    Color(0xFF9334E6),
    Color(0xFF12B5CB),
    Color(0xFFE8710A),
)

private fun groupColor(index: Int): Color = GROUP_COLORS[index.coerceIn(0, GROUP_COLORS.lastIndex)]

private val INCOGNITO_BG = Color(0xFF2B2A33)
private val INCOGNITO_ACCENT = Color(0xFFB39DFF)

/**
 * The tab window, built like Chrome's modern tab switcher: a top bar with the tab count and
 * window switch, a grid of preview cards, tab groups, a search box and the New tab / Tab group
 * buttons at the bottom. Tab groups can be created, named, coloured, opened, edited, ungrouped
 * and closed; grouped tabs are shown inside their group card.
 */
@Composable
internal fun TabsScreen(browser: BrowserController, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val privateWindow = browser.privateWindow
    val privateCount = browser.privateTabCount()
    val normalCount = browser.normalTabCount()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()

    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var overflowMenu by remember { mutableStateOf(false) }
    var groupMenu by remember { mutableStateOf(false) }
    var groupsMode by remember { mutableStateOf(false) }
    var openGroupId by remember { mutableStateOf(-1) }

    // The card that is being dragged, how far the finger moved it, and which group it is over.
    var dragId by remember { mutableStateOf<Int?>(null) }
    var dragExpectedIndex by remember { mutableStateOf(-1) }
    var dragOverGroupId by remember { mutableStateOf(-1) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var lastDragEnd by remember { mutableStateOf(0L) }

    // Tabs picked with the circle on their cards (for deleting or bookmarking together).
    var selectedIds by remember { mutableStateOf(setOf<Int>()) }

    // Dialogs of tab groups: add a tab to a group, make a new group, rename / recolour a group.
    var groupPickerTab by remember { mutableStateOf<BrowserTab?>(null) }
    var newGroupTab by remember { mutableStateOf<BrowserTab?>(null) }
    var editingGroup by remember { mutableStateOf<TabGroup?>(null) }

    val filtering = query.isNotBlank()
    val q = query.trim()
    val allTabs = browser.tabs
    val allGroups = browser.tabGroups
    val activeGroup = allGroups.firstOrNull { it.id == openGroupId }
    val ungrouped = allTabs.filter { browser.groupOf(it) == null }
    val selectedTabs = browser.allOpenTabs().filter { it.id in selectedIds }
    val matches = allTabs.filter { t ->
        if (!filtering) {
            true
        } else if (t.isPrivate) {
            "private tab".contains(q, ignoreCase = true)
        } else {
            t.title.contains(q, ignoreCase = true) || t.url.contains(q, ignoreCase = true)
        }
    }

    LaunchedEffect(openGroupId, browser.tabGroups.toList()) {
        if (openGroupId != -1 && browser.tabGroups.none { it.id == openGroupId }) openGroupId = -1
    }
    LaunchedEffect(openGroupId) {
        gridState.scrollToItem(0)
    }
    LaunchedEffect(privateWindow, groupsMode, openGroupId) {
        selectedIds = emptySet()
    }
    LaunchedEffect(allTabs.map { it.id }) {
        val alive = browser.allOpenTabs().map { it.id }.toSet()
        if (selectedIds.any { it !in alive }) selectedIds = selectedIds.filter { it in alive }.toSet()
        val pick = groupPickerTab
        if (pick != null && allTabs.none { it.id == pick.id }) groupPickerTab = null
        val ng = newGroupTab
        if (ng != null && allTabs.none { it.id == ng.id }) newGroupTab = null
        val ed = editingGroup
        if (ed != null && browser.tabGroups.none { it.id == ed.id }) editingGroup = null
    }

    BackHandler(enabled = openGroupId != -1 || groupsMode) {
        if (openGroupId != -1) openGroupId = -1 else groupsMode = false
    }

    // Closes one tab and offers to undo it.
    fun closeAt(index: Int) {
        val lastNormal = browser.tabs.size <= 1 && !browser.privateWindow
        browser.closeTab(index)
        if (!lastNormal && browser.canReopen) {
            scope.launch {
                val result = snackbar.showSnackbar(
                    "Tab closed",
                    actionLabel = "Undo",
                    duration = SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) browser.reopenClosedTab()
            }
        }
    }

    fun closeGroupNow(g: TabGroup) {
        val tabsInGroup = browser.groupTabs(g.id).size
        val name = g.name.ifBlank { "Tab group" }
        browser.closeGroup(g.id)
        if (openGroupId == g.id) openGroupId = -1
        val message = when {
            tabsInGroup == 0 -> name + " closed"
            tabsInGroup == 1 -> name + " closed (1 tab)"
            else -> name + " closed (" + tabsInGroup + " tabs)"
        }
        scope.launch {
            snackbar.showSnackbar(message, duration = SnackbarDuration.Short)
        }
    }

    fun openTab(t: BrowserTab) {
        if (browser.selectTabObject(t)) onDone()
    }

    fun closeTab(t: BrowserTab) {
        val i = browser.tabs.indexOf(t)
        if (i >= 0) closeAt(i) else browser.closeTabObject(t)
    }

    fun duplicate(t: BrowserTab) {
        val i = browser.tabs.indexOf(t)
        if (i >= 0) {
            browser.duplicateTab(i)
        } else {
            // A group can hold tabs of the other window too: duplicate it there, behind the scenes.
            browser.openInBackground(if (t.isHome) "about:blank" else t.url, t.isPrivate)
        }
    }

    fun closeOthers(t: BrowserTab) {
        val i = browser.tabs.indexOf(t)
        if (i >= 0) browser.closeOtherTabs(i)
    }

    fun closeRight(t: BrowserTab) {
        val i = browser.tabs.indexOf(t)
        if (i >= 0) browser.closeTabsToRight(i)
    }

    fun togglePick(t: BrowserTab) {
        selectedIds = if (t.id in selectedIds) selectedIds - t.id else selectedIds + t.id
    }

    fun deleteSelected() {
        val targets = browser.allOpenTabs().filter { it.id in selectedIds }
        if (targets.isEmpty()) {
            selectedIds = emptySet()
            return
        }
        selectedIds = emptySet()
        for (t in targets) browser.closeTabObject(t)
        val message = if (targets.size == 1) "Tab closed" else targets.size.toString() + " tabs closed"
        Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
    }

    fun bookmarkSelected() {
        val targets = browser.allOpenTabs().filter { it.id in selectedIds }
        val n = browser.bookmarkTabs(targets)
        val message = if (n > 0) "Bookmarked " + n + (if (n == 1) " tab" else " tabs") else "No new pages to bookmark"
        Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
    }

    fun bookmarkGroupNow(groupId: Int) {
        val n = browser.bookmarkGroup(groupId)
        val message = if (n > 0) "Bookmarked " + n + (if (n == 1) " tab" else " tabs") + " from this group" else "No new pages to bookmark in this group"
        Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
    }

    fun limitReached() {
        Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
    }

    fun newTabHere() {
        val ok = if (browser.privateWindow) browser.newPrivateTab() else browser.newTab()
        if (ok) onDone() else limitReached()
    }

    fun newNormalTab() {
        if (browser.newTab()) onDone() else limitReached()
    }

    fun newPrivateTab() {
        if (browser.newPrivateTab()) onDone() else limitReached()
    }

    Box(Modifier.fillMaxSize().background(cs.surface)) {
        Column(Modifier.fillMaxSize()) {
            // ---------------------------------------------------------------- top bar
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        when {
                            activeGroup != null -> openGroupId = -1
                            groupsMode -> groupsMode = false
                            else -> onDone()
                        }
                    },
                ) {
                    AppIcon(
                        "arrow-back",
                        size = 22.dp,
                        fallback = "\u2190",
                        contentDescription = when {
                            activeGroup != null -> "Back to all tabs"
                            groupsMode -> "Back to tabs"
                            else -> "Back"
                        },
                    )
                }
                if (activeGroup != null) {
                    Box(Modifier.size(13.dp).clip(CircleShape).background(groupColor(activeGroup.color)))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        activeGroup.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box {
                        IconButton(onClick = { groupMenu = true }) {
                            AppIcon("more-vertical", size = 20.dp, fallback = "\u22ee", contentDescription = "Group options")
                        }
                        DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                            MenuRow("Rename or change colour", icon = "edit", iconFallback = "\u270e") {
                                groupMenu = false
                                editingGroup = activeGroup
                            }
                            MenuRow("Bookmark all tabs", icon = "bookmark") {
                                groupMenu = false
                                bookmarkGroupNow(activeGroup.id)
                            }
                            MenuRow("Disband group", icon = "tabs") {
                                groupMenu = false
                                browser.ungroup(activeGroup.id)
                                openGroupId = -1
                            }
                            HorizontalDivider()
                            MenuRow("Close group", icon = "close", iconFallback = "\u2715") {
                                groupMenu = false
                                closeGroupNow(activeGroup)
                            }
                        }
                    }
                } else {
                    // The Chrome-style mode switch: normal tabs, incognito, or tab groups, at any time.
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModeChip(
                            label = "Normal",
                            count = normalCount,
                            icon = "tabs",
                            fallback = "\u25a6",
                            selected = !privateWindow && !groupsMode,
                            onClick = {
                                groupsMode = false
                                openGroupId = -1
                                if (privateWindow) browser.showWindow(false)
                            },
                        )
                        ModeChip(
                            label = "Incognito",
                            count = privateCount,
                            icon = "incognito",
                            fallback = "\ud83d\udd76",
                            selected = privateWindow && !groupsMode,
                            accent = INCOGNITO_ACCENT,
                            onClick = {
                                groupsMode = false
                                openGroupId = -1
                                if (!privateWindow) browser.showWindow(true)
                            },
                        )
                        ModeChip(
                            label = "Tab groups",
                            count = browser.tabGroups.size,
                            icon = "tabs",
                            fallback = "\u25a6",
                            selected = groupsMode,
                            onClick = {
                                openGroupId = -1
                                groupsMode = true
                                searching = false
                                query = ""
                            },
                        )
                    }
                    if (!groupsMode) {
                        IconButton(
                            onClick = {
                                searching = !searching
                                if (!searching) query = ""
                            },
                        ) {
                            AppIcon(
                                if (searching) "close" else "search",
                                size = 20.dp,
                                fallback = if (searching) "\u2715" else "\ud83d\udd0d",
                                contentDescription = if (searching) "Close tab search" else "Find a tab",
                            )
                        }
                    } else {
                        Spacer(Modifier.width(8.dp))
                    }
                    Box {
                        IconButton(onClick = { overflowMenu = true }) {
                            AppIcon("more-vertical", size = 20.dp, fallback = "\u22ee", contentDescription = "More options")
                        }
                        DropdownMenu(expanded = overflowMenu, onDismissRequest = { overflowMenu = false }) {
                            MenuRow(
                                if (privateWindow) "New private tab" else "New tab",
                                icon = if (privateWindow) "incognito" else "new_tab",
                                iconFallback = "+",
                            ) {
                                overflowMenu = false
                                newTabHere()
                            }
                            if (privateWindow) {
                                MenuRow("New tab", icon = "new_tab", iconFallback = "+") {
                                    overflowMenu = false
                                    newNormalTab()
                                }
                            } else {
                                MenuRow("New private tab", icon = "incognito") {
                                    overflowMenu = false
                                    newPrivateTab()
                                }
                            }
                            if (browser.canReopen) {
                                MenuRow("Reopen closed tab", icon = "history", iconFallback = "\u21ba") {
                                    overflowMenu = false
                                    if (browser.reopenClosedTab()) onDone() else limitReached()
                                }
                            }
                            HorizontalDivider()
                            if (privateWindow) {
                                MenuRow("Move this tab to Normal tab", icon = "open_in_app", iconFallback = "\u2197") {
                                    overflowMenu = false
                                    if (browser.movePrivateTabToNormal()) onDone()
                                }
                                MenuRow("Close private tabs (" + privateCount + ")", icon = "close", iconFallback = "\u2715") {
                                    overflowMenu = false
                                    browser.closeAllPrivateTabs()
                                    onDone()
                                }
                            } else {
                                MenuRow("Close all tabs", icon = "close", iconFallback = "\u2715") {
                                    overflowMenu = false
                                    browser.closeAllTabs()
                                    onDone()
                                }
                                if (privateCount > 0) {
                                    MenuRow("Close private tabs (" + privateCount + ")", icon = "close", iconFallback = "\u2715") {
                                        overflowMenu = false
                                        browser.closeAllPrivateTabs()
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (activeGroup == null && !groupsMode && searching) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Find a tab") },
                    leadingIcon = { AppIcon("search", size = 18.dp, tint = cs.onSurfaceVariant, fallback = "\ud83d\udd0d") },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                AppIcon(
                                    "close",
                                    size = 16.dp,
                                    tint = cs.onSurfaceVariant,
                                    fallback = "\u2715",
                                    contentDescription = "Clear tab search",
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            // ---------------------------------------------------------------- tab grid
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (activeGroup != null) {
                    val groupTabs = browser.groupTabs(activeGroup.id)
                    val accent = groupColor(activeGroup.color)
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(groupTabs, key = { it.id }) { t ->
                            SwipeToClose(key = "tab-" + t.id, onDismiss = { closeTab(t) }) {
                                TabCard(
                                    t = t,
                                    selected = t.id == browser.current.id,
                                    thumb = browser.thumbs[t.id],
                                    groupColor = accent,
                                    groupName = activeGroup.name,
                                    canCloseOthers = browser.tabs.size > 1 && browser.tabs.any { it.id == t.id },
                                    canCloseRight = browser.tabs.indexOf(t) in 0 until browser.tabs.lastIndex,
                                    onOpen = { openTab(t) },
                                    onClose = { closeTab(t) },
                                    onDuplicate = { duplicate(t) },
                                    onCloseOthers = { closeOthers(t) },
                                    onCloseRight = { closeRight(t) },
                                    onGroup = { groupPickerTab = t },
                                    onUngroup = { browser.removeFromGroup(t) },
                                    picked = t.id in selectedIds,
                                    onPickToggle = { togglePick(t) },
                                )
                            }
                        }
                    }
                } else if (groupsMode) {
                    val groups = browser.tabGroups
                    if (groups.isEmpty()) {
                        EmptyState(
                            icon = "tabs",
                            title = "No tab groups",
                            message = "Create a tab group from the Tab group button below, then add tabs to keep related pages together.",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(key = "groups-count", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    groups.size.toString() + if (groups.size == 1) " tab group" else " tab groups",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                                )
                            }
                            items(groups, key = { g -> "group-" + g.id }) { g ->
                                val groupTabs = browser.groupTabs(g.id)
                                SwipeToClose(key = "group-" + g.id, onDismiss = { closeGroupNow(g) }) {
                                    GroupCard(
                                        group = g,
                                        tabs = groupTabs,
                                        thumbs = browser.thumbs,
                                        selected = groupTabs.any { it.id == browser.current.id },
                                        onOpen = {
                                            openGroupId = g.id
                                            groupsMode = false
                                        },
                                        onEdit = { editingGroup = g },
                                        onUngroup = { browser.ungroup(g.id) },
                                        onClose = { closeGroupNow(g) },
                                        onBookmarkAll = { bookmarkGroupNow(g.id) },
                                    )
                                }
                            }
                        }
                    }
                } else if (filtering) {
                    if (matches.isEmpty()) {
                        EmptyState(
                            icon = "search",
                            title = "No matching tabs",
                            message = "No tab matches \u201c" + q + "\u201d. Try a different word.",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(matches, key = { it.id }) { t ->
                                val g = browser.groupOf(t)
                                SwipeToClose(key = "tab-" + t.id, onDismiss = { closeTab(t) }) {
                                    TabCard(
                                        t = t,
                                        selected = t.id == browser.current.id,
                                        thumb = browser.thumbs[t.id],
                                        groupColor = g?.let { groupColor(it.color) },
                                        groupName = g?.name,
                                        canCloseOthers = allTabs.size > 1,
                                        canCloseRight = browser.tabs.indexOf(t) < browser.tabs.lastIndex,
                                        onOpen = { openTab(t) },
                                        onClose = { closeTab(t) },
                                        onDuplicate = { duplicate(t) },
                                        onCloseOthers = { closeOthers(t) },
                                        onCloseRight = { closeRight(t) },
                                        onGroup = { groupPickerTab = t },
                                        onUngroup = if (t.groupId >= 0) ({ browser.removeFromGroup(t) }) else null,
                                        picked = t.id in selectedIds,
                                        onPickToggle = { togglePick(t) },
                                    )
                                }
                            }
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (allGroups.isNotEmpty()) {
                            item(key = "groups-title", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    "Tab groups",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                                )
                            }
                            for (g in allGroups) {
                                item(key = "group-" + g.id, span = { GridItemSpan(maxLineSpan) }) {
                                    val groupTabs = browser.groupTabs(g.id)
                                    SwipeToClose(key = "group-" + g.id, onDismiss = { closeGroupNow(g) }) {
                                        GroupCard(
                                            group = g,
                                            tabs = groupTabs,
                                            thumbs = browser.thumbs,
                                            selected = groupTabs.any { it.id == browser.current.id },
                                            onOpen = { openGroupId = g.id },
                                            onEdit = { editingGroup = g },
                                            onUngroup = { browser.ungroup(g.id) },
                                            onClose = { closeGroupNow(g) },
                                            onBookmarkAll = { bookmarkGroupNow(g.id) },
                                            dropTarget = dragOverGroupId == g.id,
                                        )
                                    }
                                }
                            }
                            if (ungrouped.isNotEmpty()) {
                                item(key = "tabs-title", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        "Tabs",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                                    )
                                }
                            }
                        }
                        items(ungrouped, key = { it.id }) { t ->
                            val i = allTabs.indexOfFirst { it.id == t.id }
                            val dragging = dragId == t.id
                            val dragModifier = Modifier.pointerInput(t.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dragId = t.id
                                        dragExpectedIndex = gridState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.key == t.id }?.index ?: -1
                                        dragOverGroupId = -1
                                        dragOffset = Offset.Zero
                                    },
                                    onDrag = { change, delta ->
                                        change.consume()
                                        dragOffset += delta
                                        val infos = gridState.layoutInfo.visibleItemsInfo
                                        val me = infos.firstOrNull { it.key == t.id }
                                        if (me != null && me.index == dragExpectedIndex) {
                                            val cx = me.offset.x + me.size.width / 2f + dragOffset.x
                                            val cy = me.offset.y + me.size.height / 2f + dragOffset.y
                                            val hit = infos.firstOrNull {
                                                it.key != t.id &&
                                                    cx >= it.offset.x && cx <= it.offset.x + it.size.width &&
                                                    cy >= it.offset.y && cy <= it.offset.y + it.size.height
                                            }
                                            val key = hit?.key
                                            if (key is String && key.startsWith("group-")) {
                                                dragOverGroupId = key.removePrefix("group-").toIntOrNull() ?: -1
                                            } else {
                                                dragOverGroupId = -1
                                                if (key is Int && hit != null) {
                                                    val from = browser.tabs.indexOfFirst { it.id == t.id }
                                                    val to = browser.tabs.indexOfFirst { it.id == key }
                                                    if (from >= 0 && to >= 0 && from != to) {
                                                        browser.moveTab(from, to)
                                                        dragOffset += Offset(
                                                            (me.offset.x - hit.offset.x).toFloat(),
                                                            (me.offset.y - hit.offset.y).toFloat(),
                                                        )
                                                        dragExpectedIndex = hit.index
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        val targetGroup = dragOverGroupId
                                        val dragged = dragId?.let { id ->
                                            browser.allOpenTabs().firstOrNull { it.id == id }
                                        }
                                        if (targetGroup >= 0 && dragged != null &&
                                            browser.tabGroups.any { it.id == targetGroup }
                                        ) {
                                            val groupName = browser.tabGroups.firstOrNull { it.id == targetGroup }?.name
                                            browser.addToGroup(dragged, targetGroup)
                                            val message = "Added to " + groupName.orEmpty().ifBlank { "tab group" }
                                            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
                                        }
                                        dragId = null
                                        dragExpectedIndex = -1
                                        dragOverGroupId = -1
                                        dragOffset = Offset.Zero
                                        lastDragEnd = System.currentTimeMillis()
                                    },
                                    onDragCancel = {
                                        dragId = null
                                        dragExpectedIndex = -1
                                        dragOverGroupId = -1
                                        dragOffset = Offset.Zero
                                        lastDragEnd = System.currentTimeMillis()
                                    },
                                )
                            }
                            SwipeToClose(
                                key = "tab-" + t.id,
                                enabled = !dragging,
                                onDismiss = { closeTab(t) },
                                modifier = Modifier.zIndex(if (dragging) 1f else 0f),
                            ) {
                                TabCard(
                                    t = t,
                                    selected = t.id == browser.current.id,
                                    thumb = browser.thumbs[t.id],
                                    groupColor = null,
                                    groupName = null,
                                    canCloseOthers = allTabs.size > 1,
                                    canCloseRight = i < allTabs.lastIndex,
                                    onOpen = {
                                        // A long press that ends without moving must not open the tab.
                                        if (dragId == null && System.currentTimeMillis() - lastDragEnd > 400) openTab(t)
                                    },
                                    onClose = { closeTab(t) },
                                    onDuplicate = { duplicate(t) },
                                    onCloseOthers = { closeOthers(t) },
                                    onCloseRight = { closeRight(t) },
                                    onGroup = { groupPickerTab = t },
                                    onUngroup = null,
                                    picked = t.id in selectedIds,
                                    onPickToggle = { togglePick(t) },
                                    modifier = Modifier
                                        .graphicsLayer {
                                            if (dragging) {
                                                translationX = dragOffset.x
                                                translationY = dragOffset.y
                                                scaleX = 1.05f
                                                scaleY = 1.05f
                                            }
                                        }
                                        .then(dragModifier),
                                )
                            }
                        }
                    }
                }
            }

            // ---------------------------------------------------------------- bottom bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectedTabs.isNotEmpty()) {
                    IconButton(onClick = { selectedIds = emptySet() }) {
                        AppIcon(
                            "close",
                            size = 20.dp,
                            fallback = "\u2715",
                            contentDescription = "Clear selection",
                        )
                    }
                    OutlinedButton(
                        onClick = { bookmarkSelected() },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        AppIcon("bookmark", size = 18.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Bookmark (" + selectedTabs.size + ")")
                    }
                    Button(
                        onClick = { deleteSelected() },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cs.error,
                            contentColor = cs.onError,
                        ),
                    ) {
                        AppIcon("delete_bin", size = 18.dp, fallback = "\ud83d\uddd1")
                        Spacer(Modifier.width(6.dp))
                        Text("Delete (" + selectedTabs.size + ")")
                    }
                } else if (activeGroup != null) {
                    OutlinedButton(
                        onClick = {
                            browser.ungroup(activeGroup.id)
                            openGroupId = -1
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        AppIcon("tabs", size = 18.dp, fallback = "\u25a6")
                        Spacer(Modifier.width(6.dp))
                        Text("Disband")
                    }
                    Button(
                        onClick = {
                            if (browser.newTabInGroup(activeGroup.id)) onDone() else limitReached()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        AppIcon("new_tab", size = 18.dp, fallback = "+")
                        Spacer(Modifier.width(6.dp))
                        Text("New tab")
                    }
                } else {
                    OutlinedButton(
                        onClick = { groupPickerTab = browser.current },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        AppIcon("tabs", size = 18.dp, fallback = "\u25a6")
                        Spacer(Modifier.width(6.dp))
                        Text("Tab group")
                    }
                    Button(
                        onClick = { newTabHere() },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        AppIcon("new_tab", size = 18.dp, fallback = "+")
                        Spacer(Modifier.width(6.dp))
                        Text("New tab")
                    }
                }
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 78.dp))
    }

    // ---------------------------------------------------------------- group dialogs
    val pickTab = groupPickerTab
    if (pickTab != null) {
        GroupPickerDialog(
            browser = browser,
            tab = pickTab,
            onDismiss = { groupPickerTab = null },
            onNewGroup = {
                groupPickerTab = null
                newGroupTab = pickTab
            },
        )
    }

    val creatingFor = newGroupTab
    if (creatingFor != null) {
        GroupEditDialog(
            title = "New tab group",
            initialName = "",
            initialColor = browser.tabGroups.size % GROUP_COLORS.size,
            confirmLabel = "Create",
            onDismiss = { newGroupTab = null },
            onSave = { name, color ->
                browser.createGroup(creatingFor, name, color)
                newGroupTab = null
            },
        )
    }

    val edit = editingGroup
    if (edit != null) {
        GroupEditDialog(
            title = "Tab group",
            initialName = edit.name,
            initialColor = edit.color,
            confirmLabel = "Save",
            onDismiss = { editingGroup = null },
            onSave = { name, color ->
                browser.renameGroup(edit.id, name)
                browser.recolorGroup(edit.id, color)
                editingGroup = null
            },
        )
    }
}

/**
 * Swipes a card left or right to close it. A mostly horizontal drag is claimed so the grid can
 * still scroll vertically and a long press can still drag a tab into a group. The card follows
 * the finger, springs back when the swipe is too short, and disappears when it is long enough.
 * [key] keeps the offset with the card while the list recomposes.
 */
@Composable
private fun SwipeToClose(
    key: Any,
    enabled: Boolean = true,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val threshold = minOf(widthPx * 0.30f, with(density) { 84.dp.toPx() })
        val offset = remember(key) { Animatable(0f) }
        val swipeScope = rememberCoroutineScope()
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = offset.value
                    val fraction = (abs(offset.value) / widthPx).coerceIn(0f, 1f)
                    alpha = 1f - fraction * 0.45f
                }
                .pointerInput(key, enabled, widthPx, threshold) {
                    if (!enabled) {
                        if (offset.value != 0f) swipeScope.launch { offset.snapTo(0f) }
                        return@pointerInput
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // Clear any leftover shift if the previous gesture was interrupted.
                        if (offset.value != 0f) swipeScope.launch { offset.snapTo(0f) }
                        val slop = viewConfiguration.touchSlop
                        val startX = down.position.x
                        val startY = down.position.y
                        var claimed = false
                        var dismissed = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (claimed) {
                                    change.consume()
                                    if (abs(offset.value) >= threshold) {
                                        val target = if (offset.value > 0f) widthPx * 1.15f else -widthPx * 1.15f
                                        dismissed = true
                                        swipeScope.launch {
                                            offset.animateTo(target, tween(durationMillis = 140))
                                            onDismiss()
                                        }
                                    } else {
                                        swipeScope.launch { offset.animateTo(0f, spring()) }
                                    }
                                }
                                break
                            }
                            // A child drag (long press to group) owns this gesture once it consumes moves.
                            if (change.isConsumed) break
                            val dx = change.position.x - startX
                            val dy = change.position.y - startY
                            if (!claimed) {
                                if (abs(dx) > slop && abs(dx) > abs(dy)) {
                                    claimed = true
                                } else if (abs(dy) > slop) {
                                    break
                                }
                            }
                            if (claimed) {
                                change.consume()
                                swipeScope.launch { offset.snapTo(dx.coerceIn(-widthPx, widthPx)) }
                            }
                        }
                        if (claimed && !dismissed && offset.value != 0f) {
                            // The pointer was cancelled (or the card is still being dragged): put it back.
                            swipeScope.launch { offset.animateTo(0f, spring()) }
                        }
                    }
                },
        ) {
            content()
        }
    }
}

/** One of the mode chips at the top of the tab switcher: Normal, Incognito or Tab groups. */
@Composable
private fun ModeChip(
    label: String,
    count: Int,
    icon: String,
    fallback: String,
    selected: Boolean,
    accent: Color? = null,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val color = accent ?: cs.primary
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) color.copy(alpha = 0.18f) else cs.surfaceContainerHigh,
        border = if (selected) BorderStroke(1.dp, color.copy(alpha = 0.7f)) else null,
        modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(icon, size = 16.dp, tint = if (selected) color else cs.onSurfaceVariant, fallback = fallback)
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) color else cs.onSurface,
            )
            Spacer(Modifier.width(4.dp))
            Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
    }
}

/** A preview of one tab (its picture, or a site icon): used on cards and on group previews. */
@Composable
private fun TabPreview(t: BrowserTab, thumb: ImageBitmap?, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            thumb != null && !t.isPrivate -> Image(
                bitmap = thumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
            t.isPrivate -> AppIcon("incognito", size = 34.dp, tint = Color.White, fallback = "\ud83d\udd76\ufe0f")
            t.isHome -> AppIcon("globe", size = 34.dp, tint = cs.onSurfaceVariant, fallback = "\u2302")
            else -> Favicon(t.url, t.title.ifBlank { hostOf(t.url) }, 42.dp)
        }
    }
}

/** A group card: its colour and name, how many tabs it holds and small previews of them. */
@Composable
private fun GroupCard(
    group: TabGroup,
    tabs: List<BrowserTab>,
    thumbs: Map<Int, ImageBitmap>,
    selected: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onUngroup: () -> Unit,
    onClose: () -> Unit,
    onBookmarkAll: () -> Unit,
    dropTarget: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val accent = groupColor(group.color)
    var menu by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (dropTarget) accent.copy(alpha = 0.20f) else cs.surfaceContainerHigh,
        border = BorderStroke(
            if (dropTarget) 3.dp else if (selected) 2.dp else 1.5.dp,
            if (dropTarget || selected) accent else accent.copy(alpha = 0.7f),
        ),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onOpen),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(15.dp).clip(CircleShape).background(accent))
                Spacer(Modifier.width(8.dp))
                Text(
                    group.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (dropTarget) "Drop to add" else tabs.size.toString() + if (tabs.size == 1) " tab" else " tabs",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dropTarget) accent else cs.onSurfaceVariant,
                    maxLines = 1,
                )
                Box {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).clickable { menu = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(
                            "more-vertical",
                            size = 18.dp,
                            tint = cs.onSurfaceVariant,
                            fallback = "\u22ee",
                            contentDescription = "Group options",
                        )
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        MenuRow("Rename or change colour", icon = "edit", iconFallback = "\u270e") {
                            menu = false
                            onEdit()
                        }
                        MenuRow("Bookmark all tabs", icon = "bookmark") {
                            menu = false
                            onBookmarkAll()
                        }
                        MenuRow("Disband group", icon = "tabs") {
                            menu = false
                            onUngroup()
                        }
                        HorizontalDivider()
                        MenuRow("Close group", icon = "close", iconFallback = "\u2715") {
                            menu = false
                            onClose()
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().height(82.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (t in tabs.take(4)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (t.isPrivate) INCOGNITO_BG else cs.surfaceVariant),
                    ) {
                        TabPreview(t, thumbs[t.id], Modifier.fillMaxSize())
                    }
                }
                if (tabs.size > 4) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .background(cs.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+" + (tabs.size - 4), style = MaterialTheme.typography.titleSmall, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** One modern preview card: the page picture, its icon, the title below, menu and close buttons. */
@Composable
private fun TabCard(
    t: BrowserTab,
    selected: Boolean,
    thumb: ImageBitmap?,
    groupColor: Color?,
    groupName: String?,
    canCloseOthers: Boolean,
    canCloseRight: Boolean,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onDuplicate: () -> Unit,
    onCloseOthers: () -> Unit,
    onCloseRight: () -> Unit,
    onGroup: () -> Unit,
    onUngroup: (() -> Unit)?,
    picked: Boolean = false,
    onPickToggle: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val priv = t.isPrivate
    val bg = if (priv) INCOGNITO_BG else cs.surfaceContainerHigh
    val fg = if (priv) Color.White else cs.onSurface
    val muted = if (priv) Color(0xFFC9C6D3) else cs.onSurfaceVariant
    val accent = if (priv) INCOGNITO_ACCENT else cs.primary
    // The title of a private tab is not shown, in case somebody looks over a shoulder.
    val label = if (priv) "Private tab" else t.title.ifBlank { if (t.isHome) "Start page" else shortUrl(t.url) }
    val sub = when {
        priv -> ""
        t.isHome -> "New tab"
        groupName != null -> hostOf(t.url) + " \u00b7 " + groupName
        else -> hostOf(t.url)
    }
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        shape = shape,
        color = bg,
        tonalElevation = if (priv) 0.dp else 2.dp,
        border = when {
            picked -> BorderStroke(2.5.dp, accent)
            selected -> BorderStroke(2.5.dp, accent)
            groupColor != null -> BorderStroke(1.5.dp, groupColor)
            else -> null
        },
        modifier = modifier.fillMaxWidth().aspectRatio(0.78f).clip(shape).clickable(onClick = onOpen),
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(if (priv) Color(0xFF202027) else cs.surfaceVariant),
            ) {
                TabPreview(t, thumb, Modifier.fillMaxSize())

                if (!priv && !t.isHome && !t.isOpened()) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon("offline", size = 13.dp, tint = Color.White, fallback = "z")
                    }
                }

                Box(Modifier.align(Alignment.TopStart).padding(6.dp)) {
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.5f))
                            .clickable { menuOpen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(
                            "more-vertical",
                            size = 16.dp,
                            tint = Color.White,
                            fallback = "\u22ee",
                            contentDescription = "Tab options",
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        MenuRow(
                            if (t.groupId >= 0) "Move to tab group" else "Add to tab group",
                            icon = "tabs",
                        ) {
                            menuOpen = false
                            onGroup()
                        }
                        if (onUngroup != null) {
                            MenuRow("Remove from tab group", icon = "tabs") {
                                menuOpen = false
                                onUngroup()
                            }
                        }
                        HorizontalDivider()
                        MenuRow("Duplicate", icon = "copy") {
                            menuOpen = false
                            onDuplicate()
                        }
                        DropdownMenuItem(
                            text = { Text("Close other tabs") },
                            leadingIcon = { AppIcon("close", size = 18.dp, fallback = "\u2715") },
                            enabled = canCloseOthers,
                            onClick = {
                                menuOpen = false
                                onCloseOthers()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Close tabs to the right") },
                            leadingIcon = { AppIcon("close", size = 18.dp, fallback = "\u2715") },
                            enabled = canCloseRight,
                            onClick = {
                                menuOpen = false
                                onCloseRight()
                            },
                        )
                        HorizontalDivider()
                        MenuRow("Close", icon = "close", iconFallback = "\u2715") {
                            menuOpen = false
                            onClose()
                        }
                    }
                }

                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        "close",
                        size = 15.dp,
                        tint = Color.White,
                        fallback = "\u2715",
                        contentDescription = "Close tab",
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!priv && !t.isHome) {
                    Favicon(t.url, label, 18.dp)
                    Spacer(Modifier.width(7.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = fg,
                    )
                    if (sub.isNotEmpty()) {
                        Text(
                            sub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 11.sp,
                            color = muted,
                        )
                    }
                }
                if (onPickToggle != null) {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(if (picked) accent else Color.Transparent)
                            .border(1.5.dp, if (picked) accent else muted, CircleShape)
                            .clickable(
                                onClickLabel = if (picked) "Deselect tab" else "Select tab",
                                onClick = { onPickToggle?.invoke() },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (picked) {
                            AppIcon(
                                "check",
                                size = 14.dp,
                                tint = if (priv) Color(0xFF1B1B1F) else cs.onPrimary,
                                fallback = "\u2713",
                                contentDescription = "Selected",
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Picks an existing tab group for the tab, or starts a new group. */
@Composable
private fun GroupPickerDialog(
    browser: BrowserController,
    tab: BrowserTab,
    onDismiss: () -> Unit,
    onNewGroup: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val groups = browser.tabGroups
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tab group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    (if (tab.isPrivate) "Private tab" else tab.title.ifBlank { hostOf(tab.url) }).take(80),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (groups.isNotEmpty()) {
                    Text("Add to a group", style = MaterialTheme.typography.labelLarge)
                    for (g in groups) {
                        val count = browser.groupTabs(g.id).size
                        val active = tab.groupId == g.id
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) cs.secondaryContainer else cs.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                browser.addToGroup(tab, g.id)
                                onDismiss()
                            },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(14.dp).clip(CircleShape).background(groupColor(g.color)))
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    g.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(count.toString(), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    Text("No tab groups yet.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                if (tab.groupId >= 0) {
                    TextButton(onClick = {
                        browser.removeFromGroup(tab)
                        onDismiss()
                    }) {
                        AppIcon("delete_bin", size = 18.dp, fallback = "\ud83d\uddd1")
                        Spacer(Modifier.width(6.dp))
                        Text("Remove from tab group")
                    }
                }
                HorizontalDivider()
                OutlinedButton(onClick = onNewGroup, modifier = Modifier.fillMaxWidth()) {
                    AppIcon("tabs", size = 18.dp, fallback = "\u25a6")
                    Spacer(Modifier.width(8.dp))
                    Text("New tab group")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Names or renames a tab group and picks its colour. */
@Composable
private fun GroupEditDialog(
    title: String,
    initialName: String,
    initialColor: Int,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onSave: (String, Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var name by remember { mutableStateOf(initialName) }
    var color by remember { mutableStateOf(initialColor.coerceIn(0, GROUP_COLORS.lastIndex)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val nameKb = formDone()
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Group name") },
                    placeholder = { Text("Tab group") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = nameKb.options,
                    keyboardActions = nameKb.actions,
                )
                Text("Colour", style = MaterialTheme.typography.labelLarge)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GROUP_COLORS.forEachIndexed { i, c ->
                        val selected = i == color
                        Box(
                            Modifier
                                .size(34.dp)
                                .then(if (selected) Modifier.border(2.dp, cs.onSurface, CircleShape) else Modifier)
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(c)
                                .clickable { color = i },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name, color) }) {
                AppIcon("save", size = 16.dp, fallback = "\ud83d\udcbe")
                Spacer(Modifier.width(4.dp))
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
