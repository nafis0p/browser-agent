package app.browseragent.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.browseragent.agent.AgentViewModel
import app.browseragent.agent.PdfHub
import app.browseragent.agent.Transcript
import app.browseragent.agent.VideoHub
import app.browseragent.browser.AppLinkHub
import app.browseragent.browser.BrowserController
import app.browseragent.browser.Login
import app.browseragent.browser.LoginHub
import kotlinx.coroutines.launch

/**
 * Every dialog that can appear on top of any screen. The screens call only this, so a new dialog
 * is added here and nowhere else. onOpenAi opens the AI panel.
 */
@Composable
internal fun GlobalDialogs(vm: AgentViewModel, browser: BrowserController, onOpenAi: () -> Unit) {
    val ctx = LocalContext.current
    SideEffect {
        LoginHub.attach(ctx)
        AppLinkHub.attach(ctx)
        AiLinks.attach(ctx, browser)
        browser.extensions.enableWebNotifications(ctx)
    }

    // The AI asks for approval before a sensitive action.
    val ask = vm.pendingConfirm
    if (ask != null) {
        AlertDialog(
            onDismissRequest = { vm.answerConfirm(false) },
            title = { Text("Confirm action") },
            text = { Text(ask) },
            confirmButton = { TextButton(onClick = { vm.answerConfirm(true) }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { vm.answerConfirm(false) }) { Text("Deny") } },
        )
    }

    // Long press on a link or an image.
    ContextMenuDialog(browser)

    // An extension is about to be installed: the user decides.
    ExtensionPromptDialog(browser)

    // A file is downloading and the user chooses its name and place.
    DownloadAskDialog(browser)

    // Questions from pages: alert, confirm, dropdown lists, file picker, permissions.
    BrowserPromptHost(browser)

    // The shield in the address bar: site permissions and clearing the data of the site.
    SiteInfoDialog(browser)

    // A link that belongs to another app: open it there?
    OpenInAppDialog()

    // A link in an AI answer was tapped: where should it open?
    AiLinkDialog()

    // The Ask AI button on a video was tapped.
    AskVideoDialog(vm, onOpenAi)

    // The Ask about PDF action was tapped.
    AskPdfDialog(vm, onOpenAi)

    // After a login: keep the password?
    SavePasswordDialog()

    // A page with a login form that has saved logins.
    FillOfferBar(browser)

    // A preview of a long-pressed link or image, or of a web search for selected text.
    PreviewPage(browser)
}

/** A link in an AI answer: open it in this tab, a new tab or a private tab, and maybe remember the choice. */
@Composable
private fun AiLinkDialog() {
    val url = AiLinks.pending ?: return
    var always by remember(url) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { AiLinks.cancel() },
        title = { Text("Open this link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(shortUrl(url).take(140), style = MaterialTheme.typography.bodyMedium)
                for ((how, icon, label) in listOf(
                    Triple("this", "globe", "This tab"),
                    Triple("new", "new_tab", "New tab"),
                    Triple("private", "incognito", "Private tab"),
                )) {
                    OutlinedButton(
                        onClick = {
                            if (always) AiLinks.chooseAction(how)
                            AiLinks.open(url, how)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AppIcon(icon, size = 18.dp, fallback = if (how == "private") "\ud83d\udd76" else "\ud83c\udf10")
                        Spacer(Modifier.width(8.dp))
                        Text(label)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clickable { always = !always },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = always, onCheckedChange = { always = it })
                    Text("Remember my choice and don't ask again", style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    "You can change this under Settings > Privacy & security.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { AiLinks.cancel() }) { Text("Cancel") } },
    )
}

/**
 * What the user wants to know about the video they tapped. The captions of that one video are read,
 * the AI panel opens, and the AI starts with the title, length and outline of the video already in
 * its message, so it does not have to look for them. When no captions can be read, the user can
 * still ask using the description of the video (and the AI is told that this is all it has).
 */
@Composable
private fun AskVideoDialog(vm: AgentViewModel, onOpenAi: () -> Unit) {
    val target = VideoHub.asking ?: return
    val scope = rememberCoroutineScope()
    var question by remember(target) { mutableStateOf("") }
    var busy by remember(target) { mutableStateOf(false) }
    var error by remember(target) { mutableStateOf<String?>(null) }
    var fallback by remember(target) { mutableStateOf("") }

    val privateBlocked = target.tab.isPrivate && !vm.prefs.aiInPrivate
    if (privateBlocked || !vm.prefs.agentEnabled) {
        AlertDialog(
            onDismissRequest = { VideoHub.dismiss() },
            title = { Text("Ask AI about this video") },
            text = {
                Text(
                    if (privateBlocked) {
                        "The AI is turned off in private tabs. Turn on \"AI in private tabs\" in Settings > AI settings > Behaviour & privacy."
                    } else {
                        "The AI is turned off (Settings > AI settings > Behaviour & privacy)."
                    },
                )
            },
            confirmButton = { TextButton(onClick = { VideoHub.dismiss() }) { Text("OK") } },
        )
        return
    }

    fun go(q: String, useDescription: Boolean = false) {
        if (busy) return
        if (vm.running) {
            error = "The AI is busy with another request. Wait for it to finish, or stop it."
            return
        }

        // No captions: the AI gets the description of the video and is told that this is all it has.
        if (useDescription) {
            VideoHub.clear()
            VideoHub.dismiss()
            onOpenAi()
            vm.send(
                q,
                "[The user tapped Ask AI on a video, but its captions could not be read, so you cannot know what is " +
                    "said in it. All you have is this text from the page (title and description): " + fallback +
                    "\nSay clearly that you could not see the captions, and answer only from this text.]",
            )
            return
        }

        busy = true
        error = null
        scope.launch {
            val json = VideoHub.load(target)
            if (!json.optBoolean("ok")) {
                busy = false
                error = json.optString("msg").ifBlank { "No captions could be read for this video." }
                fallback = json.optString("fallback")
                return@launch
            }
            val t = Transcript.from(target.page, json)
            if (t == null) {
                busy = false
                error = "No captions could be read for this video."
                return@launch
            }
            VideoHub.show(t)
            VideoHub.dismiss()
            onOpenAi()
            vm.send(
                q,
                "[The user tapped Ask AI on a video, and the app has read its captions. " + t.info() +
                    "\nYou already have the title, length and outline above, so do not call video_info. " +
                    "video_search, video_skim and video_read work on this video. Read only the parts you need.]",
            )
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) VideoHub.dismiss() },
        title = { Text("Ask AI about this video") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    target.title.ifBlank { "This video" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Text("Reading the captions\u2026")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(onClick = { go("Summarize this video.") }, label = { Text("Summarize") })
                        AssistChip(
                            onClick = { go("Give me the key points of this video, with the times.") },
                            label = { Text("Key points") },
                        )
                    }
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        placeholder = { Text("Or ask something") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 1,
                        maxLines = 4,
                    )
                    val err = error
                    if (err != null) {
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        if (fallback.isNotBlank()) {
                            OutlinedButton(
                                onClick = { go(question.trim().ifBlank { "What is this video about?" }, useDescription = true) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                AppIcon("sparkles", size = 18.dp, fallback = "\u2728")
                                Spacer(Modifier.width(6.dp))
                                Text("Ask using the video's description")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!busy) {
                TextButton(
                    enabled = question.isNotBlank(),
                    onClick = { go(question.trim()) },
                ) {
                    AppIcon("sparkles", size = 18.dp, fallback = "\u2728")
                    Spacer(Modifier.width(6.dp))
                    Text("Ask")
                }
            }
        },
        dismissButton = { if (!busy) TextButton(onClick = { VideoHub.dismiss() }) { Text("Cancel") } },
    )
}

/**
 * What the user wants to know about the PDF they tapped Ask about PDF on. The PDF's original bytes
 * are read through Firefox's viewer and their text is extracted, then the AI panel opens with the
 * title, page count and outline already in its message. When no text can be read, the user can ask
 * using only the title and address of the PDF (and the AI is told that this is all it has).
 */
@Composable
private fun AskPdfDialog(vm: AgentViewModel, onOpenAi: () -> Unit) {
    val target = PdfHub.asking ?: return
    val scope = rememberCoroutineScope()
    var question by remember(target) { mutableStateOf("") }
    var busy by remember(target) { mutableStateOf(false) }
    var error by remember(target) { mutableStateOf<String?>(null) }
    var canUseDetails by remember(target) { mutableStateOf(false) }

    val privateBlocked = target.tab.isPrivate && !vm.prefs.aiInPrivate
    if (privateBlocked || !vm.prefs.agentEnabled) {
        AlertDialog(
            onDismissRequest = { PdfHub.dismiss() },
            title = { Text("Ask AI about this PDF") },
            text = {
                Text(
                    if (privateBlocked) {
                        "The AI is turned off in private tabs. Turn on \"AI in private tabs\" in Settings > AI settings > Behaviour & privacy."
                    } else {
                        "The AI is turned off (Settings > AI settings > Behaviour & privacy)."
                    },
                )
            },
            confirmButton = { TextButton(onClick = { PdfHub.dismiss() }) { Text("OK") } },
        )
        return
    }

    fun go(q: String, useDetails: Boolean = false) {
        if (busy) return
        if (vm.running) {
            error = "The AI is busy with another request. Wait for it to finish, or stop it."
            return
        }
        val ask = q.trim().ifBlank { "What is this PDF about?" }

        // No readable text: the AI only gets the title and address of the document.
        if (useDetails) {
            PdfHub.clear()
            PdfHub.dismiss()
            onOpenAi()
            vm.send(
                ask,
                "[The user tapped Ask about PDF, but no text could be read from the PDF, so you cannot know what " +
                    "it says. All you have is this information about it: title \"" + target.title.ifBlank { "Untitled PDF" } +
                    "\", URL " + target.url + ".\nSay clearly that you could not read the PDF, and answer only from " +
                    "this information.]",
            )
            return
        }

        busy = true
        error = null
        scope.launch {
            val doc = PdfHub.load(target)
            if (doc == null) {
                busy = false
                error = "Could not read the text of this PDF (it may be scanned images, password protected, too large or still loading)."
                canUseDetails = true
                return@launch
            }
            PdfHub.show(doc)
            PdfHub.dismiss()
            onOpenAi()
            vm.send(
                ask,
                "[The user tapped Ask about PDF, and the app extracted the PDF's selectable text. " + doc.info() +
                    "\nYou already have the title, page count and outline above, so do not call pdf_info. " +
                    "pdf_search and pdf_read work on this PDF. Read only the pages you need.]",
            )
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) PdfHub.dismiss() },
        title = { Text("Ask AI about this PDF") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    target.title.ifBlank { "This PDF" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Text("Reading the PDF\u2026")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(onClick = { go("Summarize this PDF.") }, label = { Text("Summarize") })
                        AssistChip(
                            onClick = { go("Give me the key points of this PDF.") },
                            label = { Text("Key points") },
                        )
                    }
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        placeholder = { Text("Or ask something") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 1,
                        maxLines = 4,
                    )
                    val err = error
                    if (err != null) {
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        if (canUseDetails) {
                            OutlinedButton(
                                onClick = { go(question.ifBlank { "What is this PDF about?" }, useDetails = true) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                AppIcon("sparkles", size = 18.dp, fallback = "\u2728")
                                Spacer(Modifier.width(6.dp))
                                Text("Ask using the PDF's title and link")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!busy) {
                TextButton(
                    enabled = question.isNotBlank(),
                    onClick = { go(question) },
                ) {
                    AppIcon("sparkles", size = 18.dp, fallback = "\u2728")
                    Spacer(Modifier.width(6.dp))
                    Text("Ask")
                }
            }
        },
        dismissButton = { if (!busy) TextButton(onClick = { PdfHub.dismiss() }) { Text("Cancel") } },
    )
}

@Composable
private fun OpenInAppDialog() {
    val r = AppLinkHub.request ?: return
    AlertDialog(
        onDismissRequest = { AppLinkHub.answer(false) },
        title = { Text(if (r.label.isNotBlank()) "Open in " + r.label + "?" else "Open in another app?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (r.web) shortUrl(r.url).take(120) else "This link wants to open an app on your phone.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "You can turn this question off under Settings > Privacy & security.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { AppLinkHub.answer(true) }) { Text("Open") } },
        dismissButton = { TextButton(onClick = { AppLinkHub.answer(false) }) { Text(if (r.web) "Stay here" else "Cancel") } },
    )
}

@Composable
private fun SavePasswordDialog() {
    val sp = LoginHub.savePrompt ?: return
    val cs = MaterialTheme.colorScheme
    // A banner at the top of the screen, like Chrome's save-password prompt, instead of a dialog
    // that covers the page.
    Box(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.TopCenter) {
        Surface(
            Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } },
            shape = RoundedCornerShape(22.dp),
            color = cs.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 10.dp,
        ) {
            Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon("key", size = 19.dp, tint = cs.onPrimaryContainer, fallback = "\ud83d\udd11")
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (sp.update) "Update saved password?" else "Save password?",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            hostOf(sp.origin),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            sp.user.ifBlank { "(no user name)" } + "  \u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).clickable { LoginHub.declineSave(false) },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(
                            "close",
                            size = 18.dp,
                            tint = cs.onSurfaceVariant,
                            fallback = "\u2715",
                            contentDescription = "Do not save",
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { LoginHub.declineSave(true) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        AppIcon("sheild", size = 16.dp, fallback = "\ud83d\udee1\ufe0f")
                        Spacer(Modifier.width(4.dp))
                        Text("Never for this site", style = MaterialTheme.typography.labelMedium)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { LoginHub.declineSave(false) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        AppIcon("close", size = 16.dp, fallback = "\u2715")
                        Spacer(Modifier.width(4.dp))
                        Text("Not now")
                    }
                    Spacer(Modifier.width(4.dp))
                    Button(
                        onClick = { LoginHub.acceptSave() },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        AppIcon("save", size = 16.dp, fallback = "\ud83d\udcbe")
                        Spacer(Modifier.width(4.dp))
                        Text(if (sp.update) "Update" else "Save")
                    }
                }
            }
        }
    }
}

/** A bar at the bottom: fill the saved login of this site (only the shown tab gets it). */
@Composable
private fun FillOfferBar(browser: BrowserController) {
    val offer = LoginHub.offerFor(browser.current) ?: return
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    var menu by remember(offer) { mutableStateOf(false) }
    val single = offer.logins.size == 1

    fun fill(login: Login) {
        val ok = LoginHub.fill(offer, login)
        Toast.makeText(
            ctx,
            if (ok) "Login filled" else "Could not find the login form. Tap the password box and try again.",
            Toast.LENGTH_SHORT,
        ).show()
    }

    Box(Modifier.fillMaxSize()) {
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
            shape = RoundedCornerShape(22.dp),
            color = cs.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 10.dp,
        ) {
            Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon("key", size = 20.dp, tint = cs.onPrimaryContainer, fallback = "\ud83d\udd11")
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Fill your saved login?", style = MaterialTheme.typography.titleSmall)
                        Text(
                            hostOf(offer.origin),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).clickable { LoginHub.dismissOffer(offer) },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(
                            "close",
                            size = 20.dp,
                            tint = cs.onSurfaceVariant,
                            fallback = "\u2715",
                            contentDescription = "Dismiss",
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (single) {
                        Text(
                            offer.logins[0].username.ifBlank { "(no user name)" },
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Button(onClick = { fill(offer.logins[0]) }) {
                            AppIcon("key", size = 16.dp, fallback = "\ud83d\udd11")
                            Spacer(Modifier.width(4.dp))
                            Text("Fill")
                        }
                    } else {
                        Text(
                            offer.logins.size.toString() + " logins saved for this site",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Box {
                            Button(onClick = { menu = true }) {
                                AppIcon("key", size = 16.dp, fallback = "\ud83d\udd11")
                                Spacer(Modifier.width(4.dp))
                                Text("Choose login")
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                for (l in offer.logins) {
                                    MenuRow(
                                        l.username.ifBlank { "(no user name)" },
                                        icon = "key",
                                        iconFallback = "\ud83d\udd11",
                                    ) {
                                        menu = false
                                        fill(l)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
