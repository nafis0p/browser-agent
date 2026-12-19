package app.browseragent.ui

import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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

@Composable
private fun Choice(selected: Boolean, label: String, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick) { Text(label) }
    }
}

@Composable
private fun EngineRow(name: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(name)
    }
}

/** A title with a short explanation behind an "i" button, and a switch. */
@Composable
private fun SwitchLine(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        if (sub.isNotEmpty()) InfoButton(sub, alignToEnd = true)
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** A choice with a title and a short explanation behind an "i" button (one of several, like a radio button). */
@Composable
private fun ChoiceLine(title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            title,
            Modifier.weight(1f).padding(vertical = 12.dp),
            style = MaterialTheme.typography.titleSmall,
        )
        if (sub.isNotEmpty()) InfoButton(sub, alignToEnd = true)
    }
}

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

// ==================================================================== Appearance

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
    Page {
        Text("Theme", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, label) in listOf("system" to "System", "light" to "Light", "dark" to "Dark")) {
                Choice(vm.themeMode == key, label) { vm.chooseTheme(key) }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        Text("Accent colour", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (a in ACCENTS) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(a.argb))
                        .then(
                            if (vm.accent == a.key) {
                                Modifier.border(3.dp, cs.onBackground, CircleShape)
                            } else {
                                Modifier
                            },
                        )
                        .clickable { vm.chooseAccent(a.key) },
                )
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        HelpTitle(
            "Home page background",
            "What the start page shows behind the greeting and shortcuts. Default follows the theme. " +
                "You can pick a plain colour, a gradient, a radial glow, or a photo from your phone. " +
                "The private-tab start page stays dark.",
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for ((key, label) in listOf(
                "default" to "Default",
                "color" to "Colour",
                "gradient" to "Gradient",
                "radial" to "Radial",
                "image" to "Image",
            )) {
                Choice(prefs.homeBgKind == key, label) { prefs.chooseHomeBgKind(key) }
            }
        }
        when (prefs.homeBgKind) {
            "color" -> Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (argb in HOME_COLOR_PRESETS) {
                    val selected = prefs.homeBgColor == argb
                    val shape = CircleShape
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(shape)
                            .background(Color(argb))
                            .then(
                                if (selected) {
                                    Modifier.border(3.dp, cs.onBackground, shape)
                                } else {
                                    Modifier.border(1.dp, cs.outlineVariant, shape)
                                },
                            )
                            .clickable { prefs.chooseHomeBgColor(argb) },
                    )
                }
            }
            "gradient", "radial" -> {
                val radial = prefs.homeBgKind == "radial"
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for ((first, second) in HOME_GRADIENT_PRESETS) {
                        val selected = prefs.homeBgColor == first && prefs.homeBgColor2 == second
                        val brush = if (radial) {
                            Brush.radialGradient(listOf(Color(first), Color(second)))
                        } else {
                            Brush.linearGradient(listOf(Color(first), Color(second)))
                        }
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            Modifier
                                .size(width = 64.dp, height = 40.dp)
                                .clip(shape)
                                .background(brush)
                                .then(
                                    if (selected) {
                                        Modifier.border(3.dp, cs.onBackground, shape)
                                    } else {
                                        Modifier.border(1.dp, cs.outlineVariant, shape)
                                    },
                                )
                                .clickable { prefs.chooseHomeBgGradient(first, second, radial) },
                        )
                    }
                }
            }
            "image" -> {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { runCatching { imagePicker.launch(arrayOf("image/*")) } },
                    ) {
                        AppIcon("open_in_app", size = 18.dp, fallback = "\ud83d\uddbc\ufe0f")
                        Spacer(Modifier.width(6.dp))
                        Text(if (prefs.homeBgImage.isEmpty()) "Choose image" else "Change image")
                    }
                    if (prefs.homeBgImage.isNotEmpty()) {
                        TextButton(onClick = { prefs.chooseHomeBgImage("") }) {
                            AppIcon("close", size = 18.dp, fallback = "\u2715")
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

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        HelpTitle(
            "Text size",
            "Makes the text of every web page bigger or smaller. Page zoom in the menu works for one site only.",
        )
        Text(size.roundToInt().toString() + "%", style = MaterialTheme.typography.titleMedium)
        Slider(
            value = size,
            onValueChange = { size = (it / 5f).roundToInt() * 5f },
            onValueChangeFinished = { prefs.chooseTextSize(size.roundToInt()) },
            valueRange = 50f..200f,
        )
        TextButton(
            onClick = {
                size = 100f
                prefs.chooseTextSize(100)
            },
        ) {
            AppIcon("refresh", size = 18.dp, fallback = "\u21bb")
            Spacer(Modifier.width(6.dp))
            Text("Back to 100%")
        }
    }
}

// ==================================================================== Home page

/** The homepage and the shortcuts of the start page. */
@Composable
internal fun HomeSettings(vm: AgentViewModel) {
    val cs = MaterialTheme.colorScheme
    var homepage by remember { mutableStateOf(vm.store.homepage) }
    var rows by remember {
        mutableStateOf(vm.shortcuts.map { SRow(UUID.randomUUID().toString(), it.title, it.url) })
    }
    var note by remember { mutableStateOf("") }

    Page {
        HelpTitle(
            "Homepage",
            "The page that opens when you start the app and have no open tabs. Leave it empty to show the built-in start page.",
        )
        OutlinedTextField(
            value = homepage,
            onValueChange = { homepage = it },
            singleLine = true,
            placeholder = { Text("https://example.com") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                vm.store.homepage = homepage.trim()
                note = "Homepage saved."
            },
        ) {
            AppIcon("save", size = 18.dp, fallback = "\ud83d\udcbe")
            Spacer(Modifier.width(6.dp))
            Text("Save homepage")
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        HelpTitle(
            "Start-page shortcuts",
            "You can also pin the open page from the menu in the browser.",
        )
        for (r in rows) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = r.title,
                        onValueChange = { v ->
                            rows = rows.map { if (it.id == r.id) it.copy(title = v) else it }
                        },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = r.url,
                        onValueChange = { v ->
                            rows = rows.map { if (it.id == r.id) it.copy(url = v) else it }
                        },
                        label = { Text("Address") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { rows = rows.filter { it.id != r.id } }) {
                        AppIcon("close", size = 18.dp, fallback = "\u2715")
                        Spacer(Modifier.width(6.dp))
                        Text("Remove")
                    }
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
                note = "Shortcuts saved."
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            AppIcon("save", size = 18.dp, fallback = "\ud83d\udcbe")
            Spacer(Modifier.width(6.dp))
            Text("Save shortcuts")
        }

        if (note.isNotEmpty()) Text(note, color = cs.primary)
        Spacer(Modifier.height(24.dp))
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
    var note by remember { mutableStateOf("") }

    // Fill in a likely suggestions address for well-known sites.
    LaunchedEffect(newUrl) {
        if (newSuggest.isBlank()) {
            guessSuggestUrl(newUrl)?.let { newSuggest = it }
        }
    }

    Page {
        HelpTitle(
            "Search engine",
            "While you type in the address bar, a row under the suggestions lets you search with another engine for one search only.",
        )
        for (e in SEARCH_ENGINES) {
            EngineRow(e.name, vm.searchEngine == e.key, Modifier.fillMaxWidth()) {
                vm.chooseSearch(e.key, "")
            }
        }
        for (c in prefs.customEngines) {
            val selected = vm.searchEngine == "custom" && vm.store.customSearchUrl == c.template
            Row(verticalAlignment = Alignment.CenterVertically) {
                EngineRow(
                    if (c.suggest.isBlank()) c.name + "  (no suggestions)" else c.name,
                    selected,
                    Modifier.weight(1f),
                ) { vm.chooseSearch("custom", c.template) }
                TextButton(
                    onClick = {
                        prefs.saveEngines(prefs.customEngines.filter { it != c })
                        if (selected) vm.chooseSearch("duckduckgo", "")
                    },
                ) {
                    AppIcon("close", size = 18.dp, fallback = "\u2715")
                    Spacer(Modifier.width(6.dp))
                    Text("Delete")
                }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        SwitchLine(
            "Search suggestions",
            "While you type in the address bar, the search engine is asked for ideas. Off: nothing you type is sent before you press Go.",
            prefs.suggestionsOn,
        ) { prefs.chooseSuggestions(it) }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        HelpTitle(
            "Add a search engine",
            "Search for the word test on that site, copy the address of the results page and paste it " +
                "below. The app finds the search word and replaces it with %s for you. You can also paste " +
                "an address that already contains %s. The suggestions address returns ideas while you type " +
                "(it must answer in the common OpenSearch format); leave it empty for no suggestions.",
            style = MaterialTheme.typography.titleMedium,
        )
        OutlinedTextField(
            value = newName,
            onValueChange = { newName = it },
            singleLine = true,
            label = { Text("Name (optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = newUrl,
            onValueChange = { newUrl = it },
            singleLine = true,
            label = { Text("Address of a results page") },
            placeholder = { Text("https://example.com/search?q=test") },
            modifier = Modifier.fillMaxWidth(),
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
        OutlinedTextField(
            value = newSuggest,
            onValueChange = { newSuggest = it },
            singleLine = true,
            label = { Text("Suggestions address (optional)") },
            placeholder = { Text("https://example.com/suggest?q=%s") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                val t = toSearchTemplate(newUrl)
                if (t != null) {
                    val name = newName.trim().ifBlank { hostOf(t) }
                    prefs.saveEngines(prefs.customEngines + CustomEngine(name, t, newSuggest.trim()))
                    vm.chooseSearch("custom", t)
                    newName = ""
                    newUrl = ""
                    newSuggest = ""
                    note = "Added '" + name + "' and selected it."
                }
            },
            enabled = toSearchTemplate(newUrl) != null,
        ) {
            AppIcon("new_tab", size = 18.dp, fallback = "+")
            Spacer(Modifier.width(6.dp))
            Text("Add search engine")
        }

        if (note.isNotEmpty()) Text(note, color = cs.primary)
        Spacer(Modifier.height(24.dp))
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

/** Gestures, and when unused tabs go to sleep to save memory. */
@Composable
internal fun TabSettings(prefs: AppPrefs) {
    Page {
        Text("Gestures", style = MaterialTheme.typography.titleLarge)
        SwitchLine(
            "Pull to refresh",
            "Pull a page down when it is at the very top to load it again.",
            prefs.pullToRefresh,
        ) { prefs.choosePullToRefresh(it) }
        SwitchLine(
            "Hide the toolbar while scrolling",
            "The bar at the top slides away when you scroll down a page and comes back when you scroll up, so pages get more room.",
            prefs.hideBarOnScroll,
        ) { prefs.chooseHideBarOnScroll(it) }
        SwitchLine(
            "Slide to switch tabs",
            "Swipe left or right on the toolbar to go to the next or the previous tab.",
            prefs.swipeTabs,
        ) { prefs.chooseSwipeTabs(it) }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        HelpTitle(
            "Put unused tabs to sleep",
            "A tab you are not looking at frees its memory after this time. It keeps its address and " +
                "loads again when you open it. This helps a lot when many tabs are open. Private tabs, the tab the AI " +
                "works in and tabs playing media (while background playback is on) never sleep. At most five other tabs stay awake at the same time.",
        )
        for ((minutes, label) in SLEEP_CHOICES) {
            Row(
                Modifier.fillMaxWidth().clickable { prefs.chooseSleepMinutes(minutes) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = prefs.sleepMinutes == minutes, onClick = { prefs.chooseSleepMinutes(minutes) })
                Text(label)
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        Text("Media", style = MaterialTheme.typography.titleLarge)
        SwitchLine(
            "Play media in the background",
            "On: audio and video keep playing when you switch tabs or leave the app. A notification " +
                "lets you pause or stop them. Off: media pauses when you switch tabs or leave the app.",
            prefs.backgroundPlayback,
        ) { prefs.chooseBackgroundPlayback(it) }
        Spacer(Modifier.height(24.dp))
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

    Page {
        HelpTitle(
            "Site permissions",
            "Sites ask before they use your location, camera or microphone, or send notifications. " +
                "Your answer is remembered for that site. Clear it here to make the site ask again.",
        )

        val sites = perms.sites()
        if (sites.isEmpty()) {
            EmptyState(
                icon = "sheild",
                title = "No site has asked yet",
                message = "Sites you visit will show their permission choices here.",
            )
        }
        for (site in sites) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(site, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { resetSite(site) }) {
                            AppIcon("refresh", size = 18.dp, fallback = "\u21bb")
                            Spacer(Modifier.width(6.dp))
                            Text("Reset")
                        }
                    }
                    for (kind in SitePermissions.KINDS) {
                        PermissionRow(permissionLabel(kind), perms.get(site, kind)) { value ->
                            perms.set(site, kind, value)
                            prefs.onForgetPermissions?.invoke(site)
                        }
                    }
                }
            }
        }
        if (sites.isNotEmpty()) {
            OutlinedButton(
                onClick = {
                    for (site in sites) prefs.onForgetPermissions?.invoke(site)
                    perms.resetAll()
                    note = "All site permissions were cleared."
                },
            ) {
                AppIcon("refresh", size = 18.dp, fallback = "\u21bb")
                Spacer(Modifier.width(6.dp))
                Text("Reset all site permissions")
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        HelpTitle(
            "Android permissions",
            "Android also asks for location, camera, microphone and notifications the first time a " +
                "site needs them. If a site is allowed here but Android has not given the app the " +
                "permission, the system asks then. You can change these in Android's settings.",
        )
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
        ) {
            AppIcon("setting", size = 18.dp, fallback = "\u2699\ufe0f")
            Spacer(Modifier.width(6.dp))
            Text("Open Android app settings")
        }

        if (note.isNotEmpty()) Text(note, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(24.dp))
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
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    var note by remember { mutableStateOf("") }
    val roleAnswer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    Page {
        HelpTitle(
            "Default browser",
            "Make this app open the web links you tap in other apps.",
        )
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
        ) {
            AppIcon("globe", size = 18.dp, fallback = "\ud83c\udf10")
            Spacer(Modifier.width(6.dp))
            Text("Make this the default browser")
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        HelpTitle(
            "Cookies",
            "Ads and trackers are blocked by the uBlock Origin extension (Extensions in the side menu). " +
                "The options here cover cookies, connections and fingerprinting, not a second block list.",
        )
        ChoiceLine(
            "Accept all cookies",
            "Sites can remember you (logins, carts). This is how most browsers work.",
            prefs.cookieMode == "all",
        ) { prefs.chooseCookieMode("all") }
        ChoiceLine(
            "Block third-party cookies",
            "Only the site you are visiting can set cookies. This stops most cross-site tracking; a few sites that log in through another site may stop working.",
            prefs.cookieMode == "third",
        ) { prefs.chooseCookieMode("third") }
        ChoiceLine(
            "Block all cookies",
            "No site can remember you, so you cannot stay logged in anywhere.",
            prefs.cookieMode == "none",
        ) { prefs.chooseCookieMode("none") }
        SwitchLine(
            "Clear cookies and site data on exit",
            "When you close the app, the cookies, stored data and caches of all sites are removed. You will be logged out of sites.",
            prefs.clearOnExit,
        ) { prefs.chooseClearOnExit(it) }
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
        ) {
            AppIcon("close", size = 18.dp, fallback = "\u2715")
            Spacer(Modifier.width(6.dp))
            Text("Clear cookies, site data and cache now")
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        Text("Secure connections", style = MaterialTheme.typography.titleLarge)
        ChoiceLine("Off", "Pages without https open as they are.", prefs.httpsMode == "off") { prefs.chooseHttpsMode("off") }
        ChoiceLine(
            "Only in private tabs",
            "Private tabs refuse sites that cannot be reached with https.",
            prefs.httpsMode == "private",
        ) { prefs.chooseHttpsMode("private") }
        ChoiceLine(
            "Always",
            "Every tab refuses sites that cannot be reached with https. You can then choose to open the page anyway.",
            prefs.httpsMode == "always",
        ) { prefs.chooseHttpsMode("always") }
        SwitchLine(
            "Global Privacy Control",
            "Tells sites that you do not want them to sell or share your data.",
            prefs.privacySignal,
        ) { prefs.choosePrivacySignal(it) }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        Text("Fingerprinting", style = MaterialTheme.typography.titleLarge)
        SwitchLine(
            "Resist fingerprinting",
            "Sites combine details of your phone and browser to recognise you across visits. " +
                "This makes the browser look like other browsers, so you are harder to tell apart. " +
                "Some sites may ask you to solve a captcha or show a simpler page.",
            prefs.resistFingerprinting,
        ) { prefs.chooseResistFingerprinting(it) }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        Text("Opening other apps", style = MaterialTheme.typography.titleLarge)
        SwitchLine(
            "Ask before opening in app",
            "A link that belongs to another app (a Play Store link, a video, a chat) first asks you. Off: the app opens at once.",
            prefs.askBeforeApp,
        ) { prefs.chooseAskBeforeApp(it) }
        SwitchLine(
            "Open links in apps",
            "A web link that an installed app handles, such as a video link, opens in that app. Off: such links stay in the browser. You can always use Open in app in the menu.",
            prefs.openWebLinksInApps,
        ) { prefs.chooseOpenWebLinksInApps(it) }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        HelpTitle(
            "Links in AI answers",
            "What happens when you tap a link in an answer of the AI.",
        )
        for ((value, label) in AI_LINK_CHOICES) {
            Row(
                Modifier.fillMaxWidth().clickable { AiLinks.chooseAction(value) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = AiLinks.action == value, onClick = { AiLinks.chooseAction(value) })
                Text(label)
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        Text("Private tabs", style = MaterialTheme.typography.titleLarge)
        SwitchLine(
            "Block screenshots in private tabs",
            "Screenshots and screen recording show a black screen, and the app switcher hides the page.",
            prefs.blockPrivateScreenshots,
        ) { prefs.choosePrivateScreenshots(it) }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        Text("Your data", style = MaterialTheme.typography.titleLarge)
        TextButton(
            onClick = {
                vm.history.clear()
                note = "Browsing history cleared."
            },
        ) {
            AppIcon("history", size = 18.dp, fallback = "\ud83d\udd52")
            Spacer(Modifier.width(6.dp))
            Text("Clear browsing history")
        }
        TextButton(
            onClick = {
                vm.chats.clear()
                note = "All saved AI chats deleted."
            },
        ) {
            AppIcon("close", size = 18.dp, fallback = "\u2715")
            Spacer(Modifier.width(6.dp))
            Text("Delete all saved AI chats")
        }

        if (note.isNotEmpty()) Text(note, color = cs.primary)
        Spacer(Modifier.height(24.dp))
    }
}
