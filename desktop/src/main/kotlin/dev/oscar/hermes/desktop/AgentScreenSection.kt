package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.AgentScreenMode
import dev.oscar.hermes.ChatController

/**
 * Phone AgentModeCard: resolution + refresh rate of this chat's agent screen (relay POST /vdisplay/mode) with a titled
 * (i) row showing the current mode, preset chips and a custom W x H @ Hz entry. State lives in [st] (PcScreensState).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentScreenSection(hub: ChatController, st: PcScreensState) {
    var w by remember { mutableStateOf("") }
    var h by remember { mutableStateOf("") }
    var hz by remember { mutableStateOf("") }
    val cur = st.vdAgentMode
    val custom = AgentScreenMode.of(w.toIntOrNull(), h.toIntOrNull(), hz.toIntOrNull())
    val canApply = st.vdAgent && !st.vdBusy
    PcCard(hub, hub.s("vd_mode_title"), hub.s("vd_mode_hint")) {
        Text(cur?.toString() ?: "—", style = MaterialTheme.typography.labelLarge)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AgentScreenMode.PRESETS.forEach { p ->
            FilterChip(selected = cur == p, onClick = { st.setAgentMode(p) }, enabled = canApply, label = { Text(p.toString()) })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val kb = KeyboardOptions(keyboardType = KeyboardType.Number)
        OutlinedTextField(w, { w = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f), label = { Text(hub.s("vd_mode_w")) }, singleLine = true, keyboardOptions = kb)
        Text("×")
        OutlinedTextField(h, { h = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f), label = { Text(hub.s("vd_mode_h")) }, singleLine = true, keyboardOptions = kb)
        Text("@")
        OutlinedTextField(hz, { hz = it.filter(Char::isDigit).take(3) }, Modifier.weight(0.8f), label = { Text(hub.s("vd_mode_hz")) }, singleLine = true, keyboardOptions = kb)
        Button(onClick = { custom?.let { st.setAgentMode(it) } }, enabled = canApply && custom != null) { Text(hub.s("vd_mode_apply")) }
    }
    if (!st.vdAgent) Text(hub.s("vd_mode_need_agent"), style = MaterialTheme.typography.bodySmall)
    else if ((w.isNotEmpty() || h.isNotEmpty() || hz.isNotEmpty()) && custom == null) Text(hub.s("vd_mode_range"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    st.vdModeError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}
