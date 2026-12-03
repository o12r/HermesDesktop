package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import dev.oscar.hermes.AgentScreenMode
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.agentScreenStatus
import dev.oscar.hermes.setAgentScreenMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Resolution + refresh-rate selector for the current chat's PC agent screen (SudoVDA virtual monitor): presets plus a
 * custom W x H @ Hz entry. Uses the shared relay call (POST /vdisplay/mode); not wired into any page yet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentScreenSection(hub: ChatController, platform: DesktopPlatform) {
    val scope = rememberCoroutineScope()
    val hostId = hub.activeHostId()
    val sid = hub.cur.id.orEmpty()
    var cur by remember(hostId, sid) { mutableStateOf<AgentScreenMode?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var w by remember { mutableStateOf("") }
    var h by remember { mutableStateOf("") }
    var hz by remember { mutableStateOf("") }
    val custom = AgentScreenMode.of(w.toIntOrNull(), h.toIntOrNull(), hz.toIntOrNull())

    fun refresh() = scope.launch {
        val r = withContext(Dispatchers.IO) { hub.relayFor(hostId).agentScreenStatus(sid) }
        cur = r.mode
    }
    fun apply(m: AgentScreenMode) = scope.launch {
        busy = true; error = null
        val r = withContext(Dispatchers.IO) { hub.relayFor(hostId).setAgentScreenMode(sid, m) }
        if (r.ok) cur = r.mode ?: m else error = r.error
        busy = false
    }
    LaunchedEffect(hostId, sid) { refresh() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(hub.tr("desk_as_title", "Agent screen resolution"), style = MaterialTheme.typography.titleMedium)
        Text(hub.tr("desk_as_hint", "Resolution and refresh rate of this chat's PC agent screen. Windows on it are moved back; the choice is remembered per chat. The driver may refuse some modes."),
            style = MaterialTheme.typography.bodySmall)
        Text(hub.tr("desk_as_current", "Current: %s", cur?.toString() ?: hub.tr("desk_as_off", "agent screen is off")), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AgentScreenMode.PRESETS.forEach { p ->
                FilterChip(selected = cur == p, onClick = { apply(p) }, enabled = !busy && cur != null, label = { Text(p.toString()) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(w, { w = it.filter(Char::isDigit).take(4) }, Modifier.width(100.dp), label = { Text(hub.tr("desk_as_w", "Width")) }, singleLine = true)
            Text("×")
            OutlinedTextField(h, { h = it.filter(Char::isDigit).take(4) }, Modifier.width(100.dp), label = { Text(hub.tr("desk_as_h", "Height")) }, singleLine = true)
            Text("@")
            OutlinedTextField(hz, { hz = it.filter(Char::isDigit).take(3) }, Modifier.width(80.dp), label = { Text("Hz") }, singleLine = true)
            Button(onClick = { custom?.let { apply(it) } }, enabled = !busy && cur != null && custom != null) { Text(hub.tr("desk_as_apply", "Apply")) }
        }
        if ((w.isNotEmpty() || h.isNotEmpty() || hz.isNotEmpty()) && custom == null)
            Text(hub.tr("desk_as_range", "Width 320–7680, height 240–4320, 1–500 Hz."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}
