package app.browseragent.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

private const val REPO = "nafis0p/browser-agent"
private const val RELEASES_URL = "https://github.com/$REPO/releases/latest"
private const val RELEASES_PAGE_URL = "https://github.com/$REPO/releases"
private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"

private val http = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .callTimeout(20, TimeUnit.SECONDS)
    .build()

private data class ReleaseInfo(
    val tag: String,
    val pageUrl: String,
    val apkUrl: String?,
)

private sealed class UpdateState {
    class UpToDate(val release: ReleaseInfo) : UpdateState()
    class Available(val release: ReleaseInfo) : UpdateState()
    class Unknown(val release: ReleaseInfo) : UpdateState()
}

private fun appVersion(ctx: Context): Pair<String, Long> {
    return try {
        @Suppress("DEPRECATION")
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val name = info.versionName?.trim()?.takeIf { it.isNotEmpty() } ?: "unknown"
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        name to code
    } catch (e: Exception) {
        "unknown" to 0L
    }
}

/** GeckoView's version, when its generated BuildConfig is available at runtime. */
private fun geckoVersion(): String? = runCatching {
    val cls = Class.forName("org.mozilla.geckoview.BuildConfig")
    (cls.getField("MOZ_APP_VERSION").get(null) as? String)?.trim()?.takeIf { it.isNotEmpty() }
}.getOrNull()

private fun versionParts(version: String): List<Int>? {
    val cleaned = version.trim().removePrefix("v").removePrefix("V")
    val m = Regex("^(\\d+(?:\\.\\d+)*)").find(cleaned) ?: return null
    return m.groupValues[1].split('.').mapNotNull { it.toIntOrNull() }.ifEmpty { null }
}

/** True if latest is newer, false if the same/older, null if either is not a numeric version. */
private fun isNewerVersion(latest: String, installed: String): Boolean? {
    val a = versionParts(latest) ?: return null
    val b = versionParts(installed) ?: return null
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

private fun fetchLatestRelease(): ReleaseInfo? {
    return try {
        val request = Request.Builder()
            .url(API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "BrowserAgent-Android")
            .build()
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val o = Json.parseToJsonElement(body).jsonObject
            val tag = (o["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val page = (o["html_url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                .ifBlank { RELEASES_URL }
            val assets = o["assets"] as? JsonArray
            val apkUrl = assets?.asSequence()
                ?.mapNotNull { it as? JsonObject }
                ?.firstOrNull { asset ->
                    val name = (asset["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    name.endsWith(".apk", ignoreCase = true)
                }
                ?.let { (it["browser_download_url"] as? JsonPrimitive)?.contentOrNull?.trim() }
                ?.takeIf { it.isNotEmpty() }
            ReleaseInfo(tag.ifBlank { "latest" }, page, apkUrl)
        }
    } catch (e: Exception) {
        null
    }
}

private val FAQ = listOf(
    "What is an AI provider?" to
        "Browser Agent does not include its own AI. An AI provider is the online service that answers " +
        "your questions. You choose the provider and keep your own API key. You can also turn the AI " +
        "off and use Browser Agent as an ordinary browser.",
    "What is a Base URL?" to
        "A Base URL is the API address of the AI service. It is not the same as the website you open in " +
        "a browser: it is the address the app sends your questions to. Browser Agent works with " +
        "OpenAI-compatible services. Copy the full address from the provider, including https://.\n\n" +
        "Examples:\n" +
        "Gemini: https://generativelanguage.googleapis.com/v1beta/openai\n" +
        "OpenRouter: https://openrouter.ai/api/v1\n" +
        "Groq: https://api.groq.com/openai/v1",
    "What is an API key?" to
        "An API key is a secret password that belongs to your AI account. The provider gives it to you " +
        "after you sign up or create a key. Paste it into the API key field.\n\n" +
        "Do not share your key or post it online: anyone who has it may be able to use your account or " +
        "free quota. It is stored encrypted on this phone and is only sent to the provider you choose. " +
        "If it is ever leaked, delete it on the provider's website and make a new one.",
    "How do I set it up?" to
        "1. Open Settings > AI settings > Providers & models.\n" +
        "2. Under Providers, paste your API key into the Gemini, OpenRouter or Groq box (their Base " +
        "URLs are already filled in). To use another service, tap Add provider and fill in Name, " +
        "Base URL and API key. Remember the Name you gave it.\n" +
        "3. Under Models, look at a model's Routes. Each line is written as ProviderName: model-id, " +
        "for example OpenRouter: google/gemini-2.0-flash-001. The part before the colon must match " +
        "the provider's Name, and model-id must be written exactly as the provider shows it.\n" +
        "4. Tap Save at the bottom of the page, then tap the AI button in the toolbar and ask a " +
        "question.",
    "Can I use it for free?" to
        "Yes, there are free options. Free plans and free model names change over time, so check each " +
        "provider's website.\n\n" +
        "- Google AI Studio (Gemini API): a free tier for testing, with a key from your Google account.\n" +
        "- OpenRouter: one key for many models, with some models marked free.\n" +
        "- Groq: a free tier with fast models.\n" +
        "- Ollama: free models that run on your own computer, for users who can keep a computer on " +
        "and reach it from the phone.\n\n" +
        "The browser itself is free and does not need an API key unless you use the AI. Links to these " +
        "services are under Free resources below.",
    "Is my data private?" to
        "The browser does not send anything to the app's developers. When you do not use the AI, no AI " +
        "requests are made.\n\n" +
        "When you ask the AI, your question and the relevant page text go to the provider you chose. " +
        "Personal details stored as placeholders (for example your password or card number) are not " +
        "sent to the AI. API keys are stored encrypted on this phone. Chats in private tabs are not " +
        "saved to the AI chat history.",
    "The AI does not answer. What can I check?" to
        "Check that the AI is turned on under Settings > AI settings > Behaviour & privacy. Check that " +
        "the Base URL is the full address including https://, that the API key was pasted without extra " +
        "spaces, and that the model ID is written exactly as the provider shows it. A free quota may " +
        "also be used up, or the phone may have no internet connection.",
    "Can I use the browser without AI?" to
        "Yes. Turn off AI in Settings > AI settings > Behaviour & privacy, or simply ignore the AI " +
        "button. Browsing, bookmarks, history, downloads, private tabs, extensions and saving pages " +
        "work without an AI provider or key.",
)

@Composable
internal fun AboutSettings(openUrl: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val (versionName, versionCode) = remember { appVersion(ctx) }
    val engine = remember { geckoVersion() }
    var checking by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateState?>(null) }
    var updateError by remember { mutableStateOf("") }

    fun checkForUpdate() {
        if (checking) return
        checking = true
        update = null
        updateError = ""
        scope.launch {
            val release = withContext(Dispatchers.IO) { fetchLatestRelease() }
            if (release == null) {
                updateError = "Could not check GitHub for updates. Check your internet connection and try again."
            } else {
                update = when (isNewerVersion(release.tag, versionName)) {
                    true -> UpdateState.Available(release)
                    false -> UpdateState.UpToDate(release)
                    null -> UpdateState.Unknown(release)
                }
            }
            checking = false
        }
    }

    SettingsPage {
        SettingsSection(
            "Browser Agent",
            "A private browser with an optional AI assistant.",
            "info",
            "\u2139\ufe0f",
        ) {
            Column(Modifier.padding(vertical = 4.dp)) {
                InfoLine("App", "Browser Agent")
                SettingsDivider()
                InfoLine("Version", "$versionName (build $versionCode)")
                SettingsDivider()
                InfoLine(
                    "Browser engine",
                    if (engine != null) "Firefox engine (GeckoView $engine)" else "Firefox engine (GeckoView)",
                )
                SettingsDivider()
                InfoLine("Android", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            }
            SettingsDivider()
            SettingsHint(
                "The browser is free and open source. The AI is optional and only works with the provider " +
                    "and API key you choose.",
            )
        }

        SettingsSection(
            "Updates",
            "Check GitHub for the newest release APK.",
            "refresh",
            "\u21bb",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Installed version: $versionName" + if (versionCode > 0) " (build $versionCode)" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Button(
                    onClick = { checkForUpdate() },
                    enabled = !checking,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (checking) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Checking\u2026")
                    } else {
                        AppIcon("refresh", size = 18.dp, fallback = "\u21bb")
                        Spacer(Modifier.width(6.dp))
                        Text("Check for updates")
                    }
                }
                when (val u = update) {
                    is UpdateState.UpToDate -> {
                        SettingsNote("You have the latest version (${u.release.tag}).")
                        if (u.release.pageUrl.isNotBlank()) {
                            OutlinedButton(
                                onClick = { openUrl(u.release.pageUrl) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                AppIcon("open_in_app", size = 18.dp, fallback = "\u2197")
                                Spacer(Modifier.width(6.dp))
                                Text("Open release on GitHub")
                            }
                        }
                    }
                    is UpdateState.Available -> {
                        SettingsNote("Version ${u.release.tag} is available. You have $versionName.")
                        val apk = u.release.apkUrl
                        val target = apk ?: u.release.pageUrl
                        if (target.isNotBlank()) {
                            Button(
                                onClick = { openUrl(target) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                AppIcon("download", size = 18.dp, fallback = "\u2b07")
                                Spacer(Modifier.width(6.dp))
                                Text(if (apk != null) "Download update" else "Open latest release")
                            }
                        }
                        if (apk != null && u.release.pageUrl.isNotBlank() && u.release.pageUrl != apk) {
                            OutlinedButton(
                                onClick = { openUrl(u.release.pageUrl) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                AppIcon("open_in_app", size = 18.dp, fallback = "\u2197")
                                Spacer(Modifier.width(6.dp))
                                Text("Open release page")
                            }
                        }
                    }
                    is UpdateState.Unknown -> {
                        SettingsNote(
                            "The latest release is ${u.release.tag}. It could not be compared with the " +
                                "installed version.",
                            isError = true,
                        )
                        if (u.release.pageUrl.isNotBlank()) {
                            OutlinedButton(
                                onClick = { openUrl(u.release.pageUrl) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                AppIcon("open_in_app", size = 18.dp, fallback = "\u2197")
                                Spacer(Modifier.width(6.dp))
                                Text("Open latest release")
                            }
                        }
                    }
                    null -> {}
                }
                SettingsNote(updateError, isError = updateError.isNotEmpty())
                SettingsHint(
                    "Updates are downloaded from GitHub. Install the new APK over the old app to keep " +
                        "your settings, bookmarks and AI keys.",
                )
            }
        }

        SettingsSection(
            "Setting up the AI (FAQ)",
            "Simple answers about Base URL, API keys, free options and privacy.",
            "sparkles",
            "\u2726",
        ) {
            Column {
                FAQ.forEachIndexed { index, (question, answer) ->
                    if (index > 0) SettingsDivider()
                    FaqRow(question, answer)
                }
            }
        }

        SettingsSection(
            "Free resources",
            "Places to get an API key or run a model for free. Free limits and model names can change; " +
                "check the provider's page.",
            "globe",
            "\ud83c\udf10",
        ) {
            SettingsRow(
                title = "Google AI Studio (Gemini API)",
                subtitle = "Free tier \u00b7 Base URL: https://generativelanguage.googleapis.com/v1beta/openai",
                icon = "open_in_app",
                fallback = "\u2197",
                showChevron = true,
            ) { openUrl("https://aistudio.google.com/") }
            SettingsDivider()
            SettingsRow(
                title = "OpenRouter",
                subtitle = "Many models, some free \u00b7 Base URL: https://openrouter.ai/api/v1",
                icon = "open_in_app",
                fallback = "\u2197",
                showChevron = true,
            ) { openUrl("https://openrouter.ai/") }
            SettingsDivider()
            SettingsRow(
                title = "Groq",
                subtitle = "Free tier \u00b7 Base URL: https://api.groq.com/openai/v1",
                icon = "open_in_app",
                fallback = "\u2197",
                showChevron = true,
            ) { openUrl("https://console.groq.com/") }
            SettingsDivider()
            SettingsRow(
                title = "Ollama (on your own computer)",
                subtitle = "Free local models \u00b7 Base URL: http://<computer-ip>:11434/v1",
                icon = "open_in_app",
                fallback = "\u2197",
                showChevron = true,
            ) { openUrl("https://ollama.com/") }
        }

        SettingsSection(
            "Project",
            "Browser Agent on GitHub.",
            "globe",
            "\ud83c\udf10",
        ) {
            SettingsRow(
                title = "Releases and APK downloads",
                subtitle = "github.com/$REPO/releases",
                icon = "download",
                fallback = "\u2b07",
                showChevron = true,
            ) { openUrl(RELEASES_PAGE_URL) }
            SettingsDivider()
            SettingsRow(
                title = "Source code",
                subtitle = "github.com/$REPO",
                icon = "open_in_app",
                fallback = "\u2197",
                showChevron = true,
            ) { openUrl("https://github.com/$REPO") }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            modifier = Modifier.width(112.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun FaqRow(question: String, answer: String) {
    var open by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                question,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(10.dp))
            AppIcon(
                if (open) "chevron-up" else "chevron-down",
                size = 18.dp,
                tint = cs.onSurfaceVariant,
                fallback = if (open) "\u25be" else "\u25b8",
            )
        }
        if (open) {
            Spacer(Modifier.size(8.dp))
            Text(
                answer,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
        }
    }
}
