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
    // Windows' probeContentType reads the registry and often returns null (or text/plain) for .jpg/.png: the extension decides for pictures,
    // otherwise a photo would be uploaded as a plain file and the agent would only see a path in the text.
    override val mime: String = when (file.extension.lowercase()) {
        "jpg", "jpeg", "jpe", "jfif" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "webp" -> "image/webp"
        else -> runCatching { Files.probeContentType(file.toPath()) }.getOrNull() ?: "application/octet-stream"
    }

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
