package dev.oscar.hermes.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController

/** Version code of the update the user dismissed with "Later" (reset by a manual check). */
private var dismissedCode by mutableStateOf<Int?>(null)

/** Lets a manual check from outside the UI (tray menu) show the dialog again for a version dismissed earlier. */
fun resetDismissedUpdate() { dismissedCode = null }

/** Hotfix banner (hotfix.json "banner"); nothing when there is no message. [zh] = Chinese UI language. */
@Composable
fun HotfixBanner(hub: ChatController, zh: Boolean) {
    val msg = hub.hotfix.banner(zh) ?: return
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Campaign, null)
        Text(msg, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Update dialog host: runs the launch-time hotfix + update check once and shows the dialog (also forced when
 * hotfix.min_version_code is above this build). Install = download MSI with progress, launch msiexec, exit.
 */
@Composable
fun UpdateDialogHost(hub: ChatController, platform: DesktopPlatform) {
    LaunchedEffect(Unit) {
        (platform.updater as? DesktopUpdater)?.tr = { k, f -> hub.tr(k, f) }
        hub.checkUpdates(manual = false)
    }
    val u = hub.update
    val force = hub.forceUpdate
    if ((u == null || dismissedCode == u.versionCode) && !force) return
    val progress = hub.updateProgress
    AlertDialog(
        onDismissRequest = { if (!force && progress == null) dismissedCode = u?.versionCode },
        title = {
            Text(if (u != null) hub.tr("update_available", "Update available: %1\$s (%2\$d)", u.versionName, u.versionCode)
                 else hub.tr("updates", "Updates"))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (force) Text(hub.tr("update_required", "This version is no longer supported. Please update."), color = MaterialTheme.colorScheme.error)
                if (u != null) {
                    Text(hub.tr("update_from", "from %1\$s", hub.tr("source_github", "GitHub")), style = MaterialTheme.typography.labelMedium)
                    if (u.notes.isNotBlank()) Text(u.notes, maxLines = 12, overflow = TextOverflow.Ellipsis)
                }
                progress?.let { p ->
                    LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(hub.tr("downloading", "Downloading… %1\$d%%", p))
                }
                hub.updateStatus?.let { Text(it) }
            }
        },
        confirmButton = {
            if (u != null) Button(onClick = { hub.installUpdate() }, enabled = progress == null) { Text(hub.tr("install", "Install")) }
            else TextButton(onClick = { hub.checkUpdates(manual = true) }) { Text(hub.tr("check_updates", "Check for updates")) }
        },
        dismissButton = {
            if (progress != null) TextButton(onClick = { hub.cancelUpdate() }) { Text(hub.tr("cancel_update", "Cancel update")) }
            else if (!force) TextButton(onClick = { dismissedCode = u?.versionCode }) { Text(hub.tr("later", "Later")) }
        },
    )
}

/** "Check for updates" button + inline status; a found update reopens the update dialog. Place in Settings > About. */
@Composable
fun UpdateCheckButton(hub: ChatController, platform: DesktopPlatform) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = hub.updateProgress == null, onClick = { dismissedCode = null; hub.checkUpdates(manual = true) }) {
            Text(hub.tr("check_updates", "Check for updates"))
        }
        Spacer(Modifier.width(12.dp))
        Text(hub.updateStatus ?: hub.update?.let { hub.tr("update_available", "Update available: %1\$s (%2\$d)", it.versionName, it.versionCode) } ?: "")
    }
}
