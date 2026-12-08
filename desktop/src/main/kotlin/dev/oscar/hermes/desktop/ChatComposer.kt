package dev.oscar.hermes.desktop

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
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

/** Slash-command suggestions above the composer (phone SlashSuggestions). */
@Composable
private fun SlashSuggestions(hub: ChatController, input: String, set: (String) -> Unit) {
    if (!input.startsWith("/") || input.contains(' ') || input.contains('\n')) return
    val q = input.drop(1).lowercase()
    val items = hub.msg.commandList()
        .filter { it.first.drop(1).lowercase().contains(q) }.sortedBy { !it.first.drop(1).lowercase().startsWith(q) }.take(30)
    if (items.isEmpty()) return
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).padding(horizontal = 8.dp)) {
        LazyColumn {
            items(items.distinctBy { it.first }, key = { it.first }) { (cmd, d) ->
                ListItem(headlineContent = { Text(cmd) }, supportingContent = { Text(d, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable { set("$cmd ") })
            }
        }
    }
}

/**
 * Composer for [c], laid out like the phone's: slash suggestions, runtime chips, queued / attachment chips, then the
 * field (1 line, 5 when focused) with the buttons stacked on its right (attach, expand, stop, queue, send/steer).
 * Desktop extras: Enter sends / Shift+Enter newline, Ctrl+V attaches a clipboard image or copied files, a long text paste
 * asks whether to attach it as paste.txt.
 */
@Composable
fun ChatComposer(hub: ChatController, c: Chat, onOpenModelSettings: () -> Unit = {}) {
    if (c.readOnly) return
    val busy = c.streaming
    // A long paste asks first: (text before the paste, text after it). Decided via the dialog below, never re-asked.
    var pendingPaste by remember(c) { mutableStateOf<Pair<String, String>?>(null) }
    var focused by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }

    fun queueDraft() {
        val t = c.draft.trim()
        if (t.isEmpty()) return
        c.queue.add(t); c.draft = ""
    }
    fun send() {
        val text = c.draft.trim()
        if (busy) {  // steer the running turn; attachments stay for the next normal send
            if (text.isEmpty()) return
            c.draft = ""
            hub.msg.steer(text, c)
            return
        }
        if (text.isEmpty() && c.attachments.isEmpty()) return
        c.draft = ""
        val atts = if (busy) emptyList() else c.attachments.toList()
        if (!busy) c.attachments.clear()
        if (text.startsWith("/") && atts.isEmpty() && c === hub.cur) hub.msg.send(text)
        else hub.msg.sendMessage(text, atts, c)
    }
    val onDraftChange: (String) -> Unit = { new ->
        if (hub.hotfix.attachments && !busy && new.length - c.draft.length > PASTE_FILE_CHARS) pendingPaste = c.draft to new
        else c.draft = new
    }

    SlashSuggestions(hub, c.draft) { c.draft = it }
    RuntimeChips(hub, c, onOpenModelSettings, onOpenContextSettings = { hub.openSettingsSection("chat") })
    if (c.queue.isNotEmpty()) Column(Modifier.padding(horizontal = 8.dp)) {
        c.queue.toList().forEachIndexed { i, q -> InputChip(selected = false, onClick = { if (i < c.queue.size) c.queue.removeAt(i) },
            label = { Text(hub.tr("queued", "Queued: %1\$s", q), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { Icon(Icons.Default.Close, hub.tr("unqueue", "Remove from queue"), Modifier.size(16.dp)) }) }
    }
    hub.pc.uploadStatus?.let { Text(it, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
    if (c.attachments.isNotEmpty()) Row(Modifier.padding(horizontal = 8.dp)) {
        c.attachments.toList().forEach { a -> InputChip(selected = false, onClick = { c.attachments.remove(a) }, label = { Text(a.name, maxLines = 1) },
            trailingIcon = { Icon(Icons.Default.Close, null, Modifier.size(16.dp)) }, modifier = Modifier.padding(end = 4.dp)) }
    }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
        OutlinedTextField(
            value = c.draft,
            onValueChange = onDraftChange,
            modifier = Modifier.weight(1f).heightIn(max = 320.dp).onFocusChanged { focused = it.isFocused }.animateContentSize()
                .onPreviewKeyEvent { ev ->
                    val enter = ev.key == Key.Enter || ev.key == Key.NumPadEnter
                    if (ev.type == KeyEventType.KeyDown && enter && !ev.isShiftPressed) { if (busy && ev.isCtrlPressed) queueDraft() else send(); true }
                    else if (ev.type == KeyEventType.KeyDown && ev.key == Key.V && ev.isCtrlPressed && !ev.isShiftPressed) {
                        // Clipboard image / copied files become attachments and the paste is consumed; anything else is a normal text paste.
                        val paths = DesktopClipboard.attachablePaths()
                        if (paths.isNotEmpty()) { attachPaths(hub, paths, c); true } else false
                    } else false
                },
            placeholder = { Text(hub.s(if (busy) "steer_hint" else "message_hint")) },
            minLines = if (focused) 5 else 1,
            maxLines = if (focused) Int.MAX_VALUE else 6,
        )
        if (full) Dialog(onDismissRequest = { full = false }) {
            Surface(Modifier.fillMaxSize(), shape = MaterialTheme.shapes.medium) { Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { full = false }) { Icon(Icons.Default.CloseFullscreen, hub.tr("collapse_editor", "Collapse editor")) }
                    Text(hub.tr("expand_editor", "Expand editor"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Button(onClick = { full = false; send() }, enabled = c.draft.isNotBlank()) { Text(hub.s(if (busy) "steer" else "send")) }
                }
                val fr = remember { FocusRequester() }
                OutlinedTextField(c.draft, onDraftChange, Modifier.fillMaxWidth().weight(1f).focusRequester(fr))
                LaunchedEffect(Unit) { fr.requestFocus() }
            } }
        }
        // Buttons stacked outside the field, on its right. Collapsed (one line): only send or stop.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val small = Modifier.size(40.dp)
            if (hub.hotfix.attachments && !busy) IconButton(onClick = { pickAndAttach(hub, c) }, small) {
                Icon(Icons.Default.AttachFile, hub.s("attach")) }
            if (focused) {
                IconButton(onClick = { full = true }, small) { Icon(Icons.Default.OpenInFull, hub.tr("expand_editor", "Expand editor")) }
                if (busy) IconButton(onClick = { hub.msg.stop(c) }, small) { Icon(Icons.Default.Stop, hub.s("stop")) }
                // Queue: send after the running turn ends.
                if (busy && c.draft.isNotBlank()) IconButton(onClick = { queueDraft() }, small) {
                    Icon(Icons.Default.Schedule, hub.s("queue")) }
            } else if (busy) {
                IconButton(onClick = { hub.msg.stop(c) }, small) { Icon(Icons.Default.Stop, hub.s("stop")) }
            }
            // While Hermes works, Send steers the running turn.
            if (c.draft.isNotBlank() || (!busy && c.attachments.isNotEmpty())) IconButton(onClick = { send() }, small) {
                Icon(Icons.AutoMirrored.Filled.Send, hub.s(if (busy) "steer" else "send")) }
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
                    attachPaths(hub, listOf(DesktopClipboard.writePaste(insertedText(before, after))), c)
                }) { Text(hub.s("paste_attach")) }
            },
            dismissButton = { TextButton(onClick = { pendingPaste = null; c.draft = after }) { Text(hub.s("paste_keep")) } })
    }
}
