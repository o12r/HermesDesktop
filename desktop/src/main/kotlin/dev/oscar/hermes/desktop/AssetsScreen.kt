package dev.oscar.hermes.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Formats
import dev.oscar.hermes.Session
import java.io.File

/** One file saved into a session. [uri] is blank while the file is still only on the PC. */
private data class DeskAsset(val name: String, val uri: String, val ts: Long, val session: Session)

private val imageExts = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "svg")

/** Stored uri may be a plain path or a file: uri on desktop. */
private fun assetFile(uri: String): File? = runCatching {
    if (uri.startsWith("file:")) File(java.net.URI(uri)) else File(uri)
}.getOrNull()

private fun assetOpen(uri: String) {
    val f = assetFile(uri) ?: return
    runCatching { java.awt.Desktop.getDesktop().open(f) }
}

private fun assetReveal(uri: String) {
    val f = assetFile(uri) ?: return
    runCatching {
        if (System.getProperty("os.name").lowercase().contains("win")) ProcessBuilder("explorer.exe", "/select,", f.absolutePath).start()
        else java.awt.Desktop.getDesktop().open(f.parentFile)
    }
}

/** Phone Assets page: every saved file of the active host's sessions, newest first; chips filter by session. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetsScreen(hub: ChatController, platform: DesktopPlatform, store: DesktopStore, ui: DesktopUi) {
    ui.langRevision
    val all = hub.conn.sessions.flatMap { s ->
        hub.store.sessionFiles(s.id).map { (n, u, t) -> DeskAsset(n, u, t, s) }
    }.sortedByDescending { it.ts }
    var filter by remember { mutableStateOf<String?>(null) }
    val shown = all.filter { filter == null || it.session.id == filter }
    val withFiles = all.map { it.session }.distinctBy { it.id }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(hub.s("assets"), Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
            IconButton({ hub.conn.refreshSessions() }) { Icon(Icons.Default.Refresh, null) }
        }
        if (withFiles.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text(hub.s("assets_all")) })
            withFiles.forEach { s ->
                FilterChip(selected = filter == s.id, onClick = { filter = s.id },
                    label = { Text(s.title ?: s.preview ?: s.id, maxLines = 1, overflow = TextOverflow.Ellipsis) })
            }
        }
        if (shown.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(hub.s("assets_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.session.id + "\u0000" + it.name + "\u0000" + it.ts }) { a -> DeskAssetRow(hub, a) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeskAssetRow(hub: ChatController, a: DeskAsset) {
    var menu by remember { mutableStateOf(false) }
    val onPc = a.uri.isBlank()
    val title = a.session.title ?: a.session.preview ?: a.session.id
    val time = if (a.ts > 0) Formats.fmtTime(a.ts) else ""
    val isImg = a.name.substringAfterLast('.', "").lowercase() in imageExts
    Box(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()
            .combinedClickable(enabled = !onPc, onClick = { assetOpen(a.uri) }, onLongClick = { menu = true })
            .padding(horizontal = 16.dp, vertical = 10.dp).alpha(if (onPc) 0.5f else 1f),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(if (isImg) Icons.Default.Image else Icons.Default.InsertDriveFile, null, Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(a.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(title, time).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(if (onPc) hub.s("assets_on_pc") else a.name.substringAfterLast('.', "").uppercase(),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        DropdownMenu(menu, { menu = false }) {
            if (!onPc) {
                DropdownMenuItem(text = { Text(hub.s("assets_open")) }, leadingIcon = { Icon(Icons.Default.OpenInNew, null) },
                    onClick = { menu = false; assetOpen(a.uri) })
                // Desktop stand-in for the phone's Share: reveal the file in the file manager.
                DropdownMenuItem(text = { Text(hub.tr("assets_reveal", "Show in folder")) }, leadingIcon = { Icon(Icons.Default.FolderOpen, null) },
                    onClick = { menu = false; assetReveal(a.uri) })
            }
        }
    }
}
