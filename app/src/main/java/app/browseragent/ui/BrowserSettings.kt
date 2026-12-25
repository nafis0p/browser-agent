package app.browseragent.ui

import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.browseragent.agent.AgentViewModel
import app.browseragent.browser.SitePermissions
import app.browseragent.data.ACCENTS
import app.browseragent.data.AppPrefs
import app.browseragent.data.CustomEngine
import app.browseragent.data.SEARCH_ENGINES
import app.browseragent.data.Shortcut
import java.util.UUID
import kotlin.math.roundToInt

private data class SRow(val id: String, val title: String, val url: String)

/**
 * Turns the address of a search results page into a search template (with %s).
 * Example: https://example.com/search?q=test  becomes  https://example.com/search?q=%s
 * Returns null when the search word cannot be found.
 */
internal fun toSearchTemplate(raw: String): String? {
    val url = raw.trim()
    if (!url.startsWith("http")) return null
    if (url.contains("%s")) return url

    val q = url.substringAfter('?', "").substringBefore('#')
    if (q.isNotEmpty()) {
        val base = url.substringBefore('?')
        val parts = q.split('&')
        val known = listOf(
            "q", "query", "search", "s", "k", "text", "term", "keyword", "keywords",
            "wd", "p", "searchterm", "search_query", "field-keywords",
        )
        // 1) a well-known search parameter
        for ((i, p) in parts.withIndex()) {
            if (p.contains('=') && p.substringBefore('=').lowercase() in known) {
                val np = parts.toMutableList()
                np[i] = p.substringBefore('=') + "=%s"
                return base + "?" + np.joinToString("&")
            }
        }
        // 2) the parameter whose value is the word 'test'
        for ((i, p) in parts.withIndex()) {
            if (p.contains('=') && p.substringAfter('=').equals("test", ignoreCase = true)) {
                val np = parts.toMutableList()
                np[i] = p.substringBefore('=') + "=%s"
                return base + "?" + np.joinToString("&")
            }
        }
    }
    // 3) the word 'test' somewhere in the path, e.g. https://example.com/search/test
    val idx = url.lowercase().lastIndexOf("test")
    if (idx > url.indexOf("://") + 3) {
        return url.substring(0, idx) + "%s" + url.substring(idx + 4)
    }
    return null
}

/** A likely suggestions address for a few well-known sites, so the user does not have to find it. */
internal fun guessSuggestUrl(raw: String): String? {
    val host = hostOf(raw.trim()).lowercase()
    return when {
        host.endsWith("youtube.com") ->
            "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=%s"
        host.endsWith("wikipedia.org") ->
            "https://" + host + "/w/api.php?action=opensearch&search=%s&limit=8&namespace=0&format=json"
        host.startsWith("amazon.") || host.contains(".amazon.") ->
            "https://completion.amazon.com/search/complete?q=%s&search-alias=aps&mkt=1"
        else -> null
    }
}

// ==================================================================== Appearance

/** A small visual mock-up of the start page with the chosen theme, accent, background and layout. */
@Composable
private fun AppearancePreview(vm: AgentViewModel, prefs: AppPrefs) {
    val cs = MaterialTheme.colorScheme
    val bg = rememberHomeBackground(prefs)
    val onBg = if (!bg.custom) cs.onSurface else if (bg.dark) Color.White else Color(0xFF15171A)
    val accent = accentColorOf(vm.accent, prefs)
    val name = prefs.startGreetingName.trim()
    val greetingText = if (name.isEmpty()) "Good morning" else "Good morning, $name"
    val columns = prefs.startColumns.coerceIn(2, 4)

    Box(
        Modifier
            .fillMaxWidth()
            .height(214.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg.brush ?: SolidColor(cs.background)),
    ) {
        val img = bg.image
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = cs.surfaceContainerHighest.copy(alpha = 0.9f),
                    modifier = Modifier.weight(1f).height(26.dp),
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon("sheild", size = 12.dp, tint = cs.onSurfaceVariant, fallback = "\ud83d\udee1")
                        Spacer(Modifier.width(4.dp))
                        Text("Search or type URL", fontSize = 10.sp, color = cs.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(accent),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon("sparkles", size = 14.dp, tint = Color.White, fallback = "\u2726")
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(cs.surfaceContainerHighest.copy(alpha = 0.9f)),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon("tabs", size = 14.dp, tint = cs.onSurfaceVariant, fallback = "\u25a2")
                }
            }
            Spacer(Modifier.height(12.dp))
            if (prefs.startGreeting) {
                Text(
                    greetingText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = onBg,
                )
                Spacer(Modifier.height(10.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(columns) { i ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape)
                                .background(cs.surfaceContainerHighest.copy(alpha = 0.85f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon("globe", size = 16.dp, tint = accent, fallback = "\ud83c\udf10")
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier.width(34.dp).height(4.dp).clip(CircleShape)
                                .background(onBg.copy(alpha = if (i == 0) 0.55f else 0.35f)),
                        )
                    }
                }
            }
            if (prefs.startRecent) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Recently visited",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = onBg,
                )
                Spacer(Modifier.height(4.dp))
                repeat(2) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(12.dp).clip(CircleShape)
                                .background(cs.surfaceContainerHighest.copy(alpha = 0.85f)),
                        )
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier.width(130.dp).height(6.dp).clip(CircleShape)
                                .background(onBg.copy(alpha = 0.26f)),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun ThemeOption(
    label: String,
    selected: Boolean,
    split: Boolean,
    dark: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = if (selected) cs.primaryContainer.copy(alpha = 0.55f) else cs.surfaceContainerHigh,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) cs.primary else cs.outlineVariant.copy(alpha = 0.5f),
        ),
        modifier = modifier.clip(shape).clickable(onClick = onClick),
    ) {
        Column(
            Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            split -> Color(0xFFF6F2FA)
                            dark -> Color(0xFF151518)
                            else -> Color(0xFFFBF9FE)
                        },
                    ),
            ) {
                if (split) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.5f)
                            .align(Alignment.CenterEnd)
                            .background(Color(0xFF19191D)),
                    )
                }
                Column(
                    Modifier.align(Alignment.Center).padding(horizontal = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(accent),
                    )
                    Box(
                        Modifier.fillMaxWidth(0.68f).height(4.dp).clip(CircleShape)
                            .background(if (dark || split) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.25f)),
                    )
                    Box(
                        Modifier.fillMaxWidth(0.42f).height(4.dp).clip(CircleShape)
                            .background(if (dark || split) Color.White.copy(alpha = 0.30f) else Color.Black.copy(alpha = 0.15f)),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) cs.primary else cs.onSurface,
            )
        }
    }
}

@Composable
private fun ColorChannelSlider(
    label: String,
    value: Float,
    color: Color,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(10.dp).clip(CircleShape).background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, Modifier.width(44.dp), style = MaterialTheme.typography.labelMedium)
        Slider(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.weight(1f),
        )
        Text(
            ((value * 255f).roundToInt().coerceIn(0, 255)).toString(),
            Modifier.width(34.dp),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** Theme, accent colour, start-page background and the size of the text of web pages. */
@Composable
internal fun AppearanceSettings(vm: AgentViewModel, prefs: AppPrefs) {
    val cs = MaterialTheme.colorScheme
    var size by remember { mutableStateOf(prefs.textSize.toFloat()) }
    val ctx = LocalContext.current
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            prefs.chooseHomeBgImage(uri.toString())
        }
    }
    val accent = accentColorOf(vm.accent, prefs)
    val custom = prefs.customAccentColor
    val selectedAccentName = if (vm.accent == "custom") {
        "Custom"
    } else {
        ACCENTS.firstOrNull { it.key == vm.accent }?.name ?: "Orange"
    }

    fun setCustom(argb: Int) {
        prefs.chooseCustomAccent(argb)
        if (vm.accent != "custom") vm.chooseAccent("custom")
    }

    SettingsPage {
        SettingsSection(
            "Live preview",
            "See your theme, accent, start-page background and layout together.",
            "eye",
            "\ud83d\udc41",
        ) {
            Column(Modifier.padding(12.dp)) {
                AppearancePreview(vm, prefs)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(10.dp).clip(CircleShape).background(accent),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        selectedAccentName + " accent  \u00b7  " +
                            if (vm.themeMode == "system") "Follows the system theme" else vm.themeMode.replaceFirstChar { it.uppercase() } + " theme",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        SettingsSection("Theme", "Choose light, dark, or follow the phone.", "pallet", "\ud83c\udfa8") {
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ThemeOption(
                    "System",
                    vm.themeMode == "system",
                    split = true,
                    dark = false,
                    accent = accent,
                    modifier = Modifier.weight(1f),
                ) { vm.chooseTheme("system") }
                ThemeOption(
                    "Light",
                    vm.themeMode == "light",
                    split = false,
                    dark = false,
                    accent = accent,
                    modifier = Modifier.weight(1f),
                ) { vm.chooseTheme("light") }
                ThemeOption(
                    "Dark",
                    vm.themeMode == "dark",
                    split = false,
                    dark = true,
                    accent = accent,
                    modifier = Modifier.weight(1f),
                ) { vm.chooseTheme("dark") }
            }
            SettingsDivider()
            SettingsSwitchRow(
                title = "Pure black in dark mode",
                subtitle = "Uses true black backgrounds for dark mode. Great for OLED screens and saves power.",
                checked = prefs.amoledBlack,
                onChange = { prefs.chooseAmoledBlack(it) },
                icon = "eye-slashed",
                fallback = "\u25d0",
            )
        }

        SettingsSection(
            "Accent colour",
            "Used for buttons, switches, links and highlights throughout the app.",
            "pallet",
            "\ud83c\udfa8",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(accent))
                    Spacer(Modifier.width(8.dp))
                    Text(selectedAccentName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (row in ACCENTS.chunked(6)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            for (a in row) {
                                val selected = vm.accent == a.key
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(a.argb))
                                        .border(
                                            if (selected) 3.dp else 1.dp,
                                            if (selected) cs.onSurface else cs.outlineVariant,
                                            CircleShape,
                                        )
                                        .clickable { vm.chooseAccent(a.key) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Text("\u2713", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
                SettingsDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(custom))
                            .border(
                                if (vm.accent == "custom") 3.dp else 1.dp,
                                if (vm.accent == "custom") cs.onSurface else cs.outlineVariant,
                                CircleShape,
                            ),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Custom colour", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            "#" + Integer.toHexString(custom and 0xFFFFFF).uppercase().padStart(6, '0'),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    if (vm.accent != "custom") {
                        TextButton(onClick = { vm.chooseAccent("custom") }) {
                            AppIcon("pallet", size = 16.dp, fallback = "\ud83c\udfa8")
                            Spacer(Modifier.width(4.dp))
                            Text("Use")
                        }
                    } else {
                        Text("In use", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                    }
                }
                ColorChannelSlider(
                    "Red",
                    ((custom shr 16) and 0xFF) / 255f,
                    Color(0xFFE53935),
                ) { v ->
                    val r = (v * 255f).roundToInt().coerceIn(0, 255)
                    val g = (custom shr 8) and 0xFF
                    val b = custom and 0xFF
                    setCustom((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
                }
                ColorChannelSlider(
                    "Green",
                    ((custom shr 8) and 0xFF) / 255f,
                    Color(0xFF43A047),
                ) { v ->
                    val r = (custom shr 16) and 0xFF
                    val g = (v * 255f).roundToInt().coerceIn(0, 255)
                    val b = custom and 0xFF
                    setCustom((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
                }
                ColorChannelSlider(
                    "Blue",
                    (custom and 0xFF) / 255f,
                    Color(0xFF1E88E5),
                ) { v ->
                    val r = (custom shr 16) and 0xFF
                    val g = (custom shr 8) and 0xFF
                    val b = (v * 255f).roundToInt().coerceIn(0, 255)
                    setCustom((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
                }
            }
        }

        SettingsSection(
            "Text size",
            "Makes the text of every web page bigger or smaller. Page zoom in the menu works for one site only.",
            "zoom",
            "\ud83d\udd0d",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        size.roundToInt().toString() + "%",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            size = 100f
                            prefs.chooseTextSize(100)
                        },
                    ) {
                        AppIcon("refresh", size = 17.dp, fallback = "\u21bb")
                        Spacer(Modifier.width(4.dp))
                        Text("Back to 100%")
                    }
                }
                Slider(
                    value = size,
                    onValueChange = { size = (it / 5f).roundToInt() * 5f },
                    onValueChangeFinished = { prefs.chooseTextSize(size.roundToInt()) },
                    valueRange = 50f..200f,
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "The quick brown fox jumps over the lazy dog.",
                        Modifier.padding(12.dp),
                        fontSize = (15f * size / 100f).sp,
                        color = cs.onSurface,
                    )
                }
            }
        }

        SettingsSection(
            "Start page background",
            "What the start page shows behind the greeting and shortcuts. Private tabs keep their dark start page.",
            "home",
            "\u2302",
        ) {
            Column {
                SettingsChipRow {
                    for ((key, label, icon, fallback) in listOf(
                        listOf("default", "Default", "home", "\u2302"),
                        listOf("color", "Colour", "pallet", "\ud83c\udfa8"),
                        listOf("gradient", "Gradient", "sparkles", "\u2728"),
                        listOf("radial", "Radial", "eye", "\ud83d\udc41"),
                        listOf("image", "Image", "open_in_app", "\ud83d\uddbc"),
                    )) {
                        SettingsChip(prefs.homeBgKind == key, label, icon, fallback) {
                            prefs.chooseHomeBgKind(key)
                        }
                    }
                }
                when (prefs.homeBgKind) {
                    "color" -> Column(
                        Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (row in HOME_COLOR_PRESETS.chunked(8)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                for (argb in row) {
                                    val selected = prefs.homeBgColor == argb
                                    Box(
                                        Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .border(
                                                if (selected) 3.dp else 1.dp,
                                                if (selected) cs.onSurface else cs.outlineVariant,
                                                CircleShape,
                                            )
                                            .clickable { prefs.chooseHomeBgColor(argb) },
                                    )
                                }
                            }
                        }
                    }
                    "gradient", "radial" -> {
                        val radial = prefs.homeBgKind == "radial"
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            for ((first, second) in HOME_GRADIENT_PRESETS) {
                                val selected = prefs.homeBgColor == first && prefs.homeBgColor2 == second
                                val brush = if (radial) {
                                    Brush.radialGradient(listOf(Color(first), Color(second)))
                                } else {
                                    Brush.linearGradient(listOf(Color(first), Color(second)))
                                }
                                val shape = RoundedCornerShape(12.dp)
                                Box(
                                    Modifier
                                        .size(width = 72.dp, height = 44.dp)
                                        .clip(shape)
                                        .background(brush)
                                        .border(
                                            if (selected) 3.dp else 1.dp,
                                            if (selected) cs.onSurface else cs.outlineVariant,
                                            shape,
                                        )
                                        .clickable { prefs.chooseHomeBgGradient(first, second, radial) },
                                )
                            }
                        }
                    }
                    "image" -> Column(
                        Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = { runCatching { imagePicker.launch(arrayOf("image/*")) } },
                            ) {
                                AppIcon("open_in_app", size = 18.dp, fallback = "\ud83d\uddbc")
                                Spacer(Modifier.width(6.dp))
                                Text(if (prefs.homeBgImage.isEmpty()) "Choose image" else "Change image")
                            }
                            if (prefs.homeBgImage.isNotEmpty()) {
                                TextButton(onClick = { prefs.chooseHomeBgImage("") }) {
                                    AppIcon("delete_bin", size = 18.dp, fallback = "\ud83d\uddd1")
                                    Spacer(Modifier.width(6.dp))
                                    Text("Remove")
                                }
                            }
                        }
                        Text(
                            if (prefs.homeBgImage.isEmpty()) {
                                "Pick a photo stored on your phone. The app only reads it to show the start page; it stays on the device."
                            } else {
                                "Photo selected. It stays on your phone and is only read to show the start page."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// ==================================================================== Home page

/** The homepage, the start-page sections and shortcuts. */
@Composable
internal fun HomeSettings(vm: AgentViewModel, prefs: AppPrefs) {
    val cs = MaterialTheme.colorScheme
    var homepage by remember { mutableStateOf(vm.store.homepage) }
    var rows by remember {
        mutableStateOf(vm.shortcuts.map { SRow(UUID.randomUUID().toString(), it.title, it.url) })
    }
    var homeNote by remember { mutableStateOf("") }
    var shortcutsNote by remember { mutableStateOf("") }

    SettingsPage {
        SettingsSection(
            "Homepage",
            "The page that opens when you start the app and have no open tabs. Leave it empty to show the built-in start page.",
            "home",
            "\u2302",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val homeKb = formDone()
                OutlinedTextField(
                    value = homepage,
                    onValueChange = { homepage = it },
                    singleLine = true,
                    label = { Text("Homepage address") },
                    placeholder = { Text("https://example.com") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = homeKb.options,
                    keyboardActions = homeKb.actions,
                )
                Button(
                    onClick = {
                        vm.store.homepage = homepage.trim()
                        homeNote = "Homepage saved."
                    },
                ) {
                    AppIcon("save", size = 18.dp, fallback = "\ud83d\udcbe")
                    Spacer(Modifier.width(6.dp))
                    Text("Save homepage")
                }
                SettingsNote(homeNote)
            }
        }

        SettingsSection(
            "Start page",
            "Choose what appears on the built-in start page.",
            "pallet",
            "\ud83c\udfa8",
        ) {
            SettingsSwitchRow(
                title = "Greeting",
                subtitle = "Show a time-of-day greeting at the top of the start page.",
                checked = prefs.startGreeting,
                onChange = { prefs.chooseStartGreeting(it) },
                icon = "chat_history",
                fallback = "\ud83d\udc4b",
            )
            if (prefs.startGreeting) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) {
                    val nameKb = formDone()
                    OutlinedTextField(
                        value = prefs.startGreetingName,
                        onValueChange = { prefs.chooseStartGreetingName(it) },
                        singleLine = true,
                        label = { Text("Your name (optional)") },
                        placeholder = { Text("e.g. Alex") },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = nameKb.options,
                        keyboardActions = nameKb.actions,
                    )
                }
            }
            SettingsDivider()
            SettingsSwitchRow(
                title = "Recently visited",
                subtitle = "Show your latest pages under the shortcuts for one-tap access.",
                checked = prefs.startRecent,
                onChange = { prefs.chooseStartRecent(it) },
                icon = "history",
                fallback = "\ud83d\udd52",
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "AI card",
                subtitle = "Show the Ask AI card on the start page when the AI assistant is turned on.",
                checked = prefs.startAiCard,
                onChange = { prefs.chooseStartAiCard(it) },
                icon = "sparkles",
                fallback = "\u2726",
            )
            SettingsDivider()
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Shortcut columns", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "How many shortcut tiles fit in each row.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (n in 2..4) {
                        SettingsChip(prefs.startColumns == n, n.toString() + " columns", "tabs", "\u25a6") {
                            prefs.chooseStartColumns(n)
                        }
                    }
                }
            }
        }

        SettingsSection(
            "Start-page shortcuts",
            "You can also pin the open page from the menu in the browser.",
            "star",
            "\u2b50",
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((index, r) in rows.withIndex()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerHigh,
                        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SettingsIconBadge("star_filled", "\u2b50", size = 28.dp, iconSize = 15.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Shortcut " + (index + 1),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { rows = rows.filter { it.id != r.id } }) {
                                    AppIcon("delete_bin", size = 16.dp, fallback = "\ud83d\uddd1")
                                    Spacer(Modifier.width(4.dp))
                                    Text("Remove")
                                }
                            }
                            val titleKb = formNext()
                            OutlinedTextField(
                                value = r.title,
                                onValueChange = { v ->
                                    rows = rows.map { if (it.id == r.id) it.copy(title = v) else it }
                                },
                                label = { Text("Name") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = titleKb.options,
                                keyboardActions = titleKb.actions,
                            )
                            val urlKb = formDone()
                            OutlinedTextField(
                                value = r.url,
                                onValueChange = { v ->
                                    rows = rows.map { if (it.id == r.id) it.copy(url = v) else it }
                                },
                                label = { Text("Address") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = urlKb.options,
                                keyboardActions = urlKb.actions,
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { rows = rows + SRow(UUID.randomUUID().toString(), "", "https://") },
                ) {
                    AppIcon("new_tab", size = 18.dp, fallback = "+")
                    Spacer(Modifier.width(6.dp))
                    Text("Add shortcut")
                }
                Button(
                    onClick = {
                        vm.saveShortcuts(
                            rows.filter { it.title.isNotBlank() && it.url.isNotBlank() }
                                .map { Shortcut(it.title.trim(), it.url.trim()) },
                        )
                        shortcutsNote = "Shortcuts saved."
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppIcon("save", size = 18.dp, fallback = "\ud83d\udcbe")
                    Spacer(Modifier.width(6.dp))
                    Text("Save shortcuts")
                }
                SettingsNote(shortcutsNote)
            }
        }
    }
}

// ==================================================================== Search

/** The search engine, suggestions while typing, and engines the user adds. */
@Composable
internal fun SearchSettings(vm: AgentViewModel, prefs: AppPrefs) {
    val cs = MaterialTheme.colorScheme
    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    var newSuggest by remember { mutableStateOf("") }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    val editAt = editingIndex?.takeIf { it in prefs.customEngines.indices }
    var note by remember { mutableStateOf("") }
    val scroll = rememberScrollState()

    fun resetForm() {
        editingIndex = null
        newName = ""
        newUrl = ""
        newSuggest = ""
    }

    // Fill in a likely suggestions address for well-known sites.
    LaunchedEffect(newUrl) {
        if (editAt == null && newSuggest.isBlank()) {
            guessSuggestUrl(newUrl)?.let { newSuggest = it }
        }
    }

    // Bring the form into view when an engine is picked for editing.
    LaunchedEffect(editAt) {
        if (editAt != null) {
            withFrameNanos { }
            scroll.animateScrollTo(Int.MAX_VALUE)
        }
    }

    SettingsPage(scroll) {
        SettingsSection(
            "Search engine",
            "Used for searches from the address bar. While typing, a row under the suggestions lets you search with another engine once.",
            "search",
            "\ud83d\udd0d",
        ) {
            Column(Modifier.padding(vertical = 6.dp)) {
                SEARCH_ENGINES.forEachIndexed { index, e ->
                    if (index > 0) SettingsDivider()
                    SettingsChoiceRow(
                        title = e.name,
                        selected = vm.searchEngine == e.key,
                        onClick = { vm.chooseSearch(e.key, "") },
                        icon = "globe",
                        fallback = "\ud83c\udf10",
                    )
                }
                for ((index, c) in prefs.customEngines.withIndex()) {
                    val selected = vm.searchEngine == "custom" && vm.store.customSearchUrl == c.template
                    SettingsDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            SettingsChoiceRow(
                                title = if (c.suggest.isBlank()) c.name + "  (no suggestions)" else c.name,
                                selected = selected,
                                onClick = { vm.chooseSearch("custom", c.template) },
                                icon = "globe",
                                fallback = "\ud83c\udf10",
                            )
                        }
                        TextButton(
                            onClick = {
                                editingIndex = index
                                newName = c.name
                                newUrl = c.template
                                newSuggest = c.suggest
                                note = ""
                            },
                        ) {
                            AppIcon("edit", size = 16.dp, fallback = "\u270e")
                            Spacer(Modifier.width(4.dp))
                            Text("Edit")
                        }
                        TextButton(
                            onClick = {
                                prefs.saveEngines(
                                    prefs.customEngines.filterIndexed { i, _ -> i != index },
                                )
                                if (selected) vm.chooseSearch("duckduckgo", "")
                                if (editingIndex != null) resetForm()
                                note = ""
                            },
                        ) {
                            AppIcon("delete_bin", size = 16.dp, fallback = "\ud83d\uddd1")
                            Spacer(Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }
                }
            }
        }

        SettingsSection(
            "Typing suggestions",
            "Ask the search engine for ideas while you type.",
            "search_in_page",
            "\ud83d\udd0e",
        ) {
            SettingsSwitchRow(
                title = "Search suggestions",
                subtitle = "Off: nothing you type is sent to the search engine before you press Go.",
                checked = prefs.suggestionsOn,
                onChange = { prefs.chooseSuggestions(it) },
                icon = "search",
                fallback = "\ud83d\udd0d",
            )
        }

        SettingsSection(
            if (editAt != null) "Edit a search engine" else "Add a search engine",
            if (editAt != null) {
                "Change the name, results address or suggestions address, then save your changes."
            } else {
                "Search for a word on a site, copy the results address and paste it below."
            },
            if (editAt != null) "edit" else "new_tab",
            if (editAt != null) "\u270e" else "+",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsHint(
                    "The app finds the search word and replaces it with %s for you. You can also paste an " +
                        "address that already contains %s. The suggestions address returns ideas while you type " +
                        "(OpenSearch format); leave it empty for no suggestions.",
                )
                val engineNameKb = formNext()
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text("Name (optional)") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = engineNameKb.options,
                    keyboardActions = engineNameKb.actions,
                )
                val engineUrlKb = formNext()
                OutlinedTextField(
                    value = newUrl,
                    onValueChange = { newUrl = it },
                    singleLine = true,
                    label = { Text("Address of a results page") },
                    placeholder = { Text("https://example.com/search?q=test") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = engineUrlKb.options,
                    keyboardActions = engineUrlKb.actions,
                )
                if (newUrl.isNotBlank()) {
                    val preview = toSearchTemplate(newUrl)
                    Text(
                        if (preview != null) {
                            "Will search: " + preview
                        } else {
                            "Could not find the search word. Add %s where the search text goes."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (preview != null) cs.primary else cs.error,
                    )
                }
                val engineSuggestKb = formDone()
                OutlinedTextField(
                    value = newSuggest,
                    onValueChange = { newSuggest = it },
                    singleLine = true,
                    label = { Text("Suggestions address (optional)") },
                    placeholder = { Text("https://example.com/suggest?q=%s") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = engineSuggestKb.options,
                    keyboardActions = engineSuggestKb.actions,
                )
                Button(
                    onClick = {
                        val t = toSearchTemplate(newUrl)
                        if (t != null) {
                            val name = newName.trim().ifBlank { hostOf(t) }
                            val updated = CustomEngine(name, t, newSuggest.trim())
                            val editIndex = editAt
                            if (editIndex != null) {
                                val old = prefs.customEngines[editIndex]
                                val wasSelected =
                                    vm.searchEngine == "custom" && vm.store.customSearchUrl == old.template
                                val list = prefs.customEngines.toMutableList()
                                list[editIndex] = updated
                                prefs.saveEngines(list)
                                if (wasSelected) vm.chooseSearch("custom", t)
                                resetForm()
                                note = "Saved changes to '" + name + "'."
                            } else {
                                prefs.saveEngines(prefs.customEngines + updated)
                                vm.chooseSearch("custom", t)
                                resetForm()
                                note = "Added '" + name + "' and selected it."
                            }
                        }
                    },
                    enabled = toSearchTemplate(newUrl) != null,
                ) {
                    AppIcon(
                        if (editAt != null) "save" else "new_tab",
                        size = 18.dp,
                        fallback = if (editAt != null) "\ud83d\udcbe" else "+",
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (editAt != null) "Save changes" else "Add search engine")
                }
                if (editAt != null) {
                    OutlinedButton(
                        onClick = {
                            resetForm()
                            note = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Cancel")
                    }
                }
                SettingsNote(note)
            }
        }
    }
}

// ==================================================================== Tabs

private val SLEEP_CHOICES = listOf(
    0 to "Never",
    5 to "After 5 minutes",
    10 to "After 10 minutes",
    15 to "After 15 minutes",
    30 to "After 30 minutes",
    60 to "After 1 hour",
)

/** Gestures, the toolbar, tab sleep and background media. */
@Composable
internal fun TabSettings(prefs: AppPrefs) {
    SettingsPage {
        SettingsSection(
            "Gestures",
            "Make the browser feel natural.",
            "refresh",
            "\u21bb",
        ) {
            SettingsSwitchRow(
                title = "Pull to refresh",
                subtitle = "Pull a page down when it is at the very top to load it again.",
                checked = prefs.pullToRefresh,
                onChange = { prefs.choosePullToRefresh(it) },
                icon = "refresh",
                fallback = "\u21bb",
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "Hide the toolbar while scrolling",
                subtitle = "The bar at the top slides away when you scroll down and comes back when you scroll up, so pages get more room.",
                checked = prefs.hideBarOnScroll,
                onChange = { prefs.chooseHideBarOnScroll(it) },
                icon = "chevron-up",
                fallback = "\u2303",
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "Slide to switch tabs",
                subtitle = "Swipe left or right on the toolbar to go to the next or previous tab.",
                checked = prefs.swipeTabs,
                onChange = { prefs.chooseSwipeTabs(it) },
                icon = "tabs",
                fallback = "\u25a6",
            )
        }

        SettingsSection(
            "Toolbar",
            "Choose what appears around the address bar.",
            "setting",
            "\u2699",
        ) {
            SettingsSwitchRow(
                title = "Show the tab strip",
                subtitle = "A row of open tabs above the address bar, like a desktop browser.",
                checked = prefs.showTabStrip,
                onChange = { prefs.chooseShowTabStrip(it) },
                icon = "tabs",
                fallback = "\u25a6",
            )
        }

        SettingsSection(
            "Toolbar button",
            "Choose the round button beside the address bar, where the AI button usually sits.",
            "sparkles",
            "\u2726",
        ) {
            Column {
                SettingsHint(
                    "The button is one tap away from the address bar and adapts to the page: page actions " +
                        "such as Share, Print, Find in page, Reader mode and picture-in-picture are greyed " +
                        "out on the start page. AI chat also stays available from the side menu.",
                )
                SettingsDivider()
                TOOLBAR_ACTIONS.forEachIndexed { index, action ->
                    if (index > 0) SettingsDivider()
                    SettingsChoiceRow(
                        title = action.title,
                        subtitle = action.subtitle,
                        selected = prefs.toolbarAction == action.key,
                        onClick = { prefs.chooseToolbarAction(action.key) },
                        icon = action.icon,
                        fallback = action.fallback,
                    )
                }
            }
        }

        SettingsSection(
            "Tab sleep",
            "When unused tabs go to sleep to save memory.",
            "pause",
            "\u23f8",
        ) {
            Column {
                SettingsHint(
                    "A tab you are not looking at frees its memory after this time. It keeps its address and " +
                        "loads again when you open it. Private tabs, the tab the AI works in and tabs playing media " +
                        "(while background playback is on) never sleep. At most five other tabs stay awake.",
                )
                SettingsDivider()
                SLEEP_CHOICES.forEachIndexed { index, (minutes, label) ->
                    if (index > 0) SettingsDivider()
                    SettingsChoiceRow(
                        title = label,
                        selected = prefs.sleepMinutes == minutes,
                        onClick = { prefs.chooseSleepMinutes(minutes) },
                    )
                }
            }
        }

        SettingsSection(
            "Media",
            "Control what happens when you switch tabs or leave the app.",
            "eye",
            "\u25b6",
        ) {
            SettingsSwitchRow(
                title = "Play media in the background",
                subtitle = "On: audio and video keep playing when you switch tabs or leave the app. A notification " +
                    "lets you pause or stop them. Off: media pauses when you switch tabs or leave the app.",
                checked = prefs.backgroundPlayback,
                onChange = { prefs.chooseBackgroundPlayback(it) },
                icon = "offline",
                fallback = "\u25b6",
            )
        }
    }
}

// ==================================================================== Permissions

private fun permissionLabel(kind: String): String = when (kind) {
    "location" -> "Location"
    "camera" -> "Camera"
    "microphone" -> "Microphone"
    "notifications" -> "Notifications"
    else -> kind
}

private fun permissionIcon(kind: String): String = when (kind) {
    "location" -> "location"
    "camera" -> "camera"
    "microphone" -> "microphone"
    "notifications" -> "notification"
    else -> ""
}

private fun permissionFallback(kind: String): String = when (kind) {
    "location" -> "\ud83d\udccd"
    "camera" -> "\ud83d\udcf7"
    "microphone" -> "\ud83c\udfa4"
    "notifications" -> "\ud83d\udd14"
    else -> ""
}

/** What sites may use, and the Android permissions the app itself needs. */
@Composable
internal fun PermissionsSettings(prefs: AppPrefs) {
    val ctx = LocalContext.current
    val perms = remember { SitePermissions.get(ctx) }
    var note by remember { mutableStateOf("") }

    fun resetSite(site: String) {
        perms.reset(site)
        prefs.onForgetPermissions?.invoke(site)
        note = "The site asks again next time."
    }

    SettingsPage {
        SettingsSection(
            "Site permissions",
            "Sites ask before they use your location, camera, microphone or notifications. Clear an answer to make the site ask again.",
            "pin",
            "\ud83d\udccc",
        ) {
            val sites = perms.sites()
            if (sites.isEmpty()) {
                EmptyState(
                    icon = "sheild",
                    title = "No site has asked yet",
                    message = "Sites you visit will show their permission choices here.",
                )
            } else {
                sites.forEachIndexed { index, site ->
                    if (index > 0) SettingsDivider()
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SettingsIconBadge("globe", "\ud83c\udf10", size = 32.dp, iconSize = 17.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                site,
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            TextButton(onClick = { resetSite(site) }) {
                                AppIcon("refresh", size = 16.dp, fallback = "\u21bb")
                                Spacer(Modifier.width(4.dp))
                                Text("Reset")
                            }
                        }
                        for (kind in SitePermissions.KINDS) {
                            PermissionRow(
                                permissionLabel(kind),
                                perms.get(site, kind),
                                icon = permissionIcon(kind),
                                fallback = permissionFallback(kind),
                            ) { value ->
                                perms.set(site, kind, value)
                                prefs.onForgetPermissions?.invoke(site)
                            }
                        }
                    }
                }
                SettingsDivider()
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            for (site in sites) prefs.onForgetPermissions?.invoke(site)
                            perms.resetAll()
                            note = "All site permissions were cleared."
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AppIcon("refresh", size = 18.dp, fallback = "\u21bb")
                        Spacer(Modifier.width(6.dp))
                        Text("Reset all site permissions")
                    }
                    SettingsNote(note)
                }
            }
        }

        SettingsSection(
            "Android permissions",
            "System permissions the app itself needs.",
            "key",
            "\ud83d\udd11",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsHint(
                    "Android also asks for location, camera, microphone and notifications the first time a " +
                        "site needs them. If a site is allowed here but Android has not given the app the " +
                        "permission, the system asks then. You can change these in Android's settings.",
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    for ((icon, fallback, label) in listOf(
                        Triple("location", "\ud83d\udccd", "Location"),
                        Triple("camera", "\ud83d\udcf7", "Camera"),
                        Triple("microphone", "\ud83c\udfa4", "Microphone"),
                        Triple("notification", "\ud83d\udd14", "Notifications"),
                    )) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            SettingsIconBadge(icon, fallback, size = 34.dp, iconSize = 18.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Button(
                    onClick = {
                        try {
                            ctx.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", ctx.packageName, null),
                                ),
                            )
                        } catch (e: Exception) {
                            Toast.makeText(ctx, "Open Android Settings > Apps > Browser Agent", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppIcon("setting", size = 18.dp, fallback = "\u2699")
                    Spacer(Modifier.width(6.dp))
                    Text("Open Android app settings")
                }
            }
        }
    }
}

// ==================================================================== Privacy & security

private val AI_LINK_CHOICES = listOf(
    "ask" to "Ask me each time",
    "this" to "Open in this tab",
    "new" to "Open in a new tab",
    "private" to "Open in a private tab",
)

/** Default browser, cookies, secure connections, fingerprinting, opening other apps, private tabs, and clearing data. */
@Composable
internal fun BrowserPrivacySettings(vm: AgentViewModel, prefs: AppPrefs) {
    val ctx = LocalContext.current
    var note by remember { mutableStateOf("") }
    val roleAnswer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    SettingsPage {
        SettingsSection(
            "Default browser",
            "Make this app open the web links you tap in other apps.",
            "globe",
            "\ud83c\udf10",
        ) {
            Column(Modifier.padding(14.dp)) {
                Button(
                    onClick = {
                        var done = false
                        if (Build.VERSION.SDK_INT >= 29) {
                            val roles = ctx.getSystemService(RoleManager::class.java)
                            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                                try {
                                    roleAnswer.launch(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                                    done = true
                                } catch (e: Exception) {
                                    done = false
                                }
                            }
                        }
                        if (!done) {
                            try {
                                ctx.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                            } catch (e: Exception) {
                                Toast.makeText(
                                    ctx,
                                    "Open Android Settings > Apps > Default apps > Browser app",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppIcon("globe", size = 18.dp, fallback = "\ud83c\udf10")
                    Spacer(Modifier.width(6.dp))
                    Text("Make this the default browser")
                }
            }
        }

        SettingsSection(
            "Cookies & tracking",
            "Ads and trackers are blocked by the uBlock Origin extension (Extensions in the side menu). These options cover cookies, connections and fingerprinting.",
            "sheild",
            "\ud83d\udee1",
        ) {
            SettingsChoiceRow(
                title = "Accept all cookies",
                subtitle = "Sites can remember you (logins, carts). This is how most browsers work.",
                selected = prefs.cookieMode == "all",
                onClick = { prefs.chooseCookieMode("all") },
            )
            SettingsDivider()
            SettingsChoiceRow(
                title = "Block third-party cookies",
                subtitle = "Only the site you are visiting can set cookies. This stops most cross-site tracking; a few sites that log in through another site may stop working.",
                selected = prefs.cookieMode == "third",
                onClick = { prefs.chooseCookieMode("third") },
            )
            SettingsDivider()
            SettingsChoiceRow(
                title = "Block all cookies",
                subtitle = "No site can remember you, so you cannot stay logged in anywhere.",
                selected = prefs.cookieMode == "none",
                onClick = { prefs.chooseCookieMode("none") },
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "Clear cookies and site data on exit",
                subtitle = "When you close the app, the cookies, stored data and caches of all sites are removed. You will be logged out of sites.",
                checked = prefs.clearOnExit,
                onChange = { prefs.chooseClearOnExit(it) },
                icon = "delete_bin",
                fallback = "\ud83d\uddd1",
            )
            SettingsDivider()
            Column(Modifier.padding(14.dp)) {
                OutlinedButton(
                    onClick = {
                        val clear = prefs.onClearData
                        if (clear == null) {
                            note = "Clearing is not available right now."
                        } else {
                            clear { ok ->
                                note = if (ok) "Cookies, site data and caches cleared." else "Could not clear the data."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppIcon("delete_bin", size = 18.dp, fallback = "\ud83d\uddd1")
                    Spacer(Modifier.width(6.dp))
                    Text("Clear cookies, site data and cache now")
                }
            }
        }

        SettingsSection(
            "Secure connections",
            "Control HTTPS and the privacy signal sent to sites.",
            "sheild",
            "\ud83d\udd12",
        ) {
            SettingsChoiceRow(
                title = "Off",
                subtitle = "Pages without https open as they are.",
                selected = prefs.httpsMode == "off",
                onClick = { prefs.chooseHttpsMode("off") },
            )
            SettingsDivider()
            SettingsChoiceRow(
                title = "Only in private tabs",
                subtitle = "Private tabs refuse sites that cannot be reached with https.",
                selected = prefs.httpsMode == "private",
                onClick = { prefs.chooseHttpsMode("private") },
            )
            SettingsDivider()
            SettingsChoiceRow(
                title = "Always",
                subtitle = "Every tab refuses sites that cannot be reached with https. You can then choose to open the page anyway.",
                selected = prefs.httpsMode == "always",
                onClick = { prefs.chooseHttpsMode("always") },
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "Global Privacy Control",
                subtitle = "Tells sites that you do not want them to sell or share your data.",
                checked = prefs.privacySignal,
                onChange = { prefs.choosePrivacySignal(it) },
                icon = "sheild",
                fallback = "\ud83d\udee1",
            )
        }

        SettingsSection(
            "Fingerprinting",
            "Make it harder for sites to recognise your phone across visits.",
            "eye",
            "\ud83d\udc41",
        ) {
            SettingsSwitchRow(
                title = "Resist fingerprinting",
                subtitle = "Sites combine details of your phone and browser to recognise you across visits. " +
                    "This makes the browser look like other browsers, so you are harder to tell apart. " +
                    "Some sites may ask you to solve a captcha or show a simpler page.",
                checked = prefs.resistFingerprinting,
                onChange = { prefs.chooseResistFingerprinting(it) },
                icon = "eye-slashed",
                fallback = "\ud83d\udc41",
            )
        }

        SettingsSection(
            "Opening other apps",
            "Choose when web links leave the browser.",
            "open_in_app",
            "\u2197",
        ) {
            SettingsSwitchRow(
                title = "Ask before opening in app",
                subtitle = "A link that belongs to another app (a Play Store link, a video, a chat) first asks you. Off: the app opens at once.",
                checked = prefs.askBeforeApp,
                onChange = { prefs.chooseAskBeforeApp(it) },
                icon = "info",
                fallback = "\u24d8",
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "Open links in apps",
                subtitle = "A web link that an installed app handles, such as a video link, opens in that app. Off: such links stay in the browser. You can always use Open in app in the menu.",
                checked = prefs.openWebLinksInApps,
                onChange = { prefs.chooseOpenWebLinksInApps(it) },
                icon = "desktop",
                fallback = "\ud83d\udcbb",
            )
        }

        SettingsSection(
            "Links in AI answers",
            "What happens when you tap a link in an answer of the AI.",
            "sparkles",
            "\u2726",
        ) {
            AI_LINK_CHOICES.forEachIndexed { index, (value, label) ->
                if (index > 0) SettingsDivider()
                SettingsChoiceRow(
                    title = label,
                    selected = AiLinks.action == value,
                    onClick = { AiLinks.chooseAction(value) },
                )
            }
        }

        SettingsSection(
            "Private tabs",
            "Extra protection while you browse privately.",
            "incognito",
            "\ud83d\udd76",
        ) {
            SettingsSwitchRow(
                title = "Open links in private tab",
                subtitle = "Links and files opened from other apps start in a new private tab instead of a normal tab.",
                checked = prefs.openLinksInPrivate,
                onChange = { prefs.chooseOpenLinksInPrivate(it) },
                icon = "incognito",
                fallback = "\ud83d\udd76",
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "Lock private tabs with biometrics",
                subtitle = "Ask for your fingerprint, face or screen lock before private tabs are shown, and when you come back to the app. Requires a screen lock on this phone.",
                checked = prefs.lockPrivateTabs,
                onChange = { on ->
                    if (on && !privateLockAvailable(ctx)) {
                        Toast.makeText(
                            ctx,
                            "Set up a screen lock first in Android Settings",
                            Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        prefs.chooseLockPrivateTabs(on)
                    }
                },
                icon = "key",
                fallback = "\ud83d\udd12",
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "Block screenshots in private tabs",
                subtitle = "Screenshots and screen recording show a black screen, and the app switcher hides the page.",
                checked = prefs.blockPrivateScreenshots,
                onChange = { prefs.choosePrivateScreenshots(it) },
                icon = "eye-slashed",
                fallback = "\ud83d\ude48",
            )
        }

        SettingsSection(
            "Your data",
            "Remove saved browsing and AI history from this device.",
            "history",
            "\ud83d\udd52",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        vm.history.clear()
                        note = "Browsing history cleared."
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppIcon("history", size = 18.dp, fallback = "\ud83d\udd52")
                    Spacer(Modifier.width(6.dp))
                    Text("Clear browsing history")
                }
                OutlinedButton(
                    onClick = {
                        vm.chats.clear()
                        note = "All saved AI chats deleted."
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppIcon("delete_bin", size = 18.dp, fallback = "\ud83d\uddd1")
                    Spacer(Modifier.width(6.dp))
                    Text("Delete all saved AI chats")
                }
            }
        }

        SettingsNote(note)
    }
}
