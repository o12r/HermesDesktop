package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.Chat
import dev.oscar.hermes.ChatController

/**
 * Composer for [c]: multiline input, Enter sends, Shift+Enter newline. While [c] is streaming, Enter queues the
 * message (sent in order when the turn ends, see ChatController.drainQueue). Slash commands go through sendMessage unchanged.
 */
@Composable
fun ChatComposer(hub: ChatController, c: Chat) {
    if (c.readOnly) return
    val busy = c.streaming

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
                onValueChange = { c.draft = it },
                modifier = Modifier.weight(1f).onPreviewKeyEvent { ev ->
                    val enter = ev.key == Key.Enter || ev.key == Key.NumPadEnter
                    if (ev.type == KeyEventType.KeyDown && enter && !ev.isShiftPressed) { send(); true } else false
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
}
