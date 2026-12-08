@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)

package dev.oscar.hermes.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.Chat
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Session
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * The Chat page, laid out like the phone's ChatScreen: 44dp top bar (back / title + profile › project / refresh),
 * full-width message bands separated by hairlines, jump-to-newest button, status line, then the composer.
 * The tab row is drawn by the pane host. Desktop extras: file drag-and-drop onto the pane.
 */
@Composable
fun ChatPane(hub: ChatController, c: Chat, onBack: (() -> Unit)? = null, onOpenModelSettings: () -> Unit = {}) {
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
        if (hub.conn.chatRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
        val err = c.error
        if (err != null) ErrorBar(err) { c.error = null }
        Transcript(hub, c, Modifier.weight(1f))
        c.status?.let { Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium) }
        if (c.streaming) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (dragOver) Text(hub.s("drop_files_here"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().padding(8.dp), textAlign = TextAlign.Center)
        if (c.readOnly) {
            Text("\uD83D\uDD12 " + hub.tr("task_readonly", "Read-only task chat"), Modifier.fillMaxWidth().padding(12.dp),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val task = hub.chats.flatMap { it.messages }.firstNotNullOfOrNull { m -> m.task?.takeIf { it.chat === c } }
            if (task != null && task.status == "running" && task.kind != "bg" && task.ref.isNotBlank())
                TextButton(onClick = { hub.msg.forceStop(task, c) }, Modifier.align(Alignment.CenterHorizontally)) {
                    Text(hub.tr("force_stop", "Force stop"), color = MaterialTheme.colorScheme.error) }
        } else ChatComposer(hub, c, onOpenModelSettings)
    }
}

/** Phone HermesTopBar: 44dp, optional 40dp back, title (double-click renames) over "profile › project", refresh at the end. */
@Composable
private fun ChatHeader(hub: ChatController, c: Chat, onBack: (() -> Unit)?) {
    var renaming by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, hub.tr("back", "Back")) }
        }
        Box(Modifier.weight(1f).padding(horizontal = if (onBack == null) 10.dp else 4.dp)) {
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Text(c.title ?: hub.s(if (c.id == null) "new_chat" else "chat"), maxLines = 1, softWrap = false,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.combinedClickable(onDoubleClick = { if (c.id != null) renaming = true }) {})
                val proj = hub.projectsOf(c.hostId, c.profile).find { p ->
                    (c.projectId != null && p.id == c.projectId) || (c.id != null && c.id in p.sessionIds)
                }?.let { p -> if (p.isHome) hub.s("home") else p.name }
                Text(listOfNotNull(c.profile, proj).joinToString(" \u203A "), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false)
            }
        }
        IconButton(onClick = { hub.conn.refreshChat() }, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.Refresh, hub.tr("refresh", "Refresh")) }
    }
    if (renaming) {
        var t by remember(c.id) { mutableStateOf(c.title ?: "") }
        AlertDialog(onDismissRequest = { renaming = false }, title = { Text(hub.s("rename")) },
            text = { OutlinedTextField(t, { t = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = {
                c.id?.let { hub.msg.rename(Session(it, null, null, null, 0, null), t, c.hostId.ifEmpty { hub.activeHostId() }, c.profile) }
                renaming = false }) { Text(hub.s("save")) } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(hub.s("cancel")) } })
    }
}

@Composable
private fun ErrorBar(text: String, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onDismiss) { Text("\u00D7") }
        }
    }
}

/** Number of list items after the messages that are not anchored inside a message item. */
private fun tailItems(hub: ChatController, c: Chat): Int {
    var n = 0
    c.approval?.let { a -> if (a.afterUid.isEmpty() || c.messages.none { it.uid == a.afterUid }) n++ }
    c.clarify?.let { a -> if (a.afterUid.isEmpty() || c.messages.none { it.uid == a.afterUid }) n++ }
    if (hub.proj.compressAsk === c) n++
    if (hub.proj.modelConfirm?.third === c) n++
    return n
}

/** Phone transcript: per-chat remembered position, follow-bottom only while pinned, older turns load near the top. */
@Composable
private fun Transcript(hub: ChatController, c: Chat, modifier: Modifier) {
    val list = remember(c) { LazyListState(if (c.follow) 0 else c.scrollIdx, if (c.follow) 0 else c.scrollOff) }
    var follow by remember(c) { mutableStateOf(c.follow) }
    val jumpScope = rememberCoroutineScope()
    LaunchedEffect(list, c) { snapshotFlow { list.isScrollInProgress }.drop(1).collect { if (!it) follow = !list.canScrollForward } }
    LaunchedEffect(list, c) {
        snapshotFlow { Triple(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, follow) }.collect { (i, o, f) ->
            if (c.messages.isNotEmpty()) { c.scrollIdx = i; c.scrollOff = o; c.follow = f }
        }
    }
    LaunchedEffect(c) {
        snapshotFlow { list.firstVisibleItemIndex < 3 && c.loaded && c.hasMoreHistory && !c.loadingOlder }
            .distinctUntilChanged()
            .collect { near ->
                if (!near) return@collect
                val before = list.firstVisibleItemIndex
                val off = list.firstVisibleItemScrollOffset
                val added = try {
                    runCatching { hub.msg.loadOlder(c) }.getOrElse { e ->
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        hub.error = e.message ?: e.toString()
                        0
                    }
                } finally { c.loadingOlder = false }
                if (added > 0) {
                    kotlinx.coroutines.delay(32)
                    if (list.firstVisibleItemIndex == before) list.scrollToItem(before + added, off)
                }
            }
    }
    LaunchedEffect(c) {
        var lastScroll = 0L
        snapshotFlow {
            val m = c.messages.lastOrNull()
            listOf(c.messages.size, m?.text?.length ?: 0, m?.steps?.size ?: 0, tailItems(hub, c), (c.approval?.reqId.hashCode() xor c.clarify?.reqId.hashCode()))
        }.collect { v ->
            val size = v[0] + v[3]
            if (v[0] == 0) return@collect
            if (c.messages.lastOrNull()?.role == "user") follow = true
            if (!follow) return@collect
            if (!c.streaming) { list.scrollToItem(size - 1); list.scrollBy(1_000_000f); kotlinx.coroutines.delay(60) }
            val now = System.currentTimeMillis()
            if (!c.streaming || now - lastScroll >= 120) { lastScroll = now; list.scrollToItem(size - 1); list.scrollBy(1_000_000f) }
        }
    }
    Box(modifier.fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 8.dp)) {
            itemsIndexed(c.messages, key = { _, m -> m.uid }) { i, m ->
                if (i > 0) HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF9E9E9E).copy(alpha = 0.45f))
                MessageRow(hub, c, m, live = c.streaming && i == c.messages.lastIndex)
                // Prompts sit right after the message they arrived with, so later cards cannot jump above them.
                val a0 = c.approval
                if (a0 != null && a0.afterUid == m.uid) Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { ApprovalCard(hub, a0, c) }
                val cl0 = c.clarify
                if (cl0 != null && cl0.afterUid == m.uid) Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { ClarifyCard(hub, cl0, c) }
            }
            val a = c.approval
            if (a != null && (a.afterUid.isEmpty() || c.messages.none { it.uid == a.afterUid })) item(key = "approval-${a.reqId}") { Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { ApprovalCard(hub, a, c) } }
            val cl = c.clarify
            if (cl != null && (cl.afterUid.isEmpty() || c.messages.none { it.uid == cl.afterUid })) item(key = "clarify-${cl.reqId}") { Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { ClarifyCard(hub, cl, c) } }
            hub.proj.compressAsk?.takeIf { it === c }?.let { ask ->
                item(key = "compress-ask") { Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    ConfirmCard(hub, hub.s("compress_ask_title"), hub.s("compress_ask_msg", ask.ctxUsed, ask.ctxMax), hub.s("compress_now"), hub.s("cancel"),
                        { hub.proj.answerCompress(true) }, { hub.proj.answerCompress(false) }) } }
            }
            hub.proj.modelConfirm?.takeIf { it.third === c }?.let { (msg, _, _) ->
                item(key = "model-confirm") { Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    ConfirmCard(hub, hub.s("confirm_model_title"), msg, hub.s("switch_anyway"), hub.s("cancel"),
                        { hub.proj.confirmModel(true) }, { hub.proj.confirmModel(false) }) } }
            }
        }
        if (c.loadingOlder) Row(Modifier.align(Alignment.TopCenter).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(hub.tr("hist_loading_older", "Loading older messages…"), style = MaterialTheme.typography.labelSmall)
        }
        if (!follow && list.canScrollForward && c.messages.isNotEmpty())
            SmallFloatingActionButton(onClick = { follow = true
                    jumpScope.launch { list.scrollToItem((c.messages.size + tailItems(hub, c) - 1).coerceAtLeast(0)); list.scrollBy(1_000_000f) } },
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
                Icon(Icons.Default.KeyboardArrowDown, hub.tr("jump_newest", "Jump to newest")) }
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
