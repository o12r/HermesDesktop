package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController

/** Placeholder page; filled in by a later task. */
@Composable
fun AdminScreen(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi) {
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text(hub.tr("admin", "Admin"), style = MaterialTheme.typography.headlineSmall)
        Text(hub.tr("desk_admin_soon", "Coming soon."), style = MaterialTheme.typography.bodyMedium)
    }
}
