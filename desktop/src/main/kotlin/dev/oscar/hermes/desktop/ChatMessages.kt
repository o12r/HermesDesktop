package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.Approval
import dev.oscar.hermes.Chat
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Clarify
import dev.oscar.hermes.Step
import dev.oscar.hermes.TaskInfo
import dev.oscar.hermes.UiMsg
import java.awt.Desktop
import java.io.File

/** One transcript entry: a bubble for user/assistant turns, a card for files and background tasks. */
@Composable
internal fun MessageRow(hub: ChatController, c: Chat, m: UiMsg) {
    when (m.role) {
        "file" -> m.file?.let { FileCard(hub, it) }
        "task" -> m.task?.let { TaskCard(it) }
        else -> Bubble(hub, c, m)
    }
}

@Composable
private fun Bubble(hub: ChatController, c: Chat, m: UiMsg) {
    val user = m.role == "user"
    // FILE:<path> lines become file cards; MEDIA: lines become a media card. Both are stripped from the prose.
    val lines = m.text.lines()
    val files = lines.mapNotNull { ln -> ln.trim().takeIf { it.startsWith("FILE:") }?.removePrefix("FILE:")?.trim()?.ifBlank { null } }
    val hasMedia = lines.any { it.trim().startsWith("MEDIA:") }
    val body = lines.filterNot { ln -> ln.trim().let { it.startsWith("FILE:") || it.startsWith("MEDIA:") } }.joinToString("\n").trim()

    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
        Surface(
            color = if (user) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.widthIn(max = 720.dp),
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (m.steps.isNotEmpty()) StepsCard(hub, m.steps)
                if (body.isNotBlank()) {
                    if (user) Text(body, style = MaterialTheme.typography.bodyMedium)
                    else ChatMarkdown(body, hub.s("copy"))
                }
                files.forEach { FileCard(hub, it) }
                if (hasMedia) Text(hub.s("media_attachment"), style = MaterialTheme.typography.labelMedium)
                if (m.tools.isNotEmpty()) m.tools.forEach {
                    Text("› $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (m.failed) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("!", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { m.resend?.let { hub.msg.sendMessage(it, emptyList(), c) } }) { Text(hub.s("resend")) }
                }
            }
        }
    }
}

/** Thinking / tool calls / tool output behind a reply, collapsed by default. */
@Composable
private fun StepsCard(hub: ChatController, steps: List<Step>) {
    var open by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(6.dp)) {
            TextButton(onClick = { open = !open }) { Text("${hub.s("tool_steps")} (${steps.size})") }
            if (open) steps.forEach { s ->
                Text("${s.kind} · ${s.name}${if (s.detail.isNotBlank()) " — ${s.detail}" else ""}",
                    style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                s.output?.takeIf { it.isNotBlank() }?.let { ChatCodeBlock("", it, hub.s("copy")) }
            }
        }
    }
}

/** Background process / sub-agent card. Read-only; its transcript opens as its own tab elsewhere. */
@Composable
private fun TaskCard(t: TaskInfo) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp)) {
            Text("${t.kind} · ${t.status}", style = MaterialTheme.typography.titleSmall)
            t.percent?.let { Text("${it.toInt()}%", style = MaterialTheme.typography.labelSmall) }
            if (t.last.isNotBlank()) Text(t.last, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A file the reply produced (FILE: line or saved file). Opens with the OS default app. */
@Composable
internal fun FileCard(hub: ChatController, path: String) {
    val f = File(path)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(f.name.ifBlank { path }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(path, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { openWithOs(f) }) { Text(hub.s("open")) }
        }
    }
}

private fun openWithOs(f: File) {
    runCatching { if (Desktop.isDesktopSupported() && f.exists()) Desktop.getDesktop().open(f) }
}

/**
 * Approval prompt from the PC. Buttons answer the chat this card lives in: it is only rendered inside that
 * chat's transcript, and ChatPane shows exactly one chat, so answerApproval always reaches the right one.
 */
@Composable
internal fun ApprovalCard(hub: ChatController, a: Approval) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(hub.s("hermes_asks"), style = MaterialTheme.typography.titleSmall)
            if (a.description.isNotBlank()) Text(a.description, style = MaterialTheme.typography.bodySmall)
            if (a.command.isNotBlank()) ChatCodeBlock("", a.command, hub.s("copy"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                a.choices.forEach { ch -> OutlinedButton(onClick = { hub.msg.answerApproval(ch) }) { Text(ch) } }
            }
        }
    }
}

/**
 * Clarify questions from the PC. Single choice per question; Submit sends all answers, Cancel sends null.
 * Multi-select questions are shown as single choice (gap: see report).
 */
@Composable
internal fun ClarifyCard(hub: ChatController, cl: Clarify) {
    val picked = remember(cl.reqId) { mutableStateMapOf<String, String>() }
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(hub.s("hermes_asks"), style = MaterialTheme.typography.titleSmall)
            cl.questions.forEach { q ->
                Text(q.question, style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    q.choices.forEach { ch ->
                        val sel = picked[q.qid] == ch
                        if (sel) Button(onClick = { picked[q.qid] = ch }) { Text(ch) }
                        else OutlinedButton(onClick = { picked[q.qid] = ch }) { Text(ch) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { hub.msg.answerClarify(picked.toMap()) },
                    enabled = cl.questions.all { picked.containsKey(it.qid) }) { Text(hub.s("submit")) }
                TextButton(onClick = { hub.msg.answerClarify(null) }) { Text(hub.s("cancel")) }
            }
        }
    }
}
