package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import dev.oscar.hermes.Chat
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Store

/**
 * Model chip (provider-grouped picker), effort chip and context-usage meter, plus the compress / model-switch confirm
 * dialogs. Port of the phone's RuntimeChips; picks go through ProjectController.chooseModel / chooseEffort.
 */
@Composable
fun RuntimeChips(hub: ChatController, c: Chat) {
    val proj = hub.proj
    var modelOpen by remember { mutableStateOf(false) }
    var effortOpen by remember { mutableStateOf(false) }
    val def = hub.s("default_")
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.weight(1f, fill = false)) {
            val label = if (c.model.isBlank()) hub.s("model_default", proj.modelOptions?.currentModel?.ifBlank { null } ?: "…")
                else c.model.substringAfter('|')
            FilterChip(selected = c.model.isNotBlank(), enabled = !proj.switching,
                onClick = { modelOpen = true; if (proj.modelOptions == null) proj.loadMeta(c.hostId.ifEmpty { hub.activeHostId() }, c.profile) },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall) },
                leadingIcon = { Icon(Icons.Default.Memory, null, Modifier.size(16.dp)) },
                modifier = Modifier.widthIn(max = 260.dp))
            DropdownMenu(modelOpen, { modelOpen = false }, Modifier.heightIn(max = 480.dp)) {
                val cur = proj.modelOptions?.currentModel.orEmpty()
                DropdownMenuItem(text = { Text(hub.s("server_default") + if (cur.isNotBlank()) " ($cur)" else "") },
                    onClick = { proj.chooseModel("", c); modelOpen = false },
                    trailingIcon = { if (c.model.isBlank()) Text("✓") })
                if (proj.modelOptions == null) DropdownMenuItem(text = { Text(hub.s("loading_models")) }, onClick = {}, enabled = false)
                val expanded = remember(modelOpen) { mutableStateMapOf<String, Boolean>() }
                val activeKey = c.model.ifBlank { null }
                proj.modelOptions?.choices.orEmpty().groupBy { it.providerName }.forEach { (provider, ms) ->
                    HorizontalDivider()
                    val isCurrent = ms.any { it.key == activeKey || (activeKey == null && it.model == cur) }
                    val open = expanded[provider] == true
                    DropdownMenuItem(
                        text = { Text((if (open) "▾ " else "▸ ") + provider + "  (" + ms.size + ")", style = MaterialTheme.typography.labelLarge,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                        trailingIcon = { if (isCurrent) Text("✓", color = MaterialTheme.colorScheme.primary) },
                        onClick = { expanded[provider] = !open })
                    if (open) ms.forEach { m ->
                        val sel = m.key == activeKey || (activeKey == null && m.model == cur)
                        DropdownMenuItem(text = { Text(m.model, color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                            onClick = { proj.chooseModel(m.key, c); modelOpen = false },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 32.dp, end = 12.dp),
                            trailingIcon = { if (sel) Text("✓") })
                    }
                }
            }
        }
        Box {
            FilterChip(selected = c.effort.isNotBlank(), enabled = !proj.switching, onClick = { effortOpen = true },
                label = { Text(c.effort.ifBlank { def }, style = MaterialTheme.typography.labelSmall) },
                leadingIcon = { Icon(Icons.Default.Psychology, null, Modifier.size(16.dp)) })
            DropdownMenu(effortOpen, { effortOpen = false }) {
                Store.EFFORTS.forEach { e ->
                    DropdownMenuItem(text = { Text(e.ifBlank { def }) }, onClick = { proj.chooseEffort(e, c); effortOpen = false },
                        trailingIcon = { if (c.effort == e) Text("✓") })
                }
            }
        }
        // Background tasks of this chat (phone: clock chip with the running count).
        val tasks = c.messages.mapNotNull { it.task }
        if (tasks.isNotEmpty()) {
            var tasksOpen by remember { mutableStateOf(false) }
            val running = tasks.count { it.status == "running" }
            Box {
                AssistChip(onClick = { tasksOpen = true },
                    label = { Text(running.toString(), style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = { Icon(Icons.Default.Schedule, hub.tr("tasks_chip", "Tasks"), Modifier.size(16.dp)) })
                DropdownMenu(tasksOpen, { tasksOpen = false }) {
                    tasks.forEach { t ->
                        val st = hub.tr(when (t.status) { "running" -> "task_running"; "failed" -> "task_failed"; "stopped" -> "task_stopped"; else -> "task_done" }, t.status)
                        val kind = hub.tr(when (t.kind) { "bg" -> "task_background"; "proc" -> "task_process"; else -> "task_subagent" }, t.kind)
                        DropdownMenuItem(text = { Text(kind + (t.chat.title?.takeIf { it.isNotBlank() && t.kind != "bg" }?.let { " \u00B7 " + it.take(40) } ?: "") + " \u2014 " + st,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge) },
                            onClick = { tasksOpen = false; hub.msg.openTask(t) })
                    }
                }
            }
        }
        // Context meter: used/max tokens, red from 80%.
        val hot = c.ctxMax > 0 && c.ctxUsed * 100 / c.ctxMax >= 80
        val usage = if (c.ctxMax > 0) fmtTok(c.ctxUsed) + "/" + fmtTok(c.ctxMax) else if (c.ctxUsed > 0) fmtTok(c.ctxUsed)
            else if (c.id == null) "—" else hub.s("ctx_title")
        AssistChip(onClick = {}, label = {
            Text(usage, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall,
                color = if (hot) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }, leadingIcon = { Icon(Icons.Default.DataUsage, null, Modifier.size(16.dp)) })
    }

    // The model switch left the context above the new window: offer to compress.
    proj.compressAsk?.takeIf { it === c }?.let { ask ->
        AlertDialog(onDismissRequest = { proj.answerCompress(false) },
            title = { Text(hub.s("compress_ask_title")) },
            text = { Text(hub.s("compress_ask_msg", ask.ctxUsed, ask.ctxMax)) },
            confirmButton = { TextButton(onClick = { proj.answerCompress(true) }) { Text(hub.s("compress_now")) } },
            dismissButton = { TextButton(onClick = { proj.answerCompress(false) }) { Text(hub.s("cancel")) } })
    }
    // The PC asked to confirm a guarded model pick.
    proj.modelConfirm?.takeIf { it.third === c }?.let { (msg, _, _) ->
        AlertDialog(onDismissRequest = { proj.confirmModel(false) },
            title = { Text(hub.s("confirm_model_title")) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { proj.confirmModel(true) }) { Text(hub.s("switch_anyway")) } },
            dismissButton = { TextButton(onClick = { proj.confirmModel(false) }) { Text(hub.s("cancel")) } })
    }
}
