package app.browseragent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.browseragent.data.ACCENTS
import app.browseragent.data.AppPrefs

/** The colour of the chosen accent, including the user's own custom colour. */
internal fun accentColorOf(key: String, prefs: AppPrefs): Color =
    if (key == "custom") {
        Color(prefs.customAccentColor)
    } else {
        Color((ACCENTS.firstOrNull { it.key == key } ?: ACCENTS[0]).argb)
    }

/** A soft themed backdrop shared by every settings page. */
@Composable
internal fun SettingsBackdrop(content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(cs.background, cs.surfaceContainer.copy(alpha = 0.7f), cs.background),
                ),
            ),
    ) {
        content()
    }
}

/** The top bar of every settings page: round back button, title, hint and a themed icon. */
@Composable
internal fun SettingsHeader(
    title: String,
    subtitle: String,
    icon: String,
    fallback: String,
    onBack: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = cs.surfaceContainer,
            border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.5f)),
        ) {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon("arrow-back", size = 20.dp, fallback = "\u2190", contentDescription = "Back")
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = cs.primaryContainer.copy(alpha = 0.7f),
        ) {
            Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                AppIcon(icon, size = 22.dp, tint = cs.onPrimaryContainer, fallback = fallback)
            }
        }
    }
}

/** A scrollable settings page with consistent spacing. */
@Composable
internal fun SettingsPage(
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

/** A rounded, lightly outlined card used for settings content. */
@Composable
internal fun SettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.42f)),
        tonalElevation = 1.dp,
    ) {
        Column(content = content)
    }
}

/** A small rounded icon badge used in headings and rows. */
@Composable
internal fun SettingsIconBadge(
    icon: String,
    fallback: String = "",
    size: Dp = 40.dp,
    iconSize: Dp = 21.dp,
    tint: Color = MaterialTheme.colorScheme.primary,
    background: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(13.dp)).background(background),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, size = iconSize, tint = tint, fallback = fallback)
    }
}

/** A titled section: icon, heading, optional hint and a card with the controls. */
@Composable
internal fun SettingsSection(
    title: String,
    subtitle: String = "",
    icon: String = "",
    fallback: String = "",
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon.isNotEmpty()) {
                SettingsIconBadge(icon, fallback, size = 32.dp, iconSize = 17.dp)
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        SettingsCard(content = content)
    }
}

/** A tappable list row with an icon badge, title, hint and a chevron. */
@Composable
internal fun SettingsRow(
    title: String,
    subtitle: String = "",
    icon: String = "",
    fallback: String = "",
    showChevron: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val action = onClick
    val clickableModifier = if (action != null) Modifier.clickable { action() } else Modifier
    Row(
        Modifier
            .fillMaxWidth()
            .then(clickableModifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon.isNotEmpty()) {
            SettingsIconBadge(icon, fallback)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showChevron) {
            Spacer(Modifier.width(8.dp))
            AppIcon("chevron-right", size = 18.dp, tint = cs.onSurfaceVariant, fallback = "\u203a")
        }
    }
}

/** A thin inset divider between rows of a settings card. */
@Composable
internal fun SettingsDivider() {
    HorizontalDivider(
        Modifier.padding(horizontal = 14.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
    )
}

/** A setting that is switched on or off, with the explanation visible underneath. */
@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    icon: String = "",
    fallback: String = "",
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon.isNotEmpty()) {
            SettingsIconBadge(icon, fallback)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** One choice of a radio group, with a title and an optional explanation. */
@Composable
internal fun SettingsChoiceRow(
    title: String,
    subtitle: String = "",
    selected: Boolean,
    onClick: () -> Unit,
    icon: String = "",
    fallback: String = "",
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        if (icon.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            SettingsIconBadge(icon, fallback, size = 34.dp, iconSize = 18.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A compact selectable chip with an optional icon. */
@Composable
internal fun SettingsChip(
    selected: Boolean,
    label: String,
    icon: String = "",
    fallback: String = "",
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon.isNotEmpty()) {
                    AppIcon(icon, size = 16.dp, fallback = fallback)
                    Spacer(Modifier.width(6.dp))
                }
                Text(label)
            }
        },
    )
}

/** A horizontally scrolling row of selectable chips. */
@Composable
internal fun SettingsChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

/** A small coloured note confirming an action or showing an error. */
@Composable
internal fun SettingsNote(message: String, isError: Boolean = false) {
    if (message.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isError) cs.errorContainer.copy(alpha = 0.75f) else cs.primaryContainer.copy(alpha = 0.65f),
    ) {
        Text(
            message,
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            color = if (isError) cs.onErrorContainer else cs.onPrimaryContainer,
        )
    }
}

/** A short hint inside a card, with a small info icon. */
@Composable
internal fun SettingsHint(text: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        AppIcon("info", size = 16.dp, tint = cs.primary, fallback = "i")
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    }
}

/** The search box at the top of the settings hub. */
@Composable
internal fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text("Search settings") },
        leadingIcon = { AppIcon("search", size = 20.dp, fallback = "\ud83d\udd0d") },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    AppIcon("close", size = 18.dp, fallback = "\u2715", contentDescription = "Clear search")
                }
            }
        } else {
            null
        },
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    )
}
