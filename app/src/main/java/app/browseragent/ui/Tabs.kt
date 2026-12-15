package app.browseragent.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.browseragent.browser.BrowserController
import app.browseragent.browser.BrowserTab
import app.browseragent.browser.PageError

/**
 * The open tabs as a grid of square cards with a small picture of the page. Tap a card to switch
 * to it, the cross closes it, and a long press followed by a drag moves it to another place.
 * Private tabs are dark and show no title and no picture.
 */
@Composable
internal fun TabsScreen(browser: BrowserController, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val privateCount = browser.privateTabCount()
    val gridState = rememberLazyGridState()

    // The card that is being dragged, where it is in the list, and how far the finger moved it.
    var dragId by remember { mutableStateOf<Int?>(null) }
    var dragIndex by remember { mutableStateOf(-1) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var lastDragEnd by remember { mutableStateOf(0L) }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (browser.newTab()) {
                        onDone()
                    } else {
                        Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                    }
                },
            ) { Text("+ New tab") }
            FilledTonalButton(
                onClick = {
                    if (browser.newPrivateTab()) {
                        onDone()
                    } else {
                        Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                    }
                },
            ) { Text("\ud83d\udd76\ufe0f Private") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    browser.closeAllTabs()
                    onDone()
                },
            ) { Text("Close all") }
            if (privateCount > 0) {
                OutlinedButton(onClick = { browser.closeAllPrivateTabs() }) {
                    Text("Close private tabs (" + privateCount + ")")
                }
            }
        }
        Text(
            "Hold a tab and drag it to move it",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(browser.tabs, key = { _, t -> t.id }) { i, t ->
                val dragging = dragId == t.id
                TabCard(
                    t = t,
                    selected = i == browser.currentIndex,
                    thumb = browser.thumbs[t.id],
                    onOpen = {
                        // A long press that ends without moving must not open the tab.
                        if (dragId == null && System.currentTimeMillis() - lastDragEnd > 400) {
                            browser.selectTab(i)
                            onDone()
                        }
                    },
                    onClose = { browser.closeTab(i) },
                    modifier = Modifier
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer {
                            if (dragging) {
                                translationX = dragOffset.x
                                translationY = dragOffset.y
                                scaleX = 1.05f
                                scaleY = 1.05f
                            }
                        }
                        .pointerInput(t.id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    dragId = t.id
                                    dragIndex = browser.tabs.indexOfFirst { it.id == t.id }
                                    dragOffset = Offset.Zero
                                },
                                onDrag = { change, delta ->
                                    change.consume()
                                    dragOffset += delta
                                    val infos = gridState.layoutInfo.visibleItemsInfo
                                    val me = infos.firstOrNull { it.key == t.id }
                                    // After a move the layout is briefly old: wait until it catches up.
                                    if (me != null && me.index == dragIndex) {
                                        val cx = me.offset.x + me.size.width / 2f + dragOffset.x
                                        val cy = me.offset.y + me.size.height / 2f + dragOffset.y
                                        val hit = infos.firstOrNull {
                                            it.index != dragIndex &&
                                                cx >= it.offset.x && cx <= it.offset.x + it.size.width &&
                                                cy >= it.offset.y && cy <= it.offset.y + it.size.height
                                        }
                                        if (hit != null) {
                                            val shiftX = (me.offset.x - hit.offset.x).toFloat()
                                            val shiftY = (me.offset.y - hit.offset.y).toFloat()
                                            browser.moveTab(dragIndex, hit.index)
                                            dragOffset += Offset(shiftX, shiftY)
                                            dragIndex = hit.index
                                        }
                                    }
                                },
                                onDragEnd = {
                                    dragId = null
                                    dragIndex = -1
                                    dragOffset = Offset.Zero
                                    lastDragEnd = System.currentTimeMillis()
                                },
                                onDragCancel = {
                                    dragId = null
                                    dragIndex = -1
                                    dragOffset = Offset.Zero
                                    lastDragEnd = System.currentTimeMillis()
                                },
                            )
                        },
                )
            }
        }
    }
}

/** One square tab card: the page picture (or a big letter), the title below, a cross in the corner. */
@Composable
private fun TabCard(
    t: BrowserTab,
    selected: Boolean,
    thumb: ImageBitmap?,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val priv = t.isPrivate
    val bg = if (priv) Color(0xFF2B2A33) else cs.surfaceVariant
    val accent = if (priv) Color(0xFFB39DFF) else cs.primary
    // The title of a private tab is not shown, in case somebody looks over a shoulder.
    val label = if (priv) {
        "Private tab"
    } else {
        t.title.ifBlank { if (t.isHome) "Start page" else shortUrl(t.url) }
    }
    val sub = if (priv) "" else if (t.isHome) "New tab" else hostOf(t.url)
    val letter = if (t.isHome) "\u2302" else hostOf(t.url).firstOrNull()?.uppercaseChar()?.toString() ?: "?"

    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(bg)
            .then(if (selected) Modifier.border(3.dp, accent, shape) else Modifier)
            .clickable(onClick = onOpen),
    ) {
        if (thumb != null && !priv) {
            Image(
                bitmap = thumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                if (priv) "\ud83d\udd76\ufe0f" else letter,
                Modifier.align(Alignment.Center),
                fontSize = 44.sp,
                color = if (priv) Color.White else cs.onSurfaceVariant,
            )
        }

        // The title sits on a dark strip so it can be read on top of any picture.
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Text(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                color = Color.White,
            )
            if (sub.isNotEmpty()) {
                Text(
                    sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.sp,
                    color = Color(0xFFD0D0D8),
                )
            }
        }

        // A tab that is asleep (not running) is marked.
        if (!priv && !t.isHome && !t.isOpened()) {
            Text("\ud83d\udca4", Modifier.align(Alignment.TopStart).padding(8.dp), fontSize = 16.sp)
        }

        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(30.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Text("\u2715", color = Color.White, fontSize = 14.sp)
        }
    }
}

/** Shown instead of a page that could not be opened or does not exist (404). */
@Composable
internal fun ErrorPage(browser: BrowserController, err: PageError) {
    val cs = MaterialTheme.colorScheme
    val notFound = err.kind == "notfound"

    Column(
        Modifier.fillMaxSize().background(cs.background).verticalScroll(rememberScrollState()).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(if (notFound) "404" else "!", fontSize = 72.sp, fontWeight = FontWeight.Bold, color = cs.primary)
        Spacer(Modifier.height(8.dp))
        Text(
            if (notFound) "Page not found" else "Can't open this page",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (notFound) {
                "The server says this page does not exist. The address may be wrong, or the page was moved or removed."
            } else {
                "The site could not be reached. Check your connection and the address, then try again."
            },
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            shortUrl(err.url),
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = { browser.reload() }) { Text("Try again") }
        OutlinedButton(onClick = { browser.showHome() }) { Text("Start page") }
        if (notFound) {
            TextButton(onClick = { browser.dismissError() }) { Text("Show the site's own page") }
        }
    }
}
