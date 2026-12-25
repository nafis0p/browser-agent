package app.browseragent.ui

import android.app.KeyguardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** True when the phone has a screen lock, which biometrics or a PIN can confirm. */
internal fun privateLockAvailable(ctx: Context): Boolean {
    val keyguard = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    return keyguard?.isDeviceSecure == true
}

/**
 * Covers the app while the private window is locked. It blocks every tap behind it and only
 * offers to unlock or go back to normal tabs.
 */
@Composable
internal fun PrivateLockScreen(
    unlocking: Boolean,
    onUnlock: () -> Unit,
    onUseNormalTabs: () -> Unit,
) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFB39DFF))) {
        val cs = MaterialTheme.colorScheme
        Box(
            Modifier
                .fillMaxSize()
                .background(cs.background)
                .pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.fillMaxSize().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.size(82.dp).clip(CircleShape).background(cs.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon("incognito", size = 40.dp, tint = cs.primary, fallback = "\ud83d\udd76")
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    "Private tabs are locked",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = cs.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Unlock with your fingerprint, face or screen lock to see private tabs. " +
                        "They stay hidden until you confirm it is you.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = onUnlock,
                    enabled = !unlocking,
                    modifier = Modifier.width(220.dp),
                ) {
                    if (unlocking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = cs.onPrimary,
                        )
                    } else {
                        AppIcon("key", size = 18.dp, tint = cs.onPrimary, fallback = "\ud83d\udc46")
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (unlocking) "Waiting for unlock" else "Unlock")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onUseNormalTabs,
                    enabled = !unlocking,
                    modifier = Modifier.width(220.dp),
                ) {
                    Text("Use normal tabs")
                }
            }
        }
    }
}
