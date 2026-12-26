package app.browseragent.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.Html
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.browseragent.browser.BrowserController
import app.browseragent.browser.PreviewKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

private const val MAX_HTML_BYTES = 512 * 1024
private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
private const val MAX_IMAGE_SIDE = 2048
private const val PREVIEW_USER_AGENT =
    "Mozilla/5.0 (Android 14; Mobile; rv:132.0) Gecko/132.0 Firefox/132.0"

private val previewHttp = OkHttpClient.Builder()
    .connectTimeout(8, TimeUnit.SECONDS)
    .readTimeout(12, TimeUnit.SECONDS)
    .followRedirects(true)
    .build()

private val previewTitleRegex = Regex(
    """<title[^>]*>(.*?)</title>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val previewMetaRegex = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
private val previewAttrRegex = Regex(
    """([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
)
private val previewSpaceRegex = Regex("""\s+""")

private data class LinkPreview(
    val title: String = "",
    val description: String = "",
    val imageUrl: String = "",
    val siteName: String = "",
)

private fun isWebUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

private fun previewHost(url: String): String = when {
    url.startsWith("data:", ignoreCase = true) || url.startsWith("blob:", ignoreCase = true) ->
        "Embedded image"
    else -> hostOf(url).takeIf { it.isNotBlank() } ?: shortUrl(url)
}

private fun cleanPreviewText(raw: String, max: Int): String {
    val decoded = try {
        Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
    } catch (e: Exception) {
        raw
    }
    return decoded.replace(previewSpaceRegex, " ").trim().take(max)
}

private fun resolvePreviewUrl(base: String, raw: String): String? {
    val ref = raw.trim()
    if (ref.isEmpty()) return null
    if (ref.startsWith("data:", ignoreCase = true) || ref.startsWith("javascript:", ignoreCase = true)) {
        return null
    }
    return try {
        val resolved = URI(base).resolve(ref).toString()
        resolved.takeIf { isWebUrl(it) }
    } catch (e: Exception) {
        ref.takeIf { isWebUrl(it) }
    }
}

private fun parseLinkPreview(html: String, baseUrl: String): LinkPreview {
    val titleTag = previewTitleRegex.find(html)?.groupValues?.getOrNull(1)
        ?.let { cleanPreviewText(it, 200) }
        .orEmpty()
    var metaTitle = ""
    var description = ""
    var image = ""
    var site = ""

    for (match in previewMetaRegex.findAll(html)) {
        val attrs = HashMap<String, String>()
        for (attr in previewAttrRegex.findAll(match.value)) {
            val name = attr.groupValues[1].lowercase()
            val value = attr.groupValues[2].ifEmpty {
                attr.groupValues[3].ifEmpty { attr.groupValues[4] }
            }
            attrs[name] = value
        }
        val content = attrs["content"].orEmpty().trim()
        if (content.isEmpty()) continue
        val key = (attrs["property"] ?: attrs["name"] ?: attrs["itemprop"] ?: "")
            .trim()
            .lowercase()
        when (key) {
            "og:title" -> if (metaTitle.isBlank()) metaTitle = cleanPreviewText(content, 200)
            "twitter:title" -> if (metaTitle.isBlank()) metaTitle = cleanPreviewText(content, 200)
            "description", "og:description", "twitter:description" ->
                if (description.isBlank()) description = cleanPreviewText(content, 500)
            "og:image", "og:image:url", "og:image:secure_url", "twitter:image", "twitter:image:src" ->
                if (image.isBlank()) image = content
            "og:site_name" -> if (site.isBlank()) site = cleanPreviewText(content, 100)
        }
    }
    return LinkPreview(
        title = metaTitle.ifBlank { titleTag },
        description = description,
        imageUrl = resolvePreviewUrl(baseUrl, image).orEmpty(),
        siteName = site,
    )
}

private suspend fun fetchLinkPreview(url: String): LinkPreview? {
    if (!isWebUrl(url)) return null
    return withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", PREVIEW_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.5")
                .build()
            previewHttp.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val type = resp.header("Content-Type").orEmpty()
                if (type.isNotBlank() &&
                    !type.contains("html", ignoreCase = true) &&
                    !type.contains("xml", ignoreCase = true)
                ) {
                    return@withContext LinkPreview()
                }
                val html = resp.peekBody(MAX_HTML_BYTES.toLong()).string()
                parseLinkPreview(html, url)
            }
        } catch (e: Exception) {
            null
        }
    }
}

private fun decodePreviewBitmap(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > MAX_IMAGE_SIDE || bounds.outHeight / sample > MAX_IMAGE_SIDE) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

private suspend fun fetchPreviewImage(url: String): ImageBitmap? {
    if (!isWebUrl(url)) return null
    return withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", PREVIEW_USER_AGENT)
                .header("Accept", "image/*,*/*;q=0.8")
                .build()
            previewHttp.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val type = resp.header("Content-Type").orEmpty()
                if (type.isNotBlank() && !type.startsWith("image/", ignoreCase = true)) {
                    return@withContext null
                }
                val stream = resp.body?.byteStream() ?: return@withContext null
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_IMAGE_BYTES) return@withContext null
                    out.write(buf, 0, n)
                }
                runCatching { decodePreviewBitmap(out.toByteArray()) }
                    .getOrNull()
                    ?.asImageBitmap()
            }
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * A full-screen preview page for a link, an image or a web search of selected text. It keeps the
 * page underneath untouched; each can be opened in a new tab (private when started from a private
 * tab), this tab, or, from a normal tab, a private tab.
 */
@Composable
internal fun PreviewPage(browser: BrowserController) {
    val preview = browser.preview ?: return
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val cs = MaterialTheme.colorScheme

    BackHandler { browser.dismissPreview() }

    var meta by remember(preview.id) { mutableStateOf<LinkPreview?>(null) }
    var metaLoading by remember(preview.id) {
        mutableStateOf(preview.kind == PreviewKind.LINK && isWebUrl(preview.url))
    }
    var image by remember(preview.id) { mutableStateOf<ImageBitmap?>(null) }
    var imageLoading by remember(preview.id) {
        mutableStateOf(preview.kind == PreviewKind.IMAGE)
    }

    LaunchedEffect(preview.id) {
        when (preview.kind) {
            PreviewKind.LINK -> {
                if (isWebUrl(preview.url)) {
                    val loaded = fetchLinkPreview(preview.url)
                    meta = loaded
                    metaLoading = false
                    val img = loaded?.imageUrl.orEmpty()
                    if (img.isNotBlank()) {
                        imageLoading = true
                        image = fetchPreviewImage(img)
                        imageLoading = false
                    }
                }
            }
            PreviewKind.IMAGE -> {
                imageLoading = true
                image = fetchPreviewImage(preview.url)
                imageLoading = false
            }
            PreviewKind.SEARCH -> {}
        }
    }

    fun openHere() {
        browser.dismissPreview()
        browser.load(preview.url)
    }

    fun openNewTab(privateTab: Boolean) {
        if (browser.newTab(preview.url, privateTab)) {
            browser.dismissPreview()
        } else {
            Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
        }
    }

    fun copy(text: String, what: String) {
        clipboard.setText(AnnotatedString(text))
        Toast.makeText(ctx, "$what copied", Toast.LENGTH_SHORT).show()
    }

    val title = when (preview.kind) {
        PreviewKind.LINK -> "Link preview"
        PreviewKind.IMAGE -> "Image preview"
        PreviewKind.SEARCH -> "Search preview"
    }
    val copyLabel = when (preview.kind) {
        PreviewKind.IMAGE -> "Copy image address"
        PreviewKind.SEARCH -> "Copy search link"
        PreviewKind.LINK -> "Copy link"
    }
    val copyWhat = when (preview.kind) {
        PreviewKind.IMAGE -> "Image address"
        PreviewKind.SEARCH -> "Search link"
        PreviewKind.LINK -> "Link"
    }

    Surface(Modifier.fillMaxSize(), color = cs.background) {
        Box(Modifier.fillMaxSize()) {
            // Swallows taps on empty parts of the preview so they never reach the page behind it.
            Box(
                Modifier
                    .matchParentSize()
                    .pointerInput(Unit) { detectTapGestures { } },
            )
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { browser.dismissPreview() }) {
                        AppIcon(
                            "arrow-back",
                            size = 22.dp,
                            fallback = "\u2190",
                            contentDescription = "Close preview",
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (preview.inPrivate) {
                            Text(
                                "Private tab",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                            )
                        }
                    }
                    if (preview.inPrivate) {
                        AppIcon(
                            "incognito",
                            size = 20.dp,
                            tint = cs.primary,
                            fallback = "\ud83d\udd76",
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                }
                HorizontalDivider()

                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (preview.kind) {
                        PreviewKind.LINK -> {
                            if (imageLoading) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(cs.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        Modifier.size(28.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                            } else if (image != null) {
                                Image(
                                    bitmap = image!!,
                                    contentDescription = "Link preview image",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(cs.surfaceContainerHigh),
                                )
                            }

                            val loaded = meta
                            val heading = loaded?.title?.takeIf { it.isNotBlank() }
                                ?: preview.label.takeIf { it.isNotBlank() && it != preview.url }
                                ?: previewHost(preview.url)
                            Text(
                                heading,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )

                            if (metaLoading) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Text(
                                        "Loading preview...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            } else if (!isWebUrl(preview.url)) {
                                Text(
                                    "This link cannot be previewed here. You can still open it.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                )
                            } else if (loaded == null) {
                                Text(
                                    "Couldn't load preview details. You can still open the link.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                )
                            } else {
                                if (loaded.description.isNotBlank()) {
                                    Text(
                                        loaded.description,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                if (loaded.siteName.isNotBlank()) {
                                    Text(
                                        loaded.siteName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.primary,
                                    )
                                }
                                if (loaded.title.isBlank() && loaded.description.isBlank() &&
                                    loaded.imageUrl.isBlank() && loaded.siteName.isBlank()
                                ) {
                                    Text(
                                        "No preview details are available. You can still open the link.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AppIcon(
                                    "globe",
                                    size = 16.dp,
                                    tint = cs.onSurfaceVariant,
                                    fallback = "\ud83c\udf10",
                                )
                                Text(
                                    previewHost(preview.url),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            PreviewUrlCard(preview.url)
                        }

                        PreviewKind.IMAGE -> {
                            val imageTitle = preview.label
                                .takeIf { it.isNotBlank() && it != preview.url && !isWebUrl(it) }
                                ?: previewHost(preview.url)
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 220.dp, max = 420.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(cs.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (imageLoading) {
                                    CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 2.dp)
                                } else if (image != null) {
                                    Image(
                                        bitmap = image!!,
                                        contentDescription = imageTitle,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        AppIcon(
                                            "eye-slashed",
                                            size = 32.dp,
                                            tint = cs.onSurfaceVariant,
                                            fallback = "\ud83d\udc41",
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            "Could not load this image",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            Text(
                                imageTitle,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AppIcon(
                                    "globe",
                                    size = 16.dp,
                                    tint = cs.onSurfaceVariant,
                                    fallback = "\ud83c\udf10",
                                )
                                Text(
                                    previewHost(preview.url),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            PreviewUrlCard(preview.url)
                        }

                        PreviewKind.SEARCH -> {
                            Box(
                                Modifier.fillMaxWidth().padding(top = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier
                                        .size(68.dp)
                                        .clip(CircleShape)
                                        .background(cs.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AppIcon(
                                        "search",
                                        size = 32.dp,
                                        tint = cs.onPrimaryContainer,
                                        fallback = "\ud83d\udd0d",
                                    )
                                }
                            }
                            Text(
                                "Search the web",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = cs.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(
                                        "Search query",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        preview.query,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                            Text(
                                "Search with " + previewHost(preview.url),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                            )
                            PreviewUrlCard(preview.url)
                        }
                    }
                }

                HorizontalDivider()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { openNewTab(preview.inPrivate) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AppIcon("new_tab", size = 18.dp, fallback = "+")
                        Spacer(Modifier.width(8.dp))
                        Text(if (preview.inPrivate) "Open in new private tab" else "Open in new tab")
                    }
                    OutlinedButton(
                        onClick = { openHere() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AppIcon("open_in_app", size = 18.dp, fallback = "\u2197")
                        Spacer(Modifier.width(8.dp))
                        Text(if (preview.kind == PreviewKind.IMAGE) "View image in this tab" else "Open in this tab")
                    }
                    if (!preview.inPrivate) {
                        OutlinedButton(
                            onClick = { openNewTab(true) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            AppIcon("incognito", size = 18.dp, fallback = "\ud83d\udd76")
                            Spacer(Modifier.width(8.dp))
                            Text(if (preview.kind == PreviewKind.IMAGE) "Open image in private tab" else "Open in private tab")
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = { copy(preview.url, copyWhat) },
                            modifier = Modifier.weight(1f),
                        ) {
                            AppIcon("copy", size = 16.dp, fallback = "\ud83d\udccb")
                            Spacer(Modifier.width(6.dp))
                            Text(copyLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (preview.kind == PreviewKind.IMAGE) {
                            TextButton(
                                onClick = {
                                    saveImage(ctx, browser, preview.url)
                                    Toast.makeText(ctx, "Saving the image", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                AppIcon("download", size = 16.dp, fallback = "\u2193")
                                Spacer(Modifier.width(6.dp))
                                Text("Save image", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewUrlCard(url: String) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            url,
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
        )
    }
}
