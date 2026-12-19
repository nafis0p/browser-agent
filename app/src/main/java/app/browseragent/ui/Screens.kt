package app.browseragent.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel
import app.browseragent.data.McpServer
import app.browseragent.data.ModelAlias
import app.browseragent.data.Provider
import app.browseragent.data.Route
import app.browseragent.data.ToolPolicy
import java.util.UUID

@Composable
private fun Field(
    label: String,
    value: String,
    secret: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
    )
}

private data class AliasEdit(val id: String, val name: String, val routes: String)

@Composable
internal fun ProvidersScreen(vm: AgentViewModel) {
    var providers by remember { mutableStateOf(vm.store.providers) }
    var aliasEdits by remember {
        mutableStateOf(
            vm.store.aliases.map { a ->
                AliasEdit(
                    UUID.randomUUID().toString(),
                    a.name,
                    a.routes.joinToString("\n") { r -> r.provider + ": " + r.model },
                )
            },
        )
    }
    var saved by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HelpTitle(
            "Providers",
            "Any OpenAI-compatible API. Keys are stored encrypted on this device. " +
                "Use models that support tool calling.",
        )
        for (p in providers) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Field("Name", p.name) { v ->
                        providers = providers.map { if (it.id == p.id) it.copy(name = v) else it }
                        saved = false
                    }
                    Field("Base URL (e.g. https://api.groq.com/openai/v1)", p.baseUrl) { v ->
                        providers = providers.map { if (it.id == p.id) it.copy(baseUrl = v) else it }
                        saved = false
                    }
                    Field("API key", p.apiKey, secret = true) { v ->
                        providers = providers.map { if (it.id == p.id) it.copy(apiKey = v) else it }
                        saved = false
                    }
                    TextButton(
                        onClick = {
                            providers = providers.filter { it.id != p.id }
                            saved = false
                        },
                    ) {
                        AppIcon("close", size = 18.dp, fallback = "\u2715")
                        Spacer(Modifier.width(6.dp))
                        Text("Delete provider")
                    }
                }
            }
        }
        OutlinedButton(
            onClick = {
                providers = providers + Provider(UUID.randomUUID().toString(), "", "https://")
                saved = false
            },
        ) {
            AppIcon("new_tab", size = 18.dp, fallback = "+")
            Spacer(Modifier.width(6.dp))
            Text("Add provider")
        }

        HorizontalDivider()

        HelpTitle(
            "Models",
            "Each model is tried route by route until one works (429 or errors fall through to the next). " +
                "One route per line, written as  Provider: model-id",
        )
        for (e in aliasEdits) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Field("Model name", e.name) { v ->
                        aliasEdits = aliasEdits.map { if (it.id == e.id) it.copy(name = v) else it }
                        saved = false
                    }
                    OutlinedTextField(
                        value = e.routes,
                        onValueChange = { v ->
                            aliasEdits = aliasEdits.map { if (it.id == e.id) it.copy(routes = v) else it }
                            saved = false
                        },
                        label = { Text("Routes (Provider: model-id)") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        onClick = {
                            aliasEdits = aliasEdits.filter { it.id != e.id }
                            saved = false
                        },
                    ) {
                        AppIcon("close", size = 18.dp, fallback = "\u2715")
                        Spacer(Modifier.width(6.dp))
                        Text("Delete model")
                    }
                }
            }
        }
        OutlinedButton(
            onClick = {
                aliasEdits = aliasEdits + AliasEdit(UUID.randomUUID().toString(), "", "")
                saved = false
            },
        ) {
            AppIcon("new_tab", size = 18.dp, fallback = "+")
            Spacer(Modifier.width(6.dp))
            Text("Add model")
        }

        Button(
            onClick = {
                val cleanProviders = providers.filter { it.name.isNotBlank() && it.baseUrl.isNotBlank() }
                val cleanAliases = aliasEdits.filter { it.name.isNotBlank() }.map { e ->
                    ModelAlias(
                        e.name.trim(),
                        e.routes.lines().mapNotNull { line ->
                            val i = line.indexOf(':')
                            if (i <= 0) {
                                null
                            } else {
                                val r = Route(line.substring(0, i).trim(), line.substring(i + 1).trim())
                                if (r.model.isEmpty()) null else r
                            }
                        },
                    )
                }
                vm.saveSettings(cleanProviders, cleanAliases)
                saved = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            AppIcon("save", size = 18.dp, fallback = "\ud83d\udcbe")
            Spacer(Modifier.width(6.dp))
            Text("Save")
        }
        if (saved) Text("Saved.", color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PolicyChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

private fun policyLabel(policy: String): String = when (policy) {
    ToolPolicy.ALWAYS -> "Always allow"
    ToolPolicy.BLOCK -> "Block"
    else -> "Ask"
}

/** One MCP tool as a compact accordion: tap to see its description and permission choices. */
@Composable
private fun McpToolAccordion(
    name: String,
    description: String,
    policy: String,
    onPolicy: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(
                policyLabel(policy),
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            AppIcon(
                if (open) "chevron-down" else "chevron-right",
                size = 18.dp,
                tint = cs.onSurfaceVariant,
                fallback = if (open) "\u25be" else "\u25b8",
            )
        }
        if (open) {
            Column(
                Modifier.padding(start = 8.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (description.isNotBlank()) {
                    Text(description, style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PolicyChip("Always allow", policy == ToolPolicy.ALWAYS) { onPolicy(ToolPolicy.ALWAYS) }
                    PolicyChip("Ask", policy == ToolPolicy.ASK) { onPolicy(ToolPolicy.ASK) }
                    PolicyChip("Block", policy == ToolPolicy.BLOCK) { onPolicy(ToolPolicy.BLOCK) }
                }
            }
        }
    }
}

@Composable
internal fun McpScreen(vm: AgentViewModel) {
    var servers by remember { mutableStateOf(vm.store.mcpServers) }

    fun persist() {
        vm.store.mcpServers = servers.filter { it.name.isNotBlank() && it.url.isNotBlank() }
    }

    fun setPolicy(serverId: String, tool: String, policy: String) {
        servers = servers.map {
            if (it.id == serverId) it.copy(toolPolicies = it.toolPolicies + (tool to policy)) else it
        }
        persist()
    }

    // Load the tool lists of the enabled servers so their permissions can be edited.
    LaunchedEffect(Unit) {
        if (vm.mcpTools.isEmpty() && vm.store.mcpServers.any { it.enabled }) vm.testMcp()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HelpTitle(
            "MCP servers",
            "Remote servers only (a Streamable HTTP URL). Local stdio servers cannot run on a phone. " +
                "Save and test to load a server's tools; then choose for each tool: Always allow, Ask, or Block.",
        )
        for (s in servers) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Field("Name", s.name) { v ->
                        servers = servers.map { if (it.id == s.id) it.copy(name = v) else it }
                    }
                    Field("Server URL", s.url) { v ->
                        servers = servers.map { if (it.id == s.id) it.copy(url = v) else it }
                    }
                    Field("Header name", s.headerName) { v ->
                        servers = servers.map { if (it.id == s.id) it.copy(headerName = v) else it }
                    }
                    Field("Header value (e.g. Bearer your-token)", s.headerValue, secret = true) { v ->
                        servers = servers.map { if (it.id == s.id) it.copy(headerValue = v) else it }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = s.enabled,
                            onCheckedChange = { c ->
                                servers = servers.map { if (it.id == s.id) it.copy(enabled = c) else it }
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Enabled")
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { servers = servers.filter { it.id != s.id } }) {
                            AppIcon("close", size = 18.dp, fallback = "\u2715")
                            Spacer(Modifier.width(6.dp))
                            Text("Delete")
                        }
                    }

                    val tools = vm.mcpTools[s.id]
                    if (tools != null) {
                        HorizontalDivider()
                        Text("Tools", style = MaterialTheme.typography.titleSmall)
                        if (tools.isEmpty()) {
                            Text("No tools were found.", style = MaterialTheme.typography.bodySmall)
                        }
                        for (t in tools) {
                            val policy = s.toolPolicies[t.name] ?: ToolPolicy.defaultFor(t.readOnly)
                            key(t.name) {
                                McpToolAccordion(
                                    name = t.name,
                                    description = t.description,
                                    policy = policy,
                                ) { value -> setPolicy(s.id, t.name, value) }
                            }
                        }
                    }
                }
            }
        }
        OutlinedButton(
            onClick = {
                servers = servers + McpServer(UUID.randomUUID().toString(), "", "https://")
            },
        ) {
            AppIcon("new_tab", size = 18.dp, fallback = "+")
            Spacer(Modifier.width(6.dp))
            Text("Add server")
        }

        Button(
            onClick = {
                persist()
                vm.testMcp()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            AppIcon("save", size = 18.dp, fallback = "\ud83d\udcbe")
            Spacer(Modifier.width(6.dp))
            Text("Save and test connection")
        }
        if (vm.mcpStatus.isNotBlank()) Text(vm.mcpStatus, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))
    }
}
