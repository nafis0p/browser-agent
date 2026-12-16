package app.browseragent.data

import kotlinx.serialization.Serializable

/** An OpenAI-compatible API endpoint. */
@Serializable
data class Provider(
    val id: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String = "",
)

/** One hop in a fallback chain: provider name + that provider's own model id. */
@Serializable
data class Route(val provider: String, val model: String)

/** A client-facing model name with an ordered list of routes to try. */
@Serializable
data class ModelAlias(val name: String, val routes: List<Route>)

/** A remote MCP server (Streamable HTTP). */
@Serializable
data class McpServer(
    val id: String,
    val name: String,
    val url: String,
    val headerName: String = "Authorization",
    val headerValue: String = "",
    val enabled: Boolean = true,
    /** Per-tool permission: tool name -> "always", "ask" or "block". Missing means the default. */
    val toolPolicies: Map<String, String> = emptyMap(),
)

/** The choices for a single MCP tool. */
object ToolPolicy {
    const val ALWAYS = "always"
    const val ASK = "ask"
    const val BLOCK = "block"

    /** A tool without a choice runs at once if the server marks it read-only, else it asks. */
    fun defaultFor(readOnly: Boolean): String = if (readOnly) ALWAYS else ASK
}

/** The user's choice for this tool, or the default when none was made. */
fun McpServer.policyFor(tool: String, readOnly: Boolean): String =
    toolPolicies[tool]?.takeIf { it == ToolPolicy.ALWAYS || it == ToolPolicy.ASK || it == ToolPolicy.BLOCK }
        ?: ToolPolicy.defaultFor(readOnly)
