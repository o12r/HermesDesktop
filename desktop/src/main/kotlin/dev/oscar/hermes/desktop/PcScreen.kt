package dev.oscar.hermes.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.PcScreen as PcScreenInfo

/**
 * PC page, laid out like the phone's ScreensScreen: top bar (title, refresh), host chips (only with several hosts) and host
 * name, then stats bar + restart card (the phone's "pc.top" slot), then one list: driver note, Files entry, "PC screens"
 * (virtual-screen-off / dim switches, agent screen mode, physical screens) and "Agent screens" grouped profile -> project.
 * Tapping Files opens the file browser as a sub-page (phone: page "files"). Gap: no virtual-display streaming viewer.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PcScreen(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi) {
    val reg = hub.conn.registry
    val hosts = reg.hosts().filter { it.apiKey.isNotBlank() }
    var picked by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf(false) }
    val hostId = hosts.firstOrNull { it.id == picked }?.id ?: hosts.firstOrNull()?.id
    val st = remember(hub) { PcScreensState(hub) }
    if (hostId == null) {
        Column(Modifier.fillMaxSize()) {
            PcTopBar(hub, null, null, false) {}
            Text(hub.tr("desk_no_hosts", "No hosts yet."), Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    LaunchedEffect(hostId) { st.resetForHost(hostId); st.vdisplay("status"); st.loadScreens() }
    if (files) {
        Column(Modifier.fillMaxSize()) {
            PcTopBar(hub, hub.s("pf_title"), { files = false }, false) {}
            PcHostLine(hub, hostId)
            PcFilesPanel(hub, hostId)
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        PcTopBar(hub, hub.s("pc"), null, st.screensBusy) { st.loadScreens() }
        if (hosts.size > 1) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            hosts.forEach { h -> FilterChip(h.id == hostId, { picked = h.id }, { Text(reg.displayName(h)) }) }
        }
        PcHostLine(hub, hostId)
        PcStatsPanel(hub, hostId)
        PcRestartCard(hub, hostId)
        if (st.screensBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        st.message?.let { Text(it, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        PcScreensList(hub, st) { files = true }
    }
}

@Composable
private fun PcHostLine(hub: ChatController, hostId: String) {
    val h = hub.conn.registry.host(hostId) ?: return
    Text(hub.conn.registry.displayName(h), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 2.dp))
}

/** Phone HermesTopBar equivalent: optional back arrow, title, refresh. */
@Composable
private fun PcTopBar(hub: ChatController, title: String?, back: (() -> Unit)?, busy: Boolean, onRefresh: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconButton(onClick = back, Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, hub.s("back")) }
        else Spacer(Modifier.width(8.dp))
        Text(title ?: hub.s("pc"), Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
        if (onRefresh != null) IconButton(onClick = onRefresh, Modifier.size(40.dp), enabled = !busy) { Icon(Icons.Default.Refresh, hub.s("pf_refresh")) }
    }
}

/** Display label of a screen: main / secondary N, screen-off stand-in, or the agent's session title. */
private fun screenLabel(hub: ChatController, sc: PcScreenInfo): String {
    val base = if (sc.role == "main") hub.s("screen_main") else hub.s("screen_secondary", maxOf(1, sc.index))
    return when (sc.kind) {
        "screen-off" -> hub.s("screen_off_for", base)
        "agent" -> sc.title ?: sc.session ?: "?"
        else -> base
    }
}

/** One titled row of the PC page: [title] on the left with an (i) that opens [info]; [actions] on the right. */
@Composable
internal fun PcCard(hub: ChatController, title: String, info: String, actions: @Composable RowScope.() -> Unit) {
    var show by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = { show = true }, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Outlined.Info, hub.s("pc_info"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
        }
        Spacer(Modifier.weight(1f))
        actions()
    }
    if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text(title) }, text = { Text(info) },
        confirmButton = { TextButton(onClick = { show = false }) { Text(hub.s("admin_close")) } })
}

private fun screenActions(hub: ChatController, st: PcScreensState, sc: PcScreenInfo): List<Pair<String, () -> Unit>> = when {
    sc.kind == "physical" && sc.on -> listOf(hub.s("vd_screen_off_this") to { st.vdisplay("screen-off", sc.name); Unit })
    sc.kind == "physical" -> listOf(hub.s("vd_screen_on_this") to { st.vdisplay("screen-on", sc.name); Unit })
    sc.kind == "agent" && sc.session != null -> listOf(hub.s("vd_close") to { st.closeAgentScreen(sc.session!!); Unit })
    else -> emptyList()
}

/** Physical = primary, screen-off stand-in = secondary, agent = tertiary. */
@Composable
private fun screenColor(sc: PcScreenInfo) = when (sc.kind) {
    "agent" -> MaterialTheme.colorScheme.tertiary
    "screen-off" -> MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.primary
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PcScreensList(hub: ChatController, st: PcScreensState, openFiles: () -> Unit) {
    var open by remember { mutableStateOf<Set<String>>(emptySet()) }
    fun toggle(sc: PcScreenInfo) { open = if (sc.name in open) open - sc.name else open + sc.name }
    val pc = st.pcScreens.filter { it.kind != "agent" }
    val agents = st.pcScreens.filter { it.kind == "agent" }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (st.vdMode) {
                null -> Text(hub.s("vd_unavailable"), style = MaterialTheme.typography.bodySmall)
                "none" -> Text(hub.s("vd_no_driver"), style = MaterialTheme.typography.bodySmall)
                else -> {}
            }
            if (st.vdBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            HorizontalDivider()
        } }
        item { ListItem(leadingContent = { Icon(Icons.Default.Folder, null) }, headlineContent = { Text(hub.s("pf_title")) },
            supportingContent = { Text(hub.s("pf_hint")) }, modifier = Modifier.clickable { openFiles() }) }
        item { Text(hub.s("screens_pc"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
        if (st.vdMode != null) item {
            // Two global switches, both for ALL physical screens. Dim is not offered while screen-off is on.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PcCard(hub, hub.s("vd_virt_off"), hub.s("vd_virt_off_hint")) {
                    Switch(checked = st.vdScreenOff, onCheckedChange = { st.vdisplay(if (it) "screen-off" else "screen-on") },
                        enabled = !st.vdBusy && st.vdScreenOffAvailable)
                }
                PcCard(hub, hub.s("vd_dim"), hub.s("vd_dim_hint") + "\n\n" + hub.s(if (st.vdScreenOff) "vd_dim_locked" else "vd_dim_free")) {
                    Switch(checked = st.vdDimmed && !st.vdScreenOff, onCheckedChange = { st.vdisplay(if (it) "dim" else "undim") },
                        enabled = !st.vdBusy && !st.vdScreenOff)
                }
                if (!st.vdScreenOffAvailable) Text(hub.s("vd_screen_off_need_driver"), style = MaterialTheme.typography.bodySmall)
                AgentScreenSection(hub, st)
            }
        }
        items(pc, key = { "pc:" + it.name }) { sc ->
            Column {
                ScreenRow(hub, screenLabel(hub, sc), sc, sc.on, screenActions(hub, st, sc)) { toggle(sc) }
                if (sc.name in open) ScreenInline(hub, st, sc) { open = open - sc.name }
            }
        }
        item { Spacer(Modifier.height(8.dp)); Text(hub.s("screens_agent"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
        if (agents.isEmpty()) item { Text(hub.s("screens_no_agent"), style = MaterialTheme.typography.bodySmall) }
        agents.groupBy { it.profile ?: "default" }.toSortedMap().forEach { (prof, byProf) ->
            item { Text("👤 $prof", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp)) }
            byProf.groupBy { it.project ?: it.cwd?.trimEnd('\\', '/')?.substringAfterLast('\\')?.substringAfterLast('/') ?: "—" }
                .toSortedMap().forEach { (proj, l) ->
                    item { Text("📁 $proj", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 12.dp)) }
                    items(l, key = { "ag:" + it.name + (it.session ?: "") }) { sc ->
                        Column(Modifier.padding(start = 12.dp)) {
                            ScreenRow(hub, screenLabel(hub, sc), sc, true, screenActions(hub, st, sc)) { toggle(sc) }
                            if (sc.name in open) ScreenInline(hub, st, sc) { open = open - sc.name }
                        }
                    }
                }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScreenRow(hub: ChatController, label: String, sc: PcScreenInfo, enabled: Boolean, actions: List<Pair<String, () -> Unit>>, onClick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().combinedClickable(enabled = enabled || actions.isNotEmpty(), onLongClick = { if (actions.isNotEmpty()) menu = true }) { if (enabled) onClick() }) {
        Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(36.dp).background(screenColor(sc)))
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Default.Monitor, null, tint = screenColor(sc))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (sc.on) "${sc.w}×${sc.h} @${sc.hz}Hz" else hub.s("screen_is_off"), style = MaterialTheme.typography.bodySmall)
            }
            if (actions.isNotEmpty()) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                DropdownMenu(menu, { menu = false }) {
                    actions.forEach { (t, f) -> DropdownMenuItem(text = { Text(t) }, onClick = { menu = false; f() }) }
                }
            } else Spacer(Modifier.width(12.dp))
        }
    }
}

/** Expands under the row: screenshot (click to zoom), refresh, then the row's menu actions as buttons. */
@Composable
private fun ScreenInline(hub: ChatController, st: PcScreensState, sc: PcScreenInfo, close: () -> Unit) {
    var bmp by remember(sc.name) { mutableStateOf<ImageBitmap?>(null) }
    var err by remember(sc.name) { mutableStateOf<String?>(null) }
    var busy by remember(sc.name) { mutableStateOf(false) }
    var n by remember(sc.name) { mutableStateOf(0) }
    LaunchedEffect(sc.name, n) {
        busy = true; err = null
        try { bmp = org.jetbrains.skia.Image.makeFromEncoded(st.screenShotBytes(sc.name)).toComposeImageBitmap() } catch (e: Exception) { err = e.message }
        busy = false
    }
    val label = screenLabel(hub, sc)
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        var zoom by remember { mutableStateOf(false) }
        bmp?.let {
            Image(it, label, Modifier.fillMaxWidth().clickable { zoom = true }, contentScale = ContentScale.FillWidth)
            if (zoom) ZoomImage(it, label) { zoom = false }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { n++ }, enabled = !busy) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(4.dp)); Text(hub.s("screen_refresh")) }
            screenActions(hub, st, sc).forEach { (t, f) -> OutlinedButton(onClick = { f(); close() }, enabled = !st.vdBusy) { Text(t) } }
        }
        Text("${sc.name.removePrefix("\\\\.\\")} · ${sc.w}×${sc.h} @${sc.hz}Hz", style = MaterialTheme.typography.bodySmall)
        sc.cwd?.let { Text("📁 $it", style = MaterialTheme.typography.bodySmall) }
        sc.session?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}
