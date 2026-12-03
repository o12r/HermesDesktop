package dev.oscar.hermes.desktop

import java.awt.Color
import java.awt.Font
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage

/** System tray icon: Open / Quit menu and OS balloon notifications. Does nothing if the shell has no tray. */
object DesktopTray {
    private var icon: TrayIcon? = null

    fun install(
        tooltip: String,
        openLabel: String,
        quitLabel: String,
        onOpen: () -> Unit,
        onQuit: () -> Unit,
    ) {
        if (!SystemTray.isSupported()) return
        val menu = PopupMenu()
        menu.add(MenuItem(openLabel).apply { addActionListener { onOpen() } })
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
        val img = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0x1F, 0x6F, 0xEB)
        g.fillRoundRect(0, 0, 32, 32, 8, 8)
        g.color = Color.WHITE
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 22)
        val fm = g.fontMetrics
        g.drawString("H", (32 - fm.stringWidth("H")) / 2, (32 - fm.height) / 2 + fm.ascent)
        g.dispose()
        return img
    }
}
