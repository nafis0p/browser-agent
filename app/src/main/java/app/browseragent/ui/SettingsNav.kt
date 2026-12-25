package app.browseragent.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel
import app.browseragent.data.ACCENTS
import app.browseragent.data.AppPrefs

private enum class SPage {
    HUB, APPEARANCE, HOME, SEARCH, TABS, PERMISSIONS, BPRIVACY, BACKUP,
    AI, PROVIDERS, FRAMEWORK, PROMPT, MCP, PRIVACY, ABOUT,
}

/** Where Settings opens when it is entered from the welcome guide or a shortcut. */
internal enum class SettingsStart {
    HOME, APPEARANCE, PROVIDERS, AI,
}

/** Where Back goes: AI sub-pages return to "AI settings", the rest to the main list. */
private fun parentOf(p: SPage): SPage = when (p) {
    SPage.HUB -> SPage.HUB
    SPage.APPEARANCE, SPage.HOME, SPage.SEARCH, SPage.TABS, SPage.PERMISSIONS, SPage.BPRIVACY, SPage.BACKUP, SPage.AI, SPage.ABOUT -> SPage.HUB
    else -> SPage.AI
}

private data class PageHeader(
    val title: String,
    val subtitle: String,
    val icon: String,
    val fallback: String,
)

private fun headerOf(p: SPage): PageHeader = when (p) {
    SPage.HUB -> PageHeader("Settings", "Personalise Browser Agent", "setting", "\u2699\ufe0f")
    SPage.APPEARANCE -> PageHeader("Appearance", "Theme, colour, background and text", "pallet", "\ud83c\udfa8")
    SPage.HOME -> PageHeader("Home & start page", "Homepage, greeting, sections and shortcuts", "home", "\u2302")
    SPage.SEARCH -> PageHeader("Search", "Engines, suggestions and your own engines", "search", "\ud83d\udd0d")
    SPage.TABS -> PageHeader("Tabs & gestures", "Toolbar, gestures, tab sleep and media", "tabs", "\u25a2")
    SPage.PERMISSIONS -> PageHeader("Permissions", "Sites and Android app permissions", "pin", "\u270b")
    SPage.BPRIVACY -> PageHeader("Privacy & security", "Cookies, connections, private tabs and data", "sheild", "\ud83d\udee1\ufe0f")
    SPage.BACKUP -> PageHeader("Backup & restore", "One encrypted file for your data", "save", "\ud83d\udcbe")
    SPage.AI -> PageHeader("AI settings", "Models, agent, tools and privacy", "sparkles", "\u2726")
    SPage.PROVIDERS -> PageHeader("Providers & models", "API keys and fallback routes", "key", "\ud83d\udd11")
    SPage.FRAMEWORK -> PageHeader("Agent framework", "Single agent or a team of three", "extension", "\ud83e\udde9")
    SPage.PROMPT -> PageHeader("Instructions & data", "System prompt and personal placeholders", "new_chat", "\u2728")
    SPage.MCP -> PageHeader("MCP servers", "Extra tools for the AI", "open_in_app", "\u2197")
    SPage.PRIVACY -> PageHeader("Behaviour & privacy", "What the AI may do and learn", "sheild", "\ud83d\udee1\ufe0f")
    SPage.ABOUT -> PageHeader("About", "Version, updates and help", "info", "\u2139\ufe0f")
}

private data class HubEntry(
    val page: SPage,
    val title: String,
    val subtitle: String,
    val icon: String,
    val fallback: String,
)

private data class HubSection(val title: String, val entries: List<HubEntry>)

private val MAIN_SECTIONS = listOf(
    HubSection(
        "Browser",
        listOf(
            HubEntry(
                SPage.APPEARANCE,
                "Appearance",
                "Theme, accent colour, pure black mode, start-page background and text size",
                "pallet",
                "\ud83c\udfa8",
            ),
            HubEntry(
                SPage.HOME,
                "Home & start page",
                "Homepage, greeting, recent pages, AI card, columns and shortcuts",
                "home",
                "\u2302",
            ),
            HubEntry(
                SPage.SEARCH,
                "Search",
                "Search engine, suggestions while typing and your own search engines",
                "search",
                "\ud83d\udd0d",
            ),
            HubEntry(
                SPage.TABS,
                "Tabs & gestures",
                "Tab bar, toolbar buttons, pull to refresh, swipe tabs, sleep and background media",
                "tabs",
                "\u25a2",
            ),
            HubEntry(
                SPage.PERMISSIONS,
                "Permissions",
                "Location, camera, microphone and notifications: the sites you answered, and Android's own permissions",
                "pin",
                "\u270b",
            ),
            HubEntry(
                SPage.BPRIVACY,
                "Privacy & security",
                "Fingerprinting, cookies, secure connections, other apps, private tab lock and clearing data",
                "sheild",
                "\ud83d\udee1\ufe0f",
            ),
        ),
    ),
    HubSection(
        "AI",
        listOf(
            HubEntry(
                SPage.AI,
                "AI settings",
                "Providers, agent framework, instructions, tools, behaviour and privacy",
                "setting",
                "\u2699\ufe0f",
            ),
        ),
    ),
    HubSection(
        "Data",
        listOf(
            HubEntry(
                SPage.BACKUP,
                "Backup & restore",
                "Save providers, keys, settings, bookmarks and passwords in one encrypted file",
                "save",
                "\ud83d\udcbe",
            ),
        ),
    ),
    HubSection(
        "About",
        listOf(
            HubEntry(
                SPage.ABOUT,
                "About",
                "Version, update check, help with AI setup and free resources",
                "info",
                "\u2139\ufe0f",
            ),
        ),
    ),
)

private val AI_SECTIONS = listOf(
    HubSection(
        "Configuration",
        listOf(
            HubEntry(
                SPage.PROVIDERS,
                "Providers & models",
                "API keys and the fallback routes between providers",
                "key",
                "\ud83d\udd11",
            ),
            HubEntry(
                SPage.FRAMEWORK,
                "Agent framework",
                "One agent, or a team: planner + executor + checker, each with its own model and instructions",
                "extension",
                "\ud83e\udde9",
            ),
            HubEntry(
                SPage.PROMPT,
                "Instructions & personal data",
                "System prompt, and the placeholders for email, password, phone, card...",
                "new_chat",
                "\u2728",
            ),
            HubEntry(
                SPage.MCP,
                "MCP servers",
                "Extra tools for the AI",
                "open_in_app",
                "\u2197",
            ),
        ),
    ),
    HubSection(
        "Safety & data",
        listOf(
            HubEntry(
                SPage.PRIVACY,
                "Behaviour & privacy",
                "Turn the AI on or off, choose whether it works in private tabs, where the AI chat opens, where the video Ask AI button stays, and whether it is told what you do by hand",
                "sheild",
                "\ud83d\udee1\ufe0f",
            ),
        ),
    ),
)

/**
 * All settings pages live here.
 * Settings
 *   Appearance / Home & start page / Search / Tabs & gestures / Permissions /
 *   Privacy & security
 *   AI settings
 *     Providers and models / Agent framework / Instructions and personal data / MCP servers /
 *     Behaviour and privacy
 *   Backup and restore
 *   About
 */
@Composable
fun SettingsNav(
    vm: AgentViewModel,
    prefs: AppPrefs,
    onOpenUrl: (String) -> Unit,
    onExit: () -> Unit,
    start: SettingsStart = SettingsStart.HOME,
) {
    var page by remember(start) {
        mutableStateOf(
            when (start) {
                SettingsStart.APPEARANCE -> SPage.APPEARANCE
                SettingsStart.PROVIDERS -> SPage.PROVIDERS
                SettingsStart.AI -> SPage.AI
                SettingsStart.HOME -> SPage.HUB
            },
        )
    }
    BackHandler(enabled = page != SPage.HUB) { page = parentOf(page) }
    val head = headerOf(page)

    SettingsBackdrop {
        Column(Modifier.fillMaxSize()) {
            SettingsHeader(head.title, head.subtitle, head.icon, head.fallback) {
                if (page == SPage.HUB) onExit() else page = parentOf(page)
            }
            Box(Modifier.weight(1f)) {
                when (page) {
                    SPage.HUB -> MainHub(vm, prefs) { page = it }
                    SPage.APPEARANCE -> AppearanceSettings(vm, prefs)
                    SPage.HOME -> HomeSettings(vm, prefs)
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
                    SPage.ABOUT -> AboutSettings(onOpenUrl)
                }
            }
        }
    }
}

@Composable
private fun MainHub(vm: AgentViewModel, prefs: AppPrefs, go: (SPage) -> Unit) {
    SettingsPage {
        SettingsHero(vm, prefs) { go(SPage.APPEARANCE) }
        HubList(MAIN_SECTIONS, go)
    }
}

@Composable
private fun AiHub(go: (SPage) -> Unit) {
    SettingsPage {
        HubList(AI_SECTIONS, go)
    }
}

/** A quick summary card at the top of the settings hub; tapping it opens Appearance. */
@Composable
private fun SettingsHero(vm: AgentViewModel, prefs: AppPrefs, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val accentColor = accentColorOf(vm.accent, prefs)
    val themeName = when (vm.themeMode) {
        "light" -> "Light"
        "dark" -> if (prefs.amoledBlack) "Pure black" else "Dark"
        else -> if (prefs.amoledBlack) "System · pure black" else "System"
    }
    val accentName = if (vm.accent == "custom") {
        "Custom accent"
    } else {
        (ACCENTS.firstOrNull { it.key == vm.accent }?.name ?: "Orange") + " accent"
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        cs.primaryContainer.copy(alpha = 0.9f),
                        cs.surfaceContainerHigh,
                        cs.surfaceContainer,
                    ),
                ),
            )
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cs.surface.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.35f)),
            ) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    AppIcon("pallet", size = 26.dp, tint = cs.primary, fallback = "\ud83c\udfa8")
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Make it yours",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.size(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(10.dp).clip(CircleShape).background(accentColor),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        themeName + " theme  \u00b7  " + accentName,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.size(2.dp))
                Text(
                    "Tap to change theme, colour, background and text",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            AppIcon("chevron-right", size = 20.dp, tint = cs.onSurfaceVariant, fallback = "\u203a")
        }
    }
}

@Composable
private fun HubList(sections: List<HubSection>, go: (SPage) -> Unit) {
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val shown = if (q.isEmpty()) {
        sections
    } else {
        sections.map { section ->
            section.copy(
                entries = section.entries.filter { entry ->
                    entry.title.lowercase().contains(q) ||
                        entry.subtitle.lowercase().contains(q) ||
                        section.title.lowercase().contains(q)
                },
            )
        }.filter { it.entries.isNotEmpty() }
    }

    SettingsSearchField(query) { query = it }

    if (shown.isEmpty()) {
        EmptyState(
            icon = "search",
            title = "No settings found",
            message = "Try another word, such as theme, privacy, tabs or AI.",
        )
        return
    }

    for (section in shown) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                section.title.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 6.dp, top = 2.dp),
            )
            SettingsCard {
                section.entries.forEachIndexed { index, entry ->
                    if (index > 0) SettingsDivider()
                    SettingsRow(
                        title = entry.title,
                        subtitle = entry.subtitle,
                        icon = entry.icon,
                        fallback = entry.fallback,
                        showChevron = true,
                    ) { go(entry.page) }
                }
            }
        }
    }
}
