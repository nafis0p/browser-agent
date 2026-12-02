package app.browseragent.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import app.browseragent.agent.AgentViewModel
import app.browseragent.browser.BrowserController

/**
 * Every dialog that can appear on top of any screen. The screens call only this, so a new dialog
 * is added here and nowhere else.
 */
@Composable
internal fun GlobalDialogs(vm: AgentViewModel, browser: BrowserController) {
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
}
