package app.browseragent.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.browseragent.browser.BrowserController
import app.browseragent.browser.Login
import app.browseragent.browser.Passwords
import app.browseragent.data.AppPrefs
import kotlinx.coroutines.delay

/**
 * The password manager screen. It opens only after the phone lock is confirmed (when the phone has
 * one). Passwords are shown hidden; copying one clears the clipboard again after 30 seconds.
 */
@Composable
internal fun PasswordsScreen(prefs: AppPrefs, browser: BrowserController, onOpenSite: () -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val store = remember { Passwords.get(ctx) }
    val clipboardHandler = remember { Handler(Looper.getMainLooper()) }
    var clearClipboard by remember { mutableStateOf<Runnable?>(null) }
    var unlocked by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var viewing by remember { mutableStateOf<Login?>(null) }
    var editing by remember { mutableStateOf<Login?>(null) }
    var creating by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { clearClipboard?.let { clipboardHandler.removeCallbacks(it) } }
    }

    val keyguard = remember { ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager }
    val unlock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) unlocked = true
    }
    fun askUnlock() {
        val intent = keyguard?.createConfirmDeviceCredentialIntent("Passwords", "Confirm your phone lock to see your passwords")
        if (intent == null) unlocked = true else unlock.launch(intent)
    }
    LaunchedEffect(Unit) { askUnlock() }

    if (!unlocked) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AppIcon("key", size = 48.dp, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(14.dp))
            Text("Your passwords are locked", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Confirm your phone lock to see and manage saved passwords.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            Button(onClick = { askUnlock() }) {
                AppIcon("key", size = 18.dp, fallback = "\ud83d\udd11")
                Spacer(Modifier.width(6.dp))
                Text("Unlock")
            }
        }
        return
    }

    fun copySecret(text: String, what: String) {
        if (text.isEmpty()) return
        clipboard.setText(AnnotatedString(text))
        clearClipboard?.let { clipboardHandler.removeCallbacks(it) }
        val task = object : Runnable {
            override fun run() {
                runCatching {
                    if (clipboard.getText()?.text == text) clipboard.setText(AnnotatedString(""))
                }
                if (clearClipboard === this) clearClipboard = null
            }
        }
        clearClipboard = task
        clipboardHandler.postDelayed(task, 30_000)
        Toast.makeText(ctx, what + " copied. It is removed from the clipboard in 30 seconds.", Toast.LENGTH_SHORT).show()
    }

    val shown = store.items.filter {
        query.isBlank() || it.origin.contains(query, ignoreCase = true) || it.username.contains(query, ignoreCase = true)
    }
    val cs = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 6.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!store.available) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = cs.errorContainer,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppIcon(
                                    "warning",
                                    size = 20.dp,
                                    tint = cs.onErrorContainer,
                                    fallback = "\u26a0",
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "The secure storage of this phone is not available, so passwords cannot be saved.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onErrorContainer,
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = cs.surfaceContainer,
                        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.42f)),
                        tonalElevation = 1.dp,
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SettingsIconBadge("key", fallback = "\ud83d\udd11", size = 38.dp, iconSize = 19.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "Offer to save passwords",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        "Ask after you log in on a site",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                InfoButton(
                                    "After you log in on a site, the browser asks whether to keep the password. " +
                                        "A private tab never offers to save.",
                                    alignToEnd = true,
                                )
                                Spacer(Modifier.width(4.dp))
                                Switch(
                                    checked = prefs.offerToSavePasswords,
                                    onCheckedChange = { prefs.chooseOfferToSave(it) },
                                )
                            }
                            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.35f))
                            Text(
                                "Autofill on login pages",
                                Modifier.padding(horizontal = 2.dp),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            for ((mode, title, sub) in listOf(
                                Triple("ask", "Ask me first", "A small bar appears when a page has a login form with a saved login."),
                                Triple("auto", "Fill at once", "When one login is saved for the site, it is filled without asking."),
                                Triple("off", "Never", "Saved logins are not offered on pages; you can still open the site from this list."),
                            )) {
                                val selected = prefs.autofillMode == mode
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (selected) cs.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                                        .clickable { prefs.chooseAutofillMode(mode) }
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = { prefs.chooseAutofillMode(mode) },
                                    )
                                    Column(Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(
                                            title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (selected) FontWeight.Medium else null,
                                        )
                                        Text(
                                            sub,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { creating = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        AppIcon("new_tab", size = 18.dp, fallback = "+")
                        Spacer(Modifier.width(8.dp))
                        Text("Add a password")
                    }

                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("Search saved logins") },
                        leadingIcon = { AppIcon("search", size = 20.dp) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                Box(
                                    Modifier.size(36.dp).clip(CircleShape).clickable { query = "" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AppIcon(
                                        "close",
                                        size = 18.dp,
                                        tint = cs.onSurfaceVariant,
                                        fallback = "\u2715",
                                        contentDescription = "Clear search",
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (store.items.isNotEmpty() && shown.isNotEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Saved logins",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (query.isBlank()) store.items.size.toString() else shown.size.toString() + " of " + store.items.size,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }

            if (shown.isEmpty()) {
                item {
                    if (store.items.isEmpty()) {
                        EmptyState(
                            icon = "key",
                            title = "No saved passwords yet",
                            message = "Tap Add a password to save one, or log in on a site and choose to save it when asked.",
                        )
                    } else {
                        EmptyState(
                            icon = "search",
                            title = "No password matches",
                            message = "Try a different site or user name.",
                        )
                    }
                }
            }

            items(shown, key = { it.id }) { l ->
                PasswordRow(l) { viewing = l }
            }

            if (store.never.isNotEmpty()) {
                item {
                    Surface(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = cs.surfaceContainer,
                        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.35f)),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AppIcon("sheild", size = 18.dp, tint = cs.onSurfaceVariant, fallback = "\ud83d\udee1\ufe0f")
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Never offer to save for",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            for (o in store.never.toList()) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        hostOf(o),
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Box(
                                        Modifier.size(40.dp).clip(CircleShape).clickable { store.removeNever(o) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AppIcon(
                                            "delete_bin",
                                            size = 18.dp,
                                            tint = cs.error,
                                            fallback = "\ud83d\uddd1",
                                            contentDescription = "Stop ignoring " + hostOf(o),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    // One saved login: user name and password in fields with their own action icons.
    val v = viewing
    if (v != null) {
        var reveal by remember(v.id) { mutableStateOf(false) }
        var copied by remember(v.id) { mutableStateOf("") }
        var copySeq by remember(v.id) { mutableStateOf(0) }
        LaunchedEffect(copySeq) {
            if (copySeq > 0) {
                delay(1600)
                copied = ""
            }
        }
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsIconBadge("key", fallback = "\ud83d\udd11", size = 36.dp, iconSize = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            hostOf(v.origin),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            v.origin,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = v.username,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text("User name") },
                        placeholder = { Text("(no user name)") },
                        trailingIcon = {
                            if (v.username.isNotBlank()) {
                                FieldActionIcon(
                                    icon = if (copied == "user") "check" else "copy",
                                    description = if (copied == "user") "User name copied" else "Copy user name",
                                    tint = if (copied == "user") cs.primary else cs.onSurfaceVariant,
                                    fallback = if (copied == "user") "\u2713" else "\ud83d\udccb",
                                    onClick = {
                                        copySecret(v.username, "User name")
                                        copied = "user"
                                        copySeq++
                                    },
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = v.password,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text("Password") },
                        visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FieldActionIcon(
                                    icon = if (reveal) "eye-slashed" else "eye",
                                    description = if (reveal) "Hide password" else "Show password",
                                    fallback = "\u25c9",
                                    onClick = { reveal = !reveal },
                                )
                                FieldActionIcon(
                                    icon = if (copied == "pass") "check" else "copy",
                                    description = if (copied == "pass") "Password copied" else "Copy password",
                                    tint = if (copied == "pass") cs.primary else cs.onSurfaceVariant,
                                    fallback = if (copied == "pass") "\u2713" else "\ud83d\udccb",
                                    onClick = {
                                        copySecret(v.password, "Password")
                                        copied = "pass"
                                        copySeq++
                                    },
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewing = null
                                browser.load(v.origin)
                                onOpenSite()
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            AppIcon("open_in_app", size = 16.dp, fallback = "\u2197")
                            Spacer(Modifier.width(6.dp))
                            Text("Open site", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                editing = v
                                viewing = null
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            AppIcon("edit", size = 16.dp, fallback = "\u270e")
                            Spacer(Modifier.width(6.dp))
                            Text("Edit", maxLines = 1)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = {
                                store.remove(v.id)
                                viewing = null
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = cs.error),
                        ) {
                            AppIcon("delete_bin", size = 16.dp, fallback = "\ud83d\uddd1")
                            Spacer(Modifier.width(6.dp))
                            Text("Delete")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { viewing = null }) { Text("Close") } },
        )
    }

    // Add or change a login. A strong password can be made with one tap.
    val e = editing
    if (creating || e != null) {
        var site by remember(e?.id, creating) { mutableStateOf(e?.origin ?: "https://") }
        var user by remember(e?.id, creating) { mutableStateOf(e?.username ?: "") }
        var pass by remember(e?.id, creating) { mutableStateOf(e?.password ?: "") }
        var show by remember(e?.id, creating) { mutableStateOf(false) }
        var siteTouched by remember(e?.id, creating) { mutableStateOf(false) }
        fun close() {
            editing = null
            creating = false
        }
        val siteValid = siteLooksValid(site)
        val siteError = siteTouched && !siteValid
        AlertDialog(
            onDismissRequest = { close() },
            title = { Text(if (e == null) "Add a password" else "Edit login") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val siteKb = formNext()
                    OutlinedTextField(
                        value = site,
                        onValueChange = {
                            site = it
                            siteTouched = true
                        },
                        singleLine = true,
                        label = { Text("Site address") },
                        placeholder = { Text("https://example.com") },
                        isError = siteError,
                        supportingText = if (siteError) {
                            { Text("Enter a site address, for example example.com") }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = siteKb.options,
                        keyboardActions = siteKb.actions,
                    )
                    val userKb = formNext()
                    OutlinedTextField(
                        value = user,
                        onValueChange = { user = it },
                        singleLine = true,
                        label = { Text("User name or email") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = userKb.options,
                        keyboardActions = userKb.actions,
                    )
                    val passKb = formDone()
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        singleLine = true,
                        label = { Text("Password") },
                        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FieldActionIcon(
                                    icon = if (show) "eye-slashed" else "eye",
                                    description = if (show) "Hide password" else "Show password",
                                    fallback = "\u25c9",
                                    onClick = { show = !show },
                                )
                                FieldActionIcon(
                                    icon = "sparkles",
                                    description = "Make a strong password",
                                    tint = cs.primary,
                                    fallback = "\u2728",
                                    onClick = {
                                        pass = Passwords.generate()
                                        show = true
                                    },
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = passKb.options,
                        keyboardActions = passKb.actions,
                    )
                    Text(
                        "Tap the sparkle icon to make a strong random password.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = siteValid && pass.isNotEmpty(),
                    onClick = {
                        if (e == null) store.add(site, user, pass) else store.update(e.id, site, user, pass)
                        close()
                    },
                ) {
                    AppIcon("save", size = 18.dp, fallback = "\ud83d\udcbe")
                    Spacer(Modifier.width(6.dp))
                    Text("Save")
                }
            },
            dismissButton = { TextButton(onClick = { close() }) { Text("Cancel") } },
        )
    }
}

/** A square-ish icon action that sits inside a text field. */
@Composable
private fun FieldActionIcon(
    icon: String,
    description: String,
    onClick: () -> Unit,
    tint: Color = LocalContentColor.current,
    fallback: String = "",
) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, size = 20.dp, tint = tint, fallback = fallback, contentDescription = description)
    }
}

@Composable
private fun PasswordRow(login: Login, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.35f)),
        tonalElevation = 1.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsIconBadge("key", fallback = "\ud83d\udd11", size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    hostOf(login.origin),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    login.username.ifBlank { "(no user name)" },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AppIcon(
                "chevron-right",
                size = 18.dp,
                tint = cs.onSurfaceVariant,
                fallback = "\u203a",
                contentDescription = "Open saved login",
            )
        }
    }
}

/** True when the text looks like a web address (a missing scheme is treated as https). */
private fun siteLooksValid(input: String): Boolean {
    val raw = input.trim()
    if (raw.isEmpty()) return false
    val full = if (raw.contains("://")) raw else "https://$raw"
    val scheme = full.substringBefore("://").lowercase()
    if (scheme != "https" && scheme != "http") return false
    val host = full.substringAfter("://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .substringAfterLast('@')
    if (host.isEmpty() || host.any { it.isWhitespace() }) return false
    val name = host.substringBefore(':')
    return name.any { it.isLetterOrDigit() }
}
