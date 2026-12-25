package app.browseragent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.browseragent.agent.Kind
import app.browseragent.agent.LogEntry

// The building blocks of the AI chat: bubbles, the steps accordion, the empty state and the
// edit box. The panel itself is in AiPanel.kt.

internal fun chatText(entries: List<LogEntry>): String =
    entries
        .filter { it.kind == Kind.USER || it.kind == Kind.ASSISTANT || it.kind == Kind.ERROR }
        .joinToString("\n\n") { (if (it.kind == Kind.USER) "You: " else "AI: ") + it.text }

/**
 * Messages are shown as bubbles; runs of tool and info lines are folded into one steps accordion.
 * index is the position of the message in the full list of entries (needed for editing).
 */
internal sealed class ChatItem {
    class Msg(val index: Int, val e: LogEntry) : ChatItem()
    class Steps(val start: Int, val lines: List<LogEntry>) : ChatItem()
}

internal fun groupEntries(entries: List<LogEntry>): List<ChatItem> {
    val out = ArrayList<ChatItem>()
    var current: ArrayList<LogEntry>? = null
    var currentStart = 0
    for ((idx, e) in entries.withIndex()) {
        if (e.kind == Kind.TOOL || e.kind == Kind.INFO) {
            val list = current ?: ArrayList<LogEntry>().also {
                current = it
                currentStart = idx
            }
            list.add(e)
        } else {
            val done = current
            if (done != null) {
                out.add(ChatItem.Steps(currentStart, done))
                current = null
            }
            out.add(ChatItem.Msg(idx, e))
        }
    }
    val tail = current
    if (tail != null) out.add(ChatItem.Steps(currentStart, tail))
    return out
}

/** Collapsible list of what the agent did (like the steps shown in the Claude app). */
@Composable
internal fun StepsGroup(lines: List<LogEntry>, expanded: Boolean, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val actions = lines.count { it.kind == Kind.TOOL }
    val last = lines.lastOrNull { it.kind == Kind.TOOL }?.text?.substringBefore('(')
        ?: lines.last().text.take(40)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerHigh.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.clickable(onClick = onToggle).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = cs.primary.copy(alpha = 0.12f)) {
                    AppIcon(
                        if (expanded) "chevron-down" else "chevron-right",
                        size = 16.dp,
                        tint = cs.primary,
                        fallback = if (expanded) "\u25be" else "\u25b8",
                        modifier = Modifier.padding(3.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (actions == 0) "Details" else actions.toString() + (if (actions == 1) " step" else " steps"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (!expanded) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        last,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                for (l in lines) {
                    Text(
                        (if (l.kind == Kind.TOOL) "\u203a " else "\u2022 ") + l.text,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 1.5.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun EmptyChat(modifier: Modifier, onPick: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ideas = listOf(
        Triple("Summarize this page", "Read the current page and give me a short summary.", "sparkles"),
        Triple("What can I do here?", "Look at this page and tell me which actions are possible here.", "search_in_page"),
        Triple("Fill the form on this page", "Find the form and fill it with my personal data.", "edit"),
    )
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(shape = CircleShape, color = cs.primaryContainer.copy(alpha = 0.65f)) {
            AppIcon(
                "sparkles",
                size = 24.dp,
                tint = cs.primary,
                fallback = "\u2726",
                modifier = Modifier.padding(12.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text("How can I help?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(
            "Ask about this page, or let the AI work for you.",
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, prompt, icon) in ideas) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerHigh.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth().clickable { onPick(prompt) },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(12.dp))
                                .background(cs.primary.copy(alpha = 0.13f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon(icon, size = 18.dp, tint = cs.primary, fallback = "\u2726")
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(1.dp))
                            Text(
                                prompt,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier.size(26.dp).clip(CircleShape)
                                .background(cs.primary.copy(alpha = 0.10f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon("chevron-right", size = 15.dp, tint = cs.primary, fallback = "\u203a")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantBubble(text: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.padding(start = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = CircleShape, color = cs.primary.copy(alpha = 0.13f)) {
            AppIcon(
                "sparkles",
                size = 12.dp,
                tint = cs.primary,
                fallback = "\u2726",
                modifier = Modifier.padding(4.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            "AI",
            style = MaterialTheme.typography.labelSmall,
            color = cs.primary,
            fontWeight = FontWeight.SemiBold,
        )
    }
    Surface(
        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
        color = cs.surfaceContainerHigh.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(0.98f),
    ) {
        SelectionContainer {
            MarkdownText(
                text,
                cs.onSurface,
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

/** Reasoning from a thinking model. It stays separate from the answer, hidden until opened. */
@Composable
internal fun DeepThinkCard(text: String, live: Boolean = false, paused: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    // Keep the user's choice while streamed chunks arrive (live ignores the growing text), but
    // start hidden again when a different saved reasoning card reuses this spot.
    val stateKey = if (live) "" else text
    var open by remember(live, stateKey) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerHigh.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(0.98f),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        onClickLabel = if (open) "Hide reasoning" else "Show reasoning",
                    ) { open = !open }
                    .padding(
                        start = 12.dp,
                        end = 12.dp,
                        top = 9.dp,
                        bottom = if (open) 4.dp else 9.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon("deepthink", size = 15.dp, tint = cs.primary, fallback = "\u25c7")
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        live && paused -> "DeepThink paused"
                        live -> "DeepThink\u2026"
                        else -> "DeepThink"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                if (live) {
                    if (!paused) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 2.dp,
                            color = cs.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                    } else {
                        AppIcon(
                            "pause",
                            size = 13.dp,
                            tint = cs.primary,
                            fallback = "\u23f8",
                            contentDescription = "Paused",
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                }
                AppIcon(
                    if (open) "chevron-up" else "chevron-down",
                    size = 15.dp,
                    tint = cs.onSurfaceVariant,
                    fallback = if (open) "\u2303" else "\u2304",
                    contentDescription = if (open) "Hide reasoning" else "Show reasoning",
                )
            }
            if (open) {
                SelectionContainer {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                    )
                }
            }
        }
    }
}

/** The assistant bubble shown while chunks are still arriving. */
@Composable
internal fun StreamingReply(reasoning: String, text: String, paused: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (reasoning.isNotBlank()) DeepThinkCard(reasoning, live = true, paused = paused)
        if (text.isNotBlank()) {
            AssistantBubble(text)
        } else if (reasoning.isBlank()) {
            Row(
                Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (paused) {
                    AppIcon(
                        "pause",
                        size = 14.dp,
                        tint = cs.primary,
                        fallback = "\u23f8",
                        contentDescription = "Paused",
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = cs.primary,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (paused) "Paused" else "Thinking\u2026",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

/** The text box shown in place of a message while it is edited. */
@Composable
internal fun EditBox(
    text: String,
    onText: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    saveLabel: String,
) {
    Column(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 10,
            shape = RoundedCornerShape(14.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onCancel) {
                AppIcon("close", size = 16.dp, fallback = "\u2715")
                Spacer(Modifier.width(4.dp))
                Text("Cancel")
            }
            Button(onClick = onSave) {
                AppIcon("save", size = 16.dp, fallback = "\ud83d\udcbe")
                Spacer(Modifier.width(4.dp))
                Text(saveLabel)
            }
        }
    }
}

@Composable
internal fun Bubble(
    e: LogEntry,
    busy: Boolean,
    editing: Boolean,
    editText: String,
    onEditText: (String) -> Unit,
    onStartEdit: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onCopy: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    when (e.kind) {
        Kind.USER -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            if (editing) {
                EditBox(editText, onEditText, onCancel, onSave, "Save & resend")
            } else {
                Text(
                    "You",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(end = 6.dp, bottom = 3.dp),
                )
                Surface(
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 6.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
                    color = cs.primaryContainer,
                    modifier = Modifier.fillMaxWidth(0.86f),
                ) {
                    SelectionContainer {
                        Text(
                            e.text,
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            color = cs.onPrimaryContainer,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = { onCopy(e.text) },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        AppIcon("copy", size = 15.dp, fallback = "\ud83d\udccb")
                        Spacer(Modifier.width(4.dp))
                        Text("Copy", style = MaterialTheme.typography.labelSmall)
                    }
                    if (!busy) {
                        TextButton(
                            onClick = onStartEdit,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            AppIcon("edit", size = 15.dp, fallback = "\u270e")
                            Spacer(Modifier.width(4.dp))
                            Text("Edit", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        Kind.ASSISTANT -> Column(Modifier.fillMaxWidth()) {
            if (editing) {
                EditBox(editText, onEditText, onCancel, onSave, "Save")
            } else {
                AssistantBubble(e.text)
                Row {
                    TextButton(
                        onClick = { onCopy(e.text) },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        AppIcon("copy", size = 15.dp, fallback = "\ud83d\udccb")
                        Spacer(Modifier.width(4.dp))
                        Text("Copy", style = MaterialTheme.typography.labelSmall)
                    }
                    if (!busy) {
                        TextButton(
                            onClick = onStartEdit,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            AppIcon("edit", size = 15.dp, fallback = "\u270e")
                            Spacer(Modifier.width(4.dp))
                            Text("Edit", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        Kind.REASONING -> DeepThinkCard(e.text)
        Kind.ERROR -> Column(Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.errorContainer,
                border = BorderStroke(1.dp, cs.error.copy(alpha = 0.3f)),
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    AppIcon("warning", size = 18.dp, tint = cs.onErrorContainer, fallback = "\u26a0")
                    Spacer(Modifier.width(8.dp))
                    SelectionContainer(Modifier.weight(1f)) {
                        Text(e.text, color = cs.onErrorContainer)
                    }
                }
            }
            TextButton(
                onClick = { onCopy(e.text) },
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                AppIcon("copy", size = 15.dp, fallback = "\ud83d\udccb")
                Spacer(Modifier.width(4.dp))
                Text("Copy", style = MaterialTheme.typography.labelSmall)
            }
        }
        else -> {}
    }
}
