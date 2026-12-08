package dev.oscar.hermes.desktop

import java.awt.Color
import javax.imageio.ImageIO
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import dev.oscar.hermes.HostStatus

/** System tray icon: Open / Quit menu and OS balloon notifications. Does nothing if the shell has no tray. */
object DesktopTray {
    private var icon: TrayIcon? = null
    private var dark = true
    private var tip = ""
    private var state = HostStatus.OFFLINE   // ONLINE = all hosts connected, CONNECTING = partly, OFFLINE = all offline / none paired

    /** Redraws the tray icon for the app theme and the aggregate host status. Cheap no-op when nothing changed. */
    fun update(dark: Boolean, state: HostStatus, tooltip: String? = null) {
        if (tooltip != null && tooltip != tip) { tip = tooltip; icon?.toolTip = tooltip }
        if (dark == this.dark && state == this.state && icon != null) return
        this.dark = dark; this.state = state
        icon?.image = makeIcon()
    }

    @Synchronized
    fun install(
        tooltip: String,
        openLabel: String,
        quitLabel: String,
        onOpen: () -> Unit,
        onQuit: () -> Unit,
        updateLabel: String? = null,
        settingsLabel: String? = null,
        onCheckUpdates: (() -> Unit)? = null,
        onSettings: (() -> Unit)? = null,
    ) {
        if (!SystemTray.isSupported()) return
        if (icon != null) return   // exactly one tray icon per process, however many windows/recompositions
        tip = tooltip
        val menu = PopupMenu()
        menu.add(MenuItem(openLabel).apply { addActionListener { onOpen() } })
        if (updateLabel != null && onCheckUpdates != null) menu.add(MenuItem(updateLabel).apply { addActionListener { onCheckUpdates() } })
        if (settingsLabel != null && onSettings != null) menu.add(MenuItem(settingsLabel).apply { addActionListener { onSettings() } })
        menu.add(MenuItem(quitLabel).apply { addActionListener { onQuit() } })
        val ti = TrayIcon(makeIcon(), tooltip, menu)
        ti.isImageAutoSize = true
        ti.addActionListener { onOpen() }   // double-click
        try {
            SystemTray.getSystemTray().add(ti)
            icon = ti
        } catch (e: Exception) {
            System.err.println("[tray] could not add tray icon: ${e.message}")
        }
    }

    fun notify(title: String, text: String) {
        icon?.displayMessage(title, text, TrayIcon.MessageType.INFO)
    }

    fun remove() {
        icon?.let { SystemTray.getSystemTray().remove(it) }
        icon = null
    }

    private fun makeIcon(): BufferedImage {
        val res = "/hermes_${if (dark) "dark" else "light"}_32.png"
        val img = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.drawImage(ImageIO.read(DesktopTray::class.java.getResource(res)), 0, 0, null)
        // Status dot, bottom-right, dark rim (same as the relay tray).
        g.color = Color.BLACK
        g.fillOval(15, 15, 17, 17)
        g.color = when (state) {
            HostStatus.ONLINE -> Color(46, 190, 80)
            HostStatus.CONNECTING -> Color(240, 180, 0)
            HostStatus.OFFLINE -> Color(230, 50, 50)
        }
        g.fillOval(17, 17, 13, 13)
        g.dispose()
        return img
    }
}
