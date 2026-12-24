package app.browseragent.ui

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
import app.browseragent.data.ReleaseInfo
import app.browseragent.data.Updates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val REPO = "nafis0p/browser-agent"
private const val RELEASES_PAGE_URL = "https://github.com/$REPO/releases"

private sealed class UpdateState {
    class UpToDate(val release: ReleaseInfo) : UpdateState()
    class Available(val release: ReleaseInfo) : UpdateState()
    class Unknown(val release: ReleaseInfo) : UpdateState()
}

/** GeckoView's version, when its generated BuildConfig is available at runtime. */
private fun geckoVersion(): String? = runCatching {
    val cls = Class.forName("org.mozilla.geckoview.BuildConfig")
    (cls.getField("MOZ_APP_VERSION").get(null) as? String)?.trim()?.takeIf { it.isNotEmpty() }
}.getOrNull()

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
        "1. Open Settings > AI settings > Providers & models. No AI provider is set up by default.\n" +
        "2. Under Providers, tap Add provider and fill in Name, Base URL and API key. The Base URL " +
        "examples are under What is a Base URL? above. Remember the Name you gave it.\n" +
        "3. Under Models, tap Add model and give it a name. Add one route per line, written as " +
        "ProviderName: model-id, for example OpenRouter: google/gemini-2.0-flash-001. The part " +
        "before the colon must match the provider's Name, and model-id must be written exactly as " +
        "the provider shows it.\n" +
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
        "requests are made. The only automatic request is the update check to GitHub's release page " +
        "when the browser starts; it sends no account or device ID.\n\n" +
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
    val (versionName, versionCode) = remember { Updates.appVersion(ctx) }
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
            val release = withContext(Dispatchers.IO) { Updates.fetchLatestRelease() }
            if (release == null) {
                updateError = "Could not check GitHub for updates. Check your internet connection and try again."
            } else {
                update = when (Updates.isNewerVersion(release.tag, versionName)) {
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
