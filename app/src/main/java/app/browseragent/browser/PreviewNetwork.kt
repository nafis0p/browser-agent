package app.browseragent.browser

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.coroutines.resume

private const val PREVIEW_READ_TIMEOUT_MS = 15_000L

internal fun isPreviewWebUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

/** The final address, type and bytes of a preview fetch. */
internal class PreviewResource(
    val url: String,
    val contentType: String,
    val bytes: ByteArray,
)

/**
 * Fetches a link page or image for the preview page through Firefox's network stack.
 *
 * It deliberately does not use [GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS]: the request carries the
 * cookies of the tab's session (or of the private session for a private-tab preview), so a page or
 * image that needs the user's login can be previewed. Previews never add to history.
 */
internal suspend fun fetchPreviewResource(
    browser: BrowserController,
    url: String,
    accept: String,
    maxBytes: Int,
    inPrivate: Boolean,
): PreviewResource? {
    if (!isPreviewWebUrl(url)) return null
    val request = WebRequest.Builder(url)
        .header("Accept", accept)
        .build()
    val flags = if (inPrivate) {
        GeckoWebExecutor.FETCH_FLAGS_PRIVATE
    } else {
        GeckoWebExecutor.FETCH_FLAGS_NONE
    }
    val response = try {
        browser.previewExecutor.fetch(request, flags).awaitOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        return null
    } ?: return null
    val body = response.body ?: return null
    return try {
        if (response.statusCode !in 200..299) return null
        runCatching { response.setReadTimeoutMillis(PREVIEW_READ_TIMEOUT_MS) }
        val bytes = withContext(Dispatchers.IO) { readPreviewBody(body, maxBytes) } ?: return null
        PreviewResource(
            url = response.uri,
            contentType = response.headers["Content-Type"].orEmpty(),
            bytes = bytes,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    } finally {
        runCatching { body.close() }
    }
}

private fun readPreviewBody(input: InputStream, maxBytes: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        total += n
        if (total > maxBytes) return null
        out.write(buf, 0, n)
    }
    return out.toByteArray()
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
