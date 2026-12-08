package dev.oscar.hermes.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.CandidateTarget
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.ConnectionController
import dev.oscar.hermes.Host
import dev.oscar.hermes.HostStatus

/** One dialog of the hosts section (only one is open at a time). Port of the phone's HostDlg. */
private sealed class HostDlg {
    data class Rename(val hostId: String) : HostDlg()
    data class AddAddress(val hostId: String) : HostDlg()
    data class Note(val hostId: String, val url: String) : HostDlg()
    data class Merge(val hostId: String) : HostDlg()
    data class Split(val hostId: String, val url: String) : HostDlg()
    data class Delete(val hostId: String) : HostDlg()
    data class EditKey(val hostId: String) : HostDlg()
    object NewHost : HostDlg()
    data class Adopt(val candidate: ConnectionController.Candidate) : HostDlg()
}

/** After a registry change: sync connections, close the host's gateways so they reconnect via its new list. */
private fun applyHostChange(hub: ChatController, ui: DesktopUi, hostId: String) {
    hub.conn.syncHosts()
    hub.conn.connection(hostId)?.closeGateways()
    hub.conn.reconnect()
    ui.hostRevision++
}

private fun dotColor(s: HostStatus, cs: ColorScheme): Color = when (s) {
    HostStatus.ONLINE -> Color(0xFF2EBE50)
    HostStatus.CONNECTING -> cs.tertiary
    HostStatus.OFFLINE -> cs.outline
}

@Composable
fun HostsSection(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi) {
    val conn = hub.conn
    val revision = ui.hostRevision   // read so host edits recompose this section
    val hosts = remember(revision) { conn.registry.hosts() }
    var dlg by remember { mutableStateOf<HostDlg?>(null) }
    LaunchedEffect(Unit) { if (conn.registry.hosts().any { it.apiKey.isNotBlank() }) conn.testConnections() }
    val cs = MaterialTheme.colorScheme

    Text(platform.string("host_title"), style = MaterialTheme.typography.titleMedium, color = cs.primary)
    Text(platform.string("host_hint"), style = MaterialTheme.typography.bodySmall, color = cs.outline)
    conn.notice?.let { Text(hub.tr(it, if (it == "host_pair_auto_merged") "Merged into the existing host." else it), color = cs.primary) }
    if (hosts.isEmpty()) Text(platform.string("srv_none"), style = MaterialTheme.typography.bodyMedium)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        hosts.forEach { h -> key(h.id) { HostCard(hub, platform, ui, h) { dlg = it } } }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { dlg = HostDlg.NewHost }) {
            Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
            Text(platform.string("host_new"))
        }
        OutlinedButton(onClick = { conn.scanNow() }, enabled = !conn.scanning) { Text(platform.string("srv_scan")) }
    }
    if (conn.scanning) Text(platform.string("srv_scanning"), style = MaterialTheme.typography.labelSmall, color = cs.outline)
    if (conn.candidates.isNotEmpty()) {
        Text(platform.string("srv_found_title"), style = MaterialTheme.typography.titleSmall)
        Text(platform.string("srv_found_hint"), style = MaterialTheme.typography.bodySmall, color = cs.outline)
        conn.candidates.forEach { c ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (c.host.isNotBlank()) Text(c.host, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(c.url, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { dlg = HostDlg.Adopt(c) }) { Text(platform.string("srv_add")) }
                    IconButton(onClick = { conn.dismissCandidate(c.url) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Close, platform.string("srv_dismiss"), Modifier.size(18.dp))
                    }
                }
            }
        }
    }
    HostDialogs(hub, platform, ui, dlg) { dlg = null }
}

@Composable
private fun HostCard(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi, host: Host, onDlg: (HostDlg) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val conn = hub.conn
    val hid = host.id
    val status = conn.connection(hid)?.status ?: HostStatus.OFFLINE
    var menu by remember { mutableStateOf(false) }
    val statusKey = when (status) {
        HostStatus.ONLINE -> "host_online"
        HostStatus.CONNECTING -> "host_connecting"
        HostStatus.OFFLINE -> "host_offline"
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(dotColor(status, cs), CircleShape))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(conn.registry.displayName(host), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(platform.string(if (host.revoked) "host_revoked" else statusKey),
                        style = MaterialTheme.typography.labelSmall, color = cs.outline)
                }
                IconButton(onClick = { onDlg(HostDlg.Rename(hid)) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Edit, platform.string("host_rename"), Modifier.size(18.dp))
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.MoreVert, null, Modifier.size(18.dp))
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(hub.tr("host_edit_key", "Edit key")) }, onClick = { menu = false; onDlg(HostDlg.EditKey(hid)) })
                        DropdownMenuItem(text = { Text(platform.string("host_merge")) }, onClick = { menu = false; onDlg(HostDlg.Merge(hid)) })
                        DropdownMenuItem(text = { Text(platform.string("host_delete"), color = cs.error) }, onClick = { menu = false; onDlg(HostDlg.Delete(hid)) })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, null, Modifier.size(14.dp), tint = cs.outline)
                Spacer(Modifier.width(6.dp))
                Text(if (host.apiKey.isNotBlank()) "••••••••  " + platform.string("host_key_saved") else platform.string("host_key_none"),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                TextButton(onClick = { onDlg(HostDlg.NewHost) }) { Text(platform.string("host_pair_again")) }
            }
            HorizontalDivider()
            host.addresses.forEachIndexed { i, a -> AddressRow(hub, platform, ui, host, i, a.url, a.note, onDlg) }
            TextButton(onClick = { onDlg(HostDlg.AddAddress(hid)) }) {
                Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                Text(platform.string("host_add_addr"))
            }
        }
    }
}

@Composable
private fun AddressRow(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi, host: Host, index: Int, url: String, note: String?, onDlg: (HostDlg) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val conn = hub.conn
    val hid = host.id
    val hc = conn.connection(hid)
    val ok = hc?.pathOk?.get(url)
    val dot = when (ok) { true -> Color(0xFF2EBE50); false -> cs.error; null -> cs.outline }
    val inUse = hc?.activeAddress == url
    val ms = hc?.probes?.firstOrNull { it.url == url && it.ok }?.ms
    var menu by remember { mutableStateOf(false) }
    fun move(dir: Int) {
        val o = host.addresses.map { it.url }.toMutableList()
        val j = index + dir
        if (j !in o.indices) return
        o[index] = o[j].also { o[j] = o[index] }
        conn.moveAddress(hid, o)
        applyHostChange(hub, ui, hid)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(dot, CircleShape))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(conn.pathLabel(url) + (if (inUse) " · " + platform.string("in_use") else "") + (ms?.let { " · $it ms" } ?: ""),
                style = MaterialTheme.typography.labelSmall, color = cs.outline)
            note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(url, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { move(-1) }, enabled = index > 0, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.KeyboardArrowUp, platform.string("host_addr_up"), Modifier.size(18.dp))
        }
        IconButton(onClick = { move(1) }, enabled = index < host.addresses.lastIndex, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.KeyboardArrowDown, platform.string("host_addr_down"), Modifier.size(18.dp))
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.MoreVert, null, Modifier.size(18.dp)) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(platform.string("srv_edit_note")) }, onClick = { menu = false; onDlg(HostDlg.Note(hid, url)) })
                if (host.addresses.size > 1) DropdownMenuItem(text = { Text(platform.string("host_split")) },
                    onClick = { menu = false; onDlg(HostDlg.Split(hid, url)) })
                DropdownMenuItem(text = { Text(platform.string("host_addr_remove")) },
                    onClick = { menu = false; conn.removeAddress(hid, url); applyHostChange(hub, ui, hid) })
            }
        }
    }
}

@Composable
private fun HostDialogs(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi, dlg: HostDlg?, onClose: () -> Unit) {
    val conn = hub.conn
    val reg = conn.registry
    val cancel = @Composable { TextButton(onClick = onClose) { Text(platform.string("cancel")) } }
    when (val d = dlg ?: return) {
        is HostDlg.Rename -> {
            val h = reg.host(d.hostId) ?: return
            var name by remember(d.hostId) { mutableStateOf(h.name) }
            AlertDialog(onDismissRequest = onClose, title = { Text(platform.string("host_rename")) },
                text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(platform.string("srv_name_label")) }) },
                confirmButton = { TextButton(onClick = { conn.setHostName(d.hostId, name.trim()); ui.hostRevision++; onClose() }) { Text(platform.string("srv_save")) } },
                dismissButton = cancel)
        }
        is HostDlg.AddAddress -> {
            if (reg.host(d.hostId) == null) return
            var text by remember(d.hostId) { mutableStateOf("") }
            val u = typedUrl(text)
            val other = if (u.isEmpty()) null else reg.hostOfAddress(u)
            val elsewhere = other != null && other.id != d.hostId
            AlertDialog(onDismissRequest = onClose, title = { Text(platform.string("host_add_addr")) },
                text = { OutlinedTextField(text, { text = it }, singleLine = true, isError = elsewhere,
                    label = { Text(platform.string("host_add_addr")) }, placeholder = { Text("http://192.168.1.20:8643") },
                    supportingText = { if (elsewhere) Text(platform.string("host_addr_exists")) }) },
                confirmButton = { TextButton(enabled = u.isNotEmpty() && !elsewhere, onClick = {
                    if (reg.addAddress(d.hostId, u)) applyHostChange(hub, ui, d.hostId)
                    onClose() }) { Text(platform.string("srv_save")) } },
                dismissButton = cancel)
        }
        is HostDlg.Note -> {
            val h = reg.host(d.hostId) ?: return
            var text by remember(d.url) { mutableStateOf(h.addresses.firstOrNull { it.url == d.url }?.note.orEmpty()) }
            AlertDialog(onDismissRequest = onClose, title = { Text(platform.string("srv_edit_note")) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(d.url, style = MaterialTheme.typography.labelSmall)
                    OutlinedTextField(text, { text = it }, singleLine = true, label = { Text(platform.string("srv_name_label")) })
                    Text(platform.string("srv_note_help"), style = MaterialTheme.typography.bodySmall)
                } },
                confirmButton = { TextButton(onClick = { conn.setServerNote(d.url, text); ui.hostRevision++; onClose() }) { Text(platform.string("srv_save")) } },
                dismissButton = cancel)
        }
        is HostDlg.Merge -> {
            val from = reg.host(d.hostId) ?: return
            val others = reg.hosts().filter { it.id != d.hostId }
            AlertDialog(onDismissRequest = onClose, title = { Text(platform.string("host_merge_title")) },
                text = { Column {
                    Text(platform.string("host_merge_text", reg.displayName(from)), style = MaterialTheme.typography.bodySmall)
                    if (others.isEmpty()) Text(platform.string("host_merge_none"), style = MaterialTheme.typography.bodyMedium)
                    others.forEach { o ->
                        ListItem(headlineContent = { Text(reg.displayName(o)) },
                            supportingContent = { Text(o.addresses.size.toString()) },
                            modifier = Modifier.clickable { conn.mergeHosts(d.hostId, o.id); applyHostChange(hub, ui, o.id); onClose() })
                    }
                } },
                confirmButton = {},
                dismissButton = cancel)
        }
        is HostDlg.Split -> {
            val src = reg.host(d.hostId) ?: return
            var name by remember(d.url) { mutableStateOf("") }
            AlertDialog(onDismissRequest = onClose, title = { Text(platform.string("host_split")) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(platform.string("host_split_text"))
                    Text(d.url, style = MaterialTheme.typography.labelSmall)
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(platform.string("srv_name_label")) })
                } },
                confirmButton = { TextButton(enabled = src.addresses.size > 1, onClick = {
                    conn.splitAddress(d.hostId, d.url, name.trim(), null)
                    applyHostChange(hub, ui, d.hostId); onClose() }) { Text(platform.string("srv_save")) } },
                dismissButton = cancel)
        }
        is HostDlg.Delete -> {
            val h = reg.host(d.hostId) ?: return
            AlertDialog(onDismissRequest = onClose, title = { Text(platform.string("host_delete_q", reg.displayName(h))) },
                text = { Text(platform.string("host_delete_text")) },
                confirmButton = { TextButton(onClick = {
                    reg.removeHost(d.hostId)
                    hub.store.forgetHost(d.hostId)
                    applyHostChange(hub, ui, d.hostId); onClose() }) {
                    Text(platform.string("host_delete"), color = MaterialTheme.colorScheme.error) } },
                dismissButton = cancel)
        }
        is HostDlg.EditKey -> {
            val h = reg.host(d.hostId) ?: return
            var key by remember(d.hostId) { mutableStateOf("") }
            AlertDialog(onDismissRequest = onClose, title = { Text(hub.tr("host_edit_key", "Edit key") + " \u00b7 " + reg.displayName(h)) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (h.apiKey.isNotBlank()) "\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022  " + hub.tr("host_key_saved", "key saved") else hub.tr("host_key_none", "No key"),
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(key, { key = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        label = { Text(hub.tr("host_edit_key", "Edit key")) })
                } },
                confirmButton = { TextButton(enabled = key.isNotBlank(), onClick = {
                    reg.setHostKey(d.hostId, key.trim()); applyHostChange(hub, ui, d.hostId); onClose() }) { Text(platform.string("srv_save")) } },
                dismissButton = cancel)
        }
        HostDlg.NewHost -> PairLinkDialog(hub, platform, ui, onClose)
        is HostDlg.Adopt -> {
            val c = d.candidate
            var target by remember(c.url) { mutableStateOf<String?>(null) }
            var name by remember(c.url) { mutableStateOf(c.host) }
            var note by remember(c.url) { mutableStateOf("") }
            var active by remember(c.url) { mutableStateOf(false) }
            val hosts = reg.hosts()
            AlertDialog(onDismissRequest = onClose, title = { Text(platform.string("srv_confirm_title")) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(platform.string("srv_confirm_text", c.url))
                    Text(platform.string("host_target"), style = MaterialTheme.typography.labelSmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = target == null, onClick = { target = null }, label = { Text(platform.string("host_target_new")) })
                        hosts.forEach { h -> FilterChip(selected = target == h.id, onClick = { target = h.id },
                            label = { Text(reg.displayName(h), maxLines = 1) }) }
                    }
                    if (target == null) OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(platform.string("srv_name_label")) })
                    OutlinedTextField(note, { note = it }, singleLine = true, label = { Text(platform.string("host_addr_name")) })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(platform.string("srv_also_active"), Modifier.weight(1f))
                        Switch(active, { active = it })
                    }
                } },
                confirmButton = { TextButton(onClick = {
                    val t = target?.let { CandidateTarget.ExistingHost(it) } ?: CandidateTarget.NewHost(name.trim(), null)
                    conn.confirmCandidate(c, t, active, note.trim())
                    ui.hostRevision++
                    onClose() }) { Text(platform.string("srv_confirm_add")) } },
                dismissButton = cancel)
        }
    }
}

/** Adds "http://" when the scheme is missing, drops a trailing slash. */
private fun typedUrl(s: String): String {
    var u = s.trim().trimEnd('/')
    if (u.isNotEmpty() && !u.contains("://")) u = "http://$u"
    return u
}

/** Paste-link pairing dialog: hint, busy state and the detailed pair_err_* message (port of the phone's NewHostDialog). */
@Composable
private fun PairLinkDialog(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi, onClose: () -> Unit) {
    val conn = hub.conn
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text(hub.tr("host_new", "Pair a PC")) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(hub.tr("pair_paste_hint", "Paste the pairing link shown by the PC (tray icon \u2192 Show pairing QR code)."), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(link, { link = it; err = null }, enabled = !busy, modifier = Modifier.fillMaxWidth(), maxLines = 4,
                label = { Text(hub.tr("pair_link_label", "Pairing link")) }, placeholder = { Text("hermes://pair?v=2&code=...") },
                isError = err != null, supportingText = err?.let { m -> { Text(m) } })
        } },
        confirmButton = { TextButton(enabled = link.isNotBlank() && !busy, onClick = {
            busy = true
            scope.launch {
                conn.notice = null
                // null = success, else a key: pair_err_link / pair_err_code / pair_err_rate / pair_err_unreachable / pair_err_other.
                val e = conn.pairFromLink(link.trim())
                busy = false
                ui.hostRevision++
                if (e != null) { err = hub.tr(e, e); return@launch }
                onClose()   // host_pair_auto_merged shows as the notice line of the hosts list; a pending pair is asked next
            } }) { Text(hub.tr(if (busy) "pair_busy" else "pair_button", if (busy) "Pairing\u2026" else "Pair")) } },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text(platform.string("cancel")) } })
}
