package app.browseragent.agent

import android.text.Html
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.util.concurrent.TimeUnit

/**
 * Reads the captions of a YouTube video from the app itself, the way the YouTube apps ask for them
 * (Android VR, Android, iOS and TV clients of the InnerTube interface). The request carries the
 * headers of such an app and no cookies, so YouTube treats it as one. The web player's caption
 * links need a token that only the web player can make, so they are not used here.
 *
 * The answer has the same shape as the one of the page script: ok, title, lang, auto, duration,
 * source and segs (a list of [seconds, text]); when it fails: ok false, msg (which step failed
 * and why) and fallback (the title and description of the video).
 */
object YoutubeCaptions {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    // The public key of the InnerTube interface (the YouTube apps use it too).
    private const val DEFAULT_KEY = "AIzaSyA8eiZmM1FaDVjRy-df2KTyQ_vz_yYM39w"

    private class AppClient(
        val name: String,
        val num: String,
        val version: String,
        val userAgent: String,
        val context: JSONObject,
        val embedded: Boolean = false,
    )

    private val clients = listOf(
        AppClient(
            "Android VR", "28", "1.60.19",
            "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            JSONObject()
                .put("clientName", "ANDROID_VR").put("clientVersion", "1.60.19")
                .put("deviceMake", "Oculus").put("deviceModel", "Quest 3")
                .put("androidSdkVersion", 32).put("osName", "Android").put("osVersion", "12L")
                .put("hl", "en").put("gl", "US"),
        ),
        AppClient(
            "Android", "3", "20.10.38",
            "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip",
            JSONObject()
                .put("clientName", "ANDROID").put("clientVersion", "20.10.38")
                .put("androidSdkVersion", 30).put("osName", "Android").put("osVersion", "11")
                .put("hl", "en").put("gl", "US"),
        ),
        AppClient(
            "iOS", "5", "20.10.4",
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            JSONObject()
                .put("clientName", "IOS").put("clientVersion", "20.10.4")
                .put("deviceMake", "Apple").put("deviceModel", "iPhone16,2")
                .put("osName", "iPhone").put("osVersion", "18.3.2.22D82")
                .put("hl", "en").put("gl", "US"),
        ),
        AppClient(
            "TV embedded", "85", "2.0",
            "Mozilla/5.0 (PlayStation; PlayStation 4/12.00) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.4 Safari/605.1.15",
            JSONObject()
                .put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER").put("clientVersion", "2.0")
                .put("hl", "en").put("gl", "US"),
            embedded = true,
        ),
    )

    /** The captions of the video with this id. lang is the preferred language (for example en). */
    suspend fun fetch(videoId: String, lang: String): JSONObject = withContext(Dispatchers.IO) {
        val diag = ArrayList<String>()
        var title = ""
        var description = ""
        var duration = 0

        for (c in clients) {
            val player = try {
                playerRequest(c, videoId)
            } catch (e: Exception) {
                diag.add(c.name + ": " + (e.message ?: e.javaClass.simpleName).take(60))
                continue
            }
            if (player.code != 200) {
                diag.add(c.name + ": HTTP " + player.code)
                continue
            }
            val pr = try {
                JSONObject(player.body)
            } catch (e: Exception) {
                diag.add(c.name + ": unreadable answer")
                continue
            }
            val details = pr.optJSONObject("videoDetails")
            if (details != null) {
                if (title.isEmpty()) title = details.optString("title")
                if (description.isEmpty()) description = details.optString("shortDescription")
                if (duration == 0) duration = details.optString("lengthSeconds").toIntOrNull() ?: 0
            }
            val tracks = pr.optJSONObject("captions")
                ?.optJSONObject("playerCaptionsTracklistRenderer")
                ?.optJSONArray("captionTracks")
            if (tracks == null || tracks.length() == 0) {
                val status = pr.optJSONObject("playabilityStatus")
                val reason = status?.optString("reason").orEmpty().take(50)
                diag.add(c.name + ": " + (status?.optString("status") ?: "?") + (if (reason.isNotEmpty()) " (" + reason + ")" else "") + ", no captions listed")
                continue
            }
            val track = pick(tracks, lang) ?: continue
            val segs = try {
                readTrack(track, c)
            } catch (e: Exception) {
                diag.add(c.name + ": caption file " + (e.message ?: "failed").take(40))
                continue
            }
            if (segs.length() == 0) {
                diag.add(c.name + ": caption file empty")
                continue
            }
            return@withContext JSONObject()
                .put("ok", true)
                .put("source", "YouTube captions (" + c.name + " app route)")
                .put("title", title)
                .put("lang", track.optString("languageCode"))
                .put("auto", track.optString("kind") == "asr")
                .put("duration", duration)
                .put("segs", segs)
        }

        JSONObject()
            .put("ok", false)
            .put("title", title)
            .put("msg", diag.joinToString("; ").ifEmpty { "no answer" })
            .put("fallback", (title + "\n" + description).trim().take(2500))
    }

    private class Answer(val code: Int, val body: String)

    private fun playerRequest(c: AppClient, videoId: String): Answer {
        val context = JSONObject().put("client", c.context)
        if (c.embedded) context.put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/watch?v=" + videoId))
        val body = JSONObject()
            .put("context", context)
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?key=" + DEFAULT_KEY + "&prettyPrint=false")
            .post(body.toString().toRequestBody(jsonType))
            .header("User-Agent", c.userAgent)
            .header("X-YouTube-Client-Name", c.num)
            .header("X-YouTube-Client-Version", c.version)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        http.newCall(req).execute().use { r -> return Answer(r.code, r.body?.string().orEmpty()) }
    }

    /** A written track in the wanted language, then any written one, then an automatic one in the language, then any. */
    private fun pick(tracks: JSONArray, lang: String): JSONObject? {
        val list = (0 until tracks.length()).mapNotNull { tracks.optJSONObject(it) }
        fun same(t: JSONObject) = t.optString("languageCode").lowercase().startsWith(lang.lowercase())
        fun manual(t: JSONObject) = t.optString("kind") != "asr"
        return list.firstOrNull { manual(it) && same(it) }
            ?: list.firstOrNull { manual(it) }
            ?: list.firstOrNull { same(it) }
            ?: list.firstOrNull()
    }

    private fun download(url: String, c: AppClient): String {
        val req = Request.Builder().url(url).header("User-Agent", c.userAgent).header("Accept-Language", "en-US,en;q=0.9").build()
        http.newCall(req).execute().use { r ->
            if (r.code != 200) throw IllegalStateException("HTTP " + r.code)
            return r.body?.string().orEmpty()
        }
    }

    /** The caption file in the format YouTube sends by default (XML); the JSON format is tried when it is empty. */
    private fun readTrack(track: JSONObject, c: AppClient): JSONArray {
        val base = track.optString("baseUrl").replace(Regex("&fmt=[^&]*"), "")
        if (base.isEmpty()) return JSONArray()
        val xml = try {
            parseXml(download(base, c))
        } catch (e: Exception) {
            JSONArray()
        }
        if (xml.length() > 0) return xml
        return parseJson3(download(base + "&fmt=json3", c))
    }

    private fun tidy(s: String): String {
        val plain = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString()
        return plain.replace(Regex("\\s+"), " ").trim()
    }

    /** <transcript><text start="1.2" dur="3">...</text> or <timedtext format="3"><body><p t="1200" d="3000">...</p> */
    private fun parseXml(xml: String): JSONArray {
        val out = JSONArray()
        val p = Xml.newPullParser()
        p.setInput(StringReader(xml))
        var inText = false
        var start = 0
        val sb = StringBuilder()
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "text" -> {
                        start = (p.getAttributeValue(null, "start")?.toDoubleOrNull() ?: 0.0).toInt()
                        sb.setLength(0)
                        inText = true
                    }
                    "p" -> {
                        start = ((p.getAttributeValue(null, "t")?.toLongOrNull() ?: 0L) / 1000L).toInt()
                        sb.setLength(0)
                        inText = true
                    }
                }
                XmlPullParser.TEXT -> if (inText) sb.append(p.text)
                XmlPullParser.END_TAG -> if (inText && (p.name == "text" || p.name == "p")) {
                    inText = false
                    val s = tidy(sb.toString())
                    if (s.isNotEmpty()) out.put(JSONArray().put(start).put(s))
                }
            }
            event = p.next()
        }
        return out
    }

    private fun parseJson3(text: String): JSONArray {
        val out = JSONArray()
        val events = JSONObject(text).optJSONArray("events") ?: return out
        for (i in 0 until events.length()) {
            val ev = events.optJSONObject(i) ?: continue
            val segs = ev.optJSONArray("segs") ?: continue
            val sb = StringBuilder()
            for (k in 0 until segs.length()) sb.append(segs.optJSONObject(k)?.optString("utf8").orEmpty())
            val s = tidy(sb.toString())
            if (s.isNotEmpty()) out.put(JSONArray().put((ev.optLong("tStartMs") / 1000L).toInt()).put(s))
        }
        return out
    }
}
