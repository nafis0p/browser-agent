package app.browseragent.ui

import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.browseragent.data.AppPrefs

/**
 * The first-run guide shown on a new install: a short welcome, then one-tap paths to set up the
 * AI (no provider is configured yet), personalize the browser, or make it the default browser.
 * Once dismissed or used, it is not shown again.
 */
@Composable
internal fun WelcomeDialog(
    prefs: AppPrefs,
    onSetupAi: () -> Unit,
    onCustomize: () -> Unit,
) {
    val ctx = LocalContext.current
    val roleAnswer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    fun finish(action: () -> Unit) {
        prefs.chooseWelcomeSeen(true)
        action()
    }

    fun askDefaultBrowser() {
        var done = false
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = ctx.getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                try {
                    roleAnswer.launch(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                    done = true
                } catch (e: Exception) {
                    done = false
                }
            }
        }
        if (!done) {
            try {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            } catch (e: Exception) {
                Toast.makeText(
                    ctx,
                    "Open Android Settings > Apps > Default apps > Browser app",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = { prefs.chooseWelcomeSeen(true) },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(
                    "sparkles",
                    size = 24.dp,
                    tint = MaterialTheme.colorScheme.primary,
                    fallback = "\u2728",
                )
                Spacer(Modifier.width(10.dp))
                Text("Welcome to Browser Agent")
            }
        },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "A private browser with an optional AI helper. Here is a quick guide to get started; " +
                        "you can change everything later in Settings.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                WelcomeGuideRow(
                    icon = "key",
                    fallback = "\ud83d\udd11",
                    title = "Set up the AI (optional)",
                    subtitle = "No AI provider is set up yet. Add your own provider, API key and model when you want the AI.",
                ) { finish(onSetupAi) }
                WelcomeGuideRow(
                    icon = "pallet",
                    fallback = "\ud83c\udfa8",
                    title = "Customize the browser",
                    subtitle = "Pick a theme, accent colour, start-page background, search engine and more.",
                ) { finish(onCustomize) }
                WelcomeGuideRow(
                    icon = "globe",
                    fallback = "\ud83c\udf10",
                    title = "Set as default browser",
                    subtitle = "Let Browser Agent open the web links you tap in other apps.",
                ) { finish { askDefaultBrowser() } }
                Text(
                    "The browser works fully without the AI. Nothing is sent to any AI provider unless " +
                        "you set one up and ask it something.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { prefs.chooseWelcomeSeen(true) }) {
                Text("Start browsing")
            }
        },
    )
}

@Composable
private fun WelcomeGuideRow(
    icon: String,
    fallback: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerHigh,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsIconBadge(icon, fallback, size = 38.dp, iconSize = 20.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(6.dp))
            AppIcon("chevron-right", size = 18.dp, tint = cs.onSurfaceVariant, fallback = "\u203a")
        }
    }
}
