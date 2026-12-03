package dev.oscar.hermes.desktop

import dev.oscar.hermes.AttachmentSource
import dev.oscar.hermes.Platform
import dev.oscar.hermes.Updater
import java.io.File
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.nio.file.Files
import java.util.Collections
import java.util.Locale
import java.util.Properties

/**
 * Desktop implementation of the shared [Platform] contract.
 * [notifier] shows an OS notification (the tray balloon); [dataDir] holds the store, cache and update files.
 */
class DesktopPlatform(
    private val store: DesktopStore,
    dataDir: File,
    private val notifier: (String, String) -> Unit,
) : Platform {
    /** Set by the UI from the window state. Notifications are skipped while the window is shown. */
    @Volatile override var visible: Boolean = true

    override val deviceId: String = store.deviceId()
    override val cacheDir: File = File(dataDir, "cache").apply { mkdirs() }
    override val updater: Updater = DesktopUpdater(dataDir)

    private var bundleLang: String? = null
    private var bundle: Properties = Properties()

    /** Strings are the generated strings_<lang>.properties from the Android XML plus desktop-only keys. */
    private fun strings(): Properties {
        val lang = if (store.lang.startsWith("zh")) "zh" else "en"
        if (lang != bundleLang) {
            val name = if (lang == "zh") "strings_zh_CN.properties" else "strings_en.properties"
            val p = Properties()
            DesktopPlatform::class.java.classLoader.getResourceAsStream(name)
                ?.use { p.load(InputStreamReader(it, Charsets.UTF_8)) }
            bundle = p
            bundleLang = lang
        }
        return bundle
    }

    override fun clearAlerts(session: String?, vararg kinds: String) {
        // Tray balloons dismiss themselves; nothing to clear.
    }

    override fun elapsedMs(): Long = System.nanoTime() / 1_000_000

    override fun log(tag: String, msg: String) {
        System.err.println("[$tag] $msg")
    }

    override fun platformName(): String = "windows"

    override fun deviceName(): String = System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() } ?: "Windows PC"

    override fun string(key: String, vararg a: Any): String {
        val tpl = strings().getProperty(key) ?: return key
        return if (a.isEmpty()) tpl else try { String.format(tpl, *a) } catch (e: java.util.IllegalFormatException) {
            log("strings", "bad args for $key: ${e.message}"); tpl
        }
    }

    override fun alert(
        title: String,
        text: String,
        force: Boolean,
        profile: String?,
        session: String?,
        kind: String,
    ) {
        if (visible && !force) return
        notifier(title, text)
    }

    override fun localNet(): Pair<String, String?>? = try {
        Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { it.isUp && !it.isLoopback }
            .flatMap { Collections.list(it.inetAddresses) }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?.let { Pair(it.hostAddress, null) }
    } catch (e: Exception) {
        null
    }

    @Volatile private var netWatch: Thread? = null

    /** Polls the LAN address every 5 s; there is no network-change event in plain JVM. */
    override fun watchNetwork(onAvailable: () -> Unit, onLost: () -> Unit) {
        unwatchNetwork()
        val t = Thread {
            var up = localNet() != null
            try {
                while (true) {
                    Thread.sleep(5_000)
                    val now = localNet() != null
                    if (now != up) {
                        up = now
                        if (now) onAvailable() else onLost()
                    }
                }
            } catch (e: InterruptedException) {
                // unwatchNetwork() was called
            }
        }
        t.isDaemon = true
        t.name = "hermes-net-watch"
        netWatch = t
        t.start()
    }

    override fun unwatchNetwork() {
        netWatch?.interrupt()
        netWatch = null
    }

    override fun isSaver(): Boolean = false
    override fun keepAliveStart() { /* no background service on desktop; the window is the process */ }
    override fun keepAliveStop() { }

    override fun is24h(): Boolean =
        (java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, Locale.getDefault())
            as? java.text.SimpleDateFormat)?.toPattern()?.contains('H') ?: true

    override suspend fun fetchInbox(name: String, key: String, hostId: String, progress: (Int) -> Unit): String {
        // PC outbox download is part of the chat phase; not wired yet.
        throw UnsupportedOperationException("PC outbox download is not wired on desktop yet")
    }

    override fun saveFromCache(uri: String, name: String): String = saveToDownloads(File(URI(uri)), name)

    override fun saveToDownloads(file: File, name: String): String {
        val dir = File(System.getProperty("user.home"), "Downloads").apply { mkdirs() }
        val fileName = name.ifBlank { file.name }
        val stem = fileName.substringBeforeLast('.', fileName)
        val ext = fileName.substringAfterLast('.', "")
        var target = File(dir, fileName)
        var n = 1
        while (target.exists()) {
            target = File(dir, if (ext.isEmpty()) "$stem-$n" else "$stem-$n.$ext")
            n++
        }
        Files.copy(file.toPath(), target.toPath())
        return target.toURI().toString()
    }

    override fun fileTime(uri: String): Long = try {
        File(URI(uri)).lastModified().takeIf { it > 0 } ?: Long.MAX_VALUE
    } catch (e: Exception) {
        Long.MAX_VALUE
    }

    override fun openFile(path: String): AttachmentSource? =
        File(path).takeIf { it.isFile && it.canRead() }?.let { DesktopAttachment(it) }
}
