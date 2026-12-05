package app.browseragent.agent

import org.json.JSONObject
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** One caption line: the second it starts and what is said. */
class Segment(val t: Int, val text: String)

private class Chunk(val start: Int, val text: String, val terms: Map<String, Int>, val length: Int)

private val STOP = setOf(
    "the", "and", "for", "are", "but", "not", "you", "all", "can", "was", "were", "this", "that", "with", "have",
    "has", "had", "from", "they", "his", "her", "its", "our", "your", "what", "when", "where", "which", "who",
    "how", "why", "about", "into", "than", "then", "them", "there", "here", "just", "like", "will", "would",
    "could", "should", "does", "did", "say", "says", "said", "video", "talk", "talks", "mention", "mentions",
)

private fun words(text: String): List<String> =
    text.lowercase(Locale.ROOT)
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 2 && it !in STOP }
        .map { if (it.length > 4 && it.endsWith("s")) it.dropLast(1) else it }

/**
 * The captions of one video, kept in the app. The AI never receives all of it: it asks for a short
 * outline, a search, a digest of a time range or the exact words of a short range, so even a long
 * video costs only a few thousand characters of its memory.
 */
class Transcript(
    val url: String,
    val title: String,
    val lang: String,
    val auto: Boolean,
    val source: String,
    val segments: List<Segment>,
    durationHint: Int,
) {
    val duration: Int = max(durationHint, segments.lastOrNull()?.t ?: 0)

    private val chunks: List<Chunk> by lazy { buildChunks() }

    companion object {
        /** From the answer of the page script (ok, title, lang, auto, source, duration, segs). */
        fun from(url: String, json: JSONObject): Transcript? {
            val arr = json.optJSONArray("segs") ?: return null
            val list = ArrayList<Segment>()
            for (i in 0 until arr.length()) {
                val pair = arr.optJSONArray(i) ?: continue
                val text = pair.optString(1).trim()
                if (text.isNotEmpty()) list.add(Segment(pair.optInt(0), text))
            }
            if (list.isEmpty()) return null
            list.sortBy { it.t }
            return Transcript(
                url,
                json.optString("title"),
                json.optString("lang"),
                json.optBoolean("auto"),
                json.optString("source"),
                list,
                json.optInt("duration", 0),
            )
        }
    }

    private fun fmt(sec: Int): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }

    /** 12:30, 1:02:03, 754 or 754s -> seconds. Empty or start is 0, end is the end of the video. */
    private fun time(text: String, fallback: Int): Int {
        val t = text.trim().lowercase(Locale.ROOT).removeSuffix("s").trim()
        if (t.isEmpty() || t == "start" || t == "begin" || t == "beginning") return if (fallback < 0) 0 else fallback
        if (t == "end") return duration
        if (t.contains(':')) {
            var n = 0.0
            for (p in t.split(':')) n = n * 60 + (p.toDoubleOrNull() ?: return fallback)
            return n.toInt()
        }
        return t.toDoubleOrNull()?.toInt() ?: fallback
    }

    private fun firstAtOrAfter(sec: Int): Segment = segments.firstOrNull { it.t >= sec } ?: segments.last()

    // ---------------------------------------------------------------- what the AI can ask for

    /** Title, length, language and an outline of the start of about a dozen parts. */
    fun info(): String {
        val wordCount = segments.sumOf { it.text.split(' ').size }
        val sb = StringBuilder()
        sb.append("Video: ").append(title).append('\n')
        sb.append("Length: ").append(fmt(duration)).append(", about ").append(wordCount).append(" words of captions (").append(source)
        if (lang.isNotBlank()) sb.append(", language ").append(lang)
        if (auto) sb.append(", automatic captions: names and some words may be wrong")
        sb.append(")\n")
        sb.append("Outline (the first words of each part):\n")
        val parts = min(12, max(3, duration / 300))
        var last = -1
        for (i in 0 until parts) {
            val seg = firstAtOrAfter(duration * i / parts)
            if (seg.t == last) continue
            last = seg.t
            sb.append('[').append(fmt(seg.t)).append("] ").append(seg.text.take(90)).append('\n')
        }
        sb.append("Next: video_search finds the moments about a topic, video_skim gives a digest of a time range, video_read gives the exact words of a short range.")
        return sb.toString()
    }

    /** The exact words of a range, with a time at the start of each line (at most about 4000 characters). */
    fun read(fromText: String, toText: String): String {
        val from = time(fromText, 0)
        val to = time(toText, duration)
        val sb = StringBuilder()
        var lineStart = -1000
        var next: Int? = null
        for (s in segments) {
            if (s.t < from) continue
            if (s.t > to) break
            if (sb.length > 4000) {
                next = s.t
                break
            }
            if (s.t - lineStart >= 30 || sb.isEmpty()) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append('[').append(fmt(s.t)).append("] ")
                lineStart = s.t
            } else {
                sb.append(' ')
            }
            sb.append(s.text)
        }
        if (sb.isEmpty()) return "No captions between " + fmt(from) + " and " + fmt(to) + ". The video is " + fmt(duration) + " long."
        if (next != null) sb.append("\n(There is more: continue with video_read from ").append(fmt(next)).append(".)")
        return sb.toString()
    }

    /** A digest of a range: the first words of each stretch (about one line per minute, at most 22 lines). */
    fun skim(fromText: String, toText: String): String {
        val from = time(fromText, 0)
        val to = max(time(toText, duration), from + 1)
        val window = max(60, (to - from) / 22 + 1)
        val sb = StringBuilder()
        var at = from
        while (at < to && sb.length < 3800) {
            val end = at + window
            val text = segments.filter { it.t in at until end }.joinToString(" ") { it.text }
            if (text.isNotBlank()) sb.append('[').append(fmt(at)).append("] ").append(text.take(170)).append('\n')
            at = end
        }
        if (sb.isEmpty()) return "No captions between " + fmt(from) + " and " + fmt(to) + "."
        sb.append("(Each line is only the start of its stretch. Use video_read for the exact words.)")
        return sb.toString()
    }

    private fun buildChunks(): List<Chunk> {
        val out = ArrayList<Chunk>()
        var start = segments.first().t
        val text = StringBuilder()
        fun flush() {
            if (text.isEmpty()) return
            val ws = words(text.toString())
            out.add(Chunk(start, text.toString(), ws.groupingBy { it }.eachCount(), max(ws.size, 1)))
            text.setLength(0)
        }
        for (s in segments) {
            if (text.isNotEmpty() && (text.length > 380 || s.t - start > 55)) {
                flush()
                start = s.t
            }
            if (text.isEmpty()) start = s.t
            if (text.isNotEmpty()) text.append(' ')
            text.append(s.text)
        }
        flush()
        return out
    }

    /** The moments that match the words best (a simple relevance ranking over parts of about 50 seconds). */
    fun search(query: String): String {
        val q = words(query).distinct()
        if (q.isEmpty()) return "Give some words to look for."
        val n = chunks.size
        val avg = chunks.sumOf { it.length }.toDouble() / n
        val df = HashMap<String, Int>()
        for (t in q) df[t] = chunks.count { it.terms.containsKey(t) }
        val k1 = 1.4
        val b = 0.75
        val scored = chunks.map { c ->
            var score = 0.0
            for (t in q) {
                val tf = c.terms[t] ?: continue
                val idf = ln(1.0 + (n - (df[t] ?: 0) + 0.5) / ((df[t] ?: 0) + 0.5))
                score += idf * (tf * (k1 + 1)) / (tf + k1 * (1 - b + b * c.length / avg))
            }
            c to score
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(5)
        if (scored.isEmpty()) return "Nothing in the captions matches. Try other words, or use video_skim to see what the video covers."
        val sb = StringBuilder("Best matches (most relevant first):\n")
        for ((c, _) in scored) sb.append('[').append(fmt(c.start)).append("] ").append(c.text.take(420)).append('\n')
        sb.append("(Use video_read from a time shown, a minute or so, for the full context.)")
        return sb.toString()
    }
}
