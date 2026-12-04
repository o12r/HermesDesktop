package dev.oscar.hermes.desktop

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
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
    class Saved(val w: Float, val h: Float, val x: Float?, val y: Float?)

    fun load(): Saved? = try {
        val o = JSONObject(file.readText(Charsets.UTF_8))
        Saved(
            w = o.optDouble("w", 1100.0).toFloat(),
            h = o.optDouble("h", 760.0).toFloat(),
            x = if (o.has("x")) o.optDouble("x").toFloat() else null,
            y = if (o.has("y")) o.optDouble("y").toFloat() else null,
        )
    } catch (e: Exception) {
        null
    }

    fun save(w: Float, h: Float, x: Float?, y: Float?) {
        val o = JSONObject().put("w", w.toDouble()).put("h", h.toDouble())
        if (x != null && y != null) o.put("x", x.toDouble()).put("y", y.toDouble())
        try {
            file.parentFile?.mkdirs()
            file.writeText(o.toString(), Charsets.UTF_8)
        } catch (e: Exception) {
            // Losing the window geometry is harmless; never crash on it.
        }
    }
}

fun main() {
    val dataDir = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "HermesDesktop")
    dataDir.mkdirs()
    val store = DesktopStore(dataDir)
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
        SideEffect { DesktopTray.update(dark, aggregate) }
        val windowIcon = remember(dark) { BitmapPainter(useResource("hermes_${if (dark) "dark" else "light"}_256.png", ::loadImageBitmap)) }
        remember { DesktopTray.install(
            tooltip = platform.string("desk_tray_tooltip"),
            openLabel = platform.string("desk_tray_open"),
            quitLabel = platform.string("desk_tray_quit"),
            onOpen = { ui.windowVisible = true },
            onQuit = {
                // Quit stops the hub cleanly (closes gateways, cancels host jobs) before the process exits.
                hub.close()
                platform.unwatchNetwork()
                DesktopTray.remove()
                exitApplication()
            },
        ) }
        val windowState = WindowState(
            size = DpSize((saved?.w ?: 1100f).dp, (saved?.h ?: 760f).dp),
            position = if (saved?.x != null && saved.y != null) {
                WindowPosition(saved.x.dp, saved.y.dp)
            } else {
                WindowPosition.PlatformDefault
            },
        )
        Window(
            // Closing the window hides it to the tray; Quit in the tray menu exits.
            onCloseRequest = {
                val pos = windowState.position as? WindowPosition.Absolute
                prefs.save(
                    windowState.size.width.value,
                    windowState.size.height.value,
                    pos?.x?.value,
                    pos?.y?.value,
                )
                ui.windowVisible = false
            },
            visible = ui.windowVisible,
            title = "Hermes",
            icon = windowIcon,
            state = windowState,
        ) {
            AppRoot(hub, platform, store, ui)
        }
    }
}
