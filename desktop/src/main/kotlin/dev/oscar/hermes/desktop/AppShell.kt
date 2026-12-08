package dev.oscar.hermes.desktop

import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock

/**
 * Single-instance guard: the first process holds a file lock in the data dir and listens on a loopback port
 * (written to instance.port). A second launch sends its args (hermes:// links) to it and exits.
 */
object SingleInstance {
    private var lockFile: RandomAccessFile? = null
    private var lock: FileLock? = null
    private var server: ServerSocket? = null

    /** True when this process is the primary instance. False: args were forwarded, the caller must exit. */
    fun acquire(dataDir: File, args: List<String>, onArgs: (List<String>) -> Unit): Boolean {
        val portFile = File(dataDir, "instance.port")
        val lf = try { RandomAccessFile(File(dataDir, "instance.lock"), "rw") } catch (e: Exception) { return true }
        var l = try { lf.channel.tryLock() } catch (e: Exception) { null }
        if (l == null) {
            // Another instance owns the lock: hand over the args and exit. Retry for ~60 s while it is still
            // starting. The OS releases the lock when its owner dies, so each round also re-tries the lock:
            // if it is free the owner is gone (stale port file) and this process takes over as primary.
            // A live but unresponsive owner is never replaced by a second instance (no second tray): we exit.
            var rounds = 0
            while (l == null && rounds < 240) {
                val port = runCatching { portFile.readText().trim().toInt() }.getOrNull()
                if (port != null && forward(port, args)) { lf.close(); return false }
                Thread.sleep(250)
                l = try { lf.channel.tryLock() } catch (e: Exception) { null }
                rounds++
            }
            if (l == null) { lf.close(); return false }
        }
        lockFile = lf; lock = l
        try {
            val s = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
            server = s
            portFile.writeText(s.localPort.toString())
            Thread({
                while (!s.isClosed) {
                    try {
                        s.accept().use { c ->
                            c.soTimeout = 3000
                            val i = DataInputStream(c.getInputStream())
                            val n = i.readInt().coerceIn(0, 32)
                            val a = List(n) { i.readUTF() }
                            onArgs(a)
                        }
                    } catch (e: Exception) {
                        if (s.isClosed) break
                    }
                }
            }, "single-instance").apply { isDaemon = true }.start()
        } catch (e: Exception) {
            System.err.println("[single] listener failed: ${e.message}")
        }
        return true
    }

    private fun forward(port: Int, args: List<String>): Boolean = try {
        Socket(InetAddress.getLoopbackAddress(), port).use { c ->
            c.soTimeout = 3000
            val o = DataOutputStream(c.getOutputStream())
            o.writeInt(args.size)
            args.forEach { o.writeUTF(it) }
            o.flush()
        }
        true
    } catch (e: Exception) {
        false
    }
}

/** Registers hermes:// for the current user (HKCU, no elevation) when running from the installed exe. */
object ProtocolRegistration {
    fun ensure() {
        if (!System.getProperty("os.name", "").startsWith("Windows")) return
        val exe = runCatching { ProcessHandle.current().info().command().orElse(null) }.getOrNull() ?: return
        if (!exe.endsWith(".exe", true) || exe.endsWith("java.exe", true) || exe.endsWith("javaw.exe", true)) return
        val base = "HKCU\\Software\\Classes\\hermes"
        fun reg(vararg a: String) = ProcessBuilder(listOf("reg", "add") + a.toList() + "/f")
            .redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor()
        runCatching {
            reg(base, "/ve", "/d", "URL:Hermes")
            reg(base, "/v", "URL Protocol", "/d", "")
            reg("$base\\shell\\open\\command", "/ve", "/d", "\"$exe\" \"%1\"")
        }
    }
}

/** Window geometry helpers. */
object ScreenCheck {
    /** True when the window rectangle (AWT logical units) overlaps a connected screen by at least 100x50. */
    fun visibleOnAScreen(x: Float, y: Float, w: Float, h: Float): Boolean = try {
        val r = Rectangle(x.toInt(), y.toInt(), w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1))
        GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { d ->
            val i = d.defaultConfiguration.bounds.intersection(r)
            i.width >= 100 && i.height >= 50
        }
    } catch (e: Exception) {
        true
    }
}

/** hermes:// links among command-line args / URIs. */
fun extractLinks(args: List<String>): List<String> = args.filter { it.startsWith("hermes://", ignoreCase = true) }
