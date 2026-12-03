package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController

/**
 * PC page. Every host is treated the same: with several hosts a chip row picks which host the sections below act on
 * (default: the first one with an API key); each section is keyed by that host id, so nothing assumes a "current" host.
 * Sections: stats + power/restart, Inbox, file browser.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PcScreen(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi) {
    val reg = hub.conn.registry
    val hosts = reg.hosts().filter { it.apiKey.isNotBlank() }
    var picked by remember { mutableStateOf<String?>(null) }
    val hostId = hosts.firstOrNull { it.id == picked }?.id ?: hosts.firstOrNull()?.id
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(hub.tr("pc", "PC"), style = MaterialTheme.typography.headlineSmall)
        if (hostId == null) { Text(hub.tr("desk_no_hosts", "No hosts yet."), style = MaterialTheme.typography.bodyMedium); return@Column }
        if (hosts.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            hosts.forEach { h -> FilterChip(h.id == hostId, { picked = h.id }, { Text(reg.displayName(h)) }) }
        }
        PcStatsPanel(hub, hostId)
        PcRestartCard(hub, hostId)
        AgentScreenSection(hub, platform)
        HorizontalDivider()
        PcInboxPanel(hub, hostId)
        HorizontalDivider()
        Text(hub.s("pf_title"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        PcFilesPanel(hub, hostId)
    }
}
