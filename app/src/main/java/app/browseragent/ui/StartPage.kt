package app.browseragent.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel
import app.browseragent.browser.BrowserController
import app.browseragent.data.Shortcut
import java.util.Calendar

private fun greeting(): String {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return if (h < 12) "Good morning" else if (h < 18) "Good afternoon" else "Good evening"
}

@Composable
internal fun StartPage(
    vm: AgentViewModel,
    browser: BrowserController,
    showAi: Boolean,
    onAskAi: () -> Unit,
    onSetupAi: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val prefs = vm.prefs
    val recent = vm.history.entries.distinctBy { it.url }.take(5)
    val bg = rememberHomeBackground(prefs)
    val onBg = if (!bg.custom) cs.onSurface else if (bg.dark) Color.White else Color(0xFF15171A)
    val onBgMuted = if (!bg.custom) cs.onSurfaceVariant else onBg.copy(alpha = 0.78f)
    val columns = prefs.startColumns.coerceIn(2, 4)
    val greetingName = prefs.startGreetingName.trim()

    val bgImage = bg.image
    Box(Modifier.fillMaxSize().background(bg.brush ?: SolidColor(cs.background))) {
        if (bgImage != null) {
            Image(
                bitmap = bgImage,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
            // A light scrim keeps the text readable on any photo.
            Box(
                Modifier.matchParentSize().background(
                    if (bg.dark) Color.Black.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.38f),
                ),
            )
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(if (prefs.startGreeting) 24.dp else 12.dp))
            if (prefs.startGreeting) {
                Text(
                    if (greetingName.isEmpty()) greeting() else greeting() + ", " + greetingName,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = onBg,
                )
                Spacer(Modifier.height(20.dp))
            }

            for (row in vm.shortcuts.chunked(columns)) {
                Row(Modifier.fillMaxWidth()) {
                    for (s in row) {
                        ShortcutTile(s, onBg, Modifier.weight(1f)) { browser.load(s.url) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(20.dp))

            if (showAi && prefs.startAiCard) {
                val aiReady = vm.aiConfigured
                Card(
                    Modifier.fillMaxWidth().clickable(onClick = if (aiReady) onAskAi else onSetupAi),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(cs.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon(
                                if (aiReady) "sparkles" else "key",
                                size = 22.dp,
                                tint = cs.onPrimary,
                                fallback = if (aiReady) "AI" else "\ud83d\udd11",
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (aiReady) "Ask AI to browse for you" else "Set up the AI (optional)",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                if (aiReady) {
                                    "Search, read pages and fill forms. You stay in control."
                                } else {
                                    "No provider is set up yet. Add your own provider and API key to use the AI."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (prefs.startRecent && recent.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                Text(
                    "Recently visited",
                    style = MaterialTheme.typography.titleSmall,
                    color = onBg,
                    modifier = Modifier.fillMaxWidth(),
                )
                for (h in recent) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { browser.load(h.url) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Favicon(h.url, h.title, 26.dp, Modifier.padding(end = 10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                h.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Medium,
                                color = onBg,
                            )
                            Text(
                                hostOf(h.url),
                                style = MaterialTheme.typography.bodySmall,
                                color = onBgMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        AppIcon("chevron-right", size = 16.dp, tint = onBgMuted, fallback = "\u203a")
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ShortcutTile(s: Shortcut, textColor: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Favicon(s.url, s.title, 52.dp)
        Spacer(Modifier.height(6.dp))
        Text(
            s.title,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
