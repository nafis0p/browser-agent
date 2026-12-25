package app.browseragent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
    onNewPrivateTab: () -> Unit = {},
    onOpenTabs: () -> Unit = {},
    onOpenBookmarks: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val prefs = vm.prefs
    val recent = vm.history.entries.distinctBy { it.url }.take(5)
    val bg = rememberHomeBackground(prefs)
    val onBg = if (!bg.custom) cs.onSurface else if (bg.dark) Color.White else Color(0xFF15171A)
    val onBgMuted = if (!bg.custom) cs.onSurfaceVariant else onBg.copy(alpha = 0.78f)
    val columns = prefs.startColumns.coerceIn(2, 4)
    val greetingName = prefs.startGreetingName.trim()

    // Tonal cards keep their contrast on the default backdrop and on any custom colour or photo.
    val cardColor = when {
        !bg.custom -> cs.surfaceContainer.copy(alpha = 0.86f)
        bg.dark -> Color(0xFF1B1B20).copy(alpha = 0.76f)
        else -> Color.White.copy(alpha = 0.82f)
    }
    val cardBorder = if (!bg.custom) cs.outlineVariant.copy(alpha = 0.45f) else onBg.copy(alpha = 0.16f)
    val cardText = if (!bg.custom) cs.onSurface else onBg
    val cardMuted = if (!bg.custom) cs.onSurfaceVariant else onBg.copy(alpha = 0.72f)
    val brandEnd = lerp(cs.primary, Color(0xFFE13B71), 0.55f)
    val brandBrush = Brush.linearGradient(listOf(cs.primary, brandEnd))
    val defaultBackdrop = Brush.verticalGradient(
        listOf(
            cs.primaryContainer.copy(alpha = 0.42f),
            cs.background,
            cs.background,
        ),
    )
    val bgImage = bg.image

    Box(Modifier.fillMaxSize().background(bg.brush ?: defaultBackdrop)) {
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
        } else if (!bg.custom) {
            // A soft glow gives the default start page depth without competing with its cards.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 70.dp, y = (-105).dp)
                    .size(240.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(cs.primary.copy(alpha = 0.18f), Color.Transparent),
                        ),
                    ),
            )
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-90).dp, y = 80.dp)
                    .size(230.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(cs.primary.copy(alpha = 0.10f), Color.Transparent),
                        ),
                    ),
            )
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        ) {
            Spacer(Modifier.height(16.dp))

            // Brand row: the app mark on the left, a calm one-line promise on the right.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardColor,
                    border = BorderStroke(1.dp, cardBorder),
                ) {
                    Row(
                        Modifier.padding(start = 8.dp, end = 11.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(26.dp).clip(RoundedCornerShape(9.dp)).background(brandBrush),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon("globe", size = 16.dp, tint = Color.White, fallback = "\u25c9")
                        }
                        Spacer(Modifier.width(7.dp))
                        Text(
                            "Browser Agent",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = cardText,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "LOCAL-FIRST",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = onBgMuted,
                )
            }

            if (prefs.startGreeting) {
                Spacer(Modifier.height(24.dp))
                Text(
                    if (greetingName.isEmpty()) greeting() else greeting() + ",",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = onBgMuted,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (greetingName.isEmpty()) "Ready when you are." else greetingName,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = onBg,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Browse, search, or hand the busywork to AI.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = onBgMuted,
                )
            }

            Spacer(Modifier.height(16.dp))

            // A compact dock for the places people reach for most often between pages.
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickPill(
                    label = "Private",
                    icon = "incognito",
                    fallback = "\ud83d\udd76\ufe0f",
                    cardColor = cardColor,
                    cardBorder = cardBorder,
                    textColor = cardText,
                    accent = cs.primary,
                    onClick = onNewPrivateTab,
                )
                QuickPill(
                    label = "Tabs",
                    icon = "tabs",
                    fallback = "\u25a2",
                    cardColor = cardColor,
                    cardBorder = cardBorder,
                    textColor = cardText,
                    accent = cs.primary,
                    onClick = onOpenTabs,
                )
                QuickPill(
                    label = "Bookmarks",
                    icon = "bookmark",
                    fallback = "\u2605",
                    cardColor = cardColor,
                    cardBorder = cardBorder,
                    textColor = cardText,
                    accent = cs.primary,
                    onClick = onOpenBookmarks,
                )
            }

            if (vm.shortcuts.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                SectionLabel("Shortcuts", onBg, cs.primary)
                Spacer(Modifier.height(10.dp))
                for (row in vm.shortcuts.chunked(columns)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (s in row) {
                            ShortcutTile(
                                s = s,
                                cardColor = cardColor,
                                cardBorder = cardBorder,
                                textColor = cardText,
                                modifier = Modifier.weight(1f),
                            ) { browser.load(s.url) }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (showAi && prefs.startAiCard) {
                Spacer(Modifier.height(16.dp))
                val aiReady = vm.aiConfigured
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = if (aiReady) onAskAi else onSetupAi),
                ) {
                    Column(
                        Modifier
                            .clip(RoundedCornerShape(28.dp))
                            .background(brandBrush)
                            .padding(18.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(44.dp).clip(RoundedCornerShape(15.dp))
                                    .background(Color.White.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon(
                                    if (aiReady) "sparkles" else "key",
                                    size = 23.dp,
                                    tint = Color.White,
                                    fallback = if (aiReady) "\u2726" else "\ud83d\udd11",
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (aiReady) "Your AI browser sidekick" else "Bring your own AI",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    if (aiReady) {
                                        "Search, read pages and fill forms while you stay in control."
                                    } else {
                                        "Add a provider and API key to unlock the assistant. The browser works fully without it."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.88f),
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.18f),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (aiReady) "Open assistant" else "Set up AI",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                                Spacer(Modifier.width(5.dp))
                                AppIcon(
                                    "arrow-forward",
                                    size = 16.dp,
                                    tint = Color.White,
                                    fallback = "\u2192",
                                )
                            }
                        }
                    }
                }
            }

            if (prefs.startRecent && recent.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                SectionLabel("Jump back in", onBg, cs.primary)
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = cardColor,
                    border = BorderStroke(1.dp, cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        for ((index, h) in recent.withIndex()) {
                            if (index > 0) {
                                HorizontalDivider(
                                    Modifier.padding(horizontal = 14.dp),
                                    color = cardBorder,
                                )
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { browser.load(h.url) }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Favicon(h.url, h.title, 34.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        h.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = cardText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(1.dp))
                                    Text(
                                        hostOf(h.url),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cardMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    Modifier.size(28.dp).clip(CircleShape)
                                        .background(cs.primary.copy(alpha = 0.13f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AppIcon(
                                        "chevron-right",
                                        size = 15.dp,
                                        tint = cs.primary,
                                        fallback = "\u203a",
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun SectionLabel(text: String, color: Color, accent: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(4.dp).height(15.dp).clip(RoundedCornerShape(2.dp)).background(accent),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.ExtraBold,
            color = color,
        )
    }
}

@Composable
private fun QuickPill(
    label: String,
    icon: String,
    fallback: String,
    cardColor: Color,
    cardBorder: Color,
    textColor: Color,
    accent: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = cardColor,
        border = BorderStroke(1.dp, cardBorder),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(start = 7.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(icon, size = 16.dp, tint = accent, fallback = fallback)
            }
            Spacer(Modifier.width(7.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ShortcutTile(
    s: Shortcut,
    cardColor: Color,
    cardBorder: Color,
    textColor: Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cardColor,
        border = BorderStroke(1.dp, cardBorder),
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 11.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Favicon(s.url, s.title, 42.dp)
            Spacer(Modifier.height(7.dp))
            Text(
                s.title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
