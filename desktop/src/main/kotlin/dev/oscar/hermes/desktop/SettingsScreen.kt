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

    SectionTitle(platform.string("desk_about_version", updater.currentName, updater.currentCode))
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
