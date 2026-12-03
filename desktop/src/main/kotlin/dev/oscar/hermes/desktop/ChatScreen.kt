@file:OptIn(ExperimentalComposeUiApi::class)

package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.Chat
import dev.oscar.hermes.ChatController
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import kotlinx.coroutines.flow.collect

/**
 * The Chat page: tabs of open chats, header (host / profile / project / model), transcript with streaming,
 * inline approval + clarify prompts bound to the chat they belong to, and the composer.
 * Shows [ChatController.cur]; the caller decides when to show it (e.g. when `hub.screen == Screen.Chat`).
 */
@Composable
fun ChatPane(hub: ChatController, c: Chat, onBack: (() -> Unit)? = null) {
    var dragOver by remember { mutableStateOf(false) }
    val dropTarget = object : DragAndDropTarget {
        override fun onStarted(event: DragAndDropEvent) { dragOver = true }
        override fun onEnded(event: DragAndDropEvent) { dragOver = false }
        override fun onDrop(event: DragAndDropEvent): Boolean {
            dragOver = false
            val data = event.dragData()
            if (data !is DragData.FilesList) return false
            val paths = data.readFiles().mapNotNull { runCatching { File(URI(it)).absolutePath }.getOrNull() }
            if (paths.isEmpty()) return false
            attachPaths(hub, paths, c)
            return true
        }
    }
    Column(
        Modifier.fillMaxSize()
            .dragAndDropTarget(shouldStartDragAndDrop = { it.dragData() is DragData.FilesList }, target = dropTarget)
    ) {
        ChatHeader(hub, c, onBack)
        val err = c.error
        if (err != null) ErrorBar(err) { c.error = null }
        hub.pc.uploadStatus?.let { Text(it, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 12.dp)) }
        if (hub.loading || c.loadingOlder) LinearProgressIndicator(Modifier.fillMaxWidth())
        Transcript(hub, c, Modifier.weight(1f))
        if (dragOver) Text(hub.s("drop_files_here"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().padding(8.dp), textAlign = TextAlign.Center)
        ChatComposer(hub, c)
    }
}

@Composable
private fun ChatHeader(hub: ChatController, c: Chat, onBack: (() -> Unit)?) {
    val hid = c.hostId.ifEmpty { hub.activeHostId() }
    val reg = hub.conn.registry
    val host = reg.host(hid)?.let { reg.displayName(it) }.orEmpty()
    val project = c.projectId?.let { pid -> hub.projectsOf(hid, c.profile).firstOrNull { it.id == pid }?.name }
    // Model is stored as "provider|model"; fall back to what the PC session reports when the chat has no pick.
    val model = c.model.ifBlank { c.serverModel.orEmpty() }.substringAfter('|')
    val title = c.title?.takeIf { it.isNotBlank() } ?: hub.s("new_chat")
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, hub.tr("back", "Back"))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(host.ifBlank { null }, c.profile, project).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (model.isNotBlank()) Text(model, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun ErrorBar(text: String, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onDismiss) { Text("×") }
        }
    }
}

@Composable
private fun Transcript(hub: ChatController, c: Chat, modifier: Modifier) {
    // Per-chat scroll state: switching tabs starts from that chat's own list.
    val list = key(c) { rememberLazyListState() }
    // New messages / streamed growth: follow the bottom while the user is there.
    val lastLen = c.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(c.messages.size, lastLen, c.streaming) {
        if (c.follow && c.messages.isNotEmpty()) list.scrollToItem(c.messages.lastIndex)
    }
    // Scroll-to-top: lazily load older history (loadOlder prepends and keeps the anchor).
    LaunchedEffect(list) {
        snapshotFlow { list.firstVisibleItemIndex }.collect { idx ->
            c.follow = list.canScrollForward.not()
            if (idx <= 1 && c.hasMoreHistory && !c.loadingOlder) hub.msg.loadOlder(c)
        }
    }
    LazyColumn(state = list, modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
        items(c.messages, key = { it.uid }) { m -> MessageRow(hub, c, m) }
        val a = c.approval
        if (a != null) item(key = "approval-${a.reqId}") { ApprovalCard(hub, a, c) }
        val cl = c.clarify
        if (cl != null) item(key = "clarify-${cl.reqId}") { ClarifyCard(hub, cl, c) }
        if (c.streaming && !c.status.isNullOrBlank()) item(key = "status") {
            Text(c.status.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Files picked with the Attach button or dropped on the window: resolved to platform sources and uploaded to the host. */
internal fun attachPaths(hub: ChatController, paths: List<String>, c: Chat) {
    val hid = c.hostId.ifEmpty { hub.activeHostId() }
    hub.pc.addAttachments(hid, paths.map { p -> { hub.platform.openFile(p) ?: throw IllegalStateException("cannot read $p") } }, c)
}

internal fun pickAndAttach(hub: ChatController, c: Chat) {
    val dlg = FileDialog(null as Frame?, hub.s("attach_file"), FileDialog.LOAD)
    dlg.isMultipleMode = true
    dlg.isVisible = true // modal; returns when the user closes it
    val files: List<File> = dlg.files?.toList().orEmpty()
    if (files.isNotEmpty()) attachPaths(hub, files.map { it.absolutePath }, c)
}
