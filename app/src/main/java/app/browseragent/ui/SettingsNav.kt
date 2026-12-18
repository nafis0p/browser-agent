package app.browseragent.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel
import app.browseragent.data.AppPrefs

private enum class SPage {
    HUB, APPEARANCE, HOME, SEARCH, TABS, PERMISSIONS, BPRIVACY, BACKUP,
    AI, PROVIDERS, FRAMEWORK, PROMPT, MCP, PRIVACY,
}

/** Where Back goes: AI sub-pages return to "AI settings", the rest to the main list. */
private fun parentOf(p: SPage): SPage = when (p) {
    SPage.HUB -> SPage.HUB
    SPage.APPEARANCE, SPage.HOME, SPage.SEARCH, SPage.TABS, SPage.PERMISSIONS, SPage.BPRIVACY, SPage.BACKUP, SPage.AI -> SPage.HUB
    else -> SPage.AI
}

/**
 * All settings pages live here.
 * Settings
 *   Appearance / Home page and shortcuts / Search / Tabs (gestures, sleep) / Permissions /
 *   Privacy and security
 *   AI settings
 *     Providers and models / Agent framework / Instructions and personal data / MCP servers /
 *     Behaviour and privacy
 *   Backup and restore
 */
@Composable
fun SettingsNav(vm: AgentViewModel, prefs: AppPrefs, onExit: () -> Unit) {
    var page by remember { mutableStateOf(SPage.HUB) }
    BackHandler(enabled = page != SPage.HUB) { page = parentOf(page) }

    val title = when (page) {
        SPage.HUB -> "Settings"
        SPage.APPEARANCE -> "Appearance"
        SPage.HOME -> "Home page & shortcuts"
        SPage.SEARCH -> "Search"
        SPage.TABS -> "Tabs & gestures"
        SPage.PERMISSIONS -> "Permissions"
        SPage.BPRIVACY -> "Privacy & security"
        SPage.BACKUP -> "Backup & restore"
        SPage.AI -> "AI settings"
        SPage.PROVIDERS -> "Providers & models"
        SPage.FRAMEWORK -> "Agent framework"
        SPage.PROMPT -> "Instructions & data"
        SPage.MCP -> "MCP servers"
        SPage.PRIVACY -> "Behaviour & privacy"
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { if (page == SPage.HUB) onExit() else page = parentOf(page) }) {
                AppIcon("arrow-back", size = 22.dp, fallback = "\u2190", contentDescription = "Back")
            }
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        HorizontalDivider()
        Box(Modifier.weight(1f)) {
            when (page) {
                SPage.HUB -> MainHub { page = it }
                SPage.APPEARANCE -> AppearanceSettings(vm, prefs)
                SPage.HOME -> HomeSettings(vm)
                SPage.SEARCH -> SearchSettings(vm, prefs)
                SPage.TABS -> TabSettings(prefs)
                SPage.PERMISSIONS -> PermissionsSettings(prefs)
                SPage.BPRIVACY -> BrowserPrivacySettings(vm, prefs)
                SPage.BACKUP -> BackupSettings(vm)
                SPage.AI -> AiHub { page = it }
                SPage.PROVIDERS -> ProvidersScreen(vm)
                SPage.FRAMEWORK -> TeamSettingsScreen(vm)
                SPage.PROMPT -> SettingsScreen(vm)
                SPage.MCP -> McpScreen(vm)
                SPage.PRIVACY -> AiPrivacyScreen(vm)
            }
        }
    }
}

@Composable
private fun MainHub(go: (SPage) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Browser", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        HubRow(
            "Appearance",
            "Theme, accent colour, start-page background and the size of the text",
            "pallet",
            "\ud83c\udfa8",
        ) { go(SPage.APPEARANCE) }
        HubRow(
            "Home page & shortcuts",
            "The page that opens at the start and the shortcuts on the start page",
            "home",
            "\u2302",
        ) { go(SPage.HOME) }
        HubRow(
            "Search",
            "Search engine, suggestions while typing, your own search engines",
            "search",
            "\ud83d\udd0d",
        ) { go(SPage.SEARCH) }
        HubRow(
            "Tabs & gestures",
            "Pull to refresh, hide the toolbar, slide to switch tabs, tab sleep, background media",
            "tabs",
            "\u25a2",
        ) { go(SPage.TABS) }
        HubRow(
            "Permissions",
            "Location, camera, microphone and notifications: the sites you answered, and Android's own permissions",
            "pin",
            "\u270b",
        ) { go(SPage.PERMISSIONS) }
        HubRow(
            "Privacy & security",
            "Fingerprinting, cookies, secure connections, other apps, private tabs, clearing data",
            "sheild",
            "\ud83d\udee1\ufe0f",
        ) { go(SPage.BPRIVACY) }

        Text(
            "AI",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        HubRow(
            "AI settings",
            "Providers, agent framework, instructions, tools, behaviour and privacy",
            "setting",
            "\u2699\ufe0f",
        ) { go(SPage.AI) }

        Text(
            "Data",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        HubRow(
            "Backup & restore",
            "Save your AI providers, keys, models, settings, bookmarks and passwords in one encrypted file, and restore them",
            "save",
            "\ud83d\udcbe",
        ) { go(SPage.BACKUP) }
    }
}

@Composable
private fun AiHub(go: (SPage) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HubRow(
            "Providers & models",
            "API keys and the fallback routes between providers",
            "key",
            "\ud83d\udd11",
        ) { go(SPage.PROVIDERS) }
        HubRow(
            "Agent framework",
            "One agent, or a team: planner + executor + checker, each with its own model and instructions",
            "extension",
            "\ud83e\udde9",
        ) { go(SPage.FRAMEWORK) }
        HubRow(
            "Instructions & personal data",
            "System prompt, and the placeholders for email, password, phone, card...",
            "new_chat",
            "\u2728",
        ) { go(SPage.PROMPT) }
        HubRow(
            "MCP servers",
            "Extra tools for the AI",
            "open_in_app",
            "\u2197",
        ) { go(SPage.MCP) }
        HubRow(
            "Behaviour & privacy",
            "Turn the AI on or off, choose whether it works in private tabs, and whether it is told what you do by hand",
            "sheild",
            "\ud83d\udee1\ufe0f",
        ) { go(SPage.PRIVACY) }
        HubRow(
            "Backup & restore",
            "Save providers, keys and models in an encrypted file, or restore them",
            "save",
            "\ud83d\udcbe",
        ) { go(SPage.BACKUP) }
    }
}

@Composable
private fun HubRow(title: String, sub: String, icon: String, fallback: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icon, size = 24.dp, tint = MaterialTheme.colorScheme.primary, fallback = fallback)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppIcon(
                "chevron-right",
                size = 18.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                fallback = "\u203a",
            )
        }
    }
}
