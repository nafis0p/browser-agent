package app.browseragent.browser

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.compose.runtime.mutableStateListOf
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import java.io.File
import java.util.concurrent.Executors

/** One entry of a list a page asks the user to choose from (for example a select dropdown). */
class PromptOption(
    val id: String,
    val label: String,
    val enabled: Boolean,
    val selected: Boolean,
    val depth: Int,
    val header: Boolean,
)

/** What the user answered. ok is false for Cancel, Block or Stay. */
class PromptAnswer(
    val ok: Boolean,
    val text: String = "",
    val ids: List<String> = emptyList(),
    val uris: List<Uri> = emptyList(),
)

/**
 * A question from a page or from the browser engine, in a form the screens can show.
 * The kind is alert, confirm, text, choice, file, color, datetime, repost, beforeunload, auth,
 * permission or media. For datetime, dtType says which input it is: date, month, week, time or
 * datetime-local. For file, capture is true when the page wants a new photo (capture attribute).
 * For auth (the user name and password box of a site), defaultText is the user name that is known,
 * and onlyPassword is true when only a password is asked for; the answer holds the user name in text
 * and the password in ids.
 */
class BrowserPrompt(
    val kind: String,
    val host: String,
    val message: String,
    val defaultText: String = "",
    val options: List<PromptOption> = emptyList(),
    val multiple: Boolean = false,
    val fileTypes: List<String> = emptyList(),
    val dtType: String = "",
    val minValue: String = "",
    val maxValue: String = "",
    val capture: Boolean = false,
    val onlyPassword: Boolean = false,
    val answer: (PromptAnswer) -> Unit,
)

private typealias PromptResult = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>

/**
 * The questions that pages ask: JavaScript alert, confirm and prompt, dropdown lists, file pickers,
 * colour and date inputs, the leave-page question, the user name and password box of a site, and
 * the permission to use the location, camera, microphone or notifications. Firefox shows none of
 * these by itself; this class turns them into BrowserPrompt objects that the screen shows one after
 * the other. The answers to permission questions are remembered per site (SitePermissions).
 */
class Prompts(
    private val context: Context,
    private val urlOf: (GeckoSession) -> String?,
) {
    /** The questions waiting for an answer. The first one is shown. */
    val queue = mutableStateListOf<BrowserPrompt>()

    /** Set by the activity: asks Android for runtime permissions and reports whether all were given. */
    var requestAndroid: ((Array<String>, (Boolean) -> Unit) -> Unit)? = null

    private val perms = SitePermissions.get(context)
    private val main = Handler(Looper.getMainLooper())
    private val fileWorker = Executors.newSingleThreadExecutor()

    init {
        // Files that were copied for uploads on an earlier day are removed.
        fileWorker.execute {
            runCatching {
                val root = File(context.cacheDir, "uploads")
                val limit = System.currentTimeMillis() - 6 * 3600_000L
                root.listFiles()?.forEach { if (it.lastModified() < limit) it.deleteRecursively() }
            }
        }
    }

    private fun host(session: GeckoSession): String =
        (urlOf(session) ?: "").substringAfter("://").substringBefore('/').removePrefix("www.")

    /** Shows the question, and removes it when the engine withdraws it (for example on navigation). */
    private fun track(bp: BrowserPrompt, prompt: GeckoSession.PromptDelegate.BasePrompt) {
        queue.add(bp)
        prompt.setDelegate(
            object : GeckoSession.PromptDelegate.PromptInstanceDelegate {
                override fun onPromptDismiss(p: GeckoSession.PromptDelegate.BasePrompt) {
                    queue.remove(bp)
                }
            },
        )
    }

    private fun flatten(
        choices: Array<GeckoSession.PromptDelegate.ChoicePrompt.Choice>?,
        depth: Int,
        out: MutableList<PromptOption>,
    ) {
        if (choices == null) return
        for (c in choices) {
            if (c.separator) continue
            val sub = c.items
            if (sub != null && sub.isNotEmpty()) {
                out.add(PromptOption(c.id.orEmpty(), c.label.orEmpty(), false, false, depth, true))
                flatten(sub, depth + 1, out)
            } else {
                out.add(PromptOption(c.id.orEmpty(), c.label.orEmpty(), !c.disabled, c.selected, depth, false))
            }
        }
    }

    /**
     * Copies a picked file into the cache of the app and returns the copy as a plain file address.
     * Firefox then reads an ordinary file and does not depend on how the file app shares it (some
     * apps give no name, or a file that can only be read once).
     */
    private fun copyToCache(uri: Uri): Uri? {
        return try {
            if (uri.scheme == "file") return uri
            val dir = File(context.cacheDir, "uploads/" + System.nanoTime()).apply { mkdirs() }
            var name = "file"
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) name = n
                }
            }
            val bad = charArrayOf('/', ':', '*', '?', '"', '<', '>', '|', 92.toChar())
            name = name.map { if (it in bad) '_' else it }.joinToString("")
            val out = File(dir, name)
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { src -> out.outputStream().use { dst -> src.copyTo(dst) } }
            Uri.fromFile(out)
        } catch (e: Exception) {
            null
        }
    }

    val promptDelegate = object : GeckoSession.PromptDelegate {
        override fun onAlertPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.AlertPrompt,
        ): PromptResult? {
            val result = PromptResult()
            val bp = BrowserPrompt(kind = "alert", host = host(session), message = prompt.message.orEmpty()) {
                runCatching { result.complete(prompt.dismiss()) }
            }
            track(bp, prompt)
            return result
        }

        override fun onButtonPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.ButtonPrompt,
        ): PromptResult? {
            val result = PromptResult()
            val bp = BrowserPrompt(kind = "confirm", host = host(session), message = prompt.message.orEmpty()) { a ->
                runCatching {
                    val button = if (a.ok) {
                        GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE
                    } else {
                        GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE
                    }
                    result.complete(prompt.confirm(button))
                }
            }
            track(bp, prompt)
            return result
        }

        override fun onTextPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.TextPrompt,
        ): PromptResult? {
            val result = PromptResult()
            val bp = BrowserPrompt(
                kind = "text",
                host = host(session),
                message = prompt.message.orEmpty(),
                defaultText = prompt.defaultValue.orEmpty(),
            ) { a ->
                runCatching { result.complete(if (a.ok) prompt.confirm(a.text) else prompt.dismiss()) }
            }
            track(bp, prompt)
            return result
        }

        // The user name and password box of a site (HTTP authentication): routers, intranets and
        // some test sites show it before the page loads.
        override fun onAuthPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.AuthPrompt,
        ): PromptResult? {
            val result = PromptResult()
            val options = prompt.authOptions
            val onlyPassword =
                (options.flags and GeckoSession.PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) != 0
            val bp = BrowserPrompt(
                kind = "auth",
                host = host(session),
                message = prompt.message.orEmpty(),
                defaultText = options.username.orEmpty(),
                onlyPassword = onlyPassword,
            ) { a ->
                runCatching {
                    val password = a.ids.firstOrNull().orEmpty()
                    val response = when {
                        !a.ok -> prompt.dismiss()
                        onlyPassword -> prompt.confirm(password)
                        else -> prompt.confirm(a.text, password)
                    }
                    result.complete(response)
                }
            }
            track(bp, prompt)
            return result
        }

        override fun onChoicePrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.ChoicePrompt,
        ): PromptResult? {
            val result = PromptResult()
            val options = ArrayList<PromptOption>()
            flatten(prompt.choices, 0, options)
            val multiple = prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE
            val bp = BrowserPrompt(
                kind = "choice",
                host = host(session),
                message = prompt.message.orEmpty(),
                options = options,
                multiple = multiple,
            ) { a ->
                runCatching {
                    val response = when {
                        !a.ok || a.ids.isEmpty() -> prompt.dismiss()
                        multiple -> prompt.confirm(a.ids.toTypedArray())
                        else -> prompt.confirm(a.ids.first())
                    }
                    result.complete(response)
                }
            }
            track(bp, prompt)
            return result
        }

        // <input type=file>. The picked files are copied into the cache of the app first (on a worker
        // thread, so a big file does not freeze the screen) and handed over as plain files. Any
        // failure is shown and the page is released, instead of waiting for ever.
        override fun onFilePrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.FilePrompt,
        ): PromptResult? {
            val result = PromptResult()
            val multiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE

            fun release(message: String?) {
                if (message != null) Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                runCatching { result.complete(prompt.dismiss()) }
            }

            val bp = BrowserPrompt(
                kind = "file",
                host = host(session),
                message = "",
                multiple = multiple,
                fileTypes = prompt.mimeTypes?.toList().orEmpty(),
                capture = prompt.capture != 0,
            ) { a ->
                if (!a.ok || a.uris.isEmpty()) {
                    main.post { release(null) }
                } else {
                    fileWorker.execute {
                        val files = a.uris.mapNotNull { copyToCache(it) }
                        main.post {
                            try {
                                if (files.isEmpty()) {
                                    release("Could not read the file you chose")
                                } else {
                                    val response = if (multiple) {
                                        prompt.confirm(context, files.toTypedArray())
                                    } else {
                                        prompt.confirm(context, files.first())
                                    }
                                    result.complete(response)
                                }
                            } catch (e: Exception) {
                                release("Could not attach the file: " + (e.message ?: e.javaClass.simpleName))
                            }
                        }
                    }
                }
            }
            track(bp, prompt)
            return result
        }

        // <input type=color>
        override fun onColorPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.ColorPrompt,
        ): PromptResult? {
            val result = PromptResult()
            val ideas = (prompt.predefinedValues ?: emptyArray()).map { PromptOption(it, it, true, false, 0, false) }
            val bp = BrowserPrompt(
                kind = "color",
                host = host(session),
                message = "",
                defaultText = prompt.defaultValue.orEmpty(),
                options = ideas,
            ) { a ->
                runCatching { result.complete(if (a.ok) prompt.confirm(a.text) else prompt.dismiss()) }
            }
            track(bp, prompt)
            return result
        }

        // <input type=date, time, month, week or datetime-local>
        override fun onDateTimePrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.DateTimePrompt,
        ): PromptResult? {
            val result = PromptResult()
            val kind = when (prompt.type) {
                GeckoSession.PromptDelegate.DateTimePrompt.Type.DATE -> "date"
                GeckoSession.PromptDelegate.DateTimePrompt.Type.MONTH -> "month"
                GeckoSession.PromptDelegate.DateTimePrompt.Type.WEEK -> "week"
                GeckoSession.PromptDelegate.DateTimePrompt.Type.TIME -> "time"
                else -> "datetime-local"
            }
            val bp = BrowserPrompt(
                kind = "datetime",
                host = host(session),
                message = "",
                defaultText = prompt.defaultValue.orEmpty(),
                dtType = kind,
                minValue = prompt.minValue.orEmpty(),
                maxValue = prompt.maxValue.orEmpty(),
            ) { a ->
                runCatching { result.complete(if (a.ok) prompt.confirm(a.text) else prompt.dismiss()) }
            }
            track(bp, prompt)
            return result
        }

        // Reloading a page that was the answer to a form: send the form data again?
        override fun onRepostConfirmPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.RepostConfirmPrompt,
        ): PromptResult? {
            val result = PromptResult()
            val bp = BrowserPrompt(kind = "repost", host = host(session), message = "") { a ->
                runCatching { result.complete(prompt.confirm(if (a.ok) AllowOrDeny.ALLOW else AllowOrDeny.DENY)) }
            }
            track(bp, prompt)
            return result
        }

        override fun onBeforeUnloadPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.BeforeUnloadPrompt,
        ): PromptResult? {
            val result = PromptResult()
            val bp = BrowserPrompt(kind = "beforeunload", host = host(session), message = "") { a ->
                runCatching { result.complete(prompt.confirm(if (a.ok) AllowOrDeny.ALLOW else AllowOrDeny.DENY)) }
            }
            track(bp, prompt)
            return result
        }
    }

    /** Shows an allow or block question and completes the result with the choice. */
    private fun ask(kind: String, host: String, message: String, onAnswer: (Boolean) -> Unit) {
        queue.add(BrowserPrompt(kind = kind, host = host, message = message) { a -> onAnswer(a.ok) })
    }

    /** True when the Location switch of Android is off (a page would wait for a position for ever). */
    private fun locationSwitchOff(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return !LocationManagerCompat.isLocationEnabled(lm)
    }

    /** Notifications need the Android permission from Android 13 on. */
    private fun ensureNotificationPermission(done: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            done(true)
            return
        }
        val request = requestAndroid
        if (request == null) {
            done(false)
            return
        }
        request(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) { ok -> done(ok) }
    }

    val permissionDelegate = object : GeckoSession.PermissionDelegate {
        // After the user allowed something, Android may still need its own permission.
        override fun onAndroidPermissionsRequest(
            session: GeckoSession,
            permissions: Array<String>?,
            callback: GeckoSession.PermissionDelegate.Callback,
        ) {
            val needed = permissions.orEmpty().filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }
            if (needed.isEmpty()) {
                callback.grant()
                return
            }
            val request = requestAndroid
            if (request == null) {
                callback.reject()
                return
            }
            request(needed.toTypedArray()) { ok -> if (ok) callback.grant() else callback.reject() }
        }

        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: GeckoSession.PermissionDelegate.ContentPermission,
        ): GeckoResult<Int>? {
            val allow = GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
            val deny = GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
            val site = SitePermissions.siteOf(urlOf(session))
            return when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> {
                    val result = GeckoResult<Int>()
                    fun grant() {
                        if (locationSwitchOff()) {
                            Toast.makeText(
                                context,
                                "Turn on Location in the Android settings to share your position",
                                Toast.LENGTH_LONG,
                            ).show()
                            result.complete(deny)
                        } else {
                            result.complete(allow)
                        }
                    }
                    when (perms.get(site, "location")) {
                        "allow" -> grant()
                        "block" -> result.complete(deny)
                        else -> ask("permission", host(session), "wants to know your location") { ok ->
                            perms.set(site, "location", if (ok) "allow" else "block")
                            if (ok) grant() else result.complete(deny)
                        }
                    }
                    result
                }
                GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> {
                    val result = GeckoResult<Int>()
                    when (perms.get(site, "notifications")) {
                        "allow" -> ensureNotificationPermission { ok -> result.complete(if (ok) allow else deny) }
                        "block" -> result.complete(deny)
                        else -> ask("permission", host(session), "wants to show notifications") { ok ->
                            if (!ok) {
                                perms.set(site, "notifications", "block")
                                result.complete(deny)
                            } else {
                                ensureNotificationPermission { granted ->
                                    // When Android refused, the choice is not remembered, so the site can ask again.
                                    if (granted) perms.set(site, "notifications", "allow")
                                    result.complete(if (granted) allow else deny)
                                }
                            }
                        }
                    }
                    result
                }
                // Harmless: remember data, play silent video, play protected video.
                GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
                -> GeckoResult.fromValue(allow)
                // Sound that starts by itself and the rest are refused quietly.
                else -> GeckoResult.fromValue(deny)
            }
        }

        override fun onMediaPermissionRequest(
            session: GeckoSession,
            uri: String,
            video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
            audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
            callback: GeckoSession.PermissionDelegate.MediaCallback,
        ) {
            val site = SitePermissions.siteOf(urlOf(session))
            val wantsCamera = video != null && video.isNotEmpty()
            val wantsMic = audio != null && audio.isNotEmpty()
            val saved = ArrayList<String>()
            if (wantsCamera) saved.add(perms.get(site, "camera"))
            if (wantsMic) saved.add(perms.get(site, "microphone"))
            if (saved.any { it == "block" }) {
                callback.reject()
                return
            }
            if (saved.isNotEmpty() && saved.all { it == "allow" }) {
                callback.grant(video?.firstOrNull(), audio?.firstOrNull())
                return
            }
            val wants = when {
                wantsCamera && wantsMic -> "your camera and microphone"
                wantsCamera -> "your camera"
                else -> "your microphone"
            }
            ask("media", host(session), "wants to use " + wants) { ok ->
                val value = if (ok) "allow" else "block"
                if (wantsCamera) perms.set(site, "camera", value)
                if (wantsMic) perms.set(site, "microphone", value)
                if (ok) {
                    callback.grant(video?.firstOrNull(), audio?.firstOrNull())
                } else {
                    callback.reject()
                }
            }
        }
    }
}
