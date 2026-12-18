package app.browseragent.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.caverock.androidsvg.SVG

/**
 * The SVG icons of the app. An icon NAME is the file app/src/main/assets/icons/NAME.svg. Each file
 * is drawn once per size and kept; the colour of the file does not matter, because the icon is
 * tinted with the colour of the screen (so it follows light and dark themes and the accent).
 */
object IconCache {
    private val cache = HashMap<String, Bitmap?>()

    fun get(context: Context, name: String, px: Int): Bitmap? {
        val key = name + "@" + px
        if (cache.containsKey(key)) return cache[key]
        val bitmap = try {
            val svg = SVG.getFromAsset(context.assets, "icons/" + name + ".svg")

            // The SVG files declare width="1em" height="1em", which AndroidSVG does not
            // understand (it treats em as 1px), so the icons render tiny. Force the
            // document size to the size we actually want before rendering.
            svg.setDocumentWidth(px.toFloat())
            svg.setDocumentHeight(px.toFloat())

            val picture = svg.renderToPicture(px, px)
            val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            Canvas(b).drawPicture(picture)
            b
        } catch (e: Exception) {
            null
        }
        cache[key] = bitmap
        return bitmap
    }
}

/**
 * An icon from the icons folder. When the file does not exist yet, the fallback text (the old emoji
 * or sign) is shown in the same space, so the app looks complete while icons are being added.
 */
@Composable
fun AppIcon(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalContentColor.current,
    fallback: String = "",
    contentDescription: String? = null,
) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap = remember(name, px) { IconCache.get(context, name, px) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = contentDescription,
            modifier = modifier.size(size),
            colorFilter = ColorFilter.tint(tint),
        )
    } else {
        Box(
            modifier
                .size(size)
                .then(
                    if (contentDescription != null) {
                        Modifier.semantics { this.contentDescription = contentDescription }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (fallback.isNotEmpty()) Text(fallback, color = tint, fontSize = (size.value * 0.8f).sp)
        }
    }
}
