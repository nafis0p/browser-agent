package app.browseragent.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.browseragent.browser.BrowserController
import app.browseragent.browser.SitePermissions
import app.browseragent.browser.SiteSettings

/** Whether the site panel (the shield in the address bar) is open. */
object SiteInfoState {
    var open by mutableStateOf(false)
}

@Composable
internal fun PermissionRow(
    label: String,
    value: String,
    icon: String = "",
    fallback: String = "",
    onPick: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon.isNotEmpty()) {
                AppIcon(icon, size = 18.dp, tint = MaterialTheme.colorScheme.primary, fallback = fallback)
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = MaterialTheme.typography.titleSmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((v, name) in listOf("" to "Ask", "allow" to "Allow", "block" to "Block")) {
                FilterChip(selected = value == v, onClick = { onPick(v) }, label = { Text(name) })
            }
        }
    }
}

/**
 * What the shield in the address bar opens: whether the connection is encrypted, and site-specific
 * settings, each on its own page: permissions (location, camera, microphone, notifications),
 * cookies and site data, and app redirects.
 */
@Composable
internal fun SiteInfoDialog(browser: BrowserController) {
    if (!SiteInfoState.open) return
    val ctx = LocalContext.current
    val tab = browser.current
    val url = tab.url
    val site = SitePermissions.siteOf(url)
    val perms = remember { SitePermissions.get(ctx) }
    val settings = browser.siteSettings
    var page by remember(site) { mutableStateOf("root") }
    var confirmClear by remember { mutableStateOf(false) }
    val blocked = settings.blockCookies(site)
    val cookieMode = settings.cookieMode(site)
    val forgetOnClose = settings.forgetOnClose(site)
    val redirect = settings.appRedirect(site)

    fun close() {
        SiteInfoState.open = false
    }

    // Firefox keeps its own memory of answers; it is cleared so the choice made here counts.
    fun choose(kind: String, value: String) {
        perms.set(site, kind, value)
        browser.extensions.siteData.forgetFirefoxPermissions(site)
    }

    fun chooseCookieMode(mode: String) {
        settings.chooseCookieMode(site, mode)
        if (mode == "all" || mode == "third") {
            browser.extensions.siteData.clearCookiesAndData(site) { ok ->
                Toast.makeText(
                    ctx,
                    if (ok) "Cookies cleared on this site" else "Cookie choice saved",
                    Toast.LENGTH_SHORT,
                ).show()
                if (ok) browser.reload()
            }
        } else {
            val message = when (mode) {
                "allow" -> "Cookies allowed on this site"
                else -> "Using the browser cookie setting"
            }
            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun chooseForgetOnClose(forget: Boolean) {
        settings.chooseForgetOnClose(site, forget)
        Toast.makeText(
            ctx,
            if (forget) "This site's data will be cleared when you leave or close it" else "This site's data will be kept",
            Toast.LENGTH_SHORT,
        ).show()
    }

    if (page != "root") {
        BackHandler { page = "root" }
    }

    val title = when (page) {
        "permissions" -> "Site permissions"
        "cookies" -> "Cookies and site data"
        "redirects" -> "App redirects"
        else -> site.ifBlank { "This page" }
    }

    AlertDialog(
        onDismissRequest = { if (page != "root") page = "root" else close() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (page != "root") {
                    IconButton(onClick = { page = "root" }) {
                        AppIcon(
                            "arrow-back",
                            size = 22.dp,
                            fallback = "\u2190",
                            contentDescription = "Back to site info",
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                }
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (page) {
                    "permissions" -> {
                        Text(
                            "What this site may use on your phone. These choices apply only to " + site + ".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        PermissionRow(
                            "Location",
                            perms.get(site, "location"),
                            icon = "location",
                            fallback = "\ud83d\udccd",
                        ) { choose("location", it) }
                        PermissionRow(
                            "Camera",
                            perms.get(site, "camera"),
                            icon = "camera",
                            fallback = "\ud83d\udcf7",
                        ) { choose("camera", it) }
                        PermissionRow(
                            "Microphone",
                            perms.get(site, "microphone"),
                            icon = "microphone",
                            fallback = "\ud83c\udfa4",
                        ) { choose("microphone", it) }
                        PermissionRow(
                            "Notifications",
                            perms.get(site, "notifications"),
                            icon = "notification",
                            fallback = "\ud83d\udd14",
                        ) { choose("notifications", it) }
                        TextButton(
                            onClick = {
                                perms.reset(site)
                                browser.extensions.siteData.forgetFirefoxPermissions(site)
                                Toast.makeText(ctx, "Permissions reset", Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            AppIcon("refresh", size = 18.dp, fallback = "\u21bb")
                            Spacer(Modifier.width(6.dp))
                            Text("Reset all permissions")
                        }
                    }
                    "cookies" -> {
                        Text(
                            "Choose how cookies and site data are handled for " + site + ". These choices apply only to this site.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CookieModeRow(
                            title = "Use the browser setting",
                            description = "Follows Settings > Privacy & security > Cookies and site data.",
                            selected = cookieMode.isEmpty(),
                            onClick = { chooseCookieMode("") },
                        )
                        CookieModeRow(
                            title = "Block all cookies",
                            description = "Cookies and stored data of this site are removed after each load and when you leave it.",
                            selected = cookieMode == "all",
                            onClick = { chooseCookieMode("all") },
                        )
                        CookieModeRow(
                            title = "Block third-party cookies",
                            description = "Cookies and stored data of this site are removed after each load and when you leave it, so other sites cannot keep using them.",
                            selected = cookieMode == "third",
                            onClick = { chooseCookieMode("third") },
                        )
                        CookieModeRow(
                            title = "Allow all cookies",
                            description = "This site can keep cookies and stored data until you clear them.",
                            selected = cookieMode == "allow",
                            onClick = { chooseCookieMode("allow") },
                        )
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Forget me when I close the site", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Cookies and site data of this site are removed when you leave it, close its tab or close the browser.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(checked = forgetOnClose, onCheckedChange = { chooseForgetOnClose(it) })
                        }
                        OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) {
                            AppIcon("delete_bin", size = 18.dp, fallback = "\ud83d\uddd1")
                            Spacer(Modifier.width(6.dp))
                            Text("Clear cookies and site data")
                        }
                        Text(
                            "Clearing removes the cookies, stored data and cached files of this site. You will be logged out. Saved passwords stay.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    "redirects" -> RedirectsPage(site, redirect, settings)
                    else -> RootPage(tab.isPrivate, url, site, blocked, cookieMode, forgetOnClose, redirect) { page = it }
                }
            }
        },
        confirmButton = { TextButton(onClick = { close() }) { Text("Close") } },
    )

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear data of " + site + "?") },
            text = {
                Text(
                    "The cookies, stored data and cached files of this site are removed. You will be logged out of it. Saved passwords stay.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        browser.extensions.siteData.clearCookiesAndData(site) { ok ->
                            Toast.makeText(
                                ctx,
                                if (ok) "Cookies and site data cleared" else "Could not clear the data",
                                Toast.LENGTH_SHORT,
                            ).show()
                            if (ok) browser.reload()
                        }
                        close()
                    },
                ) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RootPage(
    privateTab: Boolean,
    url: String,
    site: String,
    blocked: Boolean,
    cookieMode: String,
    forgetOnClose: Boolean,
    redirect: String,
    onOpen: (String) -> Unit,
) {
    Text(
        when {
            url.startsWith("https") -> "The connection to this site is encrypted (https)."
            url.startsWith("http") -> "Not secure: this connection is not encrypted. Do not enter passwords or card numbers here."
            else -> "This page does not come from the internet (for example a saved page)."
        },
        style = MaterialTheme.typography.bodyMedium,
    )
    if (privateTab) {
        Text(
            "This is a private tab: its cookies and data are deleted when the private tabs are closed.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (site.isNotBlank()) {
        HorizontalDivider()
        InfoRow(
            icon = "sheild",
            fallback = "\ud83d\udee1",
            title = "Site permissions",
            summary = "Location, camera, microphone and notifications",
        ) { onOpen("permissions") }
        InfoRow(
            icon = "save",
            fallback = "\ud83c\udf6a",
            title = "Cookies and site data",
            summary = when {
                blocked && forgetOnClose -> "Blocked on this site \u00b7 forgets when you leave"
                blocked -> "Blocked on this site"
                cookieMode == "allow" -> if (forgetOnClose) "Allowed \u00b7 forgets when you leave" else "Allowed on this site"
                forgetOnClose -> "Uses the global setting \u00b7 forgets when you leave"
                else -> "Uses the global cookie setting"
            },
        ) { onOpen("cookies") }
        InfoRow(
            icon = "open_in_app",
            fallback = "\u2197",
            title = "App redirects",
            summary = redirectSummary(redirect),
        ) { onOpen("redirects") }
    }
}

@Composable
private fun InfoRow(
    icon: String,
    fallback: String,
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(icon, size = 18.dp, tint = cs.onPrimaryContainer, fallback = fallback)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AppIcon("arrow-forward", size = 18.dp, tint = cs.onSurfaceVariant, fallback = "\u203a")
        }
    }
}

@Composable
private fun CookieModeRow(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) cs.secondaryContainer else cs.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(description, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RedirectsPage(site: String, mode: String, settings: SiteSettings) {
    val cs = MaterialTheme.colorScheme
    val options = listOf(
        Triple("", "Use the global setting", "Follows Settings > Privacy & security > Opening links in apps."),
        Triple(
            "stop",
            "Stop app redirects",
            "Keep links on this site in the browser. If a link can only open in an app, its web page is opened instead.",
        ),
        Triple("ask", "Ask each time", "Ask before a link on this site opens another app."),
        Triple("open", "Open apps automatically", "Open links of this site in their app without asking."),
    )
    Text(
        "Links from this site that try to open another app. These choices apply only to " + site + ".",
        style = MaterialTheme.typography.bodySmall,
        color = cs.onSurfaceVariant,
    )
    for ((value, label, desc) in options) {
        val selected = mode == value
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (selected) cs.secondaryContainer else cs.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth().clickable { settings.chooseAppRedirect(site, value) },
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected, onClick = { settings.chooseAppRedirect(site, value) })
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.titleSmall)
                    Text(desc, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

private fun redirectSummary(mode: String): String = when (mode) {
    "stop" -> "App redirects stopped on this site"
    "ask" -> "Ask before opening apps"
    "open" -> "Open links in apps automatically"
    else -> "Uses the global setting"
}
