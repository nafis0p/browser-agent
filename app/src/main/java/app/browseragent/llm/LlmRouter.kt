package app.browseragent.llm

import app.browseragent.data.Store
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSource
import java.io.IOException
import java.util.TreeMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ToolCall(val id: String, val name: String, val arguments: String)

data class ChatResult(
    val content: String?,
    val toolCalls: List<ToolCall>,
    val via: String,
    val attempts: List<String>,
    val reasoning: String? = null,
)

class LlmException(message: String) : Exception(message)

// Google's documented value for a function call that has no real thought signature (for example
// one that was made by another model). Gemini 3 refuses a history without a signature.
private const val DUMMY_SIGNATURE = "skip_thought_signature_validator"

// A busy server (HTTP 500, 502, 503, 504) is tried again this many times before the next provider.
private const val MAX_RETRIES = 2

private class ParsedReply(
    val content: String?,
    val reasoning: String?,
    val toolCalls: List<ToolCall>,
    val signatures: Map<String, String>,
)

private class StreamProblem(message: String) : Exception(message)

private class CallBuilder {
    var id = ""
    val name = StringBuilder()
    val args = StringBuilder()
    var signature = ""
}

/** Splits a leading inline think block (some local/OpenAI-compatible models) off the answer. */
private class ThinkTagSplitter(
    private val onReasoning: (String) -> Unit,
    private val onContent: (String) -> Unit,
) {
    private val tags = listOf(
        "<think>" to "</think>",
        "<thinking>" to "</thinking>",
        "<thought>" to "</thought>",
        "<thoughts>" to "</thoughts>",
        "<reasoning>" to "</reasoning>",
        "[think]" to "[/think]",
        "[thinking]" to "[/thinking]",
        "[thought]" to "[/thought]",
    )
    private var mode = 0 // 0: undecided, 1: inside thinking, 2: answer
    private var closeTag = ""
    private val pending = StringBuilder()
    private val inside = StringBuilder()

    fun feed(text: String) {
        if (text.isEmpty()) return
        when (mode) {
            2 -> onContent(text)
            1 -> feedInside(text)
            else -> feedStart(text)
        }
    }

    private fun feedStart(text: String) {
        pending.append(text)
        var i = 0
        while (i < pending.length && pending[i].isWhitespace()) i++
        if (i == pending.length) return
        val candidate = pending.substring(i)
        val exact = tags.firstOrNull { candidate.startsWith(it.first, ignoreCase = true) }
        if (exact != null) {
            val rest = candidate.substring(exact.first.length)
            pending.setLength(0)
            closeTag = exact.second
            mode = 1
            if (rest.isNotEmpty()) feedInside(rest)
            return
        }
        if (tags.any { it.first.startsWith(candidate, ignoreCase = true) }) return
        val all = pending.toString()
        pending.setLength(0)
        mode = 2
        onContent(all)
    }

    private fun feedInside(text: String) {
        inside.append(text)
        val idx = inside.toString().indexOf(closeTag, ignoreCase = true)
        if (idx >= 0) {
            if (idx > 0) onReasoning(inside.substring(0, idx))
            val rest = inside.substring(idx + closeTag.length)
            inside.setLength(0)
            mode = 2
            if (rest.isNotEmpty()) onContent(rest)
            return
        }
        val keep = (closeTag.length - 1).coerceAtLeast(0)
        if (inside.length > keep) {
            val take = inside.length - keep
            val out = inside.substring(0, take)
            inside.delete(0, take)
            if (out.isNotEmpty()) onReasoning(out)
        }
    }

    fun finish() {
        when (mode) {
            0 -> if (pending.length > 0) {
                val all = pending.toString()
                pending.setLength(0)
                mode = 2
                onContent(all)
            }
            1 -> {
                if (inside.length > 0) {
                    val all = inside.toString()
                    inside.setLength(0)
                    onReasoning(all)
                }
                mode = 2
            }
        }
    }
}

/** Accumulates a normal or streamed response, keeping reasoning separate from the answer. */
private class StreamAccumulator {
    private val content = StringBuilder()
    private val reasoning = StringBuilder()
    private val calls = TreeMap<Int, CallBuilder>()
    private var contentCallback: ((String) -> Unit)? = null
    private var reasoningCallback: ((String) -> Unit)? = null
    private val splitter = ThinkTagSplitter(
        onReasoning = { text -> emitReasoning(text) },
        onContent = { text -> emitContent(text) },
    )
    var valid = false
    var emitted = false

    fun ingest(
        message: JsonObject,
        streaming: Boolean,
        onContent: ((String) -> Unit)?,
        onReasoning: ((String) -> Unit)?,
    ) {
        contentCallback = onContent
        reasoningCallback = onReasoning
        val thought = extractReasoning(message)
        if (thought.isNotEmpty()) emitReasoning(thought)
        val text = textOf(message["content"])
        if (text.isNotEmpty()) splitter.feed(text)
        val rawCalls = message["tool_calls"] as? JsonArray
        if (rawCalls != null) ingestCalls(rawCalls, streaming)
    }

    private fun emitReasoning(text: String) {
        if (text.isEmpty()) return
        reasoning.append(text)
        val cb = reasoningCallback
        if (cb != null) {
            emitted = true
            cb(text)
        }
    }

    private fun emitContent(text: String) {
        if (text.isEmpty()) return
        content.append(text)
        val cb = contentCallback
        if (cb != null) {
            emitted = true
            cb(text)
        }
    }

    private fun ingestCalls(rawCalls: JsonArray, streaming: Boolean) {
        for ((position, element) in rawCalls.withIndex()) {
            val o = element as? JsonObject ?: continue
            val idx = if (streaming) (o["index"] as? JsonPrimitive)?.intOrNull ?: position else position
            val b = calls.getOrPut(idx) { CallBuilder() }
            val id = o.str("id")
            if (!id.isNullOrBlank()) b.id = id
            val signature = signatureOf(o)
            if (!signature.isNullOrBlank()) b.signature = signature
            val fn = o["function"] as? JsonObject ?: continue
            val name = fn.str("name").orEmpty()
            val args = fn.str("arguments")
            if (streaming) {
                if (name.isNotEmpty()) {
                    if (b.name.isEmpty()) b.name.append(name)
                    else if (!b.name.endsWith(name)) b.name.append(name)
                }
                if (args != null) b.args.append(args)
            } else {
                if (name.isNotEmpty()) {
                    b.name.setLength(0)
                    b.name.append(name)
                }
                if (args != null) {
                    b.args.setLength(0)
                    b.args.append(args)
                }
            }
        }
    }

    fun toParsed(): ParsedReply? {
        if (!valid) return null
        splitter.finish()
        val toolCalls = ArrayList<ToolCall>()
        val sigs = HashMap<String, String>()
        for (b in calls.values) {
            val name = b.name.toString().trim()
            if (name.isEmpty()) {
                if (b.args.isNotBlank()) return null
                continue
            }
            val id = b.id.ifBlank { UUID.randomUUID().toString() }
            val arguments = b.args.toString().ifBlank { "{}" }
            toolCalls.add(ToolCall(id, name, arguments))
            if (b.signature.isNotBlank()) sigs[id] = b.signature
        }
        return ParsedReply(
            content = content.toString().ifEmpty { null },
            reasoning = reasoning.toString().ifEmpty { null },
            toolCalls = toolCalls,
            signatures = sigs,
        )
    }
}

private class Outcome(
    val code: Int = 0,
    val body: String? = null,
    val retryAfter: String? = null,
    val parsed: ParsedReply? = null,
    val network: Boolean = false,
    val emitted: Boolean = false,
)

private class RequestMode(val stream: Boolean, val thinking: JsonObject?)

/** Tries each route of a model alias in order; falls back on 429 / 5xx / network errors. */
class LlmRouter(private val store: Store, private val client: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cooldown = HashMap<String, Long>()
    private val fallbackStatuses = setOf(401, 402, 403, 404, 408, 409, 425, 429)
    private val thinkingRejected = ConcurrentHashMap.newKeySet<String>()

    /** The thought signature Gemini gave to a tool call, and the route that produced it. */
    private class Sig(val signature: String, val via: String)

    private val signatures = ConcurrentHashMap<String, Sig>()

    private fun key(provider: String, model: String) = provider.lowercase() + "/" + model

    suspend fun chat(
        alias: String,
        messages: List<JsonObject>,
        tools: JsonArray,
        deepThink: Boolean = false,
        onContent: ((String) -> Unit)? = null,
        onReasoning: ((String) -> Unit)? = null,
        awaitPause: (suspend () -> Unit)? = null,
        preserveReasoningFrom: Int = Int.MAX_VALUE,
    ): ChatResult =
        withContext(Dispatchers.IO) {
            val a = store.aliases.firstOrNull { it.name == alias }
                ?: throw LlmException("No model alias '" + alias + "'. Add one in the Providers tab.")
            val providers = store.providers
            val now = System.currentTimeMillis()
            val ordered = a.routes.filter { (cooldown[key(it.provider, it.model)] ?: 0L) <= now } +
                a.routes.filter { (cooldown[key(it.provider, it.model)] ?: 0L) > now }
            val attempts = ArrayList<String>()
            // Reasoning may be sent back only while a tool step from the same turn is being
            // continued. Anything before preserveReasoningFrom is an earlier turn and is scrubbed.
            val cleanMessages = stripReasoningBefore(messages, preserveReasoningFrom)

            for (route in ordered) {
                val p = providers.firstOrNull { it.name.equals(route.provider, ignoreCase = true) }
                if (p == null || p.apiKey.isBlank()) {
                    attempts.add(route.provider + ": no API key")
                    continue
                }
                val via = p.name + "/" + route.model
                val gemini = p.baseUrl.contains("googleapis.com", ignoreCase = true)
                val adapted = adapt(cleanMessages, gemini, via)

                val thinking = if (
                    deepThink &&
                    Thinking.supports(p, route.model) &&
                    key(route.provider, route.model) !in thinkingRejected
                ) {
                    Thinking.fields(p, route.model)
                } else {
                    null
                }
                val modes = ArrayList<RequestMode>()
                if (thinking != null) {
                    modes.add(RequestMode(true, thinking))
                    modes.add(RequestMode(false, thinking))
                }
                modes.add(RequestMode(true, null))
                modes.add(RequestMode(false, null))

                var modeIndex = 0
                var thinkingFailed = false
                while (modeIndex < modes.size) {
                    val mode = modes[modeIndex]
                    val body = buildJsonObject {
                        put("model", route.model)
                        put("messages", JsonArray(adapted))
                        if (tools.isNotEmpty()) {
                            put("tools", tools)
                            put("tool_choice", "auto")
                        }
                        if (mode.stream) put("stream", true)
                        mode.thinking?.let { fields ->
                            for ((k, v) in fields) put(k, v)
                        }
                    }
                    val reqBuilder = Request.Builder()
                        .url(p.baseUrl.trimEnd('/') + "/chat/completions")
                        .header("Authorization", "Bearer " + p.apiKey)
                    if (mode.stream) reqBuilder.header("Accept", "text/event-stream")
                    val req = reqBuilder
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()

                    // A busy or briefly broken server often works a moment later: try again before
                    // giving up on this route. Never retry after a token reached the chat.
                    var tries = 0
                    var result: Outcome? = null
                    while (true) {
                        val acc = StreamAccumulator()
                        val current = perform(req, mode.stream, acc, onContent, onReasoning, awaitPause)
                        result = current
                        val c = current.code
                        val busy = current.network || c == 500 || c == 502 || c == 503 || c == 504
                        if (current.emitted || !busy || tries >= MAX_RETRIES) break
                        tries++
                        delay(1500L * tries * tries)
                    }
                    val out = result ?: Outcome(network = true)
                    if (out.network) {
                        if (out.emitted) throw LlmException(p.name + ": connection lost while streaming")
                        attempts.add(p.name + ": network error")
                        break
                    }
                    if (out.code in 200..299) {
                        val parsed = out.parsed
                        if (parsed == null) {
                            if (out.emitted) {
                                throw LlmException(
                                    p.name + ": " + (out.body?.takeIf { it.isNotBlank() } ?: "bad response"),
                                )
                            }
                            // A few gateways answer HTTP 200 with an error JSON. Try the remaining
                            // plain/non-streaming modes (and mark unexplained thinking as rejected).
                            if (modeIndex + 1 < modes.size) {
                                if (mode.thinking != null) thinkingFailed = true
                                modeIndex++
                                continue
                            }
                            val why = out.body?.takeIf { it.isNotBlank() }?.let { " (" + it.take(110) + ")" } ?: ""
                            attempts.add(p.name + ": bad response" + why)
                            break
                        }
                        // All thinking modes are tried before the plain ones, so if a plain mode
                        // succeeds after a thinking mode was rejected, the route cannot think.
                        if (thinkingFailed && mode.thinking == null) {
                            thinkingRejected.add(key(route.provider, route.model))
                        }
                        if (parsed.signatures.isNotEmpty()) {
                            if (signatures.size > 400) signatures.clear()
                            for ((id, sig) in parsed.signatures) signatures[id] = Sig(sig, via)
                        }
                        return@withContext ChatResult(
                            parsed.content,
                            parsed.toolCalls,
                            via,
                            attempts,
                            parsed.reasoning,
                        )
                    }

                    val code = out.code
                    val errBody = out.body.orEmpty()
                    // Some providers reject streaming or an extra thinking field with 400/422.
                    // Retry the same route without it before moving on or failing the request.
                    if (
                        !out.emitted &&
                        code in setOf(400, 405, 415, 422, 501) &&
                        modeIndex + 1 < modes.size
                    ) {
                        if (mode.thinking != null) thinkingFailed = true
                        modeIndex++
                        continue
                    }
                    attempts.add(p.name + ": HTTP " + code + hint(errBody))
                    if (code == 429) {
                        val secs = (out.retryAfter?.toDoubleOrNull() ?: 30.0).coerceIn(0.0, 300.0)
                        cooldown[key(route.provider, route.model)] = now + (secs * 1000).toLong()
                    }
                    if (code >= 500 || code in fallbackStatuses) break
                    throw LlmException(p.name + " returned HTTP " + code + ": " + errBody.take(300))
                }
            }
            throw LlmException("All providers failed: " + attempts.joinToString("; "))
        }

    /** The short reason a provider gave in its error answer, for example that the model is busy. */
    private fun hint(body: String): String {
        val msg = runCatching {
            val root = json.parseToJsonElement(body)
            val o = (if (root is JsonArray) root.firstOrNull() else root) as? JsonObject
            ((o?.get("error") as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull
        }.getOrNull()
        return if (msg.isNullOrBlank()) "" else " (" + msg.take(110) + ")"
    }

    /**
     * Makes the tool calls of earlier assistant messages fit the provider that gets them now.
     * Gemini needs a thought signature on every function call (the real one when this same model
     * made the call, a placeholder otherwise). Other providers never see the field.
     */
    private fun adapt(messages: List<JsonObject>, gemini: Boolean, via: String): List<JsonObject> {
        if (messages.none { it["tool_calls"] != null }) return messages
        return messages.map { m ->
            val calls = m["tool_calls"] as? JsonArray ?: return@map m
            val fixed = calls.map { c ->
                val o = c.jsonObject
                val base = o.filterKeys { it != "extra_content" }
                if (!gemini) {
                    JsonObject(base)
                } else {
                    val id = (o["id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val known = signatures[id]
                    val signature = if (known != null && known.via == via) known.signature else DUMMY_SIGNATURE
                    val extra = buildJsonObject {
                        putJsonObject("google") { put("thought_signature", signature) }
                    }
                    JsonObject(base + ("extra_content" to extra))
                }
            }
            JsonObject(m + ("tool_calls" to JsonArray(fixed)))
        }
    }

    private fun stripReasoningBefore(messages: List<JsonObject>, from: Int): List<JsonObject> {
        var changed = false
        val out = messages.mapIndexed { index, m ->
            if (index >= from) {
                m
            } else {
                val filtered = m.filterKeys { !isReasoningKey(it) }
                if (filtered.size == m.size) {
                    m
                } else {
                    changed = true
                    JsonObject(filtered)
                }
            }
        }
        return if (changed) out else messages
    }

    private fun isReasoningKey(key: String): Boolean {
        val k = key.lowercase()
        return k == "reasoning" || k == "reasoning_content" || k == "reasoningcontent" ||
            k == "reasoning_details" || k == "reasoningdetails" || k == "reasoning_text" ||
            k == "reasoningtext" || k == "thinking" || k == "thinking_content" || k == "thinkingcontent" ||
            k == "thought" || k == "thoughts"
    }

    private suspend fun perform(
        req: Request,
        streamRequested: Boolean,
        acc: StreamAccumulator,
        onContent: ((String) -> Unit)?,
        onReasoning: ((String) -> Unit)?,
        awaitPause: (suspend () -> Unit)?,
    ): Outcome {
        currentCoroutineContext().ensureActive()
        awaitPause?.invoke()
        currentCoroutineContext().ensureActive()
        val call = client.newCall(req)
        return coroutineScope {
            // OkHttp reads block the IO thread. A child coroutine notices when the run is stopped
            // and cancels the call, so a stalled stream unblocks at once instead of waiting for
            // the read timeout.
            val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    runCatching { call.cancel() }
                }
            }
            try {
                val outcome = try {
                    call.execute().use { res ->
                        val code = res.code
                        val retryAfter = res.header("Retry-After")
                        if (code !in 200..299) {
                            val text = try {
                                res.body?.string().orEmpty()
                            } catch (e: IOException) {
                                ""
                            }
                            return@use Outcome(code = code, body = text, retryAfter = retryAfter)
                        }
                        val body = res.body
                        if (body == null) {
                            return@use Outcome(
                                code = code,
                                body = "Empty response",
                                emitted = acc.emitted,
                            )
                        }
                        val type = body.contentType()?.toString()?.lowercase().orEmpty()
                        try {
                            if (streamRequested && type.contains("text/event-stream")) {
                                parseSse(body.source(), acc, onContent, onReasoning, awaitPause)
                            } else if (streamRequested) {
                                val text = body.string()
                                awaitPause?.invoke()
                                if (looksLikeSse(text)) {
                                    parseSseText(text, acc, onContent, onReasoning, awaitPause)
                                } else {
                                    parseWhole(text, acc, onContent, onReasoning)
                                }
                            } else {
                                val text = body.string()
                                awaitPause?.invoke()
                                parseWhole(text, acc, onContent, onReasoning)
                            }
                        } catch (e: StreamProblem) {
                            return@use Outcome(code = code, body = e.message, emitted = acc.emitted)
                        }
                        val parsed = acc.toParsed()
                        Outcome(code = code, parsed = parsed, emitted = acc.emitted)
                    }
                } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    Outcome(network = true, emitted = acc.emitted)
                }
                currentCoroutineContext().ensureActive()
                outcome
            } finally {
                watcher.cancel()
            }
        }
    }

    private fun looksLikeSse(text: String): Boolean {
        val t = text.trimStart()
        if (t.isEmpty()) return false
        if (t.startsWith("data:") || t.startsWith("event:") || t.startsWith(":")) return true
        return t.contains("\ndata:")
    }

    private fun parseWhole(
        text: String,
        acc: StreamAccumulator,
        onContent: ((String) -> Unit)?,
        onReasoning: ((String) -> Unit)?,
    ) {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return
        handleRoot(root, acc, false, onContent, onReasoning)
    }

    private suspend fun parseSse(
        source: BufferedSource,
        acc: StreamAccumulator,
        onContent: ((String) -> Unit)?,
        onReasoning: ((String) -> Unit)?,
        awaitPause: (suspend () -> Unit)?,
    ) {
        val lines = generateSequence {
            if (source.exhausted()) null else source.readUtf8Line()
        }
        parseSseLines(lines, acc, onContent, onReasoning, awaitPause)
    }

    private suspend fun parseSseText(
        text: String,
        acc: StreamAccumulator,
        onContent: ((String) -> Unit)?,
        onReasoning: ((String) -> Unit)?,
        awaitPause: (suspend () -> Unit)?,
    ) {
        parseSseLines(text.lineSequence(), acc, onContent, onReasoning, awaitPause)
    }

    private suspend fun parseSseLines(
        lines: Sequence<String>,
        acc: StreamAccumulator,
        onContent: ((String) -> Unit)?,
        onReasoning: ((String) -> Unit)?,
        awaitPause: (suspend () -> Unit)?,
    ) {
        val data = StringBuilder()
        var done = false
        fun flush() {
            if (data.isEmpty()) return
            val payload = data.toString().trim()
            data.setLength(0)
            if (payload.isEmpty()) return
            if (payload == "[DONE]") {
                done = true
                return
            }
            processSsePayload(payload, acc, onContent, onReasoning)
        }
        val iterator = lines.iterator()
        while (!done) {
            awaitPause?.invoke()
            if (!iterator.hasNext()) break
            val raw = iterator.next()
            val line = raw.trimEnd('\r')
            if (line.isEmpty()) {
                flush()
                continue
            }
            if (line.startsWith(":")) continue
            if (line.startsWith("data:")) {
                var d = line.substring(5)
                if (d.startsWith(" ")) d = d.substring(1)
                if (data.isNotEmpty()) data.append('\n')
                data.append(d)
            }
        }
        if (!done) flush()
    }

    private fun processSsePayload(
        payload: String,
        acc: StreamAccumulator,
        onContent: ((String) -> Unit)?,
        onReasoning: ((String) -> Unit)?,
    ) {
        if (payload == "[DONE]") return
        val direct = try {
            json.parseToJsonElement(payload) as? JsonObject
        } catch (e: Exception) {
            null
        }
        if (direct != null) {
            handleRoot(direct, acc, true, onContent, onReasoning)
            return
        }
        if (!payload.contains('\n')) return
        for (part in payload.lineSequence()) {
            val text = part.trim()
            if (text.isEmpty() || text == "[DONE]") continue
            val o = try {
                json.parseToJsonElement(text) as? JsonObject
            } catch (e: Exception) {
                null
            } ?: continue
            handleRoot(o, acc, true, onContent, onReasoning)
        }
    }

    private fun handleRoot(
        root: JsonObject,
        acc: StreamAccumulator,
        streaming: Boolean,
        onContent: ((String) -> Unit)?,
        onReasoning: ((String) -> Unit)?,
    ) {
        checkStreamError(root)
        val choices = root["choices"] as? JsonArray
        if (choices == null) {
            val message = root["message"] as? JsonObject ?: return
            acc.valid = true
            acc.ingest(message, streaming, onContent, onReasoning)
            return
        }
        val first = choices.firstOrNull() as? JsonObject ?: return
        val message = if (streaming) {
            first["delta"] as? JsonObject ?: first["message"] as? JsonObject
        } else {
            first["message"] as? JsonObject ?: first["delta"] as? JsonObject
        } ?: return
        acc.valid = true
        acc.ingest(message, streaming, onContent, onReasoning)
    }

    private fun checkStreamError(root: JsonObject) {
        val error = root["error"] ?: return
        val msg = when (error) {
            is JsonPrimitive -> error.contentOrNull
            is JsonObject -> (error["message"] as? JsonPrimitive)?.contentOrNull ?: error.toString()
            else -> error.toString()
        }
        if (msg.isNullOrBlank() || msg == "null") return
        throw StreamProblem(msg)
    }
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun signatureOf(o: JsonObject): String? {
    val extra = o["extra_content"] as? JsonObject
    val google = extra?.get("google") as? JsonObject
    val fromExtra = (google?.get("thought_signature") as? JsonPrimitive)?.contentOrNull
    if (!fromExtra.isNullOrBlank()) return fromExtra
    return (o["thought_signature"] as? JsonPrimitive)?.contentOrNull
}

private fun textOf(element: JsonElement?, reasoning: Boolean = false): String {
    if (element == null) return ""
    return when (element) {
        is JsonPrimitive -> if (element.isString) element.content else ""
        is JsonArray -> buildString {
            for (part in element) append(textOf(part, reasoning))
        }
        is JsonObject -> {
            val type = (element["type"] as? JsonPrimitive)?.contentOrNull?.lowercase()
            if (reasoning) {
                val value = element["text"] ?: element["content"] ?: element["thinking"] ?:
                    element["summary"] ?: element["reasoning"] ?: element["thought"] ?: element["thoughts"]
                textOf(value, true)
            } else if (type == null || type == "text" || type == "output_text" || type == "input_text") {
                textOf(element["text"] ?: element["content"], false)
            } else {
                ""
            }
        }
        else -> ""
    }
}

private fun extractReasoning(message: JsonObject): String {
    for (key in listOf(
        "reasoning_content",
        "reasoningContent",
        "reasoning",
        "thinking",
        "thoughts",
        "reasoning_text",
        "reasoningText",
        "thought",
        "thinking_content",
    )) {
        val value = message[key] ?: continue
        val text = textOf(value, true)
        if (text.isNotEmpty()) return text
    }
    val details = message["reasoning_details"] ?: return ""
    return when (details) {
        is JsonArray -> {
            val sb = StringBuilder()
            for (part in details) {
                when (part) {
                    is JsonObject -> {
                        val type = (part["type"] as? JsonPrimitive)?.contentOrNull?.lowercase()
                        if (type == null || type.contains("text") || type.contains("summary")) {
                            sb.append(textOf(part["text"] ?: part["summary"] ?: part["content"], true))
                        }
                    }
                    is JsonPrimitive -> if (part.isString) sb.append(part.content)
                    else -> {}
                }
            }
            sb.toString()
        }
        is JsonObject -> textOf(details, true)
        is JsonPrimitive -> if (details.isString) details.content else ""
        else -> ""
    }
}
