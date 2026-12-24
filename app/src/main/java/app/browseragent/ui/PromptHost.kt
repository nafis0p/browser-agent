package app.browseragent.ui

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.Dialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.browseragent.browser.BrowserController
import app.browseragent.browser.BrowserPrompt
import app.browseragent.browser.PromptAnswer
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * The file picker of Android only understands MIME types such as application/pdf, while pages
 * often ask for extensions such as .pdf. Extensions are turned into MIME types; when nothing
 * usable is left every file may be picked.
 */
private fun pickerTypes(raw: List<String>): Array<String> {
    val out = LinkedHashSet<String>()
    for (t0 in raw) {
        val t = t0.trim().lowercase()
        if (t.isEmpty()) continue
        if (t.startsWith(".")) {
            val m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(t.removePrefix("."))
            if (m != null) out.add(m)
        } else if (t.contains('/')) {
            out.add(t)
        }
    }
    return if (out.isEmpty()) arrayOf("*/*") else out.toTypedArray()
}

/** True when the page accepts pictures, so a new photo can be taken for it. */
private fun acceptsImages(raw: List<String>): Boolean =
    raw.isEmpty() || raw.any { t ->
        val x = t.trim().lowercase()
        x.startsWith("image/") || x == "*/*" || x in listOf(".jpg", ".jpeg", ".png", ".webp", ".gif")
    }

/**
 * Asks Android for files with the usual chooser (the file manager, the gallery and other apps that
 * offer files). The answer holds one file, or several when the page allows it; a result that
 * comes as a list is read from clipData, a single one from data.
 */
private class PickFiles : ActivityResultContract<Pair<Array<String>, Boolean>, List<Uri>>() {
    override fun createIntent(context: Context, input: Pair<Array<String>, Boolean>): Intent {
        val types = input.first
        val get = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            // A real type is always set, next to the list of types.
            type = if (types.size == 1) types[0] else "*/*"
            if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, input.second)
        }
        return Intent.createChooser(get, "Choose a file")
    }

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> {
        if (resultCode != Activity.RESULT_OK || intent == null) return emptyList()
        val clip = intent.clipData
        if (clip != null && clip.itemCount > 0) {
            return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        }
        return listOfNotNull(intent.data)
    }
}

/**
 * Shows the questions that pages and the browser engine ask, one at a time: JavaScript alert,
 * confirm and prompt, dropdown lists, colour and date inputs, the leave-page question, the user
 * name and password box of a site, the permission to use the location, camera, microphone or
 * notifications, and the file picker. A file input with the capture attribute opens the camera
 * (after the camera permission was given).
 */
@Composable
internal fun BrowserPromptHost(browser: BrowserController) {
    val ctx = LocalContext.current
    val queue = browser.prompts.queue

    // The file question that opened the picker. The answer goes to this one, whatever else is queued.
    var active by remember { mutableStateOf<BrowserPrompt?>(null) }

    fun finishFile(uris: List<Uri>) {
        val prompt = active ?: return
        active = null
        queue.remove(prompt)
        prompt.answer(PromptAnswer(ok = uris.isNotEmpty(), uris = uris))
    }

    // The pickers are created before anything can return early, so they are always there.
    val pick = rememberLauncherForActivityResult(PickFiles()) { uris -> finishFile(uris) }
    val single = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        finishFile(if (uri != null) listOf(uri) else emptyList())
    }
    val multi = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        finishFile(uris)
    }

    fun launchPicker(p: BrowserPrompt) {
        val types = pickerTypes(p.fileTypes)
        try {
            pick.launch(Pair(types, p.multiple))
        } catch (e: Exception) {
            // No app offered the chooser: the document picker of Android is used.
            try {
                if (p.multiple) multi.launch(types) else single.launch(types)
            } catch (e2: Exception) {
                try {
                    if (p.multiple) multi.launch(arrayOf("*/*")) else single.launch(arrayOf("*/*"))
                } catch (e3: Exception) {
                    finishFile(emptyList())
                }
            }
        }
    }

    // The camera: the photo is written to a file of the app that only the camera may fill.
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = photoUri
        photoUri = null
        finishFile(if (ok && u != null) listOf(u) else emptyList())
    }
    fun launchCamera() {
        try {
            val dir = File(ctx.cacheDir, "capture").apply { mkdirs() }
            val file = File(dir, "photo_" + System.currentTimeMillis() + ".jpg")
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
            photoUri = uri
            takePhoto.launch(uri)
        } catch (e: Exception) {
            active?.let { launchPicker(it) }
        }
    }
    // The app declares the camera permission, so Android wants it granted before the camera opens.
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else active?.let { launchPicker(it) }
    }

    val p = queue.firstOrNull()
    LaunchedEffect(p) {
        if (p != null && p.kind == "file" && active == null) {
            active = p
            if (p.capture && !p.multiple && acceptsImages(p.fileTypes)) {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    launchCamera()
                } else {
                    cameraPermission.launch(Manifest.permission.CAMERA)
                }
            } else {
                launchPicker(p)
            }
        }
    }
    if (p == null || p.kind == "file") return

    fun reply(a: PromptAnswer) {
        queue.remove(p)
        p.answer(a)
    }

    when (p.kind) {
        "alert" -> AlertDialog(
            onDismissRequest = { reply(PromptAnswer(true)) },
            title = { Text(p.host + " says") },
            text = { Text(p.message) },
            confirmButton = { TextButton(onClick = { reply(PromptAnswer(true)) }) { Text("OK") } },
        )
        "confirm" -> AlertDialog(
            onDismissRequest = { reply(PromptAnswer(false)) },
            title = { Text(p.host + " says") },
            text = { Text(p.message) },
            confirmButton = { TextButton(onClick = { reply(PromptAnswer(true)) }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { reply(PromptAnswer(false)) }) { Text("Cancel") } },
        )
        "text" -> TextPromptDialog(p) { reply(it) }
        "auth" -> AuthDialog(p) { reply(it) }
        "choice" -> ChoicePromptDialog(p) { reply(it) }
        "color" -> ColorPromptDialog(p) { reply(it) }
        "datetime" -> DateTimeDialogHost(p) { reply(it) }
        "repost" -> AlertDialog(
            onDismissRequest = { reply(PromptAnswer(false)) },
            title = { Text("Send the form again?") },
            text = { Text("This page was the answer to a form. Reloading it sends the form data to " + p.host + " once more.") },
            confirmButton = { TextButton(onClick = { reply(PromptAnswer(true)) }) { Text("Send") } },
            dismissButton = { TextButton(onClick = { reply(PromptAnswer(false)) }) { Text("Cancel") } },
        )
        "beforeunload" -> AlertDialog(
            onDismissRequest = { reply(PromptAnswer(false)) },
            title = { Text("Leave this page?") },
            text = { Text("Changes you made may not be saved.") },
            confirmButton = { TextButton(onClick = { reply(PromptAnswer(true)) }) { Text("Leave") } },
            dismissButton = { TextButton(onClick = { reply(PromptAnswer(false)) }) { Text("Stay") } },
        )
        // permission and media: a site wants to use the location, camera, microphone or notifications
        else -> PermissionPromptDialog(p) { reply(it) }
    }
}

private fun permissionPromptIcons(p: BrowserPrompt): List<Pair<String, String>> {
    val msg = p.message.lowercase()
    val icons = ArrayList<Pair<String, String>>()
    if (msg.contains("location")) icons.add("location" to "\ud83d\udccd")
    if (msg.contains("camera")) icons.add("camera" to "\ud83d\udcf7")
    if (msg.contains("microphone")) icons.add("microphone" to "\ud83c\udfa4")
    if (msg.contains("notification")) icons.add("notification" to "\ud83d\udd14")
    return icons
}

/** The allow/block question for a site permission, with the matching icon for each resource. */
@Composable
private fun PermissionPromptDialog(p: BrowserPrompt, reply: (PromptAnswer) -> Unit) {
    val icons = permissionPromptIcons(p)
    AlertDialog(
        onDismissRequest = { reply(PromptAnswer(false)) },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                for ((icon, fallback) in icons) {
                    AppIcon(
                        icon,
                        size = 26.dp,
                        tint = MaterialTheme.colorScheme.primary,
                        fallback = fallback,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    p.host,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Text(
                "This site " + p.message + ". Your choice is remembered; you can change it " +
                    "with the shield in the address bar.",
            )
        },
        confirmButton = { TextButton(onClick = { reply(PromptAnswer(true)) }) { Text("Allow") } },
        dismissButton = { TextButton(onClick = { reply(PromptAnswer(false)) }) { Text("Block") } },
    )
}

@Composable
private fun TextPromptDialog(p: BrowserPrompt, reply: (PromptAnswer) -> Unit) {
    var text by remember(p) { mutableStateOf(p.defaultText) }
    AlertDialog(
        onDismissRequest = { reply(PromptAnswer(false)) },
        title = { Text(p.host + " says") },
        text = {
            Column {
                if (p.message.isNotBlank()) Text(p.message, Modifier.padding(bottom = 8.dp))
                val promptKb = formDone()
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = promptKb.options,
                    keyboardActions = promptKb.actions,
                )
            }
        },
        confirmButton = { TextButton(onClick = { reply(PromptAnswer(true, text = text)) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = { reply(PromptAnswer(false)) }) { Text("Cancel") } },
    )
}

/**
 * The user name and password box of a site (routers, intranets, test sites). The answer holds the
 * user name in text and the password in ids. Nothing is saved: the password goes to the site only.
 */
@Composable
private fun AuthDialog(p: BrowserPrompt, reply: (PromptAnswer) -> Unit) {
    var user by remember(p) { mutableStateOf(p.defaultText) }
    var pass by remember(p) { mutableStateOf("") }
    var show by remember(p) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { reply(PromptAnswer(false)) },
        title = { Text("Sign in to " + p.host) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p.message.isNotBlank()) Text(p.message, style = MaterialTheme.typography.bodySmall)
                if (!p.onlyPassword) {
                    val userKb = formNext()
                    OutlinedTextField(
                        value = user,
                        onValueChange = { user = it },
                        singleLine = true,
                        label = { Text("User name") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = userKb.options,
                        keyboardActions = userKb.actions,
                    )
                }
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
                TextButton(onClick = { show = !show }) {
                    AppIcon(if (show) "eye-slashed" else "eye", size = 18.dp, fallback = "\u25c9")
                    Spacer(Modifier.width(6.dp))
                    Text(if (show) "Hide password" else "Show password")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { reply(PromptAnswer(true, text = user, ids = listOf(pass))) }) { Text("Sign in") }
        },
        dismissButton = { TextButton(onClick = { reply(PromptAnswer(false)) }) { Text("Cancel") } },
    )
}

/** A dropdown or list from a page. One choice answers right away; several need OK. */
@Composable
private fun ChoicePromptDialog(p: BrowserPrompt, reply: (PromptAnswer) -> Unit) {
    val picked = remember(p) { mutableStateListOf<String>().also { l -> l.addAll(p.options.filter { it.selected }.map { it.id }) } }
    AlertDialog(
        onDismissRequest = { reply(PromptAnswer(false)) },
        title = { if (p.message.isNotBlank()) Text(p.message) },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(p.options) { o ->
                    if (o.header) {
                        Text(
                            o.label,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth().padding(start = (o.depth * 12).dp, top = 10.dp, bottom = 4.dp),
                        )
                    } else {
                        val on = picked.contains(o.id)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = o.enabled) {
                                    if (p.multiple) {
                                        if (on) picked.remove(o.id) else picked.add(o.id)
                                    } else {
                                        reply(PromptAnswer(true, ids = listOf(o.id)))
                                    }
                                }
                                .padding(start = (o.depth * 12).dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (p.multiple) {
                                Checkbox(checked = on, onCheckedChange = null, enabled = o.enabled)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                o.label,
                                Modifier.weight(1f).padding(vertical = 12.dp),
                                fontWeight = if (!p.multiple && on) FontWeight.Bold else FontWeight.Normal,
                                color = if (o.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (p.multiple) {
                TextButton(onClick = { reply(PromptAnswer(true, ids = picked.toList())) }) { Text("OK") }
            }
        },
        dismissButton = { TextButton(onClick = { reply(PromptAnswer(false)) }) { Text("Cancel") } },
    )
}

// ---------------------------------------------------------------- colour

private val PALETTE = listOf(
    "#000000", "#ffffff", "#9e9e9e", "#f44336", "#ff9800", "#ffeb3b",
    "#4caf50", "#009688", "#2196f3", "#3f51b5", "#9c27b0", "#e91e63", "#795548",
)

private fun parseColor(s: String): Int =
    runCatching { android.graphics.Color.parseColor(if (s.startsWith("#")) s else "#" + s) and 0xFFFFFF }
        .getOrDefault(0)

/** The colour picker for a colour input: a preview, red, green and blue sliders, and swatches. */
@Composable
private fun ColorPromptDialog(p: BrowserPrompt, reply: (PromptAnswer) -> Unit) {
    val start = parseColor(p.defaultText)
    var r by remember(p) { mutableStateOf((start shr 16) and 255) }
    var g by remember(p) { mutableStateOf((start shr 8) and 255) }
    var b by remember(p) { mutableStateOf(start and 255) }
    val hex = String.format(Locale.US, "#%02x%02x%02x", r, g, b)
    val swatches = (p.options.map { it.id } + PALETTE).distinct()

    fun setAll(c: Int) {
        r = (c shr 16) and 255
        g = (c shr 8) and 255
        b = c and 255
    }

    AlertDialog(
        onDismissRequest = { reply(PromptAnswer(false)) },
        title = { Text("Pick a colour") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color(r, g, b))
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(hex, style = MaterialTheme.typography.titleLarge)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
                    for (s in swatches) {
                        val c = parseColor(s)
                        Box(
                            Modifier
                                .padding(end = 8.dp)
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color((c shr 16) and 255, (c shr 8) and 255, c and 255))
                                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                .clickable { setAll(c) },
                        )
                    }
                }
                Text("Red", style = MaterialTheme.typography.labelMedium)
                Slider(value = r.toFloat(), onValueChange = { r = it.toInt() }, valueRange = 0f..255f)
                Text("Green", style = MaterialTheme.typography.labelMedium)
                Slider(value = g.toFloat(), onValueChange = { g = it.toInt() }, valueRange = 0f..255f)
                Text("Blue", style = MaterialTheme.typography.labelMedium)
                Slider(value = b.toFloat(), onValueChange = { b = it.toInt() }, valueRange = 0f..255f)
            }
        },
        confirmButton = { TextButton(onClick = { reply(PromptAnswer(true, text = hex)) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = { reply(PromptAnswer(false)) }) { Text("Cancel") } },
    )
}

// ---------------------------------------------------------------- date and time

private fun parseDate(s: String): LocalDate = runCatching { LocalDate.parse(s.take(10)) }.getOrDefault(LocalDate.now())

private fun parseTime(s: String): LocalTime = runCatching { LocalTime.parse(s.take(5)) }.getOrDefault(LocalTime.now())

private fun parseDateTime(s: String): LocalDateTime =
    runCatching { LocalDateTime.parse(s.take(16)) }.getOrDefault(LocalDateTime.now())

private fun parseMonth(s: String): LocalDate =
    runCatching { YearMonth.parse(s.take(7)).atDay(1) }.getOrDefault(LocalDate.now())

private fun limitDates(d: DatePickerDialog, min: String, max: String) {
    runCatching {
        if (min.isNotBlank()) {
            d.datePicker.minDate = LocalDate.parse(min.take(10)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
    }
    runCatching {
        if (max.isNotBlank()) {
            d.datePicker.maxDate = LocalDate.parse(max.take(10)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
    }
}

/**
 * Date, month, week, time and date-and-time inputs use the pickers of Android. The answer is
 * written the way the page expects it, for example 2025-03-04, 2025-03, 2025-W10, 14:30 or
 * 2025-03-04T14:30.
 */
@Composable
private fun DateTimeDialogHost(p: BrowserPrompt, reply: (PromptAnswer) -> Unit) {
    val ctx = LocalContext.current
    DisposableEffect(p) {
        var shown: Dialog? = null

        fun cancel() {
            reply(PromptAnswer(false))
        }

        fun timeDialog(initial: LocalTime, datePart: String?) {
            val d = TimePickerDialog(
                ctx,
                { _, h, m ->
                    val t = String.format(Locale.US, "%02d:%02d", h, m)
                    reply(PromptAnswer(true, text = if (datePart == null) t else datePart + "T" + t))
                },
                initial.hour,
                initial.minute,
                true,
            )
            d.setOnCancelListener { cancel() }
            shown = d
            d.show()
        }

        fun dateDialog(initial: LocalDate, then: (LocalDate) -> Unit) {
            val d = DatePickerDialog(
                ctx,
                { _, y, m, day -> then(LocalDate.of(y, m + 1, day)) },
                initial.year,
                initial.monthValue - 1,
                initial.dayOfMonth,
            )
            limitDates(d, p.minValue, p.maxValue)
            d.setOnCancelListener { cancel() }
            shown = d
            d.show()
        }

        when (p.dtType) {
            "time" -> timeDialog(parseTime(p.defaultText), null)
            "datetime-local" -> {
                val start = parseDateTime(p.defaultText)
                dateDialog(start.toLocalDate()) { date -> timeDialog(start.toLocalTime(), date.toString()) }
            }
            "month" -> dateDialog(parseMonth(p.defaultText)) { date ->
                reply(PromptAnswer(true, text = String.format(Locale.US, "%04d-%02d", date.year, date.monthValue)))
            }
            "week" -> dateDialog(LocalDate.now()) { date ->
                val weeks = WeekFields.ISO
                val text = String.format(
                    Locale.US,
                    "%04d-W%02d",
                    date.get(weeks.weekBasedYear()),
                    date.get(weeks.weekOfWeekBasedYear()),
                )
                reply(PromptAnswer(true, text = text))
            }
            else -> dateDialog(parseDate(p.defaultText)) { date -> reply(PromptAnswer(true, text = date.toString())) }
        }

        onDispose { runCatching { shown?.dismiss() } }
    }
}
