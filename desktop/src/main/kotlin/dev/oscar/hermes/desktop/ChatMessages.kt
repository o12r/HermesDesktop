package dev.oscar.hermes.desktop

import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import dev.oscar.hermes.ReplyPart
import dev.oscar.hermes.UserPart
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.animation.core.animateFloat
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

/** One transcript entry, laid out like the phone's Bubble: full-width colour bands, centred-left cards for files / tasks. */
@Composable
internal fun MessageRow(hub: ChatController, c: Chat, m: UiMsg, live: Boolean = false) {
    if (m.role == "system") {
        Text(m.text, Modifier.fillMaxWidth().padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary, fontStyle = FontStyle.Italic)
        return
    }
    if (m.role == "task") { m.task?.let { TaskCard(hub, it) }; return }
    if (m.role == "file") {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (m.file != null && m.hostId.isBlank() && m.session == null) FileCard(hub, m.file!!) else PcFileBubble(hub, m, c.hostId)
        }
        return
    }
    val user = m.role == "user"
    // Full-width colour bands (no rounded bubbles), as on the phone.
    Box(Modifier.fillMaxWidth()) {
        Surface(shape = RectangleShape, color = if (user) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 2.dp), horizontalAlignment = Alignment.Start) {
                if (user) UserBody(hub, m.text) else AssistantBody(hub, c, m, live)
                if (m.failed) FailedActions(hub, c, m) else MessageActions(hub, c, m)
            }
        }
    }
}

/** Notice card for a sub-agent / background task; click opens its read-only tab. */
@Composable
private fun TaskCard(hub: ChatController, t: TaskInfo) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    if (t.status == "running") LaunchedEffect(t) { while (true) { kotlinx.coroutines.delay(1000); now = System.currentTimeMillis() } }
    val secs = ((if (t.status == "running") now else t.endedAt) - t.startedAt).coerceAtLeast(0) / 1000
    val status = hub.tr(when (t.status) { "running" -> "task_running"; "failed" -> "task_failed"; "stopped" -> "task_stopped"; else -> "task_done" }, t.status)
    val goal = (t.chat.messages.firstOrNull { it.role == "system" }?.text ?: t.chat.title.orEmpty()).replace('\n', ' ').trim()
    val result = if (t.kind == "sa" && t.status != "running") t.chat.messages.lastOrNull { it.role == "assistant" }?.text.orEmpty().replace('\n', ' ').trim() else ""
    val kind = hub.tr(when (t.kind) { "bg" -> "task_background"; "proc" -> "task_process"; else -> "task_subagent" }, t.kind)
    val running = t.status == "running"
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "task").animateFloat(initialValue = 0.35f, targetValue = 1f, animationSpec =
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "p")
    Surface(shape = RoundedCornerShape(10.dp),
        color = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
        border = if (running) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = pulse)) else null,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).clickable { hub.msg.openTask(t) }) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (t.kind == "sa") "\uD83E\uDD16" else "\u2699", Modifier.padding(end = 8.dp))
            Column(Modifier.weight(1f)) {
                Text(kind + if (goal.isNotBlank() && t.kind != "bg") " \u00B7 $goal" else "",
                    style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(status + if (secs > 0 || t.status == "running") " \u00B7 " + (if (secs >= 60) "${secs / 60}m ${secs % 60}s" else "${secs}s") else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (t.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer)
                if (result.isNotBlank()) Text(result, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                if (t.kind == "proc" && t.status == "running") {
                    val pc = t.percent
                    if (pc != null) LinearProgressIndicator(progress = { (pc / 100.0).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 4.dp))
                    else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                }
                if (t.kind == "proc" && t.last.isNotBlank())
                    Text((if (t.percent != null && t.status == "running") "${t.percent!!.toInt()}% \u00B7 " else "") + t.last, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            Text("\uD83D\uDD12", Modifier.padding(start = 6.dp))
        }
    }
}

/** A clarify request that was answered or skipped: compact, not interactive; the answer is emphasised. */
@Composable
private fun AnsweredClarifyCard(hub: ChatController, items: List<dev.oscar.hermes.ClarifyAns>) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(hub.s("hermes_asks"), style = MaterialTheme.typography.labelMedium)
            items.forEach { x ->
                Text(x.question, style = MaterialTheme.typography.bodySmall)
                Text(x.answer ?: hub.s("clarify_skipped"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                    fontStyle = if (x.answer == null) FontStyle.Italic else FontStyle.Normal)
            }
        }
    }
}

/** An assistant reply: every text segment in order, then the collapsible thinking / tool details at the bottom. */
@Composable
private fun AssistantBody(hub: ChatController, c: Chat, m: UiMsg, live: Boolean) {
    if (m.steps.none { it.kind == "text" }) ReplyText(hub, c, m.raw ?: m.text, live, placeholder = true)
    dev.oscar.hermes.splitAtClarify(m.steps).forEach { ch ->
        ch.steps.filter { it.kind == "text" }.forEach { st -> ReplyText(hub, c, st.detail, live) }
        val details = ch.steps.filter { it.kind != "text" }
        if (details.isNotEmpty()) StepsView(hub, c, details, live)
        ch.clarify?.let { AnsweredClarifyCard(hub, it) }
    }
    if (m.steps.none { it.kind != "text" && it.kind != "clarify" } && m.tools.isNotEmpty()) Text("\uD83D\uDD27 " + m.tools.joinToString(", "), style = MaterialTheme.typography.labelSmall)
}

/** A user message: its text, with each FILE: line shown as a compact file chip (images also as a thumbnail). */
@Composable
private fun UserBody(hub: ChatController, text: String) {
    val parts = remember(text) { Internal.userParts(text) }
    if (parts.none { it is UserPart.File }) { Text(text); return }
    parts.forEach { p -> when (p) {
        is UserPart.Text -> Text(p.s)
        is UserPart.File -> {
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(vertical = 2.dp)) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AttachFile, null, Modifier.size(16.dp))
                    Text(Internal.fileName(p.path), Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                }
            }
            localImage(p.path)?.let { ImageThumb(it) }
        }
    } }
}

/** Reply text in order, with each MEDIA reference replaced by its file card (image thumbnail when local) at that spot. */
@Composable
private fun ReplyText(hub: ChatController, c: Chat, raw: String, live: Boolean, placeholder: Boolean = false) {
    val segs = remember(raw, live) { Internal.segments(raw, live).filter { it !is ReplyPart.Text || it.s.isNotBlank() } }
    if (segs.isEmpty()) { if (placeholder) ChatMarkdown("\u2026", hub.s("copy")); return }
    segs.forEach { sg -> when (sg) {
        is ReplyPart.Text -> ChatMarkdown(sg.s, hub.s("copy"), hub.tr("copied", "Copied"))
        is ReplyPart.Media -> {
            val img = localImage(sg.path)
            if (img != null) ImageThumb(img)
            else if (File(sg.path).isFile) Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) { FileCard(hub, sg.path) }
            else {
                // Not a local path: the file lives on the PC. Same card as an Inbox file; state comes from the PC file records by name.
                val name = Internal.fileName(sg.path)
                val sid = c.id.orEmpty()
                val hid = c.hostId.ifEmpty { hub.activeHostId() }
                val known = hub.pc.fileUris[hub.pc.fileKey(hid, c.profile, sid, name)] ?: hub.pc.fileUris[hub.pc.fileKey(hid, null, sid, name)]
                val stored = remember(sid, name) { runCatching { hub.pc.store.sessionFiles(sid).lastOrNull { it.first == name }?.second }.getOrNull() }
                val uri = (known ?: stored)?.takeIf { it.isNotBlank() }
                val fm = remember(name, uri, sid, hid) { UiMsg("file", name, file = uri, hostId = hid, session = c.id) }
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) { PcFileBubble(hub, fm, hid) }
            }
        }
    } }
}

/** Hermes's thinking and tool calls behind a reply: collapsed by default, each tool's output collapsible too (phone StepsView). */
@Composable
private fun StepsView(hub: ChatController, c: Chat, steps: List<Step>, live: Boolean) {
    var userOpen by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(live) { if (!live) userOpen = false }
    val open = userOpen ?: false
    val tools = steps.count { it.kind == "tool" }; val thinking = steps.any { it.kind == "thinking" }
    val summary = listOfNotNull(if (thinking) hub.tr("steps_thinking", "Thinking") else null,
        if (tools > 0) hub.tr("steps_tools", "%1\$d tool calls", tools) else null).joinToString(" \u00B7 ")
    Row(Modifier.clickable { userOpen = !open }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        Text(" " + summary + if (!open && tools > 0) "  \u00B7  " + steps.filter { it.kind == "tool" }.joinToString(", ") { it.name }.take(80) else "",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (open) SelectionContainer { Column(Modifier.padding(start = 6.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEach { st ->
            if (st.kind == "thinking") Text("\uD83D\uDCAD " + st.detail.take(4000), style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            else {
                var outOpen by remember(st.toolId ?: st.name) { mutableStateOf(false) }
                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                    Column(Modifier.fillMaxWidth().padding(8.dp)) {
                        Text("\uD83D\uDD27 " + st.name, style = MaterialTheme.typography.labelMedium)
                        if (st.detail.isNotBlank()) Text(st.detail, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 12, overflow = TextOverflow.Ellipsis)
                        dev.oscar.hermes.Steps.visionImage(st.name, st.detail)?.let { VisionThumb(hub, c, it) }
                        val stOut = st.output
                        when {
                            stOut == null -> Text(hub.tr("steps_running", "running\u2026"), style = MaterialTheme.typography.labelSmall)
                            stOut.isNotBlank() -> {
                                Text((if (outOpen) "\u25BE " else "\u25B8 ") + hub.tr("steps_output", "Output"), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { outOpen = !outOpen }.padding(top = 4.dp))
                                if (outOpen) Text(stOut, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                if (outOpen) Text("\u25B4 " + hub.tr("steps_collapse", "Collapse"), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { outOpen = false }.padding(top = 2.dp))
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.clickable { userOpen = false }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.ExpandLess, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Text(" " + hub.tr("steps_collapse", "Collapse"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    } }
}

/** The image a vision_analyze call looked at: thumbnail (bytes cached in PcController), click opens [ZoomImage]. */
@Composable
private fun VisionThumb(hub: ChatController, c: Chat, ref: String) {
    val hid = c.hostId.ifEmpty { hub.activeHostId() }
    var zoom by remember { mutableStateOf(false) }
    val res by androidx.compose.runtime.produceState<Result<androidx.compose.ui.graphics.ImageBitmap>?>(null, ref, hid) {
        value = runCatching {
            val b = hub.pc.readImage(ref, hid)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { org.jetbrains.skia.Image.makeFromEncoded(b).toComposeImageBitmap() }
        }
    }
    val img = res?.getOrNull()
    if (img != null) {
        androidx.compose.foundation.Image(img, null, Modifier.padding(top = 4.dp).widthIn(max = 360.dp).heightIn(max = 240.dp).clickable { zoom = true }, contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        if (zoom) ZoomImage(img, ref.substringAfterLast('/').substringAfterLast('\\')) { zoom = false }
    } else if (res != null) Text(hub.tr("steps_image_failed", "Could not load image"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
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

/** Yes/no question the app itself raises in the chat (compress after a model switch, guarded model pick). */
@Composable
internal fun ConfirmCard(hub: ChatController, title: String, msg: String, ok: String, cancel: String, onOk: () -> Unit, onCancel: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(msg, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onOk) { Text(ok) }
                TextButton(onClick = onCancel) { Text(cancel) }
            }
        }
    }
}

/**
 * Approval prompt from the PC. Buttons answer the chat this card lives in: it is only rendered inside that
 * chat's transcript, and ChatPane shows exactly one chat, so answerApproval always reaches the right one.
 */
@Composable
internal fun ApprovalCard(hub: ChatController, a: Approval, c: Chat) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary), modifier = Modifier.fillMaxWidth()) {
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
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary), modifier = Modifier.fillMaxWidth()) {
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

/** Unsent message: red ! with resend / edit / delete (phone FailedActions). */
@Composable
private fun ColumnScope.FailedActions(hub: ChatController, c: Chat, m: UiMsg) {
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    Box(Modifier.align(Alignment.End)) {
        Row(Modifier.clickable { menu = true }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Error, hub.s("send_failed"), tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
            Text(" " + hub.s("send_failed"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text(hub.s("resend")) }, leadingIcon = { Icon(Icons.Default.Refresh, null) },
                enabled = !c.streaming, onClick = { menu = false; hub.msg.resendFailed(m, c) })
            DropdownMenuItem(text = { Text(hub.s("edit")) }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                enabled = !c.streaming, onClick = { menu = false; editing = true })
            DropdownMenuItem(text = { Text(hub.s("delete")) }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                onClick = { menu = false; hub.msg.deleteFailed(m, c) })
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

/** Time + token stats, then icon buttons: copy / edit (own messages) / branch from here (phone MessageActions). */
@Composable
private fun ColumnScope.MessageActions(hub: ChatController, c: Chat, m: UiMsg) {
    val clip = LocalClipboardManager.current
    var editing by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        val mod = Modifier.size(32.dp)
        val dim = MaterialTheme.colorScheme.onSurfaceVariant
        if (m.ts > 0) Text(Formats.fmtTime(m.ts), maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall,
            color = dim, modifier = Modifier.padding(start = 4.dp))
        if (m.tokIn != null || m.tokOut != null) Text(
            listOfNotNull(m.prefillTps?.let { "prefill " + fmtSpeed(it) }, m.genTps?.let { "generation " + fmtSpeed(it) },
                fmtTok((m.tokIn ?: 0) + (m.tokOut ?: 0)) + " tokens").joinToString(" \u00B7 "),
            maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall, color = dim, modifier = Modifier.padding(start = 8.dp))
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { clip.setText(AnnotatedString(Internal.stripMedia(m.text))); copied = true }, mod) {
            if (copied) Icon(Icons.Default.Check, hub.tr("copied", "Copied"), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            else Icon(Icons.Default.ContentCopy, hub.s("copy"), Modifier.size(16.dp)) }
        if (m.id != null && !c.streaming) {
            if (m.role == "user") IconButton(onClick = { editing = true }, mod) { Icon(Icons.Default.Edit, hub.s("edit"), Modifier.size(16.dp)) }
            IconButton(onClick = { hub.msg.branchFrom(m, c) }, mod) { Icon(Icons.Default.CallSplit, hub.s("branch"), Modifier.size(16.dp)) }
        }
    }
    if (editing) {
        var t by remember { mutableStateOf(m.text) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text(hub.s("edit_message")) },
            text = { Column { Text(hub.s("edit_warning"), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp)); OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth(), maxLines = 10) } },
            confirmButton = { Button(onClick = { editing = false; hub.msg.editMessage(m, t, c) }, enabled = t.isNotBlank()) { Text(hub.s("send")) } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(hub.s("cancel")) } })
    }
}

private fun fmtSpeed(v: Float): String =
    (if (v >= 1000f) String.format(java.util.Locale.US, "%.1fk", v / 1000f).replace(".0k", "k") else v.toInt().toString()) + " t/s"
