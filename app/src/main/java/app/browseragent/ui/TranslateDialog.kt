package app.browseragent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.browseragent.browser.BrowserController
import app.browseragent.data.AppPrefs
import org.mozilla.geckoview.TranslationsController
import java.util.Locale

private data class TranslateLanguage(val code: String, val label: String)

private fun findLanguage(list: List<TranslateLanguage>, code: String?): TranslateLanguage? {
    if (code.isNullOrBlank()) return null
    val wanted = code.lowercase()
    return list.firstOrNull { it.code.equals(wanted, ignoreCase = true) }
        ?: list.firstOrNull { it.code.substringBefore('-').equals(wanted.substringBefore('-'), ignoreCase = true) }
}

private fun languageName(list: List<TranslateLanguage>, code: String): String =
    findLanguage(list, code)?.label ?: code

/**
 * Translate the page with Firefox Translations (Mozilla Bergamot). The engine runs on the phone:
 * page text is never sent to Google or any other translation service. A language model that is
 * not on the phone yet is downloaded once from Mozilla's servers.
 */
@Composable
internal fun TranslateDialog(browser: BrowserController, prefs: AppPrefs, onClose: () -> Unit) {
    val tab = browser.current
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf("") }
    var loadTry by remember { mutableStateOf(0) }
    var fromLanguages by remember { mutableStateOf<List<TranslateLanguage>>(emptyList()) }
    var toLanguages by remember { mutableStateOf<List<TranslateLanguage>>(emptyList()) }
    var fromCode by remember { mutableStateOf("") }
    var toCode by remember { mutableStateOf("") }

    LaunchedEffect(loadTry) {
        loading = true
        loadError = ""
        try {
            TranslationsController.RuntimeTranslation.isTranslationsEngineSupported().accept(
                { supported ->
                    if (supported != true) {
                        loading = false
                        loadError = "Translation is not supported on this device."
                        return@accept
                    }
                    TranslationsController.RuntimeTranslation.listSupportedLanguages().accept(
                        { support ->
                            val froms = support?.fromLanguages.orEmpty()
                                .map { TranslateLanguage(it.code, it.localizedDisplayName ?: it.code) }
                            val tos = support?.toLanguages.orEmpty()
                                .map { TranslateLanguage(it.code, it.localizedDisplayName ?: it.code) }
                            fromLanguages = froms
                            toLanguages = tos
                            loading = false
                            if (froms.isEmpty() || tos.isEmpty()) {
                                loadError = "No translation languages are available on this device."
                            }
                        },
                        {
                            loading = false
                            loadError = "Could not load the translation languages."
                        },
                    )
                },
                {
                    loading = false
                    loadError = "Translation is not available on this device."
                },
            )
        } catch (e: Exception) {
            loading = false
            loadError = "Translation is not available on this device."
        }
    }

    // Pick sensible defaults: the language shown on the page, and the user's preferred target.
    LaunchedEffect(fromLanguages, toLanguages, tab.translationFrom, tab.translationTo, tab.translationDetected) {
        if (fromLanguages.isNotEmpty() && fromLanguages.none { it.code == fromCode }) {
            val wantedFrom = tab.translationFrom.ifBlank { tab.translationDetected }
            fromCode = findLanguage(fromLanguages, wantedFrom)?.code ?: fromLanguages.first().code
        }
        if (toLanguages.isNotEmpty() && toLanguages.none { it.code == toCode }) {
            val wantedTo = tab.translationTo.ifBlank {
                prefs.translateTarget.ifBlank { Locale.getDefault().language }
            }
            val preferred = findLanguage(toLanguages, wantedTo)
            val fallback = findLanguage(toLanguages, "en")
            toCode = preferred?.code
                ?: fallback?.code
                ?: toLanguages.firstOrNull { it.code != fromCode }?.code
                ?: toLanguages.first().code
        }
    }

    fun startTranslation() {
        if (fromCode.isBlank() || toCode.isBlank() || fromCode == toCode) return
        prefs.chooseTranslateTarget(toCode)
        tab.translatePage(fromCode, toCode)
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon("translate", size = 24.dp, tint = MaterialTheme.colorScheme.primary, fallback = "\ud83c\udf10")
                Spacer(Modifier.width(10.dp))
                Text("Translate page")
            }
        },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "On-device translation by Firefox (Bergamot). The page text is not sent to Google " +
                        "or another translation service; a missing language model is downloaded once from Mozilla.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (tab.translationDetected.isNotBlank()) {
                    Text(
                        "Detected page language: " + languageName(fromLanguages, tab.translationDetected),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Loading languages...", style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (loadError.isNotBlank()) {
                    Text(
                        loadError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (fromLanguages.isEmpty() && toLanguages.isEmpty()) {
                        TextButton(onClick = { loadTry++ }) { Text("Try again") }
                    }
                } else {
                    LanguagePicker(
                        label = "From",
                        selectedCode = fromCode,
                        options = fromLanguages,
                        enabled = !tab.translationBusy,
                        onSelect = { fromCode = it },
                    )
                    LanguagePicker(
                        label = "To",
                        selectedCode = toCode,
                        options = toLanguages,
                        enabled = !tab.translationBusy,
                        onSelect = { toCode = it },
                    )

                    if (fromCode == toCode && fromCode.isNotBlank()) {
                        Text(
                            "Choose a different language to translate into.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    if (tab.translationBusy) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "Translating... the first use downloads the language model.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    if (tab.translationError.isNotBlank()) {
                        Text(
                            tab.translationError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    if (tab.translationActive) {
                        Text(
                            "Translated from " + languageName(fromLanguages, tab.translationFrom) +
                                " to " + languageName(toLanguages, tab.translationTo) + ".",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        OutlinedButton(
                            onClick = { tab.restoreOriginalPage() },
                            enabled = !tab.translationBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            AppIcon("refresh", size = 18.dp, fallback = "\u21bb")
                            Spacer(Modifier.width(8.dp))
                            Text("Show original page")
                        }
                    }

                    Button(
                        onClick = { startTranslation() },
                        enabled = !tab.translationBusy && fromCode.isNotBlank() && toCode.isNotBlank() && fromCode != toCode,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AppIcon("translate", size = 18.dp, fallback = "\ud83c\udf10")
                        Spacer(Modifier.width(8.dp))
                        Text(if (tab.translationActive) "Translate to this language" else "Translate")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun LanguagePicker(
    label: String,
    selectedCode: String,
    options: List<TranslateLanguage>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val selectedLabel = findLanguage(options, selectedCode)?.label ?: selectedCode.ifBlank { "Choose" }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.weight(1f).padding(vertical = 2.dp)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    selectedLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            AppIcon("chevron-down", size = 18.dp, fallback = "\u25be")
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.heightIn(max = 320.dp),
        ) {
            for (language in options) {
                DropdownMenuItem(
                    text = { Text(language.label) },
                    onClick = {
                        open = false
                        onSelect(language.code)
                    },
                )
            }
        }
    }
}
