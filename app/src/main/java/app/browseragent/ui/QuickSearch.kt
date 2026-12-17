package app.browseragent.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel
import app.browseragent.data.SEARCH_ENGINES
import java.net.URLEncoder

/** The address of a search with this engine (template has %s where the text goes). */
internal fun searchUrl(template: String, text: String): String =
    template.replace("%s", URLEncoder.encode(text, "UTF-8"))

/**
 * Quick search: while an address is typed, one tap on an engine searches the typed text with that
 * engine, once. The default engine (marked) is not changed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OneOffEngines(vm: AgentViewModel, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(
            "Search this time with",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (e in SEARCH_ENGINES) {
                FilterChip(
                    selected = vm.searchEngine == e.key,
                    onClick = { onPick(e.template) },
                    label = { Text(e.name) },
                    leadingIcon = { Favicon(e.template, e.name, 20.dp) },
                )
            }
            for (c in vm.prefs.customEngines) {
                FilterChip(
                    selected = vm.searchEngine == "custom" && vm.store.customSearchUrl == c.template,
                    onClick = { onPick(c.template) },
                    label = { Text(c.name) },
                    leadingIcon = { Favicon(c.template, c.name, 20.dp) },
                )
            }
        }
    }
}
