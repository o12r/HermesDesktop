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
import androidx.compose.material3.Switch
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import org.json.JSONObject
import dev.oscar.hermes.Address
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Host
import dev.oscar.hermes.HostStatus
import dev.oscar.hermes.Store
import kotlinx.coroutines.launch
import java.util.Locale

/** One Settings group card: same ids, order, icons and summaries as the phone's SettingsScreen. */
private class SettingsGroup(val id: String, val titleKey: String, val fallback: String, val icon: ImageVector,
                            val summary: String, val badge: Boolean = false)

/** Desktop Settings pane: group cards list -> sub page with back arrow (mirrors the phone). Sub state is per pane. */
@Composable
fun SettingsScreen(hub: ChatController, platform: DesktopPlatform, store: DesktopStore, ui: DesktopUi) {
    var sub by remember { mutableStateOf("") }
    LaunchedEffect(hub.settingsTarget) {
        hub.settingsTarget?.let { t ->
            hub.settingsTarget = null
            when (t) { "screens" -> ui.layout.show(DesktopPage.Pc); "assets" -> ui.layout.show(DesktopPage.Assets)
                "modules" -> ui.layout.show(DesktopPage.Modules); "admin" -> ui.layout.show(DesktopPage.Admin); else -> sub = t }
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(sub) { runCatching { focus.requestFocus() } }
    val hostNames = hub.conn.registry.let { r -> r.hosts().joinToString(" \u00b7 ") { r.displayName(it) } }
    LaunchedEffect(Unit) { hub.proj.loadCtxSettings(); hub.proj.loadModelSettings() }
    val ctxSummary = hub.proj.ctxSettings?.let { c ->
        listOfNotNull(
            c.optString("compression_model").takeIf { it.isNotBlank() && it != "null" },
            c.opt("context_length")?.takeIf { it != JSONObject.NULL }?.toString(),
        ).joinToString(" \u00b7 ")
    } ?: hub.tr("ctx_all_profiles", "One set for every profile.")
    val modelSummary = hub.proj.modelOptions?.currentModel?.ifBlank { null } ?: hub.tr("server_default", "Server default")
    val updater = platform.updater
    val groups = listOf(
        SettingsGroup("conn", "connection", "Connection", Icons.Default.Link, hostNames),
        SettingsGroup("push", "pushui_title", "Push notifications", Icons.Default.Notifications,
            if (store.pushEnabled) hub.tr("pushui_on", "On") else hub.tr("pushui_off", "Off")),
        SettingsGroup("look", "appearance", "Appearance", Icons.Default.Palette, hub.tr("appearance_summary", "Theme, font size, language")),
        SettingsGroup("chat", "ctx_title", "Context", Icons.Default.DataUsage, ctxSummary),
        SettingsGroup("model", "default_models", "Default models", Icons.Default.Memory, modelSummary),
        SettingsGroup("screens", "pc", "PC", Icons.Default.Monitor, hub.tr("screens_manage", "Manage screens")),
        SettingsGroup("admin", "admin", "Admin", Icons.Default.AdminPanelSettings, hub.tr("admin_summary", "Manage the PC")),
        SettingsGroup("assets", "assets", "Assets", Icons.Default.AttachFile, hub.tr("assets_summary", "Files sent and received in all sessions")),
        SettingsGroup("modules", "modules", "Modules", Icons.Default.Extension, hub.tr("modules_summary", "Optional features: turn on or off")),
        SettingsGroup("upd", "updates", "Updates", Icons.Default.SystemUpdate,
            hub.tr("version", "Version %1\$s (%2\$d)", updater.currentName, updater.currentCode), badge = hub.update != null),
        SettingsGroup("about", "about", "About", Icons.Default.Info, "Hermes Desktop"),
    )
    val current = groups.firstOrNull { it.id == sub }
    Box(
        Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { ev ->
            if (sub != "" && ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) { sub = ""; true } else false
        },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(if (current == null) 12.dp else 20.dp),
        ) {
            if (current == null) {
                Text(platform.string("settings"), style = MaterialTheme.typography.headlineSmall)
                groups.forEach { g ->
                    SettingsGroupCard(hub, g.id, hub.tr(g.titleKey, g.fallback), g.icon, g.summary, g.badge) {
                        when (g.id) {
                            "screens" -> ui.layout.show(DesktopPage.Pc)
                            "admin" -> ui.layout.show(DesktopPage.Admin)
                            "assets" -> ui.layout.show(DesktopPage.Assets)
                            "modules" -> ui.layout.show(DesktopPage.Modules)
                            else -> sub = g.id
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { sub = "" }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, hub.tr("back", "Back")) }
                    Text(hub.tr(current.titleKey, current.fallback), style = MaterialTheme.typography.headlineSmall)
                }
                when (current.id) {
                    "conn" -> { HostsSection(hub, platform, ui); SettingsParityGroup("conn", hub, store) }
                    "push" -> SettingsParityGroup("push", hub, store)
                    "look" -> { AppearanceSection(hub, store, platform, ui); SettingsParityGroup("look", hub, store); HistorySection(store, platform) }
                    "chat" -> SettingsParityGroup("chat", hub, store)
                    "model" -> { ModelSection(hub, platform); SettingsParityGroup("model", hub, store) }
                    "upd" -> UpdatesBody(hub, platform)
                    "about" -> AboutSection(hub, platform)
                }
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(hub: ChatController, id: String, title: String, icon: ImageVector, summary: String, badge: Boolean, onOpen: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val pinned = hub.isPinned(id)
    Box(Modifier.fillMaxWidth()) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen).pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { menu = true; e.changes.forEach { it.consume() } }
            }
        }
    }) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            BadgedBox(badge = { if (badge) Badge() }) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(summary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        DropdownMenuItem(
            text = { Text(if (pinned) hub.tr("unpin_top", "Unpin from sidebar") else hub.tr("pin_top", "Pin to sidebar")) },
            onClick = { hub.setPinned(id, !pinned); menu = false })
    }
    }
}

@Composable
private fun UpdatesBody(hub: ChatController, platform: DesktopPlatform) {
    val updater = platform.updater
    Text(hub.tr("version", "Version %1\$s (%2\$d)", updater.currentName, updater.currentCode), style = MaterialTheme.typography.titleSmall)
    UpdateCheckButton(hub, platform)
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
private fun AppearanceSection(hub: ChatController, store: DesktopStore, platform: DesktopPlatform, ui: DesktopUi) {
    SectionTitle(platform.string("appearance_summary"))
    Text(platform.string("desk_theme_system"), style = MaterialTheme.typography.labelLarge)
    ThemePicker(store, platform, ui)
    Text(platform.string("desk_pane_count"), style = MaterialTheme.typography.labelLarge)
    var paneCount by remember { mutableStateOf(store.paneCount) }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        (1..3).forEach { n ->
            FilterChip(
                selected = paneCount == n,
                onClick = { paneCount = n; store.paneCount = n; ui.layout.max = n; ui.layout.open = n },
                label = { Text(n.toString()) },
            )
        }
    }
    Text(platform.string("desk_tab_bar"), style = MaterialTheme.typography.labelLarge)
    var globalTabs by remember { mutableStateOf(store.globalTabs) }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(false to "desk_tabs_per_pane", true to "desk_tabs_global").forEach { (g, key) ->
            FilterChip(
                selected = globalTabs == g,
                onClick = { globalTabs = g; store.globalTabs = g; ui.layout.globalTabs = g },
                label = { Text(platform.string(key)) },
            )
        }
    }
    Text(platform.string("expand_level"), style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(0 to "expand_none", 1 to "expand_hosts", 2 to "expand_profiles", 3 to "expand_all").forEach { (lv, key) ->
            FilterChip(selected = hub.expandLevel == lv, onClick = { hub.chooseExpandLevel(lv) }, label = { Text(platform.string(key)) })
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(platform.string("show_recent"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Switch(RecentPrefs.show, { RecentPrefs.show = it; store.showRecent = it })
    }
    if (RecentPrefs.show) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(5, 10, 20).forEach { n ->
            FilterChip(selected = RecentPrefs.count == n, onClick = { RecentPrefs.count = n; store.recentCount = n }, label = { Text(n.toString()) })
        }
    }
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
private fun AboutSection(hub: ChatController, platform: DesktopPlatform) {
    val updater = platform.updater
    SectionTitle(platform.string("desk_about_version", updater.currentName, updater.currentCode))
    Text(platform.string("about_text"), style = MaterialTheme.typography.bodySmall)
    UpdateCheckButton(hub, platform)
}
