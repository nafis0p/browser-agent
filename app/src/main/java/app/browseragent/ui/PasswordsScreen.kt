package app.browseragent.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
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

/**
 * The password manager screen. It opens only after the phone lock is confirmed (when the phone has
 * one). Passwords are shown hidden; copying one clears the clipboard again after 30 seconds.
 */
@Composable
internal fun PasswordsScreen(prefs: AppPrefs, browser: BrowserController, onOpenSite: () -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val store = remember { Passwords.get(ctx) }
    var unlocked by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var viewing by remember { mutableStateOf<Login?>(null) }
    var editing by remember { mutableStateOf<Login?>(null) }
    var creating by remember { mutableStateOf(false) }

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
        clipboard.setText(AnnotatedString(text))
        Toast.makeText(ctx, what + " copied. It is removed from the clipboard in 30 seconds.", Toast.LENGTH_SHORT).show()
        Handler(Looper.getMainLooper()).postDelayed({ clipboard.setText(AnnotatedString("")) }, 30_000)
    }

    val shown = store.items.filter {
        query.isBlank() || it.origin.contains(query, ignoreCase = true) || it.username.contains(query, ignoreCase = true)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!store.available) {
                        Text(
                            "The secure storage of this phone is not available, so passwords cannot be saved.",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Offer to save passwords",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        InfoButton(
                            "After you log in on a site, the browser asks whether to keep the password.",
                            alignToEnd = true,
                        )
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = prefs.offerToSavePasswords, onCheckedChange = { prefs.chooseOfferToSave(it) })
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Autofill", style = MaterialTheme.typography.titleMedium)
                    for ((mode, title, sub) in listOf(
                        Triple("ask", "Ask me first", "A small bar appears when a page has a login form with a saved login."),
                        Triple("auto", "Fill at once", "When one login is saved for the site, it is filled without asking."),
                        Triple("off", "Never", "Saved logins are not offered on pages; you can still open the site from this list."),
                    )) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { prefs.chooseAutofillMode(mode) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = prefs.autofillMode == mode,
                                onClick = { prefs.chooseAutofillMode(mode) },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Button(onClick = { creating = true }, modifier = Modifier.fillMaxWidth()) {
                        AppIcon("new_tab", size = 18.dp, fallback = "+")
                        Spacer(Modifier.width(6.dp))
                        Text("Add a password")
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("Search passwords") },
                        leadingIcon = { AppIcon("search", size = 20.dp) },
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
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
                Row(
                    Modifier.fillMaxWidth().clickable { viewing = l }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(hostOf(l.origin), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            l.username.ifBlank { "(no user name)" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text("\u2022\u2022\u2022\u2022\u2022\u2022", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    AppIcon(
                        "chevron-right",
                        size = 16.dp,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        fallback = "\u203a",
                    )
                }
                HorizontalDivider()
            }
            if (store.never.isNotEmpty()) {
                item {
                    Column(Modifier.padding(top = 16.dp)) {
                        Text("Never offer to save for", style = MaterialTheme.typography.titleSmall)
                        for (o in store.never.toList()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(hostOf(o), Modifier.weight(1f))
                                TextButton(onClick = { store.removeNever(o) }) {
                                    AppIcon("delete_bin", size = 18.dp, fallback = "\ud83d\uddd1")
                                    Spacer(Modifier.width(6.dp))
                                    Text("Remove")
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    // One saved login: user name, hidden password, and what can be done with it.
    val v = viewing
    if (v != null) {
        var reveal by remember(v.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text(hostOf(v.origin)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("User name", style = MaterialTheme.typography.labelMedium)
                    Text(v.username.ifBlank { "(none)" })
                    Text("Password", style = MaterialTheme.typography.labelMedium)
                    Text(if (reveal) v.password else "\u2022".repeat(v.password.length.coerceIn(6, 24)))
                    Row {
                        TextButton(onClick = { reveal = !reveal }) {
                            AppIcon(if (reveal) "eye-slashed" else "eye", size = 18.dp, fallback = "\u25c9")
                            Spacer(Modifier.width(6.dp))
                            Text(if (reveal) "Hide" else "Show")
                        }
                        TextButton(onClick = { copySecret(v.password, "Password") }) {
                            AppIcon("copy", size = 16.dp, fallback = "\ud83d\udccb")
                            Spacer(Modifier.width(4.dp))
                            Text("Copy password")
                        }
                    }
                    Row {
                        TextButton(onClick = { copySecret(v.username, "User name") }) {
                            AppIcon("copy", size = 16.dp, fallback = "\ud83d\udccb")
                            Spacer(Modifier.width(4.dp))
                            Text("Copy user")
                        }
                        TextButton(
                            onClick = {
                                viewing = null
                                browser.load(v.origin)
                                onOpenSite()
                            },
                        ) {
                            AppIcon("open_in_app", size = 16.dp, fallback = "\u2197")
                            Spacer(Modifier.width(4.dp))
                            Text("Open site")
                        }
                    }
                    Row {
                        TextButton(
                            onClick = {
                                editing = v
                                viewing = null
                            },
                        ) {
                            AppIcon("edit", size = 18.dp, fallback = "\u270e")
                            Spacer(Modifier.width(6.dp))
                            Text("Edit")
                        }
                        TextButton(
                            onClick = {
                                store.remove(v.id)
                                viewing = null
                            },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            AppIcon("delete_bin", size = 16.dp, fallback = "\ud83d\uddd1")
                            Spacer(Modifier.width(4.dp))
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
        fun close() {
            editing = null
            creating = false
        }
        AlertDialog(
            onDismissRequest = { close() },
            title = { Text(if (e == null) "Add a password" else "Change password") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val siteKb = formNext()
                    OutlinedTextField(
                        value = site,
                        onValueChange = { site = it },
                        singleLine = true,
                        label = { Text("Site address") },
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
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = passKb.options,
                        keyboardActions = passKb.actions,
                    )
                    Row {
                        TextButton(onClick = { show = !show }) {
                            AppIcon(if (show) "eye-slashed" else "eye", size = 18.dp, fallback = "\u25c9")
                            Spacer(Modifier.width(6.dp))
                            Text(if (show) "Hide" else "Show")
                        }
                        TextButton(
                            onClick = {
                                pass = Passwords.generate()
                                show = true
                            },
                        ) {
                            AppIcon("sparkles", size = 18.dp, fallback = "\u2728")
                            Spacer(Modifier.width(6.dp))
                            Text("Make a strong one")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = site.isNotBlank() && pass.isNotEmpty(),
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
