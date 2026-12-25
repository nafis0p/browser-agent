package app.browseragent.llm

import app.browseragent.data.ModelAlias
import app.browseragent.data.Provider
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Which provider/model combinations can think, and how to ask them to do it.
 *
 * The app talks to OpenAI-compatible endpoints, so the request field differs by gateway/model
 * family. A model that is not recognised here is left completely alone: DeepThink is ignored for
 * it instead of sending a field that could make the request fail.
 */
object Thinking {
    private val openAiReasoning = Regex("""(^|[/:_-])(o1|o3|o4|gpt-5)([-_.:/]|$)""")
    private val claudeReasoning = Regex("""claude-(3[.-]7|4|sonnet-4|opus-4|haiku-4)""")

    /** True when this model is known to support thinking/reasoning. */
    @Suppress("UNUSED_PARAMETER")
    fun supports(provider: Provider, model: String): Boolean {
        val id = model.trim().lowercase()
        if (id.isEmpty()) return false
        if (id.contains("thinking") || id.contains("reasoner") || id.contains("reasoning")) return true
        if (id.contains("deepseek-r1") || id.contains("deepseek/r1") || id.contains("deepseek_flash")) return true
        if (openAiReasoning.containsMatchIn(id)) return true
        if (id.contains("gemini-2.5") || id.contains("gemini-3") || id.contains("gemini-4")) return true
        if (claudeReasoning.containsMatchIn(id)) return true
        if (id.contains("qwen3") || id.contains("qwen-3") || id.contains("qwq")) return true
        if (id.contains("gpt-oss") || id.contains("magistral") || id.contains("phi-4-reasoning")) return true
        return false
    }

    /** The extra request fields for a thinking-capable route, or null when it cannot think. */
    fun fields(provider: Provider, model: String): JsonObject? {
        if (!supports(provider, model)) return null
        val base = provider.baseUrl.trim().lowercase()
        val name = provider.name.lowercase()
        return when {
            base.contains("openrouter.ai") || name.contains("openrouter") -> buildJsonObject {
                putJsonObject("reasoning") { put("effort", "high") }
            }
            base.contains("ollama") || base.contains(":11434") || name.contains("ollama") -> buildJsonObject {
                put("think", true)
            }
            base.contains("dashscope") || base.contains("aliyuncs.com") -> buildJsonObject {
                put("enable_thinking", true)
            }
            // OpenAI, Gemini's OpenAI-compatible endpoint and most compatible gateways understand
            // the standard effort field. If a gateway rejects it, LlmRouter retries without it.
            else -> buildJsonObject {
                put("reasoning_effort", "high")
            }
        }
    }

    fun supportsAlias(providers: List<Provider>, aliases: List<ModelAlias>, alias: String?): Boolean {
        if (alias.isNullOrBlank()) return false
        val a = aliases.firstOrNull { it.name == alias } ?: return false
        return a.routes.any { route ->
            val p = providers.firstOrNull { it.name.equals(route.provider, ignoreCase = true) }
            p != null && supports(p, route.model)
        }
    }
}
