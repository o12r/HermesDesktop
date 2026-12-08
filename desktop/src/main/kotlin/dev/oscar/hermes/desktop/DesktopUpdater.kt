package dev.oscar.hermes.desktop

import dev.oscar.hermes.Hotfix
import dev.oscar.hermes.UpdateInfo
import dev.oscar.hermes.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.system.exitProcess

/**
 * In-app updates from GitHub Releases (port of the phone UpdateManager).
 *
 * Manifest assumptions: releases/latest of [DESKTOP_REPO]; the Windows installer is the first asset ending in
 * `.msi`. versionCode is read from the asset name (`...-<code>.msi`); if absent it is derived from the tag
 * (`v1.2.3` -> 10203) and compared with [currentName] the same way. Integrity: the asset's `size` and GitHub's
 * `digest` ("sha256:<hex>") when present, else a sibling asset `<name>.msi.sha256`. Hotfix config is the shared
 * hotfix.json of [HOTFIX_REPO] on main. UpdateInfo.apkUrl carries the MSI URL.
 */
class DesktopUpdater(private val dataDir: File) : Updater {
    private val version = java.util.Properties().apply {
        DesktopUpdater::class.java.getResourceAsStream("/desktop_version.properties")!!.use { load(it) }
    }
    override val currentCode: Int = version.getProperty("code").toInt()
    override val currentName: String = version.getProperty("name")

    /** Translation hook set by the UI (key, English fallback); keeps this class free of UI types. */
    @Volatile var tr: (String, String) -> String = { _, f -> f }
    /** Runs just before the process exits after the installer was launched. */
    @Volatile var beforeExit: () -> Unit = {}

    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true).build()

    /** %LOCALAPPDATA%/HermesDesktop/updates (falls back to the data dir). */
    private val dir: File = (System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { File(it, "HermesDesktop") } ?: dataDir)
        .let { File(it, "updates") }

    /** size/sha256 of the release found by the last [check], by download URL. */
    private data class Meta(val size: Long, val sha256: String?, val shaUrl: String?)
    private val metas = HashMap<String, Meta>()

    init { runCatching { cleanup() } }

    /** Body of a 2xx response; throws (network error or "HTTP <code>") so a failed check is never shown as up to date. */
    private fun fetch(r: Request): String =
        http.newCall(r).execute().use { if (it.isSuccessful) it.body!!.string() else throw java.io.IOException("HTTP ${it.code}") }

    private fun getText(r: Request): String? = runCatching { fetch(r) }.getOrNull()

    private fun semver(v: String): Int {
        val p = Regex("""\d+""").findAll(v.substringBefore('-')).map { it.value.toInt() }.toList()
        return (p.getOrElse(0) { 0 } * 10000) + (p.getOrElse(1) { 0 } * 100) + p.getOrElse(2) { 0 }
    }

    override suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val body = fetch(Request.Builder().url("https://api.github.com/repos/$DESKTOP_REPO/releases/latest")
            .header("Accept", "application/vnd.github+json").header("User-Agent", "HermesDesktop").build())
        val o = JSONObject(body)
        val assets = o.optJSONArray("assets") ?: throw java.io.IOException("release has no assets")
        val tag = o.optString("tag_name").removePrefix("v")
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i); val name = a.optString("name")
            if (!name.endsWith(".msi", ignoreCase = true)) continue
            val named = Regex("""-(\d+)\.msi$""", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)?.toIntOrNull()
            val newer = if (named != null) named > currentCode else semver(tag) > semver(currentName)
            if (!newer) return@withContext null
            val url = a.getString("browser_download_url")
            val digest = a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()
            val shaUrl = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").equals("$name.sha256", true) }?.optString("browser_download_url")
            metas[url] = Meta(a.optLong("size", 0L), digest, shaUrl)
            return@withContext UpdateInfo(named ?: semver(tag), tag, o.optString("body"), url)
        }
        null
    }

    override suspend fun hotfix(): Hotfix = withContext(Dispatchers.IO) {
        val t = getText(Request.Builder().url("https://raw.githubusercontent.com/$HOTFIX_REPO/main/hotfix.json").build())
        t?.let { runCatching { parseHotfix(JSONObject(it)) }.getOrNull() } ?: Hotfix.NONE
    }

    /**
     * Optional "desktop" node of hotfix.json overrides the top-level keys (banner, min_version_code, relay_url,
     * features); keys it omits fall back to the top-level values. Without the node the top level applies as before.
     */
    private fun parseHotfix(root: JSONObject): Hotfix {
        val d = root.optJSONObject("desktop") ?: return Hotfix.parse(root)
        val m = JSONObject(root.toString())
        m.remove("desktop")
        for (k in d.keys()) {
            val dv = d.get(k)
            val cur = m.opt(k)
            if (dv is JSONObject && cur is JSONObject) { for (k2 in dv.keys()) cur.put(k2, dv.get(k2)) } else m.put(k, dv)
        }
        return Hotfix.parse(m)
    }

    /** Download the MSI (resumable, verified), launch msiexec, then exit the app. */
    override suspend fun install(u: UpdateInfo, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val file = File(dir, "Hermes-${u.versionCode}.msi")
        dir.listFiles()?.filter { it.name != file.name && it.name != file.name + ".part" }?.forEach { it.delete() }
        val meta = metas[u.apkUrl] ?: Meta(0L, null, null)
        val sha = meta.sha256 ?: meta.shaUrl?.let { getText(Request.Builder().url(it).build()) }
            ?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.lowercase()?.takeIf { it.length == 64 }
        if (!verified(file, meta, sha)) {
            for (pass in 0..1) {
                download(u.apkUrl, file, progress)
                if (verified(file, meta, sha)) break
                file.delete(); File(file.path + ".part").delete()
                if (pass == 1) throw java.io.IOException(tr("desk_update_bad_download", "Downloaded installer is invalid; try again"))
            }
        }
        progress(100)
        try { ProcessBuilder("msiexec", "/i", file.absolutePath).start() }
        catch (e: Exception) { throw java.io.IOException(tr("desk_update_launch_failed", "Could not start the installer") + ": " + (e.message ?: "")) }
        runCatching { beforeExit() }
        exitProcess(0)
    }

    private suspend fun download(url: String, dest: File, progress: (Int) -> Unit) {
        val part = File(dest.path + ".part")
        var have = if (part.exists()) part.length() else 0L
        val req = Request.Builder().url(url).header("User-Agent", "HermesDesktop")
            .apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            if (r.code != 206) { have = 0L; part.delete() }
            val len = r.body!!.contentLength()
            val total = if (len > 0) have + len else -1L
            RandomAccessFile(part, "rw").use { raf ->
                raf.seek(have)
                val buf = ByteArray(64 * 1024); var last = -1
                r.body!!.byteStream().use { input ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf); if (n < 0) break
                        raf.write(buf, 0, n); have += n
                        if (total > 0) { val p = (have * 99 / total).toInt(); if (p != last) { last = p; progress(p) } }
                    }
                }
            }
        }
        dest.delete()
        if (!part.renameTo(dest)) throw java.io.IOException("rename failed")
    }

    private fun verified(f: File, m: Meta, sha: String?): Boolean {
        if (!f.exists() || f.length() < 4096) return false
        if (m.size > 0 && f.length() != m.size) return false
        if (sha != null) {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
            if (md.digest().joinToString("") { "%02x".format(it) } != sha) return false
        }
        return true
    }

    override fun downloadedSize(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    override fun deleteFiles() {
        dir.deleteRecursively()
        File(dataDir, "update").deleteRecursively()
    }

    /** Drop downloaded installers for versions that are already installed. */
    private fun cleanup() {
        dir.listFiles()?.filter { f ->
            (Regex("""Hermes-(\d+)\.msi""").find(f.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0) <= currentCode
        }?.forEach { it.delete() }
    }

    companion object {
        const val DESKTOP_REPO = "o12r/HermesDesktop"
        const val HOTFIX_REPO = "o12r/HermesAndroid"
    }
}
