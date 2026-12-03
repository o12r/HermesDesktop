package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.Address
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Host
import dev.oscar.hermes.HostStatus
import dev.oscar.hermes.Store
import kotlinx.coroutines.launch
import java.util.Locale

/** Desktop Settings pane (replaces the chat pane). Ports the Android settings that apply to a PC client. */
@Composable
fun SettingsScreen(hub: ChatController, platform: DesktopPlatform, store: DesktopStore, ui: DesktopUi) {
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxWidth().verticalScroll(scroll).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(platform.string("settings"), style = MaterialTheme.typography.headlineSmall)
        HostsSection(hub, platform, ui)
        ModelSection(hub, platform)
        HistorySection(store, platform)
        AppearanceSection(store, platform, ui)
        AboutSection(platform)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

// ---------- Hosts: add/pair, rename, addresses, remove, status ----------

@Composable
private fun HostsSection(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi) {
    val conn = hub.conn
    val revision = ui.hostRevision   // read so host edits recompose this section
    val hosts = remember(revision) { conn.registry.hosts() }
    val active = hub.activeHostId()
    var showAdd by remember { mutableStateOf(false) }

    SectionTitle(platform.string("desk_hosts"))
    conn.notice?.let { Text(platform.string(it), color = MaterialTheme.colorScheme.primary) }
    if (hosts.isEmpty()) Text(platform.string("desk_no_hosts"))
    hosts.forEach { h ->
        HostCard(hub, platform, ui, h, isActive = h.id == active)
    }
    Button(onClick = { showAdd = true }) { Text(platform.string("desk_add_host")) }

    if (showAdd) {
        AddHostDialog(
            platform = platform,
            onDismiss = { showAdd = false },
            onSubmit = { url, key ->
                // Applied at once for a new or already-known key; otherwise conn.pendingPair asks the user.
                conn.requestPair(url, "", key)
                ui.hostRevision++
                showAdd = false
            },
        )
    }
}

@Composable
private fun HostCard(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi, h: Host, isActive: Boolean) {
    val conn = hub.conn
    var renaming by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val title = h.name.ifBlank { h.addresses.firstOrNull()?.url.orEmpty() }
    // Per-host status from its connection; "offline" when it has none yet.
    val statusKey = when (conn.connections[h.id]?.status) {
        HostStatus.ONLINE -> "host_online"
        HostStatus.CONNECTING -> "host_connecting"
        else -> "host_offline"
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(8.dp))
                Text(platform.string(statusKey), style = MaterialTheme.typography.bodySmall)
                if (isActive) {
                    Spacer(Modifier.width(8.dp))
                    Text(platform.string("host_active"), style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { renaming = true }) { Text(platform.string("host_rename")) }
                TextButton(onClick = { editing = !editing }) { Text(platform.string(if (editing) "back" else "edit")) }
                TextButton(onClick = { confirmRemove = true }) { Text(platform.string("host_delete")) }
            }
            if (!editing) {
                Text(h.addresses.joinToString { it.url }, style = MaterialTheme.typography.bodySmall)
            } else {
                AddressEditor(hub, platform, ui, h)
            }
        }
    }

    if (renaming) RenameHostDialog(platform, h.name, onDismiss = { renaming = false }) { name ->
        conn.setHostName(h.id, name)
        ui.hostRevision++
        renaming = false
    }
    if (confirmRemove) {
        AlertLike(
            platform,
            title = platform.string("host_delete_q", title),
            text = platform.string("host_delete_text"),
            confirm = platform.string("host_delete"),
            onConfirm = {
                conn.registry.removeHost(h.id)
                hub.store.forgetHost(h.id)
                conn.syncHosts()
                ui.hostRevision++
                confirmRemove = false
            },
            onDismiss = { confirmRemove = false },
        )
    }
}

@Composable
private fun AddressEditor(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi, h: Host) {
    val conn = hub.conn
    var newUrl by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        h.addresses.forEachIndexed { i, a: Address ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.url, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(enabled = i > 0, onClick = {
                    val order = h.addresses.map { it.url }.toMutableList()
                    java.util.Collections.swap(order, i, i - 1)
                    conn.moveAddress(h.id, order); ui.hostRevision++
                }) { Text(platform.string("host_addr_up")) }
                TextButton(enabled = i < h.addresses.size - 1, onClick = {
                    val order = h.addresses.map { it.url }.toMutableList()
                    java.util.Collections.swap(order, i, i + 1)
                    conn.moveAddress(h.id, order); ui.hostRevision++
                }) { Text(platform.string("host_addr_down")) }
                TextButton(onClick = { conn.removeAddress(h.id, a.url); ui.hostRevision++ }) {
                    Text(platform.string("host_addr_remove"))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newUrl,
                onValueChange = { newUrl = it; error = null },
                singleLine = true,
                label = { Text(platform.string("host_add_addr")) },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                enabled = newUrl.isNotBlank(),
                onClick = {
                    if (hub.conn.registry.addAddress(h.id, newUrl.trim())) {
                        newUrl = ""; ui.hostRevision++
                    } else {
                        error = platform.string("host_addr_exists")
                    }
                },
            ) { Text(platform.string("host_add_addr")) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun RenameHostDialog(platform: DesktopPlatform, current: String, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertLike(
        platform,
        title = platform.string("host_rename"),
        text = null,
        confirm = platform.string("srv_save"),
        onConfirm = { onSubmit(name.trim()) },
        onDismiss = onDismiss,
        body = {
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                label = { Text(platform.string("srv_name_label")) },
            )
        },
    )
}

/** Thin wrapper over material3 AlertDialog so the settings dialogs share one shape. */
@Composable
private fun AlertLike(
    platform: DesktopPlatform,
    title: String,
    text: String?,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    body: @Composable (() -> Unit)? = null,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                text?.let { Text(it) }
                body?.invoke()
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(platform.string("cancel")) } },
    )
}

// ---------- Model and thinking (host-wide, from the hub's model list) ----------

@Composable
private fun ModelSection(hub: ChatController, platform: DesktopPlatform) {
    val proj = hub.proj
    val opts = proj.modelOptions
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (proj.modelOptions == null) proj.loadMeta() }

    SectionTitle(platform.string("model_main"))
    Text(platform.string("models_this_host", hub.conn.registry.host(hub.activeHostId())?.name.orEmpty()),
        style = MaterialTheme.typography.bodySmall)
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(opts?.currentModel?.ifBlank { null } ?: platform.string("server_default"))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(platform.string("server_default")) },
                onClick = { open = false; proj.chooseModel("") },
            )
            if (opts == null) DropdownMenuItem(text = { Text(platform.string("loading_models")) }, onClick = {}, enabled = false)
            opts?.choices?.groupBy { it.providerName }?.forEach { (provider, ms) ->
                DropdownMenuItem(text = { Text(provider, style = MaterialTheme.typography.labelLarge) }, onClick = {}, enabled = false)
                ms.forEach { m ->
                    DropdownMenuItem(
                        text = { Text(m.model) },
                        onClick = { open = false; proj.chooseModel(m.key) },
                    )
                }
            }
        }
    }

    SectionTitle(platform.string("effort_short"))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Store.EFFORTS.forEach { e ->
            FilterChip(
                selected = false,   // current effort is not exposed by the shared controller yet
                onClick = { proj.chooseEffort(e) },
                label = { Text(e.ifBlank { platform.string("default_") }) },
            )
        }
    }
}

// ---------- History turns ----------

@Composable
private fun HistorySection(store: Store, platform: DesktopPlatform) {
    var turns by remember { mutableStateOf(store.historyTurns().toFloat()) }
    SectionTitle(platform.string("hist_turns_title"))
    Text(platform.string("hist_turns_info"), style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = turns,
            onValueChange = { turns = it },
            onValueChangeFinished = { store.setHistoryTurns(turns.toInt()) },
            valueRange = 3f..30f,
            steps = 26,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(turns.toInt().toString())
    }
}

// ---------- Appearance: theme and language ----------

@Composable
private fun AppearanceSection(store: DesktopStore, platform: DesktopPlatform, ui: DesktopUi) {
    SectionTitle(platform.string("appearance_summary"))
    Text(platform.string("desk_theme_system"), style = MaterialTheme.typography.labelLarge)
    ThemePicker(store, platform, ui)
    Text(platform.string("language"), style = MaterialTheme.typography.labelLarge)
    val current = if (store.lang.startsWith("zh")) "zh-CN" else "en"
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("system" to "lang_system", "en" to "lang_en", "zh-CN" to "lang_zh").forEach { (id, label) ->
            FilterChip(
                selected = if (id == "system") false else current == id,
                onClick = {
                    // "system" resolves to the OS language now; it is not remembered as a separate choice.
                    store.lang = when (id) {
                        "system" -> if (Locale.getDefault().language == "zh") "zh-CN" else "en"
                        else -> id
                    }
                    ui.langRevision++
                },
                label = { Text(platform.string(label)) },
            )
        }
    }
}

// ---------- About and updates ----------

@Composable
private fun AboutSection(platform: DesktopPlatform) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val updater = platform.updater

    SectionTitle(platform.string("about_version", updater.currentName, updater.currentCode.toString()))
    Text(platform.string("about_text"), style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = !busy, onClick = {
            busy = true; status = platform.string("checking")
            scope.launch {
                status = try {
                    val info = updater.check()
                    if (info == null) platform.string("up_to_date")
                    else platform.string("update_available", info.versionName, info.versionCode)
                } catch (e: Exception) {
                    platform.string("update_failed", e.message ?: "")
                } finally {
                    busy = false
                }
            }
        }) { Text(platform.string("check_updates")) }
        Spacer(Modifier.width(12.dp))
        status?.let { Text(it) }
    }
}
