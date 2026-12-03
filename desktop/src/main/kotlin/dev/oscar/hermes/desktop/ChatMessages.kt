package dev.oscar.hermes.desktop

import androidx.compose.foundation.clickable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.Approval
import dev.oscar.hermes.Chat
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Clarify
import dev.oscar.hermes.Formats
import dev.oscar.hermes.Internal
import dev.oscar.hermes.Step
import dev.oscar.hermes.TaskInfo
import dev.oscar.hermes.UiMsg
import java.awt.Desktop
import java.io.File

/** One transcript entry: a bubble for user/assistant turns, a card for files and background tasks. */
@Composable
internal fun MessageRow(hub: ChatController, c: Chat, m: UiMsg) {
    when (m.role) {
        "file" -> if (m.file != null && m.hostId.isBlank() && m.session == null) FileCard(hub, m.file!!) else PcFileBubble(hub, m, c.hostId)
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

    // Image files the message points at (FILE:/MEDIA: lines) show as thumbnails; click to zoom.
    val images = remember(m.text) {
        (files + Internal.mediaPaths(m.text)).distinct().mapNotNull { localImage(it) }
    }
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
                images.forEach { ImageThumb(it) }
                if (m.failed) FailedActions(hub, c, m) else MessageActions(hub, c, m)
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
internal fun ApprovalCard(hub: ChatController, a: Approval, c: Chat) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(hub.s("hermes_asks"), style = MaterialTheme.typography.titleSmall)
            if (a.description.isNotBlank()) Text(a.description, style = MaterialTheme.typography.bodySmall)
            if (a.command.isNotBlank()) ChatCodeBlock("", a.command, hub.s("copy"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                a.choices.forEach { ch -> OutlinedButton(onClick = { hub.msg.answerApproval(ch, c) }) { Text(ch) } }
            }
        }
    }
}

/**
 * Clarify questions from the PC, mirroring the phone dialog: single-select = radio rows, multi-select = checkbox rows,
 * plus a free-text "Other" field per question (open-ended questions get the text field only).
 * Submit sends one answer per question (multi-select = JSON array of labels); Skip sends null.
 */
@Composable
internal fun ClarifyCard(hub: ChatController, cl: Clarify, c: Chat) {
    val answers = remember(cl.reqId) { mutableStateMapOf<String, String>() }
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(hub.s("hermes_asks"), style = MaterialTheme.typography.titleSmall)
            cl.questions.forEach { q ->
                Text(q.question, style = MaterialTheme.typography.bodyMedium)
                if (q.multi) {
                    Text(hub.s("pick_any"), style = MaterialTheme.typography.labelSmall)
                    q.choices.forEach { ch ->
                        val key = q.qid + "\u0000" + ch
                        val on = answers[key] == "1"
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { answers[key] = if (on) "" else "1" }) {
                            Checkbox(checked = on, onCheckedChange = { answers[key] = if (it) "1" else "" }); Text(ch)
                        }
                    }
                    OutlinedTextField(answers[q.qid] ?: "", { answers[q.qid] = it },
                        placeholder = { Text(hub.s("other")) }, modifier = Modifier.fillMaxWidth())
                } else {
                    q.choices.forEach { ch ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { answers[q.qid] = ch }) {
                            RadioButton(selected = answers[q.qid] == ch, onClick = { answers[q.qid] = ch }); Text(ch)
                        }
                    }
                    OutlinedTextField(if (q.choices.contains(answers[q.qid])) "" else answers[q.qid] ?: "", { answers[q.qid] = it },
                        placeholder = { Text(hub.s(if (q.choices.isEmpty()) "answer" else "other")) }, modifier = Modifier.fillMaxWidth())
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = {
                    hub.msg.answerClarify(cl.questions.associate { q ->
                        q.qid to if (!q.multi) (answers[q.qid] ?: "") else {
                            val picked = q.choices.filter { answers[q.qid + "\u0000" + it] == "1" } +
                                listOfNotNull(answers[q.qid]?.trim()?.ifBlank { null })
                            if (picked.isEmpty()) "" else org.json.JSONArray(picked).toString()
                        }
                    }, c)
                }) { Text(hub.s("submit")) }
                TextButton(onClick = { hub.msg.answerClarify(null, c) }) { Text(hub.s("skip")) }
            }
        }
    }
}

/** Unsent message: red "Not sent" with resend / edit / delete (port of the phone's FailedActions). */
@Composable
private fun FailedActions(hub: ChatController, c: Chat, m: UiMsg) {
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { menu = true }) {
            Text("! " + hub.s("send_failed"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text(hub.s("resend")) }, enabled = !c.streaming, onClick = { menu = false; hub.msg.resendFailed(m, c) })
            DropdownMenuItem(text = { Text(hub.s("edit")) }, enabled = !c.streaming, onClick = { menu = false; editing = true })
            DropdownMenuItem(text = { Text(hub.s("delete")) }, onClick = { menu = false; hub.msg.deleteFailed(m, c) })
        }
    }
    if (editing) {
        var t by remember { mutableStateOf(m.resend ?: m.text) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text(hub.s("edit_message")) },
            text = { OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth(), maxLines = 10) },
            confirmButton = { Button(onClick = { editing = false; hub.msg.editFailed(m, t, c) }, enabled = t.isNotBlank()) { Text(hub.s("send")) } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(hub.s("cancel")) } })
    }
}

/** Time + token stats, then copy / edit (own messages) / branch from here; edit and branch need the stored row id. */
@Composable
private fun MessageActions(hub: ChatController, c: Chat, m: UiMsg) {
    val clip = LocalClipboardManager.current
    var editing by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val dim = MaterialTheme.colorScheme.onSurfaceVariant
        if (m.ts > 0) Text(Formats.fmtTime(m.ts), maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall, color = dim)
        if (m.tokIn != null || m.tokOut != null) Text(
            listOfNotNull(m.prefillTps?.let { "prefill " + fmtSpeed(it) }, m.genTps?.let { "generation " + fmtSpeed(it) },
                fmtTok((m.tokIn ?: 0) + (m.tokOut ?: 0)) + " tokens").joinToString(" · "),
            maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall, color = dim, modifier = Modifier.padding(start = 8.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        TextButton(onClick = { clip.setText(AnnotatedString(Internal.stripMedia(m.text))); copied = true }) {
            Text(hub.s(if (copied) "copied" else "copy"), style = MaterialTheme.typography.labelSmall)
        }
        if (m.id != null && !c.streaming) {
            if (m.role == "user") TextButton(onClick = { editing = true }) { Text(hub.s("edit"), style = MaterialTheme.typography.labelSmall) }
            TextButton(onClick = { hub.msg.branchFrom(m, c) }) { Text(hub.s("branch"), style = MaterialTheme.typography.labelSmall) }
        }
    }
    if (editing) {
        var t by remember { mutableStateOf(m.text) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text(hub.s("edit_message")) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(hub.s("edit_warning"), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth(), maxLines = 10) } },
            confirmButton = { Button(onClick = { editing = false; hub.msg.editMessage(m, t, c) }, enabled = t.isNotBlank()) { Text(hub.s("send")) } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(hub.s("cancel")) } })
    }
}

private fun fmtSpeed(v: Float): String =
    (if (v >= 1000f) String.format(java.util.Locale.US, "%.1fk", v / 1000f).replace(".0k", "k") else v.toInt().toString()) + " t/s"
