package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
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
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f, fill = false)) {
            val label = if (c.model.isBlank()) hub.s("model_default", proj.modelOptions?.currentModel?.ifBlank { null } ?: "…")
                else c.model.substringAfter('|')
            FilterChip(selected = c.model.isNotBlank(), enabled = !proj.switching,
                onClick = { modelOpen = true; if (proj.modelOptions == null) proj.loadMeta(c.hostId.ifEmpty { hub.activeHostId() }, c.profile) },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.widthIn(max = 280.dp))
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
                label = { Text(c.effort.ifBlank { def }, style = MaterialTheme.typography.labelSmall) })
            DropdownMenu(effortOpen, { effortOpen = false }) {
                Store.EFFORTS.forEach { e ->
                    DropdownMenuItem(text = { Text(e.ifBlank { def }) }, onClick = { proj.chooseEffort(e, c); effortOpen = false },
                        trailingIcon = { if (c.effort == e) Text("✓") })
                }
            }
        }
        // Context meter: used/max tokens, red from 80%.
        val pct = if (c.ctxMax > 0) (c.ctxUsed.toFloat() / c.ctxMax).coerceIn(0f, 1f) else 0f
        val hot = c.ctxMax > 0 && c.ctxUsed * 100 / c.ctxMax >= 80
        val usage = if (c.ctxMax > 0) fmtTok(c.ctxUsed) + "/" + fmtTok(c.ctxMax) else if (c.ctxUsed > 0) fmtTok(c.ctxUsed)
            else if (c.id == null) "—" else hub.s("ctx_title")
        AssistChip(onClick = {}, label = {
            Text(usage, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall,
                color = if (hot) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        })
        if (c.ctxMax > 0) LinearProgressIndicator(progress = { pct }, modifier = Modifier.width(80.dp),
            color = if (hot) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        if (proj.switching) LinearProgressIndicator(Modifier.width(40.dp))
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
