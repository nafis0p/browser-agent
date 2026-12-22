package app.browseragent.agent

import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.util.Locale
import java.util.zip.Inflater
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * The text of one PDF, page by page, kept in the app. Like a video's captions, the AI never gets
 * the whole document at once: it asks for an outline, a search or a few pages, so even a long PDF
 * costs only a small part of its memory. Nothing is saved to disk and it lives only while the
 * chat does.
 */
class PdfDoc(
    val url: String,
    val title: String,
    val pages: List<String>,
    val truncated: Boolean,
) {
    val pageCount: Int get() = pages.size

    private fun sentence(text: String, max: Int): String =
        text.replace('\n', ' ').replace(Regex("\\s+"), " ").trim().take(max)

    /** Title, page count, the start and a short outline of the pages. */
    fun info(): String {
        val sb = StringBuilder()
        sb.append("PDF: ").append(title.ifBlank { "PDF" }).append('\n')
        sb.append("URL: ").append(url).append('\n')
        sb.append("Pages: ").append(pageCount)
        if (truncated) sb.append(" (the document is long; only the first part was extracted)")
        val words = pages.sumOf { p -> p.split(Regex("\\s+")).count { it.isNotBlank() } }
        sb.append(", about ").append(words).append(" words of extracted text\n")
        if (pages.none { it.isNotBlank() }) {
            sb.append("No selectable text could be extracted from this PDF (it may be scanned images).")
            return sb.toString()
        }
        val first = pages.firstOrNull { it.isNotBlank() }.orEmpty()
        if (first.isNotBlank()) sb.append("Beginning: ").append(sentence(first, 260)).append('\n')
        val sample = min(12, pageCount)
        if (sample > 0) {
            sb.append("Outline (the first words of pages):\n")
            val step = max(1, pageCount / sample)
            var i = 0
            var shown = 0
            var last = -1
            while (i < pageCount && shown < sample) {
                val p = pages[i]
                if (p.isNotBlank()) {
                    sb.append("[page ").append(i + 1).append("] ")
                        .append(sentence(p, 90)).append('\n')
                    shown++
                    last = i
                }
                i += step
            }
            if (last >= 0 && last < pageCount - 1 && shown == sample) {
                val tail = pages.lastOrNull { it.isNotBlank() }.orEmpty()
                if (tail.isNotBlank() && pageCount > 1) {
                    sb.append("[page ").append(pageCount).append("] ")
                        .append(sentence(tail, 90)).append('\n')
                }
            }
        }
        sb.append("Next: pdf_search finds the pages about a topic, pdf_read gives the text of a page range.")
        return sb.toString()
    }

    /** The pages that mention the words best, each with a short extract around a match. */
    fun search(query: String): String {
        val terms = query.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }
            .distinct()
        if (terms.isEmpty()) return "Give some words to look for."
        val n = max(1, pageCount)
        val df = HashMap<String, Int>()
        for (t in terms) df[t] = pages.count { it.lowercase(Locale.ROOT).contains(t) }
        val scored = pages.withIndex().map { (i, page) ->
            val low = page.lowercase(Locale.ROOT)
            var score = 0.0
            for (t in terms) {
                var count = 0
                var at = low.indexOf(t)
                while (at >= 0) {
                    count++
                    at = low.indexOf(t, at + t.length)
                }
                if (count > 0) {
                    val d = df[t] ?: 0
                    val idf = ln(1.0 + (n - d + 0.5) / (d + 0.5))
                    score += idf * (1.0 + ln(count.toDouble()))
                }
            }
            i to score
        }.filter { it.second > 0.0 }.sortedByDescending { it.second }.take(5)
        if (scored.isEmpty()) {
            return "Nothing in the PDF text matches. Try other words, or use pdf_read to read pages."
        }
        val sb = StringBuilder("Best pages (most relevant first):\n")
        for ((i, _) in scored) {
            val page = pages[i]
            val low = page.lowercase(Locale.ROOT)
            var at = -1
            for (t in terms) {
                val j = low.indexOf(t)
                if (j >= 0) at = if (at < 0) j else min(at, j)
            }
            val from = if (at > 120) at - 120 else 0
            val snippet = page.substring(from, min(page.length, from + 420))
                .replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
            sb.append("[page ").append(i + 1).append("] ")
                .append(if (from > 0) "\u2026" else "").append(snippet).append('\n')
        }
        sb.append("(Use pdf_read from a page number to read whole pages.)")
        return sb.toString()
    }

    /** The text of a page range, with a page number at the start of each (at most about 5500 characters). */
    fun read(fromText: String, toText: String): String {
        if (pageCount == 0) return "No text could be extracted from this PDF."
        fun pageNum(raw: String, fallback: Int): Int {
            val t = raw.trim().lowercase(Locale.ROOT)
            if (t.isEmpty() || t == "start" || t == "begin" || t == "beginning") return fallback
            if (t == "end") return pageCount
            val n = t.toIntOrNull() ?: return fallback
            return n.coerceIn(1, pageCount)
        }
        val from = pageNum(fromText, 1)
        var to = pageNum(toText, pageCount)
        if (to < from) to = from
        val sb = StringBuilder()
        var next = -1
        var i = from
        while (i <= to && i <= pageCount) {
            val text = pages[i - 1].trim()
            val heading = "[Page " + i + "]\n"
            if (text.isNotEmpty()) {
                val limit = 5500
                if (sb.length + heading.length + text.length > limit) {
                    if (sb.isNotEmpty()) {
                        next = i
                        break
                    }
                    // A single page longer than one read: show as much as fits and say so.
                    val note = "\n\n(This page has more text than one read can show.)"
                    val room = (limit - heading.length - note.length).coerceAtLeast(0)
                    sb.append(heading).append(text.take(room).trimEnd()).append(note)
                    next = if (i < to && i < pageCount) i + 1 else -1
                    break
                }
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append(heading).append(text)
            } else if (sb.length < 4500) {
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append(heading).append("(No selectable text on this page.)")
            } else {
                next = i
                break
            }
            i++
        }
        if (sb.isEmpty()) return "No text on those pages."
        if (next > 0) {
            sb.append("\n\n(There is more: continue with pdf_read from ").append(next).append(".)")
        }
        return sb.toString()
    }

    companion object {
        /** A readable name from the address of a PDF, for when the page has no title. */
        fun titleFromUrl(url: String): String {
            val clean = url.substringBefore('#').substringBefore('?')
            val raw = clean.substringAfterLast('/')
            val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            if (decoded.isNotBlank()) return decoded
            return url.substringAfter("://").substringBefore('/').ifBlank { "PDF" }
        }
    }
}

/**
 * A small PDF text extractor: enough for the text pages of ordinary PDFs without any dependency.
 * It reads the page tree, decompresses Flate streams, follows Form XObjects and uses the font
 * ToUnicode maps to turn the text operators into Unicode. Scanned (image-only) or encrypted PDFs
 * have no extractable text and yield null.
 */
internal object PdfText {
    private const val MAX_CHARS = 500_000
    private const val MAX_PAGES = 800
    private const val MAX_STREAM = 24 * 1024 * 1024

    private val REF_RE = Regex("(\\d+)\\s+\\d+\\s+R\\b")

    private class Obj(
        val id: Int,
        val body: String,
        val raw: String? = null,
        val streamStart: Int = -1,
        val streamEnd: Int = -1,
    )

    private class PageInfo(val contents: List<Int>, val resources: String?)

    private class FontInfo(
        val toUnicode: Map<Int, String>,
        val codeBytes: Int,
        val type0: Boolean,
        val differences: Map<Int, String>,
    ) {
        fun decode(bytes: ByteArray): String {
            if (type0 && toUnicode.isEmpty()) return ""
            if (codeBytes >= 2) {
                val sb = StringBuilder()
                var i = 0
                while (i + 1 < bytes.size) {
                    val code = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
                    val mapped = toUnicode[code]
                    if (mapped != null) sb.append(mapped)
                    else if (!type0 && code in 0x20..0x7E) sb.append(code.toChar())
                    i += 2
                }
                return sb.toString()
            }
            val sb = StringBuilder()
            for (b in bytes) {
                val code = b.toInt() and 0xFF
                val mapped = toUnicode[code] ?: differences[code]
                if (mapped != null) sb.append(mapped) else sb.append(cp1252(code))
            }
            return sb.toString()
        }
    }

    /** Extracts the text of a PDF's pages. Returns null when there is no readable text. */
    fun extract(bytes: ByteArray, url: String, title: String): PdfDoc? = try {
        extractOrNull(bytes, url, title)
    } catch (e: Exception) {
        null
    }

    private fun extractOrNull(bytes: ByteArray, url: String, title: String): PdfDoc? {
        if (bytes.size < 8) return null
        val raw = String(bytes, Charsets.ISO_8859_1)
        if (!raw.substring(0, min(raw.length, 1024)).contains("%PDF-")) return null

        val objects = scanObjects(raw)
        if (objects.isEmpty()) return null
        expandObjectStreams(objects, raw)

        val rawPages = collectPages(objects)
        if (rawPages.isEmpty()) return null

        val pages = ArrayList<String>()
        var total = 0
        var truncated = false
        for (pi in rawPages) {
            if (pages.size >= MAX_PAGES || total >= MAX_CHARS) {
                truncated = true
                break
            }
            val text = extractPage(objects, raw, pi)
            val room = MAX_CHARS - total
            val kept = if (text.length > room) {
                truncated = true
                text.take(room)
            } else {
                text
            }
            pages.add(kept)
            total += kept.length
        }
        if (pages.isEmpty() || pages.all { it.isBlank() }) return null
        val realTitle = title.trim().ifBlank { PdfDoc.titleFromUrl(url) }
        return PdfDoc(url, realTitle, pages, truncated || pages.size < rawPages.size)
    }

    // ---------------------------------------------------------------- objects and streams

    private fun scanObjects(raw: String): HashMap<Int, Obj> {
        val out = HashMap<Int, Obj>()
        val objRe = Regex("(\\d+)\\s+(\\d+)\\s+obj\\b")
        val streamRe = Regex("\\bstream(?:\\r\\n|\\n|\\r)")
        val lengthRe = Regex("/Length\\s+(\\d+)(?!\\d)(?!\\s+\\d+\\s+R)")
        var lastEnd = 0
        for (m in objRe.findAll(raw)) {
            if (m.range.first < lastEnd) continue
            val id = m.groupValues[1].toIntOrNull() ?: continue
            val start = m.range.last + 1
            val endObj = raw.indexOf("endobj", start)
            if (endObj < 0) break
            val sm = streamRe.find(raw, start)
            val hasStream = sm != null && sm.range.first < endObj
            if (hasStream) {
                val dict = raw.substring(start, sm.range.first).trim()
                val dataStart = sm.range.last + 1
                val endStream = raw.indexOf("endstream", dataStart)
                if (endStream < 0) {
                    lastEnd = endObj + 6
                    continue
                }
                var dataEnd = endStream
                val len = lengthRe.find(dict)?.groupValues?.get(1)?.toIntOrNull()
                if (len != null && len >= 0 && dataStart + len <= raw.length) {
                    val after = raw.substring(dataStart + len).trimStart()
                    if (after.startsWith("endstream")) {
                        dataEnd = dataStart + len
                    } else {
                        if (dataEnd > dataStart && raw[dataEnd - 1] == '\n') dataEnd--
                        if (dataEnd > dataStart && raw[dataEnd - 1] == '\r') dataEnd--
                    }
                } else {
                    if (dataEnd > dataStart && raw[dataEnd - 1] == '\n') dataEnd--
                    if (dataEnd > dataStart && raw[dataEnd - 1] == '\r') dataEnd--
                }
                out[id] = Obj(id, dict, raw, dataStart, max(dataStart, dataEnd))
                val close = raw.indexOf("endobj", max(endStream, endObj))
                lastEnd = if (close >= 0) close + 6 else max(endObj, endStream) + 6
            } else {
                val body = raw.substring(start, endObj).trim()
                out[id] = Obj(id, body)
                lastEnd = endObj + 6
            }
        }
        return out
    }

    private fun expandObjectStreams(objects: HashMap<Int, Obj>, raw: String) {
        val outer = objects.values.filter { obj ->
            val type = valueOf(obj.body, "Type")
            type == "/ObjStm" || (obj.streamStart >= 0 && dictValue(obj.body, "N") != null && dictValue(obj.body, "First") != null)
        }
        for (obj in outer) {
            val n = dictValue(obj.body, "N")?.toIntOrNull() ?: continue
            val first = dictValue(obj.body, "First")?.toIntOrNull() ?: continue
            if (n <= 0 || first < 0) continue
            val data = decodeStream(obj, raw)?.let { String(it, Charsets.ISO_8859_1) } ?: continue
            if (first > data.length) continue
            val head = data.substring(0, first)
            val nums = Regex("\\d+").findAll(head).mapNotNull { it.value.toIntOrNull() }.toList()
            for (i in 0 until min(n, nums.size / 2)) {
                val objId = nums[2 * i]
                val off = nums[2 * i + 1]
                val nextOff = if (i + 1 < n && 2 * (i + 1) + 1 < nums.size) {
                    nums[2 * (i + 1) + 1]
                } else {
                    data.length - first
                }
                val from = first + off
                val to = min(data.length, first + nextOff)
                if (from in 0..to && to <= data.length) {
                    objects.putIfAbsent(objId, Obj(objId, data.substring(from, to).trim()))
                }
            }
        }
    }

    private fun filterNames(dict: String): List<String> {
        val value = valueOf(dict, "Filter") ?: return emptyList()
        return Regex("/([A-Za-z0-9]+)").findAll(value).map { it.groupValues[1] }.toList()
    }

    private fun decodeStream(obj: Obj, raw: String): ByteArray? {
        val source = obj.raw ?: return null
        if (obj.streamStart < 0 || obj.streamEnd < obj.streamStart) return null
        var data = source.substring(obj.streamStart, obj.streamEnd).toByteArray(Charsets.ISO_8859_1)
        for (filter in filterNames(obj.body)) {
            data = when (filter) {
                "FlateDecode", "Fl" -> inflate(data) ?: return null
                "ASCIIHexDecode", "AHx" -> asciiHex(data) ?: return null
                "ASCII85Decode", "A85" -> ascii85(data) ?: return null
                else -> return null
            }
            if (data.size > MAX_STREAM) return null
        }
        return data
    }

    private fun inflate(data: ByteArray): ByteArray? {
        val inf = Inflater()
        try {
            inf.setInput(data)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(32 * 1024)
            var total = 0
            while (!inf.finished()) {
                val n = try {
                    inf.inflate(buf)
                } catch (e: Exception) {
                    return null
                }
                if (n > 0) {
                    total += n
                    if (total > MAX_STREAM) return null
                    out.write(buf, 0, n)
                } else if (inf.needsInput() || inf.needsDictionary()) {
                    break
                } else {
                    break
                }
            }
            return out.toByteArray()
        } finally {
            inf.end()
        }
    }

    private fun asciiHex(data: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream()
        var high = -1
        for (b in data) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c == '>') break
            if (c.isWhitespace()) continue
            val v = Character.digit(c, 16)
            if (v < 0) return null
            if (high < 0) {
                high = v
            } else {
                out.write((high shl 4) or v)
                high = -1
            }
        }
        if (high >= 0) out.write(high shl 4)
        return out.toByteArray()
    }

    private fun ascii85(data: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream()
        val tuple = IntArray(5)
        var n = 0
        var i = 0
        while (i < data.size) {
            val b = data[i++].toInt() and 0xFF
            if (b <= 32) continue
            if (b == 126) break // ~>
            if (b == 122 && n == 0) { // z = four zero bytes
                out.write(0); out.write(0); out.write(0); out.write(0)
                continue
            }
            if (b < 33 || b > 117) return null
            tuple[n++] = b - 33
            if (n == 5) {
                var v = 0L
                for (j in 0..4) v = v * 85 + tuple[j]
                for (s in 3 downTo 0) out.write(((v shr (8 * s)) and 0xFF).toInt())
                n = 0
            }
        }
        if (n > 0) {
            if (n == 1) return null
            val keep = n - 1
            for (j in n..4) tuple[j] = 84
            var v = 0L
            for (j in 0..4) v = v * 85 + tuple[j]
            val bytes = ByteArray(4)
            for (s in 0..3) bytes[s] = ((v shr (8 * (3 - s))) and 0xFF).toByte()
            for (j in 0 until keep) out.write(bytes[j].toInt())
        }
        return out.toByteArray()
    }

    // ---------------------------------------------------------------- small PDF syntax helpers

    private fun isNameChar(c: Char): Boolean = c.isLetterOrDigit() || c == '-' || c == '_' || c == '.' || c == '#'

    private fun decodeName(raw: String): String {
        if (!raw.contains('#')) return raw
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            if (raw[i] == '#' && i + 2 < raw.length) {
                val v = raw.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) {
                    sb.append(v.toChar())
                    i += 3
                    continue
                }
            }
            sb.append(raw[i])
            i++
        }
        return sb.toString()
    }

    /** The value after /Key in a dictionary (a name, array, sub-dictionary, reference or token). */
    private fun dictEntries(dict: String): List<Pair<String, String>> {
        var s = dict.trim()
        if (s.startsWith("<<") && s.endsWith(">>")) s = s.substring(2, s.length - 2)
        val out = ArrayList<Pair<String, String>>()
        var i = 0
        while (i < s.length) {
            while (i < s.length && (s[i].isWhitespace() || s[i] == '%')) {
                if (s[i] == '%') {
                    while (i < s.length && s[i] != '\n' && s[i] != '\r') i++
                } else {
                    i++
                }
            }
            if (i >= s.length) break
            if (s[i] != '/') {
                i++
                continue
            }
            var j = i + 1
            while (j < s.length && isNameChar(s[j])) j++
            val name = decodeName(s.substring(i + 1, j))
            i = j
            while (i < s.length && s[i].isWhitespace()) i++
            if (i >= s.length) break
            val start = i
            if (s.startsWith("<<", i)) {
                val d = balanced(s, i, "<<", ">>") ?: break
                i += d.length
            } else if (s.startsWith("[", i)) {
                val a = balanced(s, i, "[", "]") ?: break
                i += a.length
            } else if (s[i] == '(') {
                val p = balancedParen(s, i) ?: break
                i += p.length
            } else if (s[i] == '<') {
                val e = s.indexOf('>', i + 1)
                if (e < 0) break
                i = e + 1
            } else if (s[i] == '/') {
                i++
                while (i < s.length && isNameChar(s[i])) i++
            } else if (s[i].isDigit() || s[i] == '-' || s[i] == '+') {
                val m = REF_RE.matchAt(s, i)
                if (m != null) {
                    i = m.range.last + 1
                } else {
                    while (i < s.length && !s[i].isWhitespace() && s[i] != '/') i++
                }
            } else {
                while (i < s.length && !s[i].isWhitespace() && s[i] != '/') i++
            }
            out.add(name to s.substring(start, i).trim())
        }
        return out
    }

    private fun valueOf(dict: String, key: String): String? =
        dictEntries(dict).firstOrNull { it.first == key }?.second

    private fun dictValue(dict: String, key: String): String? =
        valueOf(dict, key)?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("/") && !it.startsWith("<") && !it.startsWith("[") }

    private fun refId(value: String?): Int? {
        val m = REF_RE.matchAt(value?.trim().orEmpty(), 0) ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    private fun inlineDict(value: String?): String? {
        val v = value?.trim().orEmpty()
        return if (v.startsWith("<<")) balanced(v, 0, "<<", ">>") else null
    }

    /** A dictionary value that may be inline or an indirect reference to a dictionary object. */
    private fun resolveDict(objects: Map<Int, Obj>, text: String, key: String): String? {
        val value = valueOf(text, key) ?: return null
        inlineDict(value)?.let { return it }
        val id = refId(value) ?: return null
        val b = objects[id]?.body?.trim() ?: return null
        return if (b.startsWith("<<")) balanced(b, 0, "<<", ">>") else b
    }

    private fun refsIn(value: String): List<Int> =
        REF_RE.findAll(value).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()

    /** The /Kids array of a page tree node (which may be an indirect array). */
    private fun arrayRefs(objects: Map<Int, Obj>, text: String, key: String): List<Int> {
        val value = valueOf(text, key) ?: return emptyList()
        val v = value.trim()
        if (v.startsWith("[")) {
            val a = balanced(v, 0, "[", "]") ?: return emptyList()
            return refsIn(a)
        }
        val id = refId(v) ?: return emptyList()
        val b = objects[id]?.body?.trim() ?: return listOf(id)
        if (b.startsWith("[")) {
            val a = balanced(b, 0, "[", "]") ?: return emptyList()
            return refsIn(a)
        }
        return listOf(id)
    }

    private fun contentRefs(objects: Map<Int, Obj>, pageBody: String): List<Int> {
        val value = valueOf(pageBody, "Contents")?.trim() ?: return emptyList()
        if (value.startsWith("[")) {
            val a = balanced(value, 0, "[", "]") ?: return emptyList()
            return refsIn(a)
        }
        val id = refId(value) ?: return emptyList()
        val b = objects[id]?.body?.trim() ?: return listOf(id)
        if (b.startsWith("[")) {
            val a = balanced(b, 0, "[", "]") ?: return emptyList()
            return refsIn(a)
        }
        return listOf(id)
    }

    private fun balancedParen(s: String, from: Int): String? {
        var depth = 0
        var i = from
        var esc = false
        while (i < s.length) {
            val c = s[i]
            if (esc) {
                esc = false
            } else if (c == '\\') {
                esc = true
            } else if (c == '(') {
                depth++
            } else if (c == ')') {
                depth--
                if (depth == 0) return s.substring(from, i + 1)
            }
            i++
        }
        return null
    }

    private fun balanced(text: String, from: Int, open: String, close: String): String? {
        if (!text.startsWith(open, from)) return null
        var i = from
        var depth = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '(') {
                val p = balancedParen(text, i) ?: return null
                i += p.length
            } else if (c == '<') {
                if (text.startsWith("<<", i)) {
                    if (open == "<<") {
                        depth++
                        i += 2
                    } else {
                        val d = balanced(text, i, "<<", ">>") ?: return null
                        i += d.length
                    }
                } else {
                    val e = text.indexOf('>', i + 1)
                    if (e < 0) return null
                    i = e + 1
                }
            } else if (c == '[') {
                if (open == "[") {
                    depth++
                    i++
                } else {
                    val a = balanced(text, i, "[", "]") ?: return null
                    i += a.length
                }
            } else if (c == ']' && open == "[") {
                depth--
                i++
                if (depth == 0) return text.substring(from, i)
            } else if (c == '>' && open == "<<" && text.startsWith(">>", i)) {
                depth--
                i += 2
                if (depth == 0) return text.substring(from, i)
            } else {
                i++
            }
        }
        return null
    }

    // ---------------------------------------------------------------- pages and fonts

    private fun collectPages(objects: Map<Int, Obj>): List<PageInfo> {
        val pages = ArrayList<PageInfo>()
        val seen = HashSet<Int>()
        val catalog = objects.values.firstOrNull { valueOf(it.body, "Type") == "/Catalog" }
        val root = catalog?.let { refId(valueOf(it.body, "Pages")) }

        fun walk(id: Int, inherited: String?) {
            if (!seen.add(id)) return
            val obj = objects[id] ?: return
            val type = valueOf(obj.body, "Type")
            val res = resolveDict(objects, obj.body, "Resources") ?: inherited
            if (type == "/Pages") {
                for (kid in arrayRefs(objects, obj.body, "Kids")) walk(kid, res)
            } else if (type == "/Page") {
                pages.add(PageInfo(contentRefs(objects, obj.body), res))
            }
        }
        if (root != null) walk(root, null)
        if (pages.isEmpty()) {
            val fallbackRes = objects.values.firstNotNullOfOrNull { resolveDict(objects, it.body, "Resources") }
            for (obj in objects.values.sortedBy { it.id }) {
                if (valueOf(obj.body, "Type") == "/Page") {
                    val res = resolveDict(objects, obj.body, "Resources") ?: fallbackRes
                    pages.add(PageInfo(contentRefs(objects, obj.body), res))
                }
            }
        }
        return pages
    }

    private fun parseFonts(objects: Map<Int, Obj>, raw: String, resources: String?): Map<String, FontInfo> {
        if (resources == null) return emptyMap()
        val fontsDict = resolveDict(objects, resources, "Font") ?: return emptyMap()
        val out = HashMap<String, FontInfo>()
        for ((name, value) in dictEntries(fontsDict)) {
            val dict = inlineDict(value) ?: refId(value)?.let { objects[it]?.body }?.trim()?.let { b ->
                if (b.startsWith("<<")) balanced(b, 0, "<<", ">>") else b
            } ?: continue
            out[name] = parseFont(objects, raw, dict)
        }
        return out
    }

    private fun parseXObjects(objects: Map<Int, Obj>, resources: String?): Map<String, Int> {
        if (resources == null) return emptyMap()
        val xdict = resolveDict(objects, resources, "XObject") ?: return emptyMap()
        val out = HashMap<String, Int>()
        for ((name, value) in dictEntries(xdict)) refId(value)?.let { out[name] = it }
        return out
    }

    private fun parseFont(objects: Map<Int, Obj>, raw: String, dict: String): FontInfo {
        val subtype = valueOf(dict, "Subtype")?.removePrefix("/").orEmpty()
        val type0 = subtype == "Type0"
        val cmapObj = refId(valueOf(dict, "ToUnicode"))?.let { objects[it] }
        val cmapBytes = cmapObj?.let { decodeStream(it, raw) }
        val cmap = cmapBytes?.let { parseCMap(String(it, Charsets.ISO_8859_1)) }
        val map = cmap?.first ?: emptyMap()
        val bytes = when {
            cmap != null && cmap.second > 0 -> cmap.second
            type0 -> 2
            else -> 1
        }
        val diffs = if (type0) emptyMap() else parseDifferences(objects, dict)
        return FontInfo(map, bytes, type0, diffs)
    }

    /** The /Encoding /Differences of a simple font, mapping character codes to glyph text. */
    private fun parseDifferences(objects: Map<Int, Obj>, fontDict: String): Map<Int, String> {
        val encValue = valueOf(fontDict, "Encoding") ?: return emptyMap()
        val encText = inlineDict(encValue)
            ?: refId(encValue)?.let { objects[it]?.body?.trim() }
            ?: return emptyMap()
        val diffValue = valueOf(encText, "Differences") ?: return emptyMap()
        val diffText = if (diffValue.trim().startsWith("[")) {
            diffValue.trim()
        } else {
            refId(diffValue)?.let { objects[it]?.body?.trim() } ?: return emptyMap()
        }
        val arr = balanced(diffText, 0, "[", "]") ?: return emptyMap()
        val out = HashMap<Int, String>()
        var code = 0
        var i = 0
        while (i < arr.length) {
            val c = arr[i]
            when {
                c.isWhitespace() -> i++
                c == '/' -> {
                    var j = i + 1
                    while (j < arr.length && !arr[j].isWhitespace() && arr[j] !in "[]<>()/%") j++
                    val name = decodeName(arr.substring(i + 1, j))
                    out[code] = glyphText(name)
                    code++
                    i = j
                }
                c.isDigit() -> {
                    var j = i + 1
                    while (j < arr.length && arr[j].isDigit()) j++
                    code = arr.substring(i, j).toIntOrNull() ?: code
                    i = j
                }
                else -> i++
            }
        }
        return out
    }

    private fun glyphText(name: String): String {
        if (name == ".notdef") return ""
        if (name.length == 1 && name[0].isLetterOrDigit()) return name
        GLYPHS[name]?.let { return it }
        if (name.startsWith("uni") && name.length >= 7 && (name.length - 3) % 4 == 0) {
            val hex = name.substring(3)
            if (hex.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) {
                val sb = StringBuilder()
                var k = 0
                while (k < hex.length) {
                    val cp = hex.substring(k, k + 4).toIntOrNull(16)
                    if (cp != null) sb.append(cp.toChar())
                    k += 4
                }
                return sb.toString()
            }
        }
        if (name.startsWith("u") && name.length in 5..7) {
            val cp = name.substring(1).toIntOrNull(16)
            if (cp != null && Character.isValidCodePoint(cp) && cp !in 0xD800..0xDFFF) {
                return String(Character.toChars(cp))
            }
        }
        return ""
    }

    private val GLYPHS = mapOf(
        "space" to " ", "exclam" to "!", "quotedbl" to "\"", "numbersign" to "#", "dollar" to "$",
        "percent" to "%", "ampersand" to "&", "quotesingle" to "'", "parenleft" to "(", "parenright" to ")",
        "asterisk" to "*", "plus" to "+", "comma" to ",", "hyphen" to "-", "period" to ".",
        "slash" to "/", "zero" to "0", "one" to "1", "two" to "2", "three" to "3", "four" to "4",
        "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9", "colon" to ":",
        "semicolon" to ";", "less" to "<", "equal" to "=", "greater" to ">", "question" to "?",
        "at" to "@", "bracketleft" to "[", "backslash" to "\\", "bracketright" to "]",
        "asciicircum" to "^", "underscore" to "_", "grave" to "`", "braceleft" to "{", "bar" to "|",
        "braceright" to "}", "asciitilde" to "~", "quoteleft" to "\u2018", "quoteright" to "\u2019",
        "quotedblleft" to "\u201C", "quotedblright" to "\u201D", "quotesinglbase" to "\u201A",
        "quotedblbase" to "\u201E", "endash" to "\u2013", "emdash" to "\u2014", "bullet" to "\u2022",
        "ellipsis" to "\u2026", "dagger" to "\u2020", "daggerdbl" to "\u2021", "perthousand" to "\u2030",
        "guilsinglleft" to "\u2039", "guilsinglright" to "\u203A", "guillemotleft" to "\u00AB",
        "guillemotright" to "\u00BB", "fraction" to "\u2044", "florin" to "\u0192",
        "minus" to "\u2212", "multiply" to "\u00D7", "divide" to "\u00F7", "plusminus" to "\u00B1",
        "degree" to "\u00B0", "periodcentered" to "\u00B7", "section" to "\u00A7", "paragraph" to "\u00B6",
        "copyright" to "\u00A9", "registered" to "\u00AE", "trademark" to "\u2122", "Euro" to "\u20AC",
        "cent" to "\u00A2", "sterling" to "\u00A3", "yen" to "\u00A5", "currency" to "\u00A4",
        "brokenbar" to "\u00A6", "exclamdown" to "\u00A1", "questiondown" to "\u00BF", "logicalnot" to "\u00AC",
        "macron" to "\u00AF", "acute" to "\u00B4", "cedilla" to "\u00B8", "dieresis" to "\u00A8",
        "circumflex" to "\u02C6", "tilde" to "\u02DC", "breve" to "\u02D8", "dotaccent" to "\u02D9",
        "ring" to "\u02DA", "ogonek" to "\u02DB", "caron" to "\u02C7", "hungarumlaut" to "\u02DD",
        "dotlessi" to "\u0131", "germandbls" to "\u00DF", "ae" to "\u00E6", "AE" to "\u00C6",
        "oe" to "\u0153", "OE" to "\u0152", "oslash" to "\u00F8", "Oslash" to "\u00D8",
        "aring" to "\u00E5", "Aring" to "\u00C5", "Lslash" to "\u0141", "lslash" to "\u0142",
        "Zcaron" to "\u017D", "zcaron" to "\u017E", "fi" to "fi", "fl" to "fl", "ff" to "ff",
        "ffi" to "ffi", "ffl" to "ffl", "ordfeminine" to "\u00AA", "ordmasculine" to "\u00BA",
        "mu" to "\u00B5", "onehalf" to "\u00BD", "onequarter" to "\u00BC", "threequarters" to "\u00BE",
        "notequal" to "\u2260", "infinity" to "\u221E", "lessequal" to "\u2264", "greaterequal" to "\u2265",
        "partialdiff" to "\u2202", "summation" to "\u2211", "product" to "\u220F", "pi" to "\u03C0",
        "alpha" to "\u03B1", "beta" to "\u03B2", "gamma" to "\u03B3", "delta" to "\u03B4",
        "epsilon" to "\u03B5", "lambda" to "\u03BB", "sigma" to "\u03C3", "omega" to "\u03C9",
    )

    private fun parseCMap(text: String): Pair<Map<Int, String>, Int> {
        val map = HashMap<Int, String>()
        var maxCodeBytes = 1
        val bfChar = Regex("beginbfchar(.*?)endbfchar", RegexOption.DOT_MATCHES_ALL)
        for (block in bfChar.findAll(text)) {
            for (m in Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").findAll(block.groupValues[1])) {
                val src = m.groupValues[1]
                maxCodeBytes = max(maxCodeBytes, (src.length + 1) / 2)
                map[hexCode(src)] = unicodeOf(m.groupValues[2])
            }
        }
        val bfRange = Regex("beginbfrange(.*?)endbfrange", RegexOption.DOT_MATCHES_ALL)
        for (block in bfRange.findAll(text)) {
            val itemRe = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*(?:\\[([^\\]]*)\\]|<([0-9A-Fa-f]+)>)")
            for (m in itemRe.findAll(block.groupValues[1])) {
                val startHex = m.groupValues[1]
                val endHex = m.groupValues[2]
                maxCodeBytes = max(maxCodeBytes, max((startHex.length + 1) / 2, (endHex.length + 1) / 2))
                val start = hexCode(startHex)
                val end = hexCode(endHex)
                if (end < start || end - start > 10000) continue
                val arrayBody = m.groups[3]?.value
                if (arrayBody != null) {
                    val items = Regex("<([0-9A-Fa-f]+)>").findAll(arrayBody).map { it.groupValues[1] }.toList()
                    var code = start
                    for (dst in items) {
                        if (code > end) break
                        map[code] = unicodeOf(dst)
                        code++
                    }
                } else {
                    val dstHex = m.groups[4]?.value ?: continue
                    val bytes = hexToBytes(dstHex)
                    val prefix = if (bytes.size > 2) bytes.copyOfRange(0, bytes.size - 2) else ByteArray(0)
                    var last = if (bytes.size >= 2) {
                        ((bytes[bytes.size - 2].toInt() and 0xFF) shl 8) or (bytes.last().toInt() and 0xFF)
                    } else {
                        bytes.lastOrNull()?.toInt()?.and(0xFF) ?: 0
                    }
                    for (code in start..end) {
                        val b = if (bytes.size >= 2) {
                            prefix + byteArrayOf(((last shr 8) and 0xFF).toByte(), (last and 0xFF).toByte())
                        } else {
                            byteArrayOf((last and 0xFF).toByte())
                        }
                        map[code] = if (b.size >= 2) String(b, Charsets.UTF_16BE) else String(b, Charsets.ISO_8859_1)
                        last++
                    }
                }
            }
        }
        return map to if (maxCodeBytes >= 2) 2 else 1
    }

    private fun hexCode(hex: String): Int {
        val h = if (hex.length <= 8) hex else hex.takeLast(8)
        return h.toLongOrNull(16)?.toInt() ?: 0
    }

    private fun unicodeOf(hex: String): String {
        val bytes = hexToBytes(hex)
        return if (bytes.size >= 2 && bytes.size % 2 == 0) {
            String(bytes, Charsets.UTF_16BE)
        } else {
            String(bytes, Charsets.ISO_8859_1)
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val h = if (hex.length % 2 == 0) hex else hex + "0"
        val out = ByteArray(h.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(h[i * 2], 16).coerceAtLeast(0)
            val lo = Character.digit(h[i * 2 + 1], 16).coerceAtLeast(0)
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private val CP1252 = charArrayOf(
        '\u20AC', '\u0081', '\u201A', '\u0192', '\u201E', '\u2026', '\u2020', '\u2021',
        '\u02C6', '\u2030', '\u0160', '\u2039', '\u0152', '\u008D', '\u017D', '\u008F',
        '\u0090', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014',
        '\u02DC', '\u2122', '\u0161', '\u203A', '\u0153', '\u009D', '\u017E', '\u0178',
    )

    private fun cp1252(b: Int): Char = when (b) {
        in 0x80..0x9F -> CP1252[b - 0x80]
        else -> b.toChar()
    }

    // ---------------------------------------------------------------- text extraction

    private fun extractPage(objects: Map<Int, Obj>, raw: String, page: PageInfo): String {
        val fonts = parseFonts(objects, raw, page.resources)
        val text = TextSink()
        for (id in page.contents) {
            val obj = objects[id] ?: continue
            val data = decodeStream(obj, raw) ?: continue
            if (data.size > MAX_STREAM) continue
            extractContent(objects, raw, String(data, Charsets.ISO_8859_1), fonts, page.resources, text, 0)
        }
        return normalize(text.sb.toString())
    }

    private fun extractContent(
        objects: Map<Int, Obj>,
        raw: String,
        content: String,
        fonts: Map<String, FontInfo>,
        resources: String?,
        out: TextSink,
        depth: Int,
    ) {
        val xobjects by lazy { parseXObjects(objects, resources) }
        val lexer = ContentLexer(content)
        val operands = ArrayList<Any>()
        val arrays = ArrayList<ArrayList<Any>>()
        var font: FontInfo? = null
        var tx = 0f
        var ty = 0f
        var leading = 0f

        fun addOperand(v: Any) {
            if (arrays.isEmpty()) operands.add(v) else arrays.last().add(v)
        }

        fun show(bytes: ByteArray) {
            val f = font
            val s = if (f != null) f.decode(bytes) else String(bytes, Charsets.ISO_8859_1)
            if (s.isEmpty()) return
            out.place(tx, ty)
            out.add(s)
        }

        fun lastNumber(): Float = operands.lastOrNull { it is Float } as? Float ?: 0f
        fun lastNumbers(count: Int): List<Float> {
            val nums = operands.filterIsInstance<Float>()
            return if (nums.size >= count) nums.subList(nums.size - count, nums.size) else emptyList()
        }

        while (true) {
            val token = lexer.next() ?: break
            when (token) {
                is ContentLexer.Tok.Num -> addOperand(token.v)
                is ContentLexer.Tok.Name -> addOperand(token.v)
                is ContentLexer.Tok.Str -> addOperand(token.b)
                is ContentLexer.Tok.Dict -> addOperand(token.raw)
                ContentLexer.Tok.ArrayStart -> arrays.add(ArrayList())
                ContentLexer.Tok.ArrayEnd -> {
                    if (arrays.isNotEmpty()) {
                        val arr = arrays.removeAt(arrays.size - 1)
                        addOperand(arr)
                    }
                }
                is ContentLexer.Tok.Word -> {
                    when (token.w) {
                        "Tj" -> {
                            (operands.lastOrNull { it is ByteArray } as? ByteArray)?.let { show(it) }
                            operands.clear()
                        }
                        "'" -> {
                            ty -= leading
                            (operands.lastOrNull { it is ByteArray } as? ByteArray)?.let { show(it) }
                            operands.clear()
                        }
                        "\"" -> {
                            ty -= leading
                            (operands.lastOrNull { it is ByteArray } as? ByteArray)?.let { show(it) }
                            operands.clear()
                        }
                        "TJ" -> {
                            @Suppress("UNCHECKED_CAST")
                            val arr = operands.lastOrNull { it is ArrayList<*> } as? ArrayList<Any>
                            if (arr != null) {
                                out.place(tx, ty)
                                for (item in arr) {
                                    when (item) {
                                        is ByteArray -> {
                                            val f = font
                                            val s = if (f != null) f.decode(item) else String(item, Charsets.ISO_8859_1)
                                            if (s.isNotEmpty()) out.add(s)
                                        }
                                        is Float -> if (item < -180f) out.space()
                                    }
                                }
                            }
                            operands.clear()
                        }
                        "Tf" -> {
                            val name = operands.filterIsInstance<String>().lastOrNull()
                            font = if (name != null) fonts[name] else null
                            operands.clear()
                        }
                        "Td" -> {
                            val nums = lastNumbers(2)
                            if (nums.size == 2) {
                                tx += nums[0]
                                ty += nums[1]
                            }
                            operands.clear()
                        }
                        "TD" -> {
                            val nums = lastNumbers(2)
                            if (nums.size == 2) {
                                tx += nums[0]
                                ty += nums[1]
                                leading = -nums[1]
                            }
                            operands.clear()
                        }
                        "Tm" -> {
                            val nums = lastNumbers(6)
                            if (nums.size == 6) {
                                tx = nums[4]
                                ty = nums[5]
                            }
                            operands.clear()
                        }
                        "T*" -> {
                            ty -= leading
                            operands.clear()
                        }
                        "TL" -> {
                            leading = lastNumber()
                            operands.clear()
                        }
                        "BT" -> {
                            tx = 0f
                            ty = 0f
                            operands.clear()
                        }
                        "Do" -> {
                            val name = operands.filterIsInstance<String>().lastOrNull()
                            val id = if (name != null) xobjects[name] else null
                            if (id != null && depth < 4) {
                                val obj = objects[id]
                                val subtype = obj?.let { valueOf(it.body, "Subtype") }
                                if (obj != null && subtype == "/Form") {
                                    val data = decodeStream(obj, raw)
                                    if (data != null && data.size <= MAX_STREAM) {
                                        val formRes = resolveDict(objects, obj.body, "Resources") ?: resources
                                        val formFonts = parseFonts(objects, raw, formRes)
                                        extractContent(
                                            objects,
                                            raw,
                                            String(data, Charsets.ISO_8859_1),
                                            if (formFonts.isEmpty()) fonts else fonts + formFonts,
                                            formRes,
                                            out,
                                            depth + 1,
                                        )
                                    }
                                }
                            }
                            operands.clear()
                        }
                        "BI" -> {
                            lexer.skipInlineImage()
                            operands.clear()
                        }
                        else -> operands.clear()
                    }
                }
            }
        }
    }

    private class TextSink {
        val sb = StringBuilder()
        private var lastX = 0f
        private var lastY = 0f
        private var hasPlaced = false

        fun place(x: Float, y: Float) {
            if (!hasPlaced) {
                lastX = x
                lastY = y
                hasPlaced = true
                return
            }
            val dy = kotlin.math.abs(y - lastY)
            val dx = x - lastX
            if (dy > 2f) {
                if (sb.isNotEmpty() && sb[sb.length - 1] != '\n') sb.append('\n')
            } else if (kotlin.math.abs(dx) > 4f && sb.isNotEmpty() && !sb[sb.length - 1].isWhitespace()) {
                sb.append(' ')
            }
            lastX = x
            lastY = y
        }

        fun add(s: String) {
            if (s.isEmpty()) return
            val clean = s.replace("\r", "").replace('\u0000', ' ')
            if (clean.isEmpty()) return
            sb.append(clean)
        }

        fun space() {
            if (sb.isNotEmpty() && !sb[sb.length - 1].isWhitespace()) sb.append(' ')
        }
    }

    private fun normalize(text: String): String {
        val out = StringBuilder()
        var pendingBlank = false
        for (rawLine in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            val line = rawLine.replace('\t', ' ').trim().replace(Regex(" {2,}"), " ")
            if (line.isEmpty()) {
                pendingBlank = out.isNotEmpty()
                continue
            }
            if (out.isNotEmpty()) out.append(if (pendingBlank) "\n\n" else "\n")
            out.append(line)
            pendingBlank = false
        }
        return out.toString()
    }

    private class ContentLexer(private val s: String) {
        sealed class Tok {
            class Num(val v: Float) : Tok()
            class Name(val v: String) : Tok()
            class Str(val b: ByteArray) : Tok()
            class Dict(val raw: String) : Tok()
            object ArrayStart : Tok()
            object ArrayEnd : Tok()
            class Word(val w: String) : Tok()
        }

        private var i = 0

        fun next(): Tok? {
            while (i < s.length) {
                val c = s[i]
                if (c.isWhitespace()) {
                    i++
                    continue
                }
                if (c == '%') {
                    while (i < s.length && s[i] != '\n' && s[i] != '\r') i++
                    continue
                }
                break
            }
            if (i >= s.length) return null
            val c = s[i]
            when {
                c == '(' -> return Tok.Str(readLiteral())
                c == '<' -> {
                    if (i + 1 < s.length && s[i + 1] == '<') {
                        val d = balanced(s, i, "<<", ">>") ?: run {
                            i = s.length
                            return null
                        }
                        i += d.length
                        return Tok.Dict(d)
                    }
                    return Tok.Str(readHex())
                }
                c == '>' -> {
                    i++
                    if (i < s.length && s[i] == '>') i++
                    return Tok.Word(">>")
                }
                c == '[' -> {
                    i++
                    return Tok.ArrayStart
                }
                c == ']' -> {
                    i++
                    return Tok.ArrayEnd
                }
                c == '/' -> {
                    i++
                    val start = i
                    while (i < s.length && isNameChar(s[i])) i++
                    return Tok.Name(decodeName(s.substring(start, i)))
                }
                c == '{' || c == '}' -> {
                    i++
                    return Tok.Word(c.toString())
                }
                else -> {
                    val start = i
                    while (i < s.length && !s[i].isWhitespace() && s[i] !in "()<>[]{}/%") i++
                    if (i == start) {
                        i++
                        return Tok.Word(c.toString())
                    }
                    val word = s.substring(start, i)
                    val num = word.toFloatOrNull()
                    return if (num != null && (word.any { it.isDigit() })) Tok.Num(num) else Tok.Word(word)
                }
            }
        }

        fun skipInlineImage() {
            val re = Regex("(?:^|\\s)EI(?=\\s|$)")
            val m = re.find(s, i)
            i = if (m != null) m.range.last + 1 else s.length
        }

        private fun readLiteral(): ByteArray {
            i++ // (
            val out = ByteArrayOutputStream()
            var depth = 1
            while (i < s.length) {
                val c = s[i++]
                if (c == '\\') {
                    if (i >= s.length) break
                    val e = s[i++]
                    when (e) {
                        'n' -> out.write('\n'.code)
                        'r' -> out.write('\r'.code)
                        't' -> out.write('\t'.code)
                        'b' -> out.write(8)
                        'f' -> out.write(12)
                        '(' -> out.write('('.code)
                        ')' -> out.write(')'.code)
                        '\\' -> out.write('\\'.code)
                        '\r' -> if (i < s.length && s[i] == '\n') i++
                        '\n' -> {}
                        in '0'..'7' -> {
                            var v = e - '0'
                            for (k in 0 until 2) {
                                if (i < s.length && s[i] in '0'..'7') {
                                    v = v * 8 + (s[i] - '0')
                                    i++
                                } else {
                                    break
                                }
                            }
                            out.write(v and 0xFF)
                        }
                        else -> out.write(e.code and 0xFF)
                    }
                } else if (c == '(') {
                    depth++
                    out.write('('.code)
                } else if (c == ')') {
                    depth--
                    if (depth == 0) break
                    out.write(')'.code)
                } else if (c == '\r') {
                    if (i < s.length && s[i] == '\n') i++
                    out.write('\n'.code)
                } else {
                    out.write(c.code and 0xFF)
                }
            }
            return out.toByteArray()
        }

        private fun readHex(): ByteArray {
            i++ // <
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                if (c == '>') break
                if (!c.isWhitespace()) sb.append(c)
            }
            return hexToBytes(sb.toString())
        }
    }
}
