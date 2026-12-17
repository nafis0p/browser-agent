package app.browseragent.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.browseragent.browser.BrowserController
import app.browseragent.browser.SitePermissions

/** Whether the site panel (the shield in the address bar) is open. */
object SiteInfoState {
    var open by mutableStateOf(false)
}

@Composable
internal fun PermissionRow(label: String, value: String, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((v, name) in listOf("" to "Ask", "allow" to "Allow", "block" to "Block")) {
                FilterChip(selected = value == v, onClick = { onPick(v) }, label = { Text(name) })
            }
        }
    }
}

/**
 * What the shield in the address bar opens: whether the connection is encrypted, what the site may
 * use (location, camera, microphone, notifications), and a button that removes the cookies and
 * stored data of the site.
 */
@Composable
internal fun SiteInfoDialog(browser: BrowserController) {
    if (!SiteInfoState.open) return
    val ctx = LocalContext.current
    val tab = browser.current
    val url = tab.url
    val site = SitePermissions.siteOf(url)
    val perms = remember { SitePermissions.get(ctx) }
    var confirmClear by remember { mutableStateOf(false) }

    fun close() {
        SiteInfoState.open = false
    }

    // Firefox keeps its own memory of answers; it is cleared so the choice made here counts.
    fun choose(kind: String, value: String) {
        perms.set(site, kind, value)
        browser.extensions.siteData.forgetFirefoxPermissions(site)
    }

    AlertDialog(
        onDismissRequest = { close() },
        title = { Text(site.ifBlank { "This page" }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    when {
                        url.startsWith("https") -> "The connection to this site is encrypted (https)."
                        url.startsWith("http") -> "Not secure: this connection is not encrypted. Do not enter passwords or card numbers here."
                        else -> "This page does not come from the internet (for example a saved page)."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (tab.isPrivate) {
                    Text(
                        "This is a private tab: its cookies and data are deleted when the private tabs are closed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (site.isNotBlank()) {
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Permissions for this site",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        InfoButton(
                            "Every site you answered is listed in Settings > Permissions.",
                            alignToEnd = true,
                        )
                    }
                    PermissionRow("Location", perms.get(site, "location")) { choose("location", it) }
                    PermissionRow("Camera", perms.get(site, "camera")) { choose("camera", it) }
                    PermissionRow("Microphone", perms.get(site, "microphone")) { choose("microphone", it) }
                    PermissionRow("Notifications", perms.get(site, "notifications")) { choose("notifications", it) }
                    TextButton(
                        onClick = {
                            perms.reset(site)
                            browser.extensions.siteData.forgetFirefoxPermissions(site)
                            Toast.makeText(ctx, "Permissions reset", Toast.LENGTH_SHORT).show()
                        },
                    ) { Text("Reset all permissions") }
                    HorizontalDivider()
                    OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Clear cookies and site data")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { close() }) { Text("Close") } },
    )

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear data of " + site + "?") },
            text = {
                Text(
                    "The cookies, stored data and cached files of this site are removed. You will be logged out of it. Saved passwords stay.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        browser.extensions.siteData.clearCookiesAndData(site) { ok ->
                            Toast.makeText(
                                ctx,
                                if (ok) "Cookies and site data cleared" else "Could not clear the data",
                                Toast.LENGTH_SHORT,
                            ).show()
                            if (ok) browser.reload()
                        }
                        close()
                    },
                ) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}
