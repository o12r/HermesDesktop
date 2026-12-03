package dev.oscar.hermes.desktop

import dev.oscar.hermes.AttachmentSource
import dev.oscar.hermes.FileReader
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import javax.imageio.ImageIO

/** A file picked on the PC, read straight from disk. */
class DesktopAttachment(private val file: File) : AttachmentSource {
    override val name: String = file.name
    override val size: Long = file.length()
    override val mime: String = Files.probeContentType(file.toPath()) ?: "application/octet-stream"

    /** Decodes with ImageIO and re-encodes as JPEG, longest side <= 1600 px. Null when ImageIO cannot read it. */
    override fun imageJpeg(): ByteArray? {
        val src = try { ImageIO.read(file) } catch (e: Exception) { null } ?: return null
        val scale = minOf(1.0, 1600.0 / maxOf(src.width, src.height))
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        val dst = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)   // JPEG has no alpha channel
        val g = dst.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(src, 0, 0, w, h, null)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(dst, "jpg", out)
        return out.toByteArray()
    }

    override fun open(): FileReader {
        val ch = FileChannel.open(file.toPath(), StandardOpenOption.READ)
        return object : FileReader {
            override val size: Long = ch.size()
            override fun read(buf: ByteBuffer, pos: Long): Int = ch.read(buf, pos)
            override fun close() = ch.close()
        }
    }
}
