package app.browseragent.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
    done: Boolean = false,
    onChange: (String) -> Unit,
) {
    val kb = if (done) formDone() else formNext()
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = kb.options,
        keyboardActions = kb.actions,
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
    val cs = MaterialTheme.colorScheme

    SettingsPage {
        SettingsSection(
            "Providers",
            "Any OpenAI-compatible API. Keys are stored encrypted on this device; use models that support tool calling.",
            "key",
            "\ud83d\udd11",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (p in providers) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Field("Name", p.name) { v ->
                                providers = providers.map { if (it.id == p.id) it.copy(name = v) else it }
                                saved = false
                            }
                            Field("Base URL (e.g. https://api.groq.com/openai/v1)", p.baseUrl) { v ->
                                providers = providers.map { if (it.id == p.id) it.copy(baseUrl = v) else it }
                                saved = false
                            }
                            Field("API key", p.apiKey, secret = true, done = true) { v ->
                                providers = providers.map { if (it.id == p.id) it.copy(apiKey = v) else it }
                                saved = false
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(
                                    onClick = {
                                        providers = providers.filter { it.id != p.id }
                                        saved = false
                                    },
                                ) {
                                    AppIcon("delete_bin", size = 16.dp, fallback = "\ud83d\uddd1")
                                    Spacer(Modifier.width(4.dp))
                                    Text("Delete provider")
                                }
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
            }
        }

        SettingsSection(
            "Models",
            "Each model is tried route by route until one works (429 or errors fall through to the next).",
            "extension",
            "\ud83e\udde9",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsHint("One route per line, written as  Provider: model-id")
                for (e in aliasEdits) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(
                                    onClick = {
                                        aliasEdits = aliasEdits.filter { it.id != e.id }
                                        saved = false
                                    },
                                ) {
                                    AppIcon("delete_bin", size = 16.dp, fallback = "\ud83d\uddd1")
                                    Spacer(Modifier.width(4.dp))
                                    Text("Delete model")
                                }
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
                SettingsNote(if (saved) "Saved." else "")
            }
        }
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
    val cs = MaterialTheme.colorScheme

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

    SettingsPage {
        SettingsSection(
            "MCP servers",
            "Remote Streamable HTTP servers only. Save and test to load a server's tools; then choose Always allow, Ask or Block for each tool.",
            "open_in_app",
            "\u2197",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsHint(
                    "Local stdio servers cannot run on a phone. The tool permissions apply to the AI when it asks to run them.",
                )
                for (s in servers) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Field("Name", s.name) { v ->
                                servers = servers.map { if (it.id == s.id) it.copy(name = v) else it }
                            }
                            Field("Server URL", s.url) { v ->
                                servers = servers.map { if (it.id == s.id) it.copy(url = v) else it }
                            }
                            Field("Header name", s.headerName) { v ->
                                servers = servers.map { if (it.id == s.id) it.copy(headerName = v) else it }
                            }
                            Field("Header value (e.g. Bearer your-token)", s.headerValue, secret = true, done = true) { v ->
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
                                    AppIcon("delete_bin", size = 16.dp, fallback = "\ud83d\uddd1")
                                    Spacer(Modifier.width(4.dp))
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
                if (vm.mcpStatus.isNotBlank()) {
                    Text(vm.mcpStatus, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}
