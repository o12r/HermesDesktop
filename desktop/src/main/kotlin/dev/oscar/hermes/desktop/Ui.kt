package dev.oscar.hermes.desktop

import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.IconButton
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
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
    /** Selected navigation-rail page (not persisted). */
    val layout = SplitState()
    /** Width of the sessions pane; dragged by the split handle, saved with the window geometry. */
    var sessionsWidth by mutableStateOf(320.dp)
    /** Bumped when the language changes so every string is re-read. */
    var langRevision by mutableStateOf(0)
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

/** Whether [mode] (see [HermesTheme]) resolves to a dark theme; also drives the window and tray icon. */
fun themeIsDark(mode: String): Boolean = when (mode) {
    "light" -> false
    "dark", "amoled" -> true
    else -> systemPrefersDark()
}

/** Live UI font (Settings > Appearance); empty = default. Skia falls back per glyph, so CJK keeps working. */
object AppFont {
    var name by mutableStateOf("")
    fun family(): androidx.compose.ui.text.font.FontFamily? {
        if (name.isEmpty()) return null
        val tf = org.jetbrains.skia.FontMgr.default.matchFamilyStyle(name, org.jetbrains.skia.FontStyle.NORMAL) ?: return null
        return androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.platform.Typeface(tf))
    }
}

/** Accent colour: [custom] ("#RRGGBB", Settings > Appearance) wins, else the Windows accent colour ([system], re-read live). */
object AppAccent {
    var custom by mutableStateOf("")
    var system by mutableStateOf<Color?>(readSystemAccent())

    fun parse(hex: String): Color? {
        val h = hex.trim().removePrefix("#")
        if (!Regex("[0-9a-fA-F]{6}").matches(h)) return null
        return Color(0xFF000000L or h.toLong(16))
    }

    /** The colour the theme is built from; null = stock Material colours. */
    fun effective(): Color? = parse(custom) ?: system

    fun readSystemAccent(): Color? = try {
        // DWM AccentColor is 0xAABBGGRR (what Settings > Personalization > Colors writes).
        val v = Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\DWM", "AccentColor").toLong() and 0xFFFFFFFFL
        Color(red = (v and 0xFF).toInt(), green = ((v shr 8) and 0xFF).toInt(), blue = ((v shr 16) and 0xFF).toInt())
    } catch (e: Exception) {
        try {
            // Fallback ColorizationColor, 0xAARRGGBB.
            val v = Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\DWM", "ColorizationColor").toLong() and 0xFFFFFFFFL
            Color(0xFF000000L or (v and 0xFFFFFFL))
        } catch (e2: Exception) { null }
    }
}

private fun contrastOn(c: Color): Color = if (c.luminance() > 0.5f) Color.Black else Color.White

/** Material scheme whose primary family comes from [accent], lightened (dark) or darkened (light) until it reads on the surface. */
private fun withAccent(base: ColorScheme, accent: Color, dark: Boolean): ColorScheme {
    var p = accent
    if (dark) { var i = 0; while (p.luminance() < 0.3f && i++ < 10) p = androidx.compose.ui.graphics.lerp(p, Color.White, 0.1f) }
    else { var i = 0; while (p.luminance() > 0.3f && i++ < 10) p = androidx.compose.ui.graphics.lerp(p, Color.Black, 0.1f) }
    val container = if (dark) androidx.compose.ui.graphics.lerp(accent, Color.Black, 0.55f) else androidx.compose.ui.graphics.lerp(accent, Color.White, 0.8f)
    val sec = androidx.compose.ui.graphics.lerp(p, Color.Gray, 0.55f)
    val secContainer = if (dark) androidx.compose.ui.graphics.lerp(sec, Color.Black, 0.6f) else androidx.compose.ui.graphics.lerp(sec, Color.White, 0.8f)
    return base.copy(
        primary = p, onPrimary = contrastOn(p),
        primaryContainer = container, onPrimaryContainer = contrastOn(container),
        secondary = sec, onSecondary = contrastOn(sec),
        secondaryContainer = secContainer, onSecondaryContainer = contrastOn(secContainer),
        tertiary = p, onTertiary = contrastOn(p),
        inversePrimary = container, surfaceTint = p,
    )
}

/** theme: "system" | "light" | "dark" | "amoled" (AMOLED = dark with pure black surfaces). */
@Composable
fun HermesTheme(mode: String, fontScale: Float = 1f, content: @Composable () -> Unit) {
    val dark = themeIsDark(mode)
    LaunchedEffect(Unit) { while (true) { delay(3000); val c = AppAccent.readSystemAccent(); if (c != AppAccent.system) AppAccent.system = c } }
    val accent = if (AppAccent.custom.isNotEmpty()) AppAccent.parse(AppAccent.custom) else AppAccent.system
    val palette: ColorScheme = when {
        mode == "amoled" -> darkColorScheme(
            background = Color.Black,
            surface = Color.Black,
            surfaceVariant = Color(0xFF111111),
        )
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    val scheme = if (accent == null) palette else withAccent(palette, accent, dark)
    // Settings > Text size: scales every sp, applied live.
    val base = LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        LocalDensity provides androidx.compose.ui.unit.Density(base.density, base.fontScale * fontScale)) {
        val ff = remember(AppFont.name) { AppFont.family() }
        val ty = if (ff == null) androidx.compose.material3.Typography() else androidx.compose.material3.Typography().let { t ->
            fun androidx.compose.ui.text.TextStyle.f() = copy(fontFamily = ff)
            t.copy(displayLarge = t.displayLarge.f(), displayMedium = t.displayMedium.f(), displaySmall = t.displaySmall.f(),
                headlineLarge = t.headlineLarge.f(), headlineMedium = t.headlineMedium.f(), headlineSmall = t.headlineSmall.f(),
                titleLarge = t.titleLarge.f(), titleMedium = t.titleMedium.f(), titleSmall = t.titleSmall.f(),
                bodyLarge = t.bodyLarge.f(), bodyMedium = t.bodyMedium.f(), bodySmall = t.bodySmall.f(),
                labelLarge = t.labelLarge.f(), labelMedium = t.labelMedium.f(), labelSmall = t.labelSmall.f())
        }
        MaterialTheme(colorScheme = scheme, typography = ty, content = content)
    }
}

/**
 * Window shell: top bar, then the sessions pane (resizable) beside the chat pane. Settings replaces the
 * right pane. Pairing prompts are shown here so they appear whatever pane is open.
 */
@Composable
fun AppRoot(hub: ChatController, platform: DesktopPlatform, store: DesktopStore, ui: DesktopUi) {
    LaunchedEffect(ui.windowVisible) { platform.visible = ui.windowVisible }
    // Re-evaluated when the language changes so platform.string() results refresh.
    key(ui.langRevision) {
        HermesTheme(ui.theme, hub.fontScale) {
            Surface(Modifier.fillMaxSize()) {
                val st = ui.layout
                remember { st.max = store.paneCount; st.globalTabs = store.globalTabs; st.restore(store.uiLayout); st.open = store.paneCount }
                val enc = st.encode()
                LaunchedEffect(enc) { store.uiLayout = enc }
                // Focused pane showing a chat: hub-wide logic (cur) follows it.
                val fp = st.active
                LaunchedEffect(fp, fp.page, fp.chat, st.count) {
                    val c = fp.chat
                    if (fp.page == DesktopPage.Chat && c != null && hub.cur !== c) { hub.cur = c; c.unread = false }
                }
                // Opened from elsewhere (notification, inbox): hub.cur not on screen -> focused pane shows it.
                var prevCur by remember { mutableStateOf(hub.cur) }
                LaunchedEffect(hub.cur) {
                    val c = hub.cur
                    if (c === prevCur) return@LaunchedEffect
                    prevCur = c
                    if (st.shownChats().none { it === c }) st.openChatTarget(hub)
                }
                // Chats closed while shown fall back to cur.
                LaunchedEffect(hub.tabs.size) {
                    st.shown().forEach { p -> val pc = p.chat
                        if (pc != null && pc !== hub.cur && hub.tabs.none { it === pc }) p.chat = hub.cur }
                }
                // Chats on screen are "seen": no notifications / unread for them.
                val shownChats = st.shownChats()
                LaunchedEffect(shownChats.toList()) { hub.visible.clear(); hub.visible.addAll(shownChats) }
                Row(
                    Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                        val idx = if (e.type == KeyEventType.KeyDown && e.isCtrlPressed) {
                            when (e.key) { Key.One -> 0; Key.Two -> 1; Key.Three -> 2; Key.Four -> 3; Key.Five -> 4; Key.Backslash -> 99; else -> -1 }
                        } else -1
                        if (idx == 99) { st.toggle(); true }
                        else if (idx >= 0) { st.show(DesktopPage.values()[idx]); true } else false
                    },
                ) {
                    Sidebar(hub, ui)
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        HotfixBanner(hub, resolveAppLang(store.lang).startsWith("zh"))
                        if (st.globalTabs) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            ChatTabs(hub, ui, st.focus.coerceIn(0, st.count - 1), Modifier.weight(1f), global = true)
                            if (st.count < st.limit) IconButton(onClick = { st.toggle() }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.VerticalSplit, hub.tr("desk_open_split", "Open split view"))
                            }
                        }
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                            val fitNow = (maxWidth / SplitState.MIN_PANE_WIDTH).toInt().coerceIn(1, SplitState.MAX)
                            SideEffect { if (st.fit != fitNow) st.fit = fitNow }
                            val totalPx = constraints.maxWidth.toFloat()
                            Row(Modifier.fillMaxSize()) {
                                for (k in 0 until st.count) {
                                    if (k > 0) PaneDivider(st, k - 1, totalPx)
                                    PaneHost(hub, platform, store, ui, k, Modifier.weight(st.weights[k].coerceAtLeast(0.05f)))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    UpdateDialogHost(hub, platform)
    hub.conn.pendingPair?.let { p ->
        PairChoiceDialog(hub, platform, p) { ui.hostRevision++ }
    }
}

enum class DesktopPage(val key: String, val fallback: String, val icon: ImageVector) {
    Sessions("sessions", "Sessions", Icons.Default.Forum),
    Chat("chat", "Chat", Icons.Default.Chat),
    Pc("pc", "PC", Icons.Default.Computer),
    Admin("admin", "Admin", Icons.Default.AdminPanelSettings),
    Settings("settings", "Settings", Icons.Default.Settings),
    Assets("assets", "Assets", Icons.Default.AttachFile),
    Modules("modules", "Modules", Icons.Default.Extension),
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
fun AddHostDialog(platform: DesktopPlatform, onDismiss: () -> Unit, onSubmit: suspend (String) -> String?) {
    var link by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(platform.string("desk_pair_title")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it; error = null },
                    label = { Text(platform.string("desk_pair_link")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(platform.string(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = link.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val err = onSubmit(link.trim())
                        busy = false
                        if (err == null) onDismiss() else error = err
                    }
                },
            ) { Text(platform.string("desk_pair_button")) }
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
                if (target != null) platform.string("desk_pair_replace_text", target.name.ifBlank { p.addresses.first() })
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
