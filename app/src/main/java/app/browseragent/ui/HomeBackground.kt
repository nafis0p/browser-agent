package app.browseragent.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import app.browseragent.data.AppPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The colours offered for a solid start-page background (ARGB). */
internal val HOME_COLOR_PRESETS: List<Int> = listOf(
    0xFFF5F1E8.toInt(),
    0xFFFFF3E0.toInt(),
    0xFFFFEBEE.toInt(),
    0xFFF3E5F5.toInt(),
    0xFFE8F5E9.toInt(),
    0xFFE3F2FD.toInt(),
    0xFFE0F7FA.toInt(),
    0xFFECEFF1.toInt(),
    0xFF5C6BC0.toInt(),
    0xFF26A69A.toInt(),
    0xFF7E57C2.toInt(),
    0xFFEF6C00.toInt(),
    0xFF263238.toInt(),
    0xFF1B1B2F.toInt(),
    0xFF2D1B2E.toInt(),
    0xFF000000.toInt(),
)

/** Pairs of colours for a linear or radial start-page gradient (ARGB). */
internal val HOME_GRADIENT_PRESETS: List<Pair<Int, Int>> = listOf(
    0xFF667EEA.toInt() to 0xFF764BA2.toInt(),
    0xFF2193B0.toInt() to 0xFF6DD5ED.toInt(),
    0xFFEE9CA7.toInt() to 0xFFFFDDE1.toInt(),
    0xFFF6D365.toInt() to 0xFFFDA085.toInt(),
    0xFF89F7FE.toInt() to 0xFF66A6FF.toInt(),
    0xFF43E97B.toInt() to 0xFF38F9D7.toInt(),
    0xFF30CFD0.toInt() to 0xFF330867.toInt(),
    0xFF0F2027.toInt() to 0xFF2C5364.toInt(),
    0xFF434343.toInt() to 0xFF000000.toInt(),
)

/** What the start page draws behind its content. */
internal data class HomeBackground(
    val brush: Brush?,
    val image: ImageBitmap?,
    /** True when the backdrop is dark, so the text over it should be light. */
    val dark: Boolean,
    /** False for the default theme background; true when colours or an image are shown. */
    val custom: Boolean,
)

private data class LoadedImage(val image: ImageBitmap, val dark: Boolean)

private fun luminance(c: Color): Float = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue

private fun darkColor(c: Color): Boolean = luminance(c) < 0.5f

private fun darkBitmap(bmp: Bitmap): Boolean {
    val stepX = (bmp.width / 16).coerceAtLeast(1)
    val stepY = (bmp.height / 16).coerceAtLeast(1)
    var sum = 0.0
    var count = 0
    var y = stepY / 2
    while (y < bmp.height) {
        var x = stepX / 2
        while (x < bmp.width) {
            val p = bmp.getPixel(x, y)
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            sum += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
            count++
            x += stepX
        }
        y += stepY
    }
    return count > 0 && sum / count < 0.5
}

/**
 * Resolves the chosen start-page background. Colours and gradients are cheap; an imported image
 * is decoded off the main thread and read from the saved content URI when the choice changes.
 */
@Composable
internal fun rememberHomeBackground(prefs: AppPrefs): HomeBackground {
    val kind = prefs.homeBgKind
    val uri = prefs.homeBgImage
    val ctx = LocalContext.current
    val loaded by produceState<LoadedImage?>(null, kind, uri) {
        value = null
        if (kind == "image" && uri.isNotEmpty()) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
                        val bmp = BitmapFactory.decodeStream(stream)
                        if (bmp == null) null else LoadedImage(bmp.asImageBitmap(), darkBitmap(bmp))
                    }
                }.getOrNull()
            }
        }
    }

    return when (kind) {
        "color" -> {
            val c = Color(prefs.homeBgColor)
            HomeBackground(SolidColor(c), null, darkColor(c), true)
        }
        "gradient" -> {
            val c1 = Color(prefs.homeBgColor)
            val c2 = Color(prefs.homeBgColor2)
            HomeBackground(
                Brush.linearGradient(listOf(c1, c2)),
                null,
                (luminance(c1) + luminance(c2)) / 2f < 0.5f,
                true,
            )
        }
        "radial" -> {
            val c1 = Color(prefs.homeBgColor)
            val c2 = Color(prefs.homeBgColor2)
            HomeBackground(
                Brush.radialGradient(listOf(c1, c2)),
                null,
                (luminance(c1) + luminance(c2)) / 2f < 0.5f,
                true,
            )
        }
        "image" -> {
            val img = loaded
            if (img != null) {
                HomeBackground(null, img.image, img.dark, true)
            } else {
                HomeBackground(null, null, false, false)
            }
        }
        else -> HomeBackground(null, null, false, false)
    }
}
