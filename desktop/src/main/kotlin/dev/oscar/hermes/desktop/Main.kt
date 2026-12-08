package dev.oscar.hermes.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.WindowPlacement
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.HostStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONObject
import java.io.File

/** Window size and position, kept in window.json next to store.json (plain, not secret). */
private class WindowPrefs(private val file: File) {
    class Saved(val w: Float, val h: Float, val x: Float?, val y: Float?, val maximized: Boolean)

    fun load(): Saved? = try {
        val o = JSONObject(file.readText(Charsets.UTF_8))
        Saved(
            w = o.optDouble("w", 1100.0).toFloat(),
            h = o.optDouble("h", 760.0).toFloat(),
            x = if (o.has("x")) o.optDouble("x").toFloat() else null,
            y = if (o.has("y")) o.optDouble("y").toFloat() else null,
            maximized = o.optBoolean("maximized", false),
        )
    } catch (e: Exception) {
        null
    }

    fun save(w: Float, h: Float, x: Float?, y: Float?, maximized: Boolean = false) {
        val o = JSONObject().put("w", w.toDouble()).put("h", h.toDouble()).put("maximized", maximized)
        if (x != null && y != null) o.put("x", x.toDouble()).put("y", y.toDouble())
        try {
            file.parentFile?.mkdirs()
            file.writeText(o.toString(), Charsets.UTF_8)
        } catch (e: Exception) {
            // Losing the window geometry is harmless; never crash on it.
        }
    }
}

fun main(args: Array<String>) {
    val dataDir = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "HermesDesktop")
    dataDir.mkdirs()
    // Callbacks wired once the application is running; links/focus requests that arrive earlier are queued.
    val pendingLinks = java.util.concurrent.CopyOnWriteArrayList<String>()
    var linkSink: ((String) -> Unit)? = null
    var focusSink: (() -> Unit)? = null
    fun deliver(links: List<String>) {
        links.forEach { l -> val s = linkSink; if (s != null) s(l) else pendingLinks.add(l) }
        focusSink?.invoke()
    }
    // Second launch: forward args to the running instance (it comes to front) and exit.
    if (!SingleInstance.acquire(dataDir, args.toList()) { a -> deliver(extractLinks(a)) }) return
    ProtocolRegistration.ensure()
    // hermes:// opened while running (OS URI handler); not supported everywhere.
    runCatching {
        if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.APP_OPEN_URI)) {
            java.awt.Desktop.getDesktop().setOpenURIHandler { ev -> deliver(listOf(ev.uri.toString())) }
        }
    }
    pendingLinks.addAll(extractLinks(args.toList()))
    val store = DesktopStore(dataDir)
    AppFont.name = store.appFont
    AppAccent.custom = store.accent
    val ui = DesktopUi(store.theme)
    RecentPrefs.show = store.showRecent; RecentPrefs.count = store.recentCount
    val platform = DesktopPlatform(store, dataDir) { title, text -> DesktopTray.notify(title, text) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    // All chat, pairing and host logic lives in :shared. The desktop only supplies Platform and Store.
    // ChatController's init runs the startup sequence when store.paired.
    val hub = ChatController(store, platform, scope, Dispatchers.Main)

    NtfyDesktop(store, ui, scope).start()   // push (ntfy) -> Windows tray balloon
    val prefs = WindowPrefs(File(dataDir, "window.json"))
    val saved = prefs.load()

    application {
        // Window and tray icons follow the app theme (black tile / white H in dark, white tile / black H in light).
        val dark = themeIsDark(ui.theme)
        val hostStates = hub.conn.connections.values.map { it.status }
        val aggregate = when {
            hostStates.isEmpty() || hostStates.all { it == HostStatus.OFFLINE } -> HostStatus.OFFLINE
            hostStates.all { it == HostStatus.ONLINE } -> HostStatus.ONLINE
            else -> HostStatus.CONNECTING
        }
        val onlineHosts = hub.conn.connections.values.count { it.status == HostStatus.ONLINE }
        val tooltip = hub.tr("desk_tray_tooltip_online", "Hermes \u00b7 %1\$d online", onlineHosts)
        SideEffect { DesktopTray.update(dark, aggregate, tooltip) }
        var focusTick by remember { mutableStateOf(0) }
        val windowState = remember {
            val okPos = saved?.x != null && saved.y != null &&
                ScreenCheck.visibleOnAScreen(saved.x, saved.y, saved.w, saved.h)
            WindowState(
                size = DpSize((saved?.w ?: 1100f).dp, (saved?.h ?: 760f).dp),
                position = if (okPos) WindowPosition(saved!!.x!!.dp, saved.y!!.dp) else WindowPosition.PlatformDefault,
                placement = if (saved?.maximized == true) WindowPlacement.Maximized else WindowPlacement.Floating,
            )
        }
        // Last floating geometry: while maximized the state's size/position are the maximized ones.
        val normal = remember { floatArrayOf(saved?.w ?: 1100f, saved?.h ?: 760f, saved?.x ?: Float.NaN, saved?.y ?: Float.NaN) }
        fun saveWindow() {
            if (windowState.placement == WindowPlacement.Floating) {
                normal[0] = windowState.size.width.value; normal[1] = windowState.size.height.value
                (windowState.position as? WindowPosition.Absolute)?.let { normal[2] = it.x.value; normal[3] = it.y.value }
            }
            prefs.save(normal[0], normal[1], normal[2].takeUnless { it.isNaN() }, normal[3].takeUnless { it.isNaN() },
                windowState.placement == WindowPlacement.Maximized)
        }
        remember {
            linkSink = { link ->
                scope.launch {
                    ui.windowVisible = true
                    val err = hub.conn.pairFromLink(link)
                    if (err != null) DesktopTray.notify("Hermes", hub.tr(err, err))
                }
            }
            focusSink = { ui.windowVisible = true; focusTick++ }
            pendingLinks.toList().also { pendingLinks.clear() }.forEach { linkSink!!(it) }
            0
        }
        // Update check on every return to the foreground and hourly (not re-showing a dismissed version).
        fun refreshUpdates() {
            if (System.currentTimeMillis() - store.lastUpdateCheck > 3600_000L) store.lastUpdateCheck = 0L
            hub.checkUpdates(manual = false)
        }
        var firstShow by remember { mutableStateOf(true) }
        LaunchedEffect(ui.windowVisible) {
            if (firstShow) { firstShow = false; return@LaunchedEffect }   // launch check is done by UpdateDialogHost
            if (ui.windowVisible) refreshUpdates()
        }
        LaunchedEffect(Unit) { while (true) { delay(3600_000L); refreshUpdates() } }
        val windowIcon = remember(dark) { BitmapPainter(useResource("hermes_${if (dark) "dark" else "light"}_256.png", ::loadImageBitmap)) }
        remember { DesktopTray.install(
            tooltip = platform.string("desk_tray_tooltip"),
            openLabel = platform.string("desk_tray_open"),
            quitLabel = platform.string("desk_tray_quit"),
            updateLabel = hub.tr("check_updates", "Check for updates"),
            settingsLabel = hub.tr("settings", "Settings"),
            onCheckUpdates = {
                resetDismissedUpdate(); ui.windowVisible = true; focusTick++
                hub.checkUpdates(manual = true)
            },
            onSettings = { ui.windowVisible = true; focusTick++; hub.openSettingsSection(null) },
            onOpen = { ui.windowVisible = true; focusTick++ },
            onQuit = {
                saveWindow()
                // Quit stops the hub cleanly (closes gateways, cancels host jobs) before the process exits.
                hub.close()
                platform.unwatchNetwork()
                DesktopTray.remove()
                exitApplication()
            },
        ) }
        Window(
            // Closing the window hides it to the tray; Quit in the tray menu exits.
            onCloseRequest = {
                saveWindow()
                ui.windowVisible = false
            },
            onPreviewKeyEvent = { e ->
                // Ctrl+, opens Settings from anywhere.
                if (e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == Key.Comma) {
                    hub.openSettingsSection(null); true
                } else false
            },
            visible = ui.windowVisible,
            title = "Hermes",
            icon = windowIcon,
            state = windowState,
        ) {
            LaunchedEffect(windowState) {
                snapshotFlow { Triple(windowState.placement, windowState.size, windowState.position) }.collectLatest {
                    delay(500); saveWindow()
                }
            }
            LaunchedEffect(focusTick) {
                if (focusTick > 0) { window.isMinimized = false; window.toFront(); window.requestFocus() }
            }
            AppRoot(hub, platform, store, ui)
        }
    }
}
