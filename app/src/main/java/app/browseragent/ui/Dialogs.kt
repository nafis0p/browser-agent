package app.browseragent.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel
import app.browseragent.browser.AppLinkHub
import app.browseragent.browser.BrowserController
import app.browseragent.browser.LoginHub

/**
 * Every dialog that can appear on top of any screen. The screens call only this, so a new dialog
 * is added here and nowhere else.
 */
@Composable
internal fun GlobalDialogs(vm: AgentViewModel, browser: BrowserController) {
    val ctx = LocalContext.current
    SideEffect {
        LoginHub.attach(ctx)
        AppLinkHub.attach(ctx)
        browser.extensions.enableWebNotifications(ctx)
    }

    // The AI asks for approval before a sensitive action.
    val ask = vm.pendingConfirm
    if (ask != null) {
        AlertDialog(
            onDismissRequest = { vm.answerConfirm(false) },
            title = { Text("Confirm action") },
            text = { Text(ask) },
            confirmButton = { TextButton(onClick = { vm.answerConfirm(true) }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { vm.answerConfirm(false) }) { Text("Deny") } },
        )
    }

    // Long press on a link or an image.
    ContextMenuDialog(browser)

    // An extension is about to be installed: the user decides.
    ExtensionPromptDialog(browser)

    // A file is downloading and the user chooses its name and place.
    DownloadAskDialog(browser)

    // Questions from pages: alert, confirm, dropdown lists, file picker, permissions.
    BrowserPromptHost(browser)

    // The lock in the address bar: site permissions and clearing the data of the site.
    SiteInfoDialog(browser)

    // A link that belongs to another app: open it there?
    OpenInAppDialog()

    // After a login: keep the password?
    SavePasswordDialog()

    // A page with a login form that has saved logins.
    FillOfferBar(browser)
}

@Composable
private fun OpenInAppDialog() {
    val r = AppLinkHub.request ?: return
    AlertDialog(
        onDismissRequest = { AppLinkHub.answer(false) },
        title = { Text(if (r.label.isNotBlank()) "Open in " + r.label + "?" else "Open in another app?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (r.web) shortUrl(r.url).take(120) else "This link wants to open an app on your phone.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "You can turn this question off under Settings > Privacy & security.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { AppLinkHub.answer(true) }) { Text("Open") } },
        dismissButton = { TextButton(onClick = { AppLinkHub.answer(false) }) { Text(if (r.web) "Stay here" else "Cancel") } },
    )
}

@Composable
private fun SavePasswordDialog() {
    val sp = LoginHub.savePrompt ?: return
    AlertDialog(
        onDismissRequest = { LoginHub.declineSave(false) },
        title = { Text(if (sp.update) "Update the saved password?" else "Save this password?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(hostOf(sp.origin), style = MaterialTheme.typography.titleSmall)
                Text("User: " + sp.user.ifBlank { "(none)" })
                Text("Password: \u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022")
                Text(
                    "It is kept encrypted on this phone. You can see it later under Passwords in the menu.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { LoginHub.acceptSave() }) { Text(if (sp.update) "Update" else "Save") } },
        dismissButton = {
            Row {
                TextButton(onClick = { LoginHub.declineSave(false) }) { Text("Not now") }
                TextButton(onClick = { LoginHub.declineSave(true) }) { Text("Never") }
            }
        },
    )
}

/** A small bar at the bottom: fill the saved login of this site (only the shown tab gets it). */
@Composable
private fun FillOfferBar(browser: BrowserController) {
    val offer = LoginHub.fillOffer ?: return
    if (offer.tab !== browser.current) return
    var menu by remember(offer) { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 8.dp,
            shadowElevation = 8.dp,
        ) {
            Row(
                Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("\ud83d\udd11", Modifier.padding(end = 10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Fill your saved login?", style = MaterialTheme.typography.labelSmall)
                    Text(
                        if (offer.logins.size == 1) {
                            offer.logins[0].username.ifBlank { hostOf(offer.origin) }
                        } else {
                            offer.logins.size.toString() + " logins saved"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (offer.logins.size == 1) {
                    TextButton(onClick = { LoginHub.fill(offer.tab, offer.logins[0]) }) { Text("Fill") }
                } else {
                    Box {
                        TextButton(onClick = { menu = true }) { Text("Choose") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            for (l in offer.logins) {
                                MenuRow(l.username.ifBlank { hostOf(l.origin) }) {
                                    menu = false
                                    LoginHub.fill(offer.tab, l)
                                }
                            }
                        }
                    }
                }
                TextButton(onClick = { LoginHub.dismissOffer() }) { Text("\u2715") }
            }
        }
    }
}
