package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.Chat
import dev.oscar.hermes.ChatController

/** Pastes longer than this (chars, one change) ask whether to attach them as a paste.txt file (same as the phone). */
private const val PASTE_FILE_CHARS = 2000

/** The part of [after] that was inserted relative to [before] (common prefix/suffix removed). */
private fun insertedText(before: String, after: String): String {
    var pre = 0
    val max = minOf(before.length, after.length)
    while (pre < max && before[pre] == after[pre]) pre++
    var suf = 0
    while (suf < max - pre && before[before.length - 1 - suf] == after[after.length - 1 - suf]) suf++
    return after.substring(pre, after.length - suf)
}

/**
 * Composer for [c]: runtime chips, multiline input, Enter sends, Shift+Enter newline. Ctrl+V attaches a clipboard image or
 * copied files; a long text paste asks whether to attach it as paste.txt. While [c] is streaming, Enter queues the
 * message (sent in order when the turn ends, see ChatController.drainQueue). Slash commands go through sendMessage unchanged.
 */
@Composable
fun ChatComposer(hub: ChatController, c: Chat) {
    if (c.readOnly) return
    val busy = c.streaming
    // A long paste asks first: (text before the paste, text after it). Decided via the dialog below, never re-asked.
    var pendingPaste by remember(c) { mutableStateOf<Pair<String, String>?>(null) }

    fun send() {
        val text = c.draft.trim()
        if (text.isEmpty() && hub.attachments.isEmpty()) return
        c.draft = ""
        if (busy) {
            if (text.isNotEmpty()) c.queue.add(text)
            return
        }
        val atts = hub.attachments.toList()
        hub.attachments.clear()
        hub.msg.sendMessage(text, atts, c)
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RuntimeChips(hub, c)
        if (hub.attachments.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            hub.attachments.toList().forEachIndexed { i, a ->
                OutlinedButton(onClick = { if (i < hub.attachments.size) hub.attachments.removeAt(i) }) { Text("${a.name} ×") }
            }
        }
        // Queued while streaming: shown in order, each removable before it is sent.
        c.queue.toList().forEachIndexed { i, q ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("↳ $q", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 2)
                TextButton(onClick = { if (i < c.queue.size) c.queue.removeAt(i) }) { Text(hub.s("remove")) }
            }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = c.draft,
                onValueChange = { new ->
                    if (hub.hotfix.attachments && !busy && new.length - c.draft.length > PASTE_FILE_CHARS) pendingPaste = c.draft to new
                    else c.draft = new
                },
                modifier = Modifier.weight(1f).onPreviewKeyEvent { ev ->
                    val enter = ev.key == Key.Enter || ev.key == Key.NumPadEnter
                    if (ev.type == KeyEventType.KeyDown && enter && !ev.isShiftPressed) { send(); true }
                    else if (ev.type == KeyEventType.KeyDown && ev.key == Key.V && ev.isCtrlPressed && !ev.isShiftPressed) {
                        // Clipboard image / copied files become attachments and the paste is consumed; anything else is a normal text paste.
                        val paths = DesktopClipboard.attachablePaths()
                        if (paths.isNotEmpty()) { attachPaths(hub, paths); true } else false
                    } else false
                },
                placeholder = { Text(hub.s("message_hint")) },
                minLines = 1,
                maxLines = 8,
            )
            OutlinedButton(onClick = { pickAndAttach(hub) }) { Text(hub.s("attach")) }
            if (busy) OutlinedButton(onClick = { hub.msg.stop() }) { Text(hub.s("stop")) }
            Button(onClick = { send() }, enabled = c.draft.isNotBlank() || hub.attachments.isNotEmpty()) {
                Text(hub.s(if (busy) "queue" else "send"))
            }
        }
    }

    pendingPaste?.let { (before, after) ->
        AlertDialog(
            onDismissRequest = { pendingPaste = null; c.draft = after },
            title = { Text(hub.s("paste_title")) },
            text = { Text(hub.s("paste_text")) },
            confirmButton = {
                TextButton(onClick = {
                    pendingPaste = null; c.draft = before
                    attachPaths(hub, listOf(DesktopClipboard.writePaste(insertedText(before, after))))
                }) { Text(hub.s("paste_attach")) }
            },
            dismissButton = { TextButton(onClick = { pendingPaste = null; c.draft = after }) { Text(hub.s("paste_keep")) } })
    }
}
