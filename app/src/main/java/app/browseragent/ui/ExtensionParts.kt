package app.browseragent.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.browseragent.browser.ExtItem
import kotlinx.coroutines.suspendCancellableCoroutine
import org.mozilla.geckoview.Image as GeckoImage
import org.mozilla.geckoview.WebExtension
import java.util.WeakHashMap
import kotlin.coroutines.resume

/**
 * The icons of the add-ons. GeckoView gives an [GeckoImage] that is asked for a bitmap once and kept
 * for as long as the add-on lives.
 */
private val iconCache = WeakHashMap<GeckoImage, Bitmap?>()
private val iconLock = Any()

@Composable
internal fun ExtensionIcon(image: GeckoImage?, size: Dp, modifier: Modifier = Modifier) {
    var bitmap by remember(image) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(image) {
        val icon = image ?: return@LaunchedEffect
        var cached: Bitmap? = null
        var known = false
        synchronized(iconLock) {
            known = iconCache.containsKey(icon)
            cached = iconCache[icon]
        }
        if (known) {
            bitmap = cached
            return@LaunchedEffect
        }
        val loaded = runCatching {
            suspendCancellableCoroutine<Bitmap?> { cont ->
                icon.getBitmap(128).accept(
                    { bmp -> if (cont.isActive) cont.resume(bmp) },
                    { if (cont.isActive) cont.resume(null) },
                )
            }
        }.getOrNull()
        synchronized(iconLock) { iconCache[icon] = loaded }
        bitmap = loaded
    }
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(size * 0.12f),
            )
        } else {
            AppIcon(
                name = "extension",
                size = size * 0.6f,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                fallback = "\ud83e\udde9",
            )
        }
    }
}

/** An add-on icon with its badge, such as the number of things uBlock Origin blocked on this page. */
@Composable
internal fun ExtensionActionIcon(
    image: GeckoImage?,
    action: WebExtension.Action?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        ExtensionIcon(image, size)
        val text = action?.badgeText?.trim().orEmpty()
        if (text.isNotEmpty()) {
            val background = action?.badgeBackgroundColor?.let { Color(it) } ?: Color(0xFFE34E2C)
            val foreground = action?.badgeTextColor?.let { Color(it) } ?: Color.White
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = size * 0.22f, y = (-size * 0.14f))
                    .background(background, CircleShape)
                    .padding(horizontal = size * 0.16f, vertical = size * 0.02f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (text.length > 4) text.take(3) + "\u2026" else text,
                    color = foreground,
                    fontSize = (size.value * 0.34f).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * One add-on in the side menu. The text is the title the add-on gives its button right now (some
 * change it while they work), with the add-on's name below when the two differ. The badge on the
 * icon shows this tab's count.
 */
@Composable
internal fun ExtensionMenuRow(
    item: ExtItem,
    action: WebExtension.Action?,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val title = action?.title?.trim()?.takeIf { it.isNotEmpty() }
    val label = title ?: item.name
    val sub = if (title != null && title != item.name) item.name else null
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExtensionActionIcon(action?.icon ?: item.icon, action, 28.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) {
                Text(
                    sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
