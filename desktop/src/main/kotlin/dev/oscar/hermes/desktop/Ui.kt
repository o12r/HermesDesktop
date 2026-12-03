package dev.oscar.hermes.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.platform.win32.Advapi32Util
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.ConnectionController
import dev.oscar.hermes.Host

/** UI-only state. Anything persistent goes through [DesktopStore]. */
class DesktopUi(initialTheme: String) {
    var windowVisible by mutableStateOf(true)
    var theme by mutableStateOf(initialTheme)
    /** Bumped after host list edits so the screen recomposes. */
    var hostRevision by mutableStateOf(0)
}

/** Windows "Apps use light theme" registry value. Missing or unreadable = dark. */
private fun systemPrefersDark(): Boolean = try {
    Advapi32Util.registryGetIntValue(
        WinReg.HKEY_CURRENT_USER,
        "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
        "AppsUseLightTheme",
    ) == 0
} catch (e: Exception) {
    true
}

/** theme: "system" | "light" | "dark" | "amoled" (AMOLED = dark with pure black surfaces). */
@Composable
fun HermesTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) {
        "light" -> false
        "dark", "amoled" -> true
        else -> systemPrefersDark()
    }
    val scheme: ColorScheme = when {
        mode == "amoled" -> darkColorScheme(
            background = Color.Black,
            surface = Color.Black,
            surfaceVariant = Color(0xFF111111),
        )
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun AppRoot(hub: ChatController, platform: DesktopPlatform, store: DesktopStore, ui: DesktopUi) {
    LaunchedEffect(ui.windowVisible) { platform.visible = ui.windowVisible }
    HermesTheme(ui.theme) {
        Surface(Modifier.fillMaxSize()) { HostsScreen(hub, platform, store, ui) }
    }
}

@Composable
fun HostsScreen(hub: ChatController, platform: DesktopPlatform, store: DesktopStore, ui: DesktopUi) {
    val conn = hub.conn
    val revision = ui.hostRevision   // read so host edits recompose this screen
    val hosts = remember(revision) { conn.registry.hosts() }
    val active = hub.activeHostId()
    var showAdd by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(platform.string("desk_hosts"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.weight(1f))
            ThemePicker(store, platform, ui)
            Spacer(Modifier.width(12.dp))
            Button(onClick = { showAdd = true }) { Text(platform.string("desk_add_host")) }
        }
        conn.notice?.let { key ->
            Text(platform.string(key), color = MaterialTheme.colorScheme.primary)
        }
        if (hosts.isEmpty()) {
            Text(platform.string("desk_no_hosts"))
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(hosts, key = { it.id }) { h -> HostRow(h, isActive = h.id == active, platform = platform) }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(platform.string("desk_next_phase"), style = MaterialTheme.typography.bodySmall)
    }

    if (showAdd) {
        AddHostDialog(
            platform = platform,
            onDismiss = { showAdd = false },
            onSubmit = { url, key ->
                // Applied at once for a new or already-known key; otherwise conn.pendingPair asks the user.
                conn.requestPair(url, "", key)
                ui.hostRevision++
                showAdd = false
            },
        )
    }
    conn.pendingPair?.let { p ->
        PairChoiceDialog(hub, platform, p) { ui.hostRevision++ }
    }
}

@Composable
fun ThemePicker(store: DesktopStore, platform: DesktopPlatform, ui: DesktopUi) {
    val options = listOf(
        "system" to "desk_theme_system",
        "light" to "desk_theme_light",
        "dark" to "desk_theme_dark",
        "amoled" to "desk_theme_amoled",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { (id, label) ->
            FilterChip(
                selected = ui.theme == id,
                onClick = {
                    store.theme = id
                    ui.theme = id
                },
                label = { Text(platform.string(label)) },
            )
        }
    }
}

@Composable
fun HostRow(h: Host, isActive: Boolean, platform: DesktopPlatform) {
    val title = h.name.ifBlank { h.addresses.firstOrNull()?.url.orEmpty() }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(h.addresses.joinToString { it.url }, style = MaterialTheme.typography.bodySmall)
            if (isActive) {
                Text(platform.string("desk_active", title), color = LocalContentColor.current)
            }
        }
    }
}

@Composable
fun AddHostDialog(platform: DesktopPlatform, onDismiss: () -> Unit, onSubmit: (String, String) -> Unit) {
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(platform.string("desk_pair_title")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(platform.string("desk_pair_url")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text(platform.string("desk_pair_key")) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = url.isNotBlank() && key.isNotBlank(),
                onClick = { onSubmit(url.trim(), key.trim()) },
            ) { Text(platform.string("desk_save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(platform.string("desk_cancel")) } },
    )
}

/** Shown when a pair key is not yet known: replace the target host's key, or add a new host. */
@Composable
fun PairChoiceDialog(
    hub: ChatController,
    platform: DesktopPlatform,
    p: ConnectionController.PairRequest,
    onDone: () -> Unit,
) {
    val target = p.target?.let { hub.conn.registry.host(it) }
    AlertDialog(
        onDismissRequest = { hub.conn.cancelPair() },
        title = {
            Text(platform.string(if (target != null) "desk_pair_replace_title" else "desk_pair_title"))
        },
        text = {
            Text(
                if (target != null) platform.string("desk_pair_replace_text", target.name.ifBlank { p.url })
                else platform.string("desk_pair_new_text"),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                // replace = true only when there is a target host; otherwise resolvePair creates a new host.
                hub.conn.resolvePair(replace = target != null)
                onDone()
            }) {
                Text(platform.string(if (target != null) "desk_pair_replace" else "desk_save"))
            }
        },
        dismissButton = {
            if (target != null) {
                TextButton(onClick = {
                    hub.conn.resolvePair(replace = false)
                    onDone()
                }) { Text(platform.string("desk_pair_new_host")) }
            } else {
                TextButton(onClick = { hub.conn.cancelPair() }) { Text(platform.string("desk_cancel")) }
            }
        },
    )
}
