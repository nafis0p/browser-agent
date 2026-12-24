package app.browseragent.browser

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File

/** True when a file name or address and its MIME type describe a PDF. */
internal fun isPdf(name: String, mime: String): Boolean {
    val type = mime.substringBefore(';').trim()
    val path = name.substringBefore('?').substringBefore('#')
    return type.equals("application/pdf", ignoreCase = true) ||
        type.equals("application/x-pdf", ignoreCase = true) ||
        path.endsWith(".pdf", ignoreCase = true)
}

/** The name a content provider shows for a URI, or its last path part. */
internal fun displayName(context: Context, uri: Uri): String? {
    if (uri.scheme.equals("content", ignoreCase = true)) {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (column < 0) null else cursor.getString(column)
                }
        }.getOrNull()
        if (!queried.isNullOrBlank()) return queried
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
}

/** True when an incoming file address is a PDF, even when its provider only reports a file name. */
internal fun isPdfUri(context: Context, uri: Uri, mime: String?): Boolean {
    if (isPdf(uri.toString(), mime.orEmpty())) return true
    return isPdf(displayName(context, uri).orEmpty(), mime.orEmpty())
}

/**
 * Makes a PDF from another app readable by Firefox throughout the tab's life. Files of this app
 * (its download FileProvider) are used as they are; files of other apps are copied to the cache
 * and handed over as a FileProvider address, so they do not depend on a temporary URI grant.
 * Returns null when the file cannot be copied (the caller may then still try the original address).
 */
internal fun cachePdfForBrowser(context: Context, uri: Uri): String? {
    if (uri.scheme.equals("content", ignoreCase = true) && uri.authority == context.packageName + ".files") {
        return uri.toString()
    }
    val dir = File(context.cacheDir, "pdfs")
    if (!dir.exists() && !dir.mkdirs()) return null
    val label = displayName(context, uri).orEmpty()
    val named = label.substringBeforeLast('.', label)
        .map { if (it.isLetterOrDigit() || it in "._-() ") it else '_' }
        .joinToString("")
        .trim()
        .take(60)
        .ifBlank { "document" }
    val hash = (uri.toString().hashCode().toLong() and 0xffffffffL).toString(16)
    val out = File(dir, hash + "-" + named + ".pdf")
    val tmp = File(dir, out.name + ".tmp")
    return try {
        val input = context.contentResolver.openInputStream(uri) ?: return null
        input.use { src -> tmp.outputStream().use { dst -> src.copyTo(dst) } }
        if (!tmp.renameTo(out)) {
            tmp.copyTo(out, overwrite = true)
            tmp.delete()
        }
        FileProvider.getUriForFile(context, context.packageName + ".files", out).toString()
    } catch (e: Exception) {
        runCatching { tmp.delete() }
        null
    }
}
