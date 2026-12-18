package app.browseragent.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/**
 * A small "i" button. Tapping it shows [help] in a popover under the button; tapping the button
 * again or anywhere outside closes it. Explanations live here instead of on the screen all the
 * time, so the settings stay short.
 *
 * [alignToEnd] puts the popover to the left of the button, for buttons that sit on the right side
 * of a row (before a switch); otherwise the popover opens to the right.
 */
@Composable
internal fun InfoButton(
    help: String,
    modifier: Modifier = Modifier,
    alignToEnd: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .clickable { open = !open },
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(
                name = "info",
                size = 15.dp,
                tint = if (open) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                fallback = "i",
                contentDescription = "More information",
            )
        }
        if (open) {
            val density = LocalDensity.current
            Popup(
                alignment = if (alignToEnd) Alignment.TopEnd else Alignment.TopStart,
                offset = IntOffset(0, with(density) { 30.dp.roundToPx() }),
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = 6.dp,
                    modifier = Modifier.padding(8.dp),
                ) {
                    Text(
                        help,
                        Modifier
                            .widthIn(max = 300.dp)
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

/** A section title with an "i" button beside it; the button shows [help] in a popover. */
@Composable
internal fun HelpTitle(
    title: String,
    help: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleLarge,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = style)
        Spacer(Modifier.width(6.dp))
        InfoButton(help)
    }
}
