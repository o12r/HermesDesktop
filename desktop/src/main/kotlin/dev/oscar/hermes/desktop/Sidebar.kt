package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController

/** One sidebar entry. [select] opens it in the focused pane; [page]/[sub] tell which entry is current. */
private class SideEntry(val id: String, val titleKey: String, val fallback: String, val icon: ImageVector,
                        val page: DesktopPage, val sub: String? = null)

/** Settings group ids that can be pinned (same ids as the phone's TopPins) with their entry. */
private val pinEntries: Map<String, SideEntry> = listOf(
    SideEntry("conn", "connection", "Connection", Icons.Default.Link, DesktopPage.Settings, "conn"),
    SideEntry("push", "pushui_title", "Push notifications", Icons.Default.Notifications, DesktopPage.Settings, "push"),
    SideEntry("look", "appearance", "Appearance", Icons.Default.Palette, DesktopPage.Settings, "look"),
    SideEntry("chat", "ctx_title", "Context", Icons.Default.DataUsage, DesktopPage.Settings, "chat"),
    SideEntry("model", "default_models", "Default models", Icons.Default.Memory, DesktopPage.Settings, "model"),
    SideEntry("screens", "pc", "PC", Icons.Default.Monitor, DesktopPage.Pc),
    SideEntry("admin", "admin", "Admin", Icons.Default.AdminPanelSettings, DesktopPage.Admin),
    SideEntry("assets", "assets", "Assets", Icons.Default.AttachFile, DesktopPage.Assets),
    SideEntry("modules", "modules", "Modules", Icons.Default.Extension, DesktopPage.Modules),
    SideEntry("upd", "updates", "Updates", Icons.Default.SystemUpdate, DesktopPage.Settings, "upd"),
    SideEntry("about", "about", "About", Icons.Default.Info, DesktopPage.Settings, "about"),
).associateBy { it.id }

/**
 * Vertical replacement of the phone's top quick-entry bar: Sessions (home), the pinned entries in pin order
 * (hub.pinned, persisted by DesktopStore.pinnedTop) and Settings last. Entries act on the focused pane.
 */
@Composable
fun Sidebar(hub: ChatController, ui: DesktopUi) {
    val st = ui.layout
    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)) {
        Column(
            Modifier.fillMaxHeight().width(56.dp).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val cur = st.active.page
            SideButton(hub.tr("sessions", "Sessions"), Icons.Default.Forum, cur == DesktopPage.Sessions) { st.show(DesktopPage.Sessions) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                hub.pinned.toList().mapNotNull { pinEntries[it] }.forEach { e ->
                    // Selected = this page is in the focused pane (settings groups: Settings page; sub page is per pane state).
                    SideButton(hub.tr(e.titleKey, e.fallback), e.icon, cur == e.page && e.page != DesktopPage.Settings) {
                        st.show(e.page)
                        if (e.sub != null) hub.settingsTarget = e.sub
                    }
                }
            }
            SideButton(hub.tr("settings", "Settings"), Icons.Default.Settings, cur == DesktopPage.Settings, badge = hub.update != null) {
                st.show(DesktopPage.Settings)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SideButton(label: String, icon: ImageVector, selected: Boolean, badge: Boolean = false, onClick: () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        IconButton(
            onClick = onClick, modifier = Modifier.size(44.dp),
            colors = if (selected) IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                else IconButtonDefaults.iconButtonColors(),
        ) {
            BadgedBox(badge = { if (badge) Badge() }) { Icon(icon, label) }
        }
    }
}
