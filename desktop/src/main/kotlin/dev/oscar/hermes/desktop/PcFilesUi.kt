package dev.oscar.hermes.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ApiException
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Inbox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.awt.FileDialog
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI

/** One listing row; [path] is the full path when the relay sends one (drives, Quick access), else folder path + [name]. */
private data class PcEntry(val name: String, val dir: Boolean, val size: Long, val mtime: Long, val path: String? = null)

private fun joinPath(base: String, name: String) = if (base.endsWith("\\")) base + name else "$base\\$name"

private fun parseEntries(a: JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }.map {
    PcEntry(it.optString("name"), it.optBoolean("dir"), it.optLong("size"), it.optLong("mtime"), it.optString("path").ifBlank { null })
}

/**
 * File manager for the PC of [hostId] (all drives, via the relay): open folders, download to Downloads, upload
 * (native file dialog or drag-and-drop onto the list), rename, delete, new folder, pin, copy path.
 * The page is keyed by host, so each host keeps its own folder (hub.pc.filesPathOf / setFilesPath).
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun PcFilesPanel(hub: ChatController, hostId: String) {
    val scope = rememberCoroutineScope()
    var path by remember(hostId) { mutableStateOf("") }
    var parent by remember(hostId) { mutableStateOf<String?>(null) }
    var items by remember(hostId) { mutableStateOf<List<PcEntry>>(emptyList()) }
    var quick by remember(hostId) { mutableStateOf<List<PcEntry>>(emptyList()) }
    var typed by remember(hostId) { mutableStateOf("") }
    var busy by remember(hostId) { mutableStateOf(false) }
    var err by remember(hostId) { mutableStateOf<String?>(null) }
    var note by remember(hostId) { mutableStateOf<String?>(null) }
    var nameDlg by remember(hostId) { mutableStateOf<Pair<String, String?>?>(null) }   // ("new" | "rename", entry being renamed)
    var deleting by remember(hostId) { mutableStateOf<PcEntry?>(null) }
    val overwrite = remember(hostId) { mutableStateListOf<File>() }
    var menuFor by remember(hostId) { mutableStateOf<String?>(null) }

    fun load(p: String, fallback: Boolean = false) {
        scope.launch {
            busy = true; err = null
            try {
                val j = hub.pc.fsJson("list", JSONObject().put("path", p), hostId)
                path = j.optString("path"); typed = path; parent = if (j.isNull("parent")) null else j.optString("parent")
                items = parseEntries(j.optJSONArray("items")); quick = if (path.isEmpty()) parseEntries(j.optJSONArray("quick")) else emptyList()
                hub.pc.setFilesPath(hostId, path)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { if (fallback && p.isNotEmpty()) load("") else err = e.message ?: e.toString()
            } finally { busy = false }
        }
    }
    LaunchedEffect(hostId) { load(hub.pc.filesPathOf(hostId), fallback = true) }

    /** Uploads [files] to the folder shown now; a taken name goes to the overwrite prompt. */
    fun upload(files: List<File>, force: Boolean = false) {
        val target = path
        if (files.isEmpty() || target.isEmpty()) { if (target.isEmpty() && files.isNotEmpty()) err = hub.tr("desk_pc_open_folder_first", "Open a folder first."); return }
        scope.launch {
            busy = true; err = null
            try {
                for (f in files) {
                    try { hub.pc.fsUpload(f.name, { f.inputStream() }, target, force, hostId) }
                    catch (e: ApiException) { if (e.message == "exists") overwrite.add(f) else throw e }
                }
                note = hub.s("pf_uploaded"); load(target)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { err = e.message ?: e.toString()
            } finally { busy = false }
        }
    }
    fun pickAndUpload() {
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                val d = FileDialog(null as java.awt.Frame?, hub.s("pf_upload"), FileDialog.LOAD)
                d.isMultipleMode = true; d.isVisible = true
                d.files.toList()
            }
            upload(picked)
        }
    }

    val currentUpload by rememberUpdatedState<(List<File>) -> Unit> { upload(it) }
    val dropTarget = remember(hostId) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val d = event.dragData() as? DragData.FilesList ?: return false
                val files = d.readFiles().mapNotNull { runCatching { File(URI(it)) }.getOrNull() }.filter { it.isFile }
                if (files.isEmpty()) return false
                currentUpload(files); return true
            }
        }
    }

    Column(Modifier.fillMaxSize().dragAndDropTarget(shouldStartDragAndDrop = { it.dragData() is DragData.FilesList }, target = dropTarget)) {
        var more by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { load(parent ?: "") }, Modifier.size(40.dp), enabled = path.isNotEmpty() && !busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, hub.s("pf_up")) }
            IconButton(onClick = { load("C:\\") }, Modifier.size(40.dp), enabled = !busy) { Icon(Icons.Default.Home, hub.s("pf_home")) }
            BasicTextField(typed, { typed = it }, Modifier.weight(1f).height(36.dp), singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { load(typed.trim().trim('"')) }),
                decorationBox = { inner ->
                    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxSize()) {
                        Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                            if (typed.isEmpty()) Text(hub.s("pf_drives"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            inner()
                        }
                    }
                })
            IconButton(onClick = { load(typed.trim().trim('"')) }, Modifier.size(40.dp)) { Icon(Icons.Default.ArrowForward, hub.s("pf_go")) }
            IconButton(onClick = { load(path) }, Modifier.size(40.dp), enabled = !busy) { Icon(Icons.Default.Refresh, hub.s("pf_refresh")) }
            Box {
                IconButton(onClick = { more = true }, Modifier.size(40.dp), enabled = path.isNotEmpty() && !busy) { Icon(Icons.Default.MoreVert, null) }
                DropdownMenu(more, { more = false }) {
                    DropdownMenuItem(text = { Text(hub.s("pf_new_folder")) }, leadingIcon = { Icon(Icons.Default.CreateNewFolder, null) },
                        onClick = { more = false; nameDlg = "new" to null })
                    DropdownMenuItem(text = { Text(hub.s("pf_upload")) }, leadingIcon = { Icon(Icons.Default.Upload, null) },
                        onClick = { more = false; pickAndUpload() })
                }
            }
        }
        if (path.isNotEmpty()) Text(hub.tr("desk_pc_drop_hint", "Drop files here to upload them to this folder."), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        err?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp)) }
        note?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp)) }

        @Composable fun row(e: PcEntry, section: String) {
            val full = e.path ?: if (path.isEmpty()) e.name else joinPath(path, e.name)
            val canEdit = path.isNotEmpty()
            val mk = "$section|$full"
            Box {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    .combinedClickable(onClick = { if (e.dir) load(full) else menuFor = mk }, onLongClick = { menuFor = mk })
                    .padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (e.dir) (if (section == "quick") Icons.Default.PushPin else Icons.Default.Folder) else Icons.AutoMirrored.Filled.InsertDriveFile, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        val sub = if (e.dir) (if (section == "quick") full else null) else Inbox.sizeText(e.size)
                        if (sub != null) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                DropdownMenu(menuFor == mk, { menuFor = null }) {
                    if (!e.dir && canEdit) DropdownMenuItem(text = { Text(hub.s("pf_download")) }, leadingIcon = { Icon(Icons.Default.Download, null) },
                        onClick = {
                            menuFor = null
                            scope.launch {
                                busy = true; err = null
                                try { hub.pc.fsDownload(full, e.name, hostId); note = hub.s("pf_downloaded", e.name) }
                                catch (x: CancellationException) { throw x }
                                catch (x: Exception) { err = x.message ?: x.toString() }
                                finally { busy = false }
                            }
                        })
                    if (e.dir) DropdownMenuItem(text = { Text(hub.s(if (section == "quick") "pf_unpin" else "pf_pin")) }, leadingIcon = { Icon(Icons.Default.PushPin, null) },
                        onClick = {
                            menuFor = null
                            scope.launch {
                                try { hub.pc.fsJson(if (section == "quick") "unpin" else "pin", JSONObject().put("path", full), hostId); load(path) }
                                catch (x: CancellationException) { throw x }
                                catch (x: Exception) { err = x.message ?: x.toString() }
                            }
                        })
                    DropdownMenuItem(text = { Text(hub.s("pf_copy_path")) }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                        onClick = {
                            menuFor = null
                            runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(full), null) }
                            note = hub.s("pf_path_copied")
                        })
                    if (canEdit) DropdownMenuItem(text = { Text(hub.s("pf_rename")) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menuFor = null; nameDlg = "rename" to e.name })
                    if (canEdit) DropdownMenuItem(text = { Text(hub.s("delete")) }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { menuFor = null; deleting = e })
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (path.isEmpty() && quick.isNotEmpty()) item(key = "h-drives") { Text(hub.s("pf_drives"), Modifier.padding(start = 16.dp, top = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
            if (items.isEmpty() && !busy && err == null) item(key = "empty") { Text(hub.s("pf_empty"), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
            items(items, key = { "i|" + (it.path ?: it.name) }) { row(it, "item") }
            if (path.isEmpty() && quick.isNotEmpty()) {
                item(key = "h-quick") { Text(hub.s("pf_quick"), Modifier.padding(start = 16.dp, top = 12.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(quick, key = { "q|" + it.path }) { row(it, "quick") }
            }
        }
    }

    nameDlg?.let { (kind, old) ->
        var name by remember(kind, old) { mutableStateOf(old ?: "") }
        AlertDialog(onDismissRequest = { nameDlg = null },
            title = { Text(hub.s(if (kind == "new") "pf_new_folder" else "pf_rename")) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(hub.s("pf_name")) }) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
                val n = name.trim(); nameDlg = null
                scope.launch {
                    try {
                        if (kind == "new") hub.pc.fsJson("mkdir", JSONObject().put("path", joinPath(path, n)), hostId)
                        else hub.pc.fsJson("rename", JSONObject().put("path", joinPath(path, old!!)).put("new", n), hostId)
                        load(path)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { err = e.message ?: e.toString() }
                }
            }) { Text(hub.s("save")) } },
            dismissButton = { TextButton(onClick = { nameDlg = null }) { Text(hub.s("cancel")) } })
    }
    deleting?.let { e ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text(hub.s("pf_delete_q", e.name)) },
            text = { Text(hub.s(if (e.dir) "pf_delete_folder_text" else "pf_delete_file_text")) },
            confirmButton = { TextButton(onClick = {
                deleting = null
                scope.launch {
                    try { hub.pc.fsJson("delete", JSONObject().put("path", joinPath(path, e.name)), hostId); load(path) }
                    catch (x: CancellationException) { throw x }
                    catch (x: Exception) { err = x.message ?: x.toString() }
                }
            }) { Text(hub.s("delete"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(hub.s("cancel")) } })
    }
    overwrite.firstOrNull()?.let { f ->
        AlertDialog(onDismissRequest = { overwrite.remove(f) },
            title = { Text(hub.s("pf_exists_title")) }, text = { Text(hub.s("pf_exists_text") + "\n" + f.name) },
            confirmButton = { TextButton(onClick = { overwrite.remove(f); upload(listOf(f), force = true) }) { Text(hub.s("pf_overwrite")) } },
            dismissButton = { TextButton(onClick = { overwrite.remove(f) }) { Text(hub.s("cancel")) } })
    }
}
