package dev.oscar.hermes.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Inbox
import dev.oscar.hermes.UiMsg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.text.DateFormat
import java.util.Date

private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

/** Opens [f] with the OS default app. */
internal fun pcOpenFile(f: File) {
    runCatching { if (Desktop.isDesktopSupported() && f.exists()) Desktop.getDesktop().open(f) }
}

/** Local file behind a chat file uri/path (file: URI or plain path); null when it no longer exists. */
private fun localFileOf(uri: String?): File? {
    if (uri.isNullOrBlank()) return null
    val f = runCatching { if (uri.startsWith("file:")) File(URI(uri)) else File(uri) }.getOrNull() ?: return null
    return f.takeIf { it.isFile }
}

/**
 * Inbox of [hostId]: files the agent pushed from that PC (relay /outbox). Per file: Save (fetch + copy to Downloads +
 * remove from the PC outbox), Open (fetch into the cache, open with the OS), Delete (remove from the PC outbox).
 * Download progress and Cancel use hub.pc.fileProgress, shared with the chat bubbles.
 */
@Composable
fun PcInboxPanel(hub: ChatController, hostId: String) {
    val scope = rememberCoroutineScope()
    var items by remember(hostId) { mutableStateOf<List<Inbox.Item>>(emptyList()) }
    var loaded by remember(hostId) { mutableStateOf(false) }
    var err by remember(hostId) { mutableStateOf<String?>(null) }
    var rev by remember(hostId) { mutableStateOf(0) }
    var deleting by remember(hostId) { mutableStateOf<Inbox.Item?>(null) }

    LaunchedEffect(hostId, rev) {
        while (true) {
            val h = hub.conn.registry.host(hostId)
            if (h == null || h.apiKey.isBlank()) { err = hub.s("err_set_key"); loaded = true; return@LaunchedEffect }
            try {
                items = withContext(Dispatchers.IO) { Inbox.listOn(hub.conn.registry.relayBase(hostId), h.apiKey, hostId) }.sortedByDescending { it.time }
                err = null
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { err = e.message ?: e.toString() }
            loaded = true
            delay(4000)
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(hub.tr("desk_pc_inbox", "Inbox"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
            IconButton(onClick = { rev++ }, Modifier.size(36.dp)) { Icon(Icons.Default.Refresh, hub.s("pf_refresh")) }
        }
        Text(hub.tr("desk_pc_inbox_hint", "Files the agent sends from this PC appear here and in the chat."), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium) }
        if (loaded && err == null && items.isEmpty()) Text(hub.tr("desk_pc_inbox_empty", "No files waiting."), style = MaterialTheme.typography.bodyMedium)
        items.forEach { item ->
            val progress = hub.pc.fileProgress[item.name]
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, Modifier.size(22.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text(Inbox.sizeText(item.size) + if (item.time > 0) " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(item.time * (if (item.time < 10_000_000_000L) 1000 else 1))) else "",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (progress != null) {
                            Text("$progress%", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 4.dp))
                            IconButton(onClick = { hub.pc.cancelDownload(item.name) }, Modifier.size(32.dp)) { Icon(Icons.Default.Close, hub.s("download_cancel"), Modifier.size(20.dp)) }
                        } else {
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { hub.pc.saveInbox(item.name, item.session.ifBlank { null }, hostId).join() }
                                    rev++
                                }
                            }) { Text(hub.s("inbox_save")) }
                            TextButton(onClick = {
                                scope.launch {
                                    try {
                                        val uri = hub.pc.fetchInboxNow(item.name, item.session.ifBlank { null }, item.anchor, item.key, hostId)
                                        localFileOf(uri)?.let { pcOpenFile(it) }
                                    } catch (e: CancellationException) { /* cancelled by the user: nothing to report */ }
                                    catch (e: Exception) { err = e.message ?: e.toString() }
                                }
                            }) { Text(hub.s("file_open")) }
                            IconButton(onClick = { deleting = item }, Modifier.size(32.dp)) { Icon(Icons.Default.Delete, hub.s("delete"), Modifier.size(20.dp)) }
                        }
                    }
                    if (progress != null) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
        }
    }
    deleting?.let { item ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text(hub.s("pf_delete_q", item.name)) },
            text = { Text(hub.tr("desk_pc_inbox_delete_text", "The file is removed from the PC's outbox. It is not deleted from any saved copy.")) },
            confirmButton = { TextButton(onClick = {
                deleting = null
                scope.launch { withContext(Dispatchers.IO) { Inbox.ack(hub.store, item.name, hostId) }; rev++ }
            }) { Text(hub.s("delete"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(hub.s("cancel")) } })
    }
}

/**
 * Chat bubble for a file the PC sent (role "file", [UiMsg.text] = name, [UiMsg.file] = cache/saved uri or null while
 * still on the PC). Not downloaded: Save button; downloading: percent + progress bar + Cancel; downloaded: thumbnail
 * (images), Open (OS default app) and a Save-to-Downloads button for cache copies.
 */
@Composable
internal fun PcFileBubble(hub: ChatController, m: UiMsg, chatHostId: String) {
    val name = m.text
    val hostId = m.hostId.ifBlank { chatHostId }
    val local = localFileOf(m.file)
    val progress = hub.pc.fileProgress[name]
    val ext = name.substringAfterLast('.', "").lowercase()
    val inCache = local != null && runCatching { local.canonicalPath.startsWith(hub.platform.cacheDir.canonicalPath) }.getOrDefault(false)
    val thumb by produceState<ImageBitmap?>(null, local?.path) {
        value = if (local != null && ext in IMAGE_EXT && local.length() < 25L * 1024 * 1024) withContext(Dispatchers.IO) {
            runCatching { org.jetbrains.skia.Image.makeFromEncoded(local.readBytes()).toComposeImageBitmap() }.getOrNull()
        } else null
    }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.widthIn(max = 360.dp)) {
        Column(Modifier.padding(6.dp)) {
            thumb?.let { bmp ->
                Image(bmp, name, Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit)
            }
            Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (thumb == null) Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, Modifier.size(20.dp))
                Text(name, Modifier.weight(1f).padding(start = if (thumb == null) 6.dp else 0.dp), style = MaterialTheme.typography.labelMedium, maxLines = 2)
                if (local != null) {
                    if (inCache) IconButton(onClick = { hub.pc.exportInbox(name, m.file!!, hostId) }, Modifier.size(32.dp)) {
                        Icon(Icons.Default.Download, hub.s("file_save_downloads"), Modifier.size(20.dp))
                    }
                    TextButton(onClick = { pcOpenFile(local) }) { Text(hub.s("file_open")) }
                } else if (progress != null) {
                    Text("$progress%", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 4.dp))
                    IconButton(onClick = { hub.pc.cancelDownload(name) }, Modifier.size(32.dp)) { Icon(Icons.Default.Close, hub.s("download_cancel"), Modifier.size(20.dp)) }
                } else TextButton(onClick = { hub.pc.saveInbox(name, m.session, hostId) }) { Text(hub.s("inbox_save")) }
            }
            if (progress != null) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp))
        }
    }
}
