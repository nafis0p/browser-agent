package app.browseragent.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.browseragent.browser.Amo
import app.browseragent.browser.AmoAddon
import app.browseragent.browser.BrowserController
import app.browseragent.browser.ExtItem
import kotlinx.coroutines.delay
import org.mozilla.geckoview.GeckoView

private fun usersText(n: Long): String = when {
    n >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM users", n / 1_000_000.0)
    n >= 1_000L -> (n / 1_000L).toString() + "k users"
    n > 0L -> n.toString() + " users"
    else -> ""
}

/** A permission in plain words. */
private fun describePermission(p: String): String = when (p) {
    "webRequest" -> "See the requests that pages make"
    "webRequestBlocking" -> "Block or change the requests that pages make"
    "declarativeNetRequest", "declarativeNetRequestWithHostAccess" -> "Block requests with rules"
    "tabs" -> "See the addresses and titles of your tabs"
    "activeTab" -> "Use the page you are on when you tap it"
    "storage", "unlimitedStorage" -> "Keep its own data on your device"
    "cookies" -> "Read and change cookies"
    "history" -> "Read your browsing history"
    "bookmarks" -> "Read and change your bookmarks"
    "downloads" -> "Download files"
    "notifications" -> "Show notifications"
    "contextMenus" -> "Add entries to the long-press menu"
    "clipboardRead" -> "Read what you copied"
    "clipboardWrite" -> "Copy text for you"
    "webNavigation" -> "See how you move between pages"
    "management" -> "Manage other add-ons"
    "proxy" -> "Control how the browser connects"
    "privacy" -> "Change privacy settings"
    "nativeMessaging" -> "Talk to other apps on your device"
    "scripting" -> "Run scripts in pages"
    "alarms" -> "Run in the background on a timer"
    else -> p
}

private fun describeOrigin(o: String): String =
    if (o == "<all_urls>" || o == "*://*/*" || o == "http://*/*" || o == "https://*/*") {
        "Read and change your data on all websites"
    } else {
        "Read and change your data on " + o.substringAfter("://").substringBefore('/').removePrefix("*.")
    }

/** Firefox asks before an add-on is installed. This is where the user decides. */
@Composable
internal fun ExtensionPromptDialog(browser: BrowserController) {
    val p = browser.extensions.prompt ?: return
    val lines = (p.origins.map { describeOrigin(it) } + p.permissions.map { describePermission(it) }).distinct()
    AlertDialog(
        onDismissRequest = { browser.extensions.answerPrompt(false) },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ExtensionIcon(p.icon, 32.dp)
                Spacer(Modifier.width(10.dp))
                Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (lines.isEmpty()) {
                    Text("It asks for no special permissions.")
                } else {
                    Text("It will be able to:")
                    for (l in lines) Text("\u2022 " + l, style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    "Only add extensions you trust.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { browser.extensions.answerPrompt(true) }) { Text(p.allowLabel) }
        },
        dismissButton = { TextButton(onClick = { browser.extensions.answerPrompt(false) }) { Text("Cancel") } },
    )
}

/**
 * The panel of an extension's button, full screen (for uBlock Origin: the power button for this
 * site, the blocked counters, the element picker). The page behind it is hidden meanwhile.
 */
@Composable
internal fun ExtensionPopupScreen(browser: BrowserController) {
    val popup = browser.extensions.popup ?: return
    BackHandler { browser.extensions.closePopup() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // The whole header closes the panel, so the close target is large and reliable. The
            // extension page itself sits below it and cannot cover it.
            Row(
                Modifier.fillMaxWidth()
                    .clickable { browser.extensions.closePopup() }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { browser.extensions.closePopup() }) {
                    AppIcon("close", size = 16.dp, fallback = "\u2715")
                    Spacer(Modifier.width(4.dp))
                    Text("Close")
                }
                ExtensionIcon(popup.icon, 24.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    popup.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            key(popup.session) {
                AndroidView(
                    factory = { ctx ->
                        GeckoView(ctx).also { it.setSession(popup.session) }
                    },
                    onRelease = { runCatching { it.releaseSession() } },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun InstalledRow(item: ExtItem, browser: BrowserController, onOpenTab: () -> Unit) {
    var confirmRemove by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val action = browser.extensions.actionFor(browser.current.id, item.id)
    val actionTitle = action?.title?.trim()?.takeIf { it.isNotEmpty() }
    val privateOn = browser.extensions.allowsInPrivate(item.id)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ExtensionActionIcon(action?.icon ?: item.icon, action, 42.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = listOf(
                        if (item.version.isNotBlank()) "Version " + item.version else "",
                        item.creator,
                    ).filter { it.isNotBlank() }.joinToString("  \u00b7  ")
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (actionTitle != null && actionTitle != item.name) {
                        Text(
                            actionTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Switch(checked = item.enabled, onCheckedChange = { browser.extensions.setEnabled(item, it) })
            }
            if (item.blocklisted) {
                Text(
                    "Mozilla has blocked this add-on. Remove it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (item.description.isNotBlank()) {
                Text(
                    item.description,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Allow in private tabs", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (privateOn) "Runs in private tabs." else "Off in private tabs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = privateOn,
                    onCheckedChange = { browser.extensions.setAllowedInPrivate(item, it) },
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val options = item.optionsUrl
                if (options != null && options.isNotBlank()) {
                    TextButton(
                        onClick = {
                            if (browser.openExtensionSettings(item.ext)) onOpenTab()
                        },
                    ) {
                        AppIcon("setting", size = 18.dp, fallback = "\u2699\ufe0f")
                        Spacer(Modifier.width(6.dp))
                        Text("Settings")
                    }
                }
                TextButton(onClick = { details = true }) {
                    AppIcon("info", size = 18.dp, fallback = "i")
                    Spacer(Modifier.width(6.dp))
                    Text("Details")
                }
                TextButton(
                    enabled = browser.extensions.busy == null,
                    onClick = {
                        browser.extensions.update(item) { message ->
                            Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
                        }
                    },
                ) {
                    AppIcon("refresh", size = 18.dp, fallback = "\u21bb")
                    Spacer(Modifier.width(6.dp))
                    Text("Update")
                }
                TextButton(onClick = { confirmRemove = true }) {
                    AppIcon("delete_bin", size = 18.dp, fallback = "\ud83d\uddd1")
                    Spacer(Modifier.width(6.dp))
                    Text("Remove")
                }
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove " + item.name + "?") },
            text = { Text("The extension and its data are deleted from this browser.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        browser.extensions.uninstall(item)
                    },
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
    if (details) {
        ExtensionDetailsDialog(item, browser, onOpenTab) { details = false }
    }
}

/** The version, who made it, what it may do and the links of an add-on. */
@Composable
private fun ExtensionDetailsDialog(
    item: ExtItem,
    browser: BrowserController,
    onOpenTab: () -> Unit,
    onClose: () -> Unit,
) {
    val lines = (item.origins.map { describeOrigin(it) } + item.permissions.map { describePermission(it) })
        .distinct()
    val privateOn = browser.extensions.allowsInPrivate(item.id)
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ExtensionIcon(item.icon, 34.dp)
                Spacer(Modifier.width(10.dp))
                Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val meta = listOf(
                    if (item.version.isNotBlank()) "Version " + item.version else "",
                    item.creator,
                ).filter { it.isNotBlank() }.joinToString("  \u00b7  ")
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.description.isNotBlank()) {
                    Text(item.description)
                }
                if (lines.isNotEmpty()) {
                    Text(
                        "Permissions",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    for (line in lines) {
                        Text("\u2022 " + line, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Allow in private tabs",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Switch(
                        checked = privateOn,
                        onCheckedChange = { browser.extensions.setAllowedInPrivate(item, it) },
                    )
                }
                val home = item.homepageUrl
                if (!home.isNullOrBlank()) {
                    TextButton(onClick = { onClose(); browser.newTab(home); onOpenTab() }) {
                        AppIcon("open_in_app", size = 18.dp, fallback = "\u2197")
                        Spacer(Modifier.width(6.dp))
                        Text("Open homepage")
                    }
                }
                val amo = item.amoUrl
                if (!amo.isNullOrBlank()) {
                    TextButton(onClick = { onClose(); browser.newTab(amo); onOpenTab() }) {
                        AppIcon("open_in_app", size = 18.dp, fallback = "\u2197")
                        Spacer(Modifier.width(6.dp))
                        Text("Open add-on page")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** Manage extensions: the installed ones, and two ways to add more. */
@Composable
internal fun ExtensionsScreen(browser: BrowserController, onGetMore: () -> Unit, onOpenTab: () -> Unit) {
    val ext = browser.extensions
    LaunchedEffect(Unit) { ext.refresh() }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onGetMore, modifier = Modifier.fillMaxWidth()) {
            AppIcon("search", size = 18.dp)
            Spacer(Modifier.width(6.dp))
            Text("Find extensions for Android")
        }
        OutlinedButton(
            onClick = {
                browser.newTab("https://addons.mozilla.org/android/")
                onOpenTab()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            AppIcon("open_in_app", size = 18.dp, fallback = "\u2197")
            Spacer(Modifier.width(6.dp))
            Text("Open addons.mozilla.org")
        }
        val busy = ext.busy
        if (busy != null) {
            Text(busy, color = MaterialTheme.colorScheme.primary)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ext.installed.isEmpty()) {
                item {
                    EmptyState(
                        icon = "extension",
                        title = "No extensions yet",
                        message = "An ad blocker such as uBlock Origin is a good first choice.",
                    )
                }
            }
            items(ext.installed, key = { it.id }) { item -> InstalledRow(item, browser, onOpenTab) }
        }
    }
}

/** Add-ons from Mozilla's add-on site that work on Android. */
@Composable
internal fun ExtensionStoreScreen(browser: BrowserController) {
    val ctx = LocalContext.current
    val ext = browser.extensions
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AmoAddon>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) { ext.refresh() }
    LaunchedEffect(query) {
        loading = true
        if (query.isBlank()) {
            val blocker = Amo.bySlug("ublock-origin")
            val popular = Amo.popular()
            results = listOfNotNull(blocker) + popular.filter { it.slug != "ublock-origin" }
        } else {
            delay(400)
            results = Amo.search(query.trim())
        }
        loading = false
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("Search extensions for Android") },
            leadingIcon = { AppIcon("search", size = 20.dp) },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { query = "" }) {
                        AppIcon("close", size = 16.dp, fallback = "\u2715", contentDescription = "Clear search")
                    }
                }
            } else {
                null
            },
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        val busy = ext.busy
        if (busy != null) {
            Text(busy, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        } else if (results.isEmpty()) {
            EmptyState(
                icon = "search",
                title = "No extensions found",
                message = "Check your connection or try another word.",
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(results, key = { it.slug }) { a ->
                val have = ext.isInstalled(a.guid)
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.name, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val meta = listOf(usersText(a.users), if (a.slug == "ublock-origin") "Recommended ad blocker" else "")
                                .filter { it.isNotBlank() }
                                .joinToString("  \u00b7  ")
                            if (meta.isNotBlank()) {
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        if (have) {
                            OutlinedButton(onClick = {}, enabled = false) {
                                AppIcon("star_filled", size = 18.dp, fallback = "\u2713")
                                Spacer(Modifier.width(6.dp))
                                Text("Added")
                            }
                        } else {
                            Button(
                                enabled = busy == null,
                                onClick = {
                                    ext.install(a.xpiUrl, a.name) { err ->
                                        Toast.makeText(
                                            ctx,
                                            if (err == null) a.name + " added" else "Could not add: " + err,
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                },
                            ) {
                                AppIcon("new_tab", size = 18.dp, fallback = "+")
                                Spacer(Modifier.width(6.dp))
                                Text("Add")
                            }
                        }
                    }
                    if (a.summary.isNotBlank()) {
                        Text(
                            a.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                HorizontalDivider()
            }
        }
    }
}
