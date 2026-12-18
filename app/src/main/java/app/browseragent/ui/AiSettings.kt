package app.browseragent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (sub.isNotEmpty()) InfoButton(sub, alignToEnd = true)
            Spacer(Modifier.width(8.dp))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

/** Master switches for the AI and for what it may learn about what the user does. */
@Composable
fun AiPrivacyScreen(vm: AgentViewModel) {
    val p = vm.prefs
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HelpTitle(
            "Behaviour & privacy",
            "You can pause a running agent with the Pause button in the AI panel, and switch activity " +
                "sharing from its \u22ee menu.",
        )
        SwitchRow(
            "AI assistant",
            "Off: the AI chat stops working and nothing is sent to any AI provider. The browser works as usual.",
            p.agentEnabled,
        ) { p.chooseAgentEnabled(it) }
        SwitchRow(
            "AI in private tabs",
            "On: the AI chat and Ask AI on videos work in private tabs, but their chats are not saved to the AI chat history. " +
                "Off: private tabs have no AI button or Ask AI button on videos.",
            p.aiInPrivate,
        ) { p.chooseAiInPrivate(it) }
        SwitchRow(
            "Share my activity with the AI",
            "On: the AI is told what you do by hand (taps, edited fields, pages you open) so it never repeats " +
                "your steps. Off: it only sees the page it works on, not a log of your actions. Typed values in " +
                "fields for personal data are never shared in either case.",
            p.shareActivity,
        ) { p.chooseShareActivity(it) }
    }
}
