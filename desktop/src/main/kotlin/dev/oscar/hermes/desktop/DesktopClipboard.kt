package dev.oscar.hermes.desktop

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Reads files / an image off the Windows clipboard for Ctrl+V; text is left to the text field. */
internal object DesktopClipboard {
    private val dir: File get() = File(System.getProperty("java.io.tmpdir"), "hermes-paste").apply { mkdirs() }

    /** Existing files copied in Explorer, else a clipboard image saved as paste.png (paste-2.png, ...). Empty = nothing attachable. */
    fun attachablePaths(): List<String> {
        val t = try { Toolkit.getDefaultToolkit().systemClipboard.getContents(null) } catch (e: Exception) { null } ?: return emptyList()
        try {
            if (t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                val files = (t.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>).orEmpty().filterIsInstance<File>().filter { it.isFile }
                if (files.isNotEmpty()) return files.map { it.absolutePath }
            }
            if (t.isDataFlavorSupported(DataFlavor.imageFlavor)) {
                val img = t.getTransferData(DataFlavor.imageFlavor) as? java.awt.Image ?: return emptyList()
                val w = img.getWidth(null); val h = img.getHeight(null)
                if (w <= 0 || h <= 0) return emptyList()
                val bi = img as? BufferedImage ?: BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also {
                    val g = it.createGraphics(); g.drawImage(img, 0, 0, null); g.dispose()
                }
                var f = File(dir, "paste.png"); var n = 2
                while (f.exists()) { f = File(dir, "paste-$n.png"); n++ }
                if (!ImageIO.write(bi, "png", f)) return emptyList()
                f.deleteOnExit()
                return listOf(f.absolutePath)
            }
        } catch (e: Exception) { /* clipboard owner gone / unsupported flavor: behave as plain text paste */ }
        return emptyList()
    }

    /** A long pasted text saved as paste.txt (paste-2.txt, ...), uploaded like a picked file (phone PasteAttachment). */
    fun writePaste(text: String): String {
        var f = File(dir, "paste.txt"); var n = 2
        while (f.exists()) { f = File(dir, "paste-$n.txt"); n++ }
        f.writeText(text, Charsets.UTF_8); f.deleteOnExit()
        return f.absolutePath
    }
}
