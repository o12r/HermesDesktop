package dev.oscar.hermes.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.Window
import dev.oscar.hermes.ChatController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

fun main() {
    val dataDir = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "HermesDesktop")
    dataDir.mkdirs()
    val store = DesktopStore(dataDir)
    val ui = DesktopUi(store.theme)
    val platform = DesktopPlatform(store, dataDir) { title, text -> DesktopTray.notify(title, text) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    // All chat, pairing and host logic lives in :shared. The desktop only supplies Platform and Store.
    val hub = ChatController(store, platform, scope, Dispatchers.Main)

    application {
        DesktopTray.install(
            tooltip = platform.string("desk_tray_tooltip"),
            openLabel = platform.string("desk_tray_open"),
            quitLabel = platform.string("desk_tray_quit"),
            onOpen = { ui.windowVisible = true },
            onQuit = { exitApplication() },
        )
        Window(
            // Closing the window hides it to the tray; Quit in the tray menu exits.
            onCloseRequest = { ui.windowVisible = false },
            visible = ui.windowVisible,
            title = "Hermes",
            state = WindowState(size = DpSize(1100.dp, 760.dp)),
        ) {
            AppRoot(hub, platform, store, ui)
        }
    }
}
