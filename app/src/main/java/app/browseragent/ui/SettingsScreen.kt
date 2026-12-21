package app.browseragent.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel
import app.browseragent.agent.DEFAULT_SYSTEM_PROMPT
import app.browseragent.agent.VAULT_KEYS
import app.browseragent.agent.isSecretKey
import java.util.UUID

private data class VRow(val id: String, val key: String, val value: String, val custom: Boolean)

@Composable
private fun SField(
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

@Composable
fun SettingsScreen(vm: AgentViewModel) {
    val cs = MaterialTheme.colorScheme
    var prompt by remember { mutableStateOf(vm.store.systemPrompt ?: DEFAULT_SYSTEM_PROMPT) }
    var promptNote by remember { mutableStateOf("") }

    var rows by remember {
        mutableStateOf(
            run {
                val saved = vm.store.vault
                val fixed = VAULT_KEYS.map { VRow(it, it, saved[it].orEmpty(), false) }
                val extra = saved.filterKeys { it !in VAULT_KEYS }
                    .map { (k, v) -> VRow(UUID.randomUUID().toString(), k, v, true) }
                fixed + extra
            },
        )
    }
    var vaultNote by remember { mutableStateOf("") }

    SettingsPage {
        // ---------------------------------------------------------------- system prompt
        SettingsSection(
            "AI instructions",
            "The system prompt tells the AI how to behave. Tool rules, personal-data placeholders and finished actions are added automatically.",
            "new_chat",
            "\u2728",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = prompt,
                    onValueChange = {
                        prompt = it
                        promptNote = ""
                    },
                    label = { Text("System prompt") },
                    minLines = 8,
                    maxLines = 14,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    Button(
                        onClick = {
                            val p = prompt.trim()
                            vm.store.systemPrompt =
                                if (p.isEmpty() || p == DEFAULT_SYSTEM_PROMPT.trim()) null else prompt
                            promptNote = "Saved."
                        },
                    ) {
                        AppIcon("save", size = 18.dp, fallback = "\ud83d\udcbe")
                        Spacer(Modifier.width(6.dp))
                        Text("Save prompt")
                    }
                    OutlinedButton(
                        onClick = {
                            prompt = DEFAULT_SYSTEM_PROMPT
                            vm.store.systemPrompt = null
                            promptNote = "Reset to the default prompt."
                        },
                    ) {
                        AppIcon("refresh", size = 18.dp, fallback = "\u21bb")
                        Spacer(Modifier.width(6.dp))
                        Text("Reset to default")
                    }
                }
                SettingsNote(promptNote)
            }
        }

        // ---------------------------------------------------------------- personal data
        SettingsSection(
            "Personal data",
            "The AI writes placeholders such as \$email or \$password and the app fills in the real value.",
            "key",
            "\ud83d\udd11",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsHint(
                    "The AI never sees these values. Passwords and card details ask for your approval every time. " +
                        "Stored values are replaced by their placeholder in everything the AI reads. " +
                        "Values are stored encrypted on this device.",
                )
                for (r in rows) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (r.custom) {
                                SField("Placeholder name (letters, digits, _)", r.key) { v ->
                                    rows = rows.map { if (it.id == r.id) it.copy(key = v) else it }
                                    vaultNote = ""
                                }
                            }
                            SField(
                                if (r.custom) "Value" else "\$" + r.key,
                                r.value,
                                secret = isSecretKey(r.key),
                                done = true,
                            ) { v ->
                                rows = rows.map { if (it.id == r.id) it.copy(value = v) else it }
                                vaultNote = ""
                            }
                            if (r.custom) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(
                                        onClick = {
                                            rows = rows.filter { it.id != r.id }
                                            vaultNote = ""
                                        },
                                    ) {
                                        AppIcon("delete_bin", size = 16.dp, fallback = "\ud83d\uddd1")
                                        Spacer(Modifier.width(4.dp))
                                        Text("Delete")
                                    }
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        rows = rows + VRow(UUID.randomUUID().toString(), "", "", true)
                        vaultNote = ""
                    },
                ) {
                    AppIcon("new_tab", size = 18.dp, fallback = "+")
                    Spacer(Modifier.width(6.dp))
                    Text("Add custom placeholder")
                }
                Button(
                    onClick = {
                        val map = LinkedHashMap<String, String>()
                        for (r in rows) {
                            val k = r.key.trim().lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_')
                            if (k.isNotEmpty() && r.value.isNotEmpty()) map[k] = r.value
                        }
                        vm.store.vault = map
                        vaultNote = "Saved " + map.size + " value(s)."
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppIcon("save", size = 18.dp, fallback = "\ud83d\udcbe")
                    Spacer(Modifier.width(6.dp))
                    Text("Save personal data")
                }
                OutlinedButton(
                    onClick = {
                        rows = rows.map { it.copy(value = "") }
                        vm.store.vault = emptyMap()
                        vaultNote = "All personal data cleared."
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppIcon("delete_bin", size = 18.dp, fallback = "\ud83d\uddd1")
                    Spacer(Modifier.width(6.dp))
                    Text("Clear all personal data")
                }
                SettingsNote(vaultNote)
            }
        }
    }
}
