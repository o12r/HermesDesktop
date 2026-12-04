package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController

/** Phone Settings -> Modules: one switch per ChatFeature found on the desktop classpath (ServiceLoader). */
@Composable
fun ModulesScreen(hub: ChatController, platform: DesktopPlatform, store: DesktopStore, ui: DesktopUi) {
    ui.langRevision
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(hub.s("modules"), style = MaterialTheme.typography.titleMedium, maxLines = 1)
        Text(hub.s("modules_help"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val features = hub.features.sortedBy { it.id }
        if (features.isEmpty()) {
            Text(hub.s("modules_none"), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        features.forEach { f ->
            val label = hub.tr("module_" + f.id, f.id)
            val desc = hub.s("module_" + f.id + "_desc").takeIf { it != "module_" + f.id + "_desc" }
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(label, style = MaterialTheme.typography.titleSmall)
                        if (desc != null) Text(desc, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Switch(checked = hub.featureOn(f.id), onCheckedChange = { hub.setFeatureOn(f.id, it) })
                }
            }
        }
    }
}
