package app.browseragent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** The start page of a private tab: dark, with a short explanation. */
@Composable
internal fun PrivateStartPage(
    aiAvailable: Boolean = false,
    onAskAi: () -> Unit = {},
    onMoveToNormal: () -> Unit = {},
) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFB39DFF))) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(28.dp))
                AppIcon("incognito", size = 56.dp, fallback = "\ud83d\udd76\ufe0f")
                Spacer(Modifier.height(8.dp))
                Text("Private tab", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(24.dp))
                Text(
                    "Pages you open here are not added to your history. Cookies and site data are deleted when the private tabs are closed, and the app does not keep these tabs for the next start.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Downloads, bookmarks and saved pages stay on your phone. Your internet provider and the sites you visit can still see your visit. " +
                        if (aiAvailable) {
                            "The AI works here too, but private-tab chats are not saved."
                        } else {
                            "The AI does not work in private tabs."
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (aiAvailable) {
                    Spacer(Modifier.height(20.dp))
                    val cs = MaterialTheme.colorScheme
                    Card(Modifier.fillMaxWidth().clickable(onClick = onAskAi)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).background(cs.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon("sparkles", size = 22.dp, tint = cs.onPrimary, fallback = "AI")
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Ask AI to browse for you", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Private-tab chats are kept in memory only and are not saved.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onMoveToNormal,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppIcon("open_in_app", size = 18.dp, fallback = "\u2197")
                    Spacer(Modifier.width(8.dp))
                    Text("Move this tab to Normal tab")
                }
            }
        }
    }
}
