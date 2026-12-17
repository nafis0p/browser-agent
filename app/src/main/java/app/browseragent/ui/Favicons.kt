package app.browseragent.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** The host of [url], lowercase and without a port or a path. */
private fun faviconHostOf(url: String): String {
    var host = url.substringAfter("://", url)
    host = host.substringBefore('/').substringBefore('?').substringAfterLast('@')
    return host.substringBefore(':').lowercase()
}

/**
 * The favicon of the site at [url]: the /favicon.ico of its host. A site without an icon, or the
 * first moment while it downloads, shows the first letter of [title] (or of its host) instead. The
 * icon is drawn on a light circle so that dark and transparent icons stay visible in the dark theme.
 */
@Composable
internal fun Favicon(url: String, title: String, size: Dp, modifier: Modifier = Modifier) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) { bitmap = FaviconStore.load(url) }
    val name = title.trim().ifBlank { faviconHostOf(url) }
    Box(
        modifier.size(size).clip(CircleShape).background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(size * 0.12f).clip(CircleShape),
            )
        } else {
            Text(
                name.take(1).uppercase(),
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.38f).sp,
            )
        }
    }
}

/** Icons kept in memory by host: one download per site, shared by every list that shows a site. */
private object FaviconStore {
    private val icons = HashMap<String, Bitmap?>()
    private val lock = Any()

    suspend fun load(url: String): Bitmap? {
        val host = faviconHostOf(url)
        if (host.isEmpty()) return null
        synchronized(lock) { if (icons.containsKey(host)) return icons[host] }
        val bitmap = withContext(Dispatchers.IO) { download(host) }
        synchronized(lock) { icons[host] = bitmap }
        return bitmap
    }

    private fun download(host: String): Bitmap? = runCatching {
        val connection = URL("https://$host/favicon.ico").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Android 14; Mobile; rv:130.0) Gecko/130.0 Firefox/130.0",
            )
            if (connection.responseCode !in 200..299) return null
            if (connection.contentLengthLong > 1_000_000) return null
            val bytes = connection.inputStream.use { readAtMost(it, 1_000_000) } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            if (longest <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = Integer.highestOneBit(maxOf(1, longest / 128))
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    /** Reads the stream, but refuses an answer larger than [limit] bytes (a huge icon is not one). */
    private fun readAtMost(stream: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (out.size() + read > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
