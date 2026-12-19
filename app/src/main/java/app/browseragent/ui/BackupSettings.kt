package app.browseragent.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel
import app.browseragent.data.Backup
import app.browseragent.data.BackupException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Backup and restore: one encrypted file with the AI providers and their keys, the models, MCP
 * servers, personal data, settings, bookmarks and (if wished) saved passwords. Use it before
 * uninstalling the app, for example when a test build is replaced by a release signed with another
 * key (Android does not allow that without uninstalling, which deletes the data).
 */
@Composable
internal fun BackupSettings(vm: AgentViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme

    var exportPass by remember { mutableStateOf("") }
    var exportPass2 by remember { mutableStateOf("") }
    var withPasswords by remember { mutableStateOf(true) }
    var restorePass by remember { mutableStateOf("") }
    var showExportPass by remember { mutableStateOf(false) }
    var showRestorePass by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var noteIsError by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<ByteArray?>(null) }

    // Where the backup file is saved (the user picks the place and the name).
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val bytes = pending
        pending = null
        if (uri == null || bytes == null) {
            busy = false
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("no output") }.isSuccess
            }
            busy = false
            noteIsError = !ok
            note = if (ok) {
                "The backup was saved. Keep the file and the passphrase safe: you need both to restore it."
            } else {
                "The file could not be saved."
            }
        }
    }

    // The backup file to restore from.
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        note = ""
        scope.launch {
            try {
                val summary = withContext(Dispatchers.Default) {
                    val bytes = withContext(Dispatchers.IO) {
                        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw BackupException("The file could not be read.")
                    }
                    Backup.restore(ctx, vm.store, bytes, restorePass)
                }
                noteIsError = false
                note = "Restored: " + summary.providers + " providers, " + summary.models + " models, " +
                    summary.mcpServers + " MCP servers, " + summary.bookmarks + " new bookmarks, " +
                    summary.passwords + " passwords.\n\nClose the app completely (swipe it away from the recent apps) and open it again to see everything."
                restorePass = ""
            } catch (e: BackupException) {
                noteIsError = true
                note = e.message ?: "The backup could not be restored."
            } catch (e: Exception) {
                noteIsError = true
                note = "The backup could not be restored: " + (e.message ?: e.javaClass.simpleName)
            }
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HelpTitle(
            "Back up",
            "Saves your AI providers and keys, models, MCP servers, personal data, instructions, browser settings and bookmarks in one file. " +
                "The file is encrypted with a passphrase that you choose now: without it nobody can open the file, not even you.",
        )
        OutlinedTextField(
            value = exportPass,
            onValueChange = { exportPass = it },
            singleLine = true,
            label = { Text("Passphrase (at least 8 characters)") },
            visualTransformation = if (showExportPass) VisualTransformation.None else PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = exportPass2,
            onValueChange = { exportPass2 = it },
            singleLine = true,
            label = { Text("Passphrase again") },
            visualTransformation = if (showExportPass) VisualTransformation.None else PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { showExportPass = !showExportPass }) {
            AppIcon(if (showExportPass) "eye-slashed" else "eye", size = 18.dp, fallback = "\u25c9")
            Spacer(Modifier.width(6.dp))
            Text(if (showExportPass) "Hide passphrase" else "Show passphrase")
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Include saved passwords",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
            )
            InfoButton(
                "The logins of the password manager are put in the file too (encrypted like the rest).",
                alignToEnd = true,
            )
            Switch(checked = withPasswords, onCheckedChange = { withPasswords = it })
        }
        Button(
            enabled = !busy,
            onClick = {
                when {
                    exportPass.length < 8 -> {
                        noteIsError = true
                        note = "The passphrase needs at least 8 characters."
                    }
                    exportPass != exportPass2 -> {
                        noteIsError = true
                        note = "The two passphrases are not the same."
                    }
                    else -> {
                        busy = true
                        note = ""
                        scope.launch {
                            try {
                                val bytes = withContext(Dispatchers.Default) {
                                    Backup.create(ctx, vm.store, withPasswords, exportPass)
                                }
                                pending = bytes
                                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                                saveFile.launch("browser-agent-backup-" + stamp + ".bab")
                            } catch (e: Exception) {
                                busy = false
                                noteIsError = true
                                note = "The backup could not be made: " + (e.message ?: e.javaClass.simpleName)
                            }
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            AppIcon(if (busy) "refresh" else "save", size = 18.dp, fallback = "\ud83d\udcbe")
            Spacer(Modifier.width(6.dp))
            Text(if (busy) "Please wait\u2026" else "Save a backup file")
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        HelpTitle(
            "Restore",
            "Choose a backup file and type its passphrase. The AI data and the settings are replaced by the ones in the file; bookmarks and passwords are added to what you already have.",
        )
        OutlinedTextField(
            value = restorePass,
            onValueChange = { restorePass = it },
            singleLine = true,
            label = { Text("Passphrase of the file") },
            visualTransformation = if (showRestorePass) VisualTransformation.None else PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { showRestorePass = !showRestorePass }) {
            AppIcon(if (showRestorePass) "eye-slashed" else "eye", size = 18.dp, fallback = "\u25c9")
            Spacer(Modifier.width(6.dp))
            Text(if (showRestorePass) "Hide passphrase" else "Show passphrase")
        }
        OutlinedButton(
            enabled = !busy && restorePass.isNotEmpty(),
            onClick = { confirmRestore = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            AppIcon("refresh", size = 18.dp, fallback = "\u21bb")
            Spacer(Modifier.width(6.dp))
            Text("Restore from a backup file")
        }

        if (note.isNotEmpty()) {
            Text(note, color = if (noteIsError) cs.error else cs.primary)
        }

        Spacer(Modifier.height(24.dp))
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("Restore from a backup?") },
            text = {
                Text("Your AI providers, keys, models, personal data and settings are replaced by the ones in the file. Bookmarks and passwords are added.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRestore = false
                        try {
                            openFile.launch(arrayOf("*/*"))
                        } catch (e: Exception) {
                            Toast.makeText(ctx, "No app to pick a file", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    AppIcon("open_in_app", size = 18.dp, fallback = "\ud83d\udcc1")
                    Spacer(Modifier.width(6.dp))
                    Text("Choose the file")
                }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Cancel") } },
        )
    }
}
