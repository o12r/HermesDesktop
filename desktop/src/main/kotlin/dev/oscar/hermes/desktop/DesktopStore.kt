package dev.oscar.hermes.desktop

import com.sun.jna.platform.win32.Crypt32Util
import dev.oscar.hermes.Host
import dev.oscar.hermes.SessionRef
import dev.oscar.hermes.Store
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Desktop [Store].
 * Plain settings and caches live in `<dir>/store.json`.
 * Secrets (the host list, which holds the per-device tokens) live in `<dir>/secrets.dpapi`, encrypted with
 * Windows DPAPI for the current Windows user (Crypt32 CryptProtectData, via JNA). Nothing secret is written in clear.
 */
class DesktopStore(dir: File) : Store {
    private val plainFile = File(dir, "store.json")
    private val secretFile = File(dir, "secrets.dpapi")
    private val plain = LinkedHashMap<String, String>()
    private val secret = LinkedHashMap<String, String>()
    /** Not persisted: the address of a host that answered last. */
    private val transient = HashMap<String, String>()

    init {
        if (plainFile.isFile) plain.putAll(parseMap(plainFile.readText(Charsets.UTF_8)))
        if (secretFile.isFile) {
            try {
                val json = String(Crypt32Util.cryptUnprotectData(secretFile.readBytes()), Charsets.UTF_8)
                secret.putAll(parseMap(json))
            } catch (e: Exception) {
                // Written by another Windows user or damaged: keep the file for inspection and start clean.
                secretFile.renameTo(File(secretFile.path + ".bad"))
            }
        }
    }

    // ---- raw storage ----
    private fun isSecret(k: String) = k in SECRET_KEYS
    private fun rd(k: String): String? = if (isSecret(k)) secret[k] else plain[k]
    private fun wr(k: String, v: String?) {
        val m = if (isSecret(k)) secret else plain
        if (v == null) m.remove(k) else m[k] = v
        save()
    }
    private fun arr(k: String): JSONArray = try { JSONArray(rd(k) ?: "[]") } catch (e: Exception) { JSONArray() }
    private fun obj(k: String): JSONObject = try { JSONObject(rd(k) ?: "{}") } catch (e: Exception) { JSONObject() }

    private fun save() {
        writeAtomic(plainFile, JSONObject(plain).toString(2).toByteArray(Charsets.UTF_8))
        writeAtomic(secretFile, Crypt32Util.cryptProtectData(JSONObject(secret).toString().toByteArray(Charsets.UTF_8)))
    }

    private fun writeAtomic(f: File, bytes: ByteArray) {
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeBytes(bytes)
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun parseMap(s: String): Map<String, String> = try {
        val o = JSONObject(s)
        o.keySet().associateWith { o.getString(it) }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun gList(k: String): List<String> {
        val a = arr(k)
        return List(a.length()) { a.optString(it) }
    }

    private fun wList(k: String, v: List<String>) = wr(k, JSONArray(v).toString())

    private fun gPairs(k: String): List<Pair<String, String>> {
        val a = arr(k)
        return List(a.length()) { i ->
            val p = a.optJSONArray(i)
            Pair(p?.optString(0).orEmpty(), p?.optString(1).orEmpty())
        }
    }

    private fun wPairs(k: String, v: List<Pair<String, String>>) =
        wr(k, JSONArray(v.map { JSONArray(listOf(it.first, it.second)) }).toString())

    /** Stable id of this installation, created on first use. */
    fun deviceId(): String = rd("deviceId") ?: UUID.randomUUID().toString().also { wr("deviceId", it) }

    // ---- Store: connection ----
    override var allowLan: Boolean
        get() = rd("allowLan")?.toBoolean() ?: false
        set(v) = wr("allowLan", v.toString())
    override val paired: Boolean
        get() = Host.listFromJson(hostsJson)?.any { it.apiKey.isNotBlank() } == true

    // ---- Store: appearance and behaviour ----
    override var clock: String
        get() = rd("clock") ?: "auto"
        set(v) = wr("clock", v)
    override var theme: String
        get() = rd("theme") ?: "system"
        set(v) = wr("theme", v)
    override var powerMode: String
        get() = rd("powerMode") ?: "auto"
        set(v) = wr("powerMode", v)
    override var fontScale: Float
        get() = rd("fontScale")?.toFloatOrNull() ?: 1f
        set(v) = wr("fontScale", v.toString())
    /** Appearance: UI font family name; empty = default. */
    var appFont: String
        get() = rd("app_font") ?: ""
        set(v) = wr("app_font", v)
    /** Appearance: custom accent colour "#RRGGBB"; empty = follow the Windows accent colour. */
    var accent: String
        get() = rd("accent_color") ?: ""
        set(v) = wr("accent_color", v)
    /** Max split panes (1..3), Appearance setting. */
    var paneCount: Int
        get() = (rd("paneCount")?.toIntOrNull() ?: 1).coerceIn(1, 3)
        set(v) = wr("paneCount", v.coerceIn(1, 3).toString())
    /** Appearance: one global tab row (true) or one per pane (false). */
    var showRecent: Boolean
        get() = rd("showRecent") == "true"
        set(v) = wr("showRecent", v.toString())
    var recentCount: Int
        get() = rd("recentCount")?.toIntOrNull() ?: 10
        set(v) = wr("recentCount", v.toString())
    var globalTabs: Boolean
        get() = rd("globalTabs") == "true"
        set(v) = wr("globalTabs", v.toString())
    /** Split view layout: "open|page0|page1|page2|w0,w1,w2". */
    override fun openTabsRaw(): String? = rd("openTabs")
    override fun expandLevel(): Int = rd("expandLevel")?.toIntOrNull() ?: 1
    override fun setExpandLevel(v: Int) = wr("expandLevel", v.toString())
    override fun setOpenTabsRaw(v: String) = wr("openTabs", v)
    var uiLayout: String
        get() = rd("uiLayout").orEmpty()
        set(v) = wr("uiLayout", v)
    override var lang: String
        get() = rd("lang") ?: "en"
        set(v) = wr("lang", v)
    override var lastUpdateCheck: Long
        get() = rd("lastUpdateCheck")?.toLongOrNull() ?: 0L
        set(v) = wr("lastUpdateCheck", v.toString())

    // ---- Store: media and inbox bookkeeping ----
    override fun mediaDone(key: String): Boolean = rd("media:$key") != null
    override fun markMedia(key: String) = wr("media:$key", "1")
    override fun unmarkMedia(key: String) = wr("media:$key", null)
    override fun inboxSeen(hostId: String, key: String): Boolean = rd("inbox:$hostId:$key") != null
    override fun markInboxSeen(hostId: String, key: String) = wr("inbox:$hostId:$key", "1")

    // ---- Store: reply statistics (per session, text -> per-chunk timings) ----
    override fun replyStat(sid: String, text: String): List<Float?>? {
        val a = replyStatsJson(sid).optJSONArray(text) ?: return null
        return List(a.length()) { i -> if (a.isNull(i)) null else a.optDouble(i).toFloat() }
    }
    override fun setReplyStat(sid: String, text: String, v: List<Float?>) {
        val o = replyStatsJson(sid)
        o.put(text, JSONArray(v.map { it?.toDouble() ?: JSONObject.NULL }))
        wr("rs:$sid", o.toString())
    }
    override fun replyStatsJson(sid: String): JSONObject = obj("rs:$sid")
    override fun mergeReplyStats(sid: String, other: JSONObject) {
        val o = replyStatsJson(sid)
        for (k in other.keySet()) o.put(k, other.get(k))
        wr("rs:$sid", o.toString())
    }

    // ---- Store: models and effort ----
    override fun modelFor(hostId: String): String = rd("model:$hostId").orEmpty()
    override fun setModelFor(hostId: String, v: String) = wr("model:$hostId", v)
    override fun effortFor(hostId: String): String = rd("effort:$hostId").orEmpty()
    // admin/settings: push (ntfy), reply notifications, default effort, feature switches
    override var pushEnabled: Boolean
        get() = rd("pushEnabled") == "1"
        set(v) = wr("pushEnabled", if (v) "1" else "0")
    override var pushUrl: String
        get() = rd("pushUrl")?.ifBlank { null } ?: "https://ntfy.sh"
        set(v) = wr("pushUrl", v)
    override var pushTopic: String
        get() = rd("pushTopic").orEmpty()
        set(v) = wr("pushTopic", v)
    override fun pushKindOn(kind: String): Boolean = rd("pushKind.$kind") != "0"
    override fun setPushKindOn(kind: String, on: Boolean) = wr("pushKind.$kind", if (on) "1" else "0")
    override fun featureEnabled(id: String): Boolean = rd("feature.$id") != "0"
    override fun setFeatureEnabled(id: String, on: Boolean) = wr("feature.$id", if (on) "1" else "0")
    override fun replyNotifyOn(): Boolean = rd("replyNotify") != "0"
    override fun setReplyNotifyOn(on: Boolean) = wr("replyNotify", if (on) "1" else "0")
    override fun defaultEffort(): String = rd("defaultEffort").orEmpty()
    override fun setDefaultEffort(v: String) = wr("defaultEffort", v)
    override fun setEffortFor(hostId: String, v: String) = wr("effort:$hostId", v)
    override fun historyTurns(): Int = rd("historyTurns")?.toIntOrNull() ?: 5
    override fun setHistoryTurns(v: Int) = wr("historyTurns", v.toString())
    override fun sessionModel(id: String): String? = rd("sm:$id")
    override fun setSessionModel(id: String, v: String) = wr("sm:$id", v)
    override fun sessionEffort(id: String): String? = rd("se:$id")
    override fun setSessionEffort(id: String, v: String) = wr("se:$id", v)

    // ---- Store: files saved from a session ----
    override fun sessionFiles(id: String): List<Triple<String, String, Long>> {
        val a = arr("files:$id")
        return List(a.length()) { i ->
            val e = a.optJSONArray(i)
            Triple(e?.optString(0).orEmpty(), e?.optString(1).orEmpty(), e?.optLong(2) ?: 0L)
        }
    }
    override fun upsertSessionFile(id: String, name: String, uri: String, at: Long) {
        val kept = sessionFiles(id).filter { it.second != uri }
        val out = JSONArray(kept.map { JSONArray(listOf(it.first, it.second, it.third)) } +
            listOf(JSONArray(listOf(name, uri, at))))
        wr("files:$id", out.toString())
    }

    // ---- Store: multi-host ----
    override var hostsJson: String
        get() = secret["hostsJson"] ?: "[]"
        set(v) {
            // Invalid JSON is ignored, as the interface requires.
            if (Host.listFromJson(v) != null) wr("hostsJson", v)
        }
    override var activeHostId: String?
        get() = rd("activeHostId")
        set(v) = wr("activeHostId", v)
    override fun snap(hostId: String, profile: String): String? = rd("snapH:$hostId:$profile")
    override fun setSnap(hostId: String, profile: String, json: String) = wr("snapH:$hostId:$profile", json)
    override fun ctxCache(hostId: String, profile: String): String? = rd("ctxH:$hostId:$profile")
    override fun setCtxCache(hostId: String, profile: String, json: String) = wr("ctxH:$hostId:$profile", json)
    override fun profileOrder(hostId: String): List<String> = gList("po:$hostId")
    override fun setProfileOrder(hostId: String, v: List<String>) = wList("po:$hostId", v)
    override fun profileCache(hostId: String): List<Pair<String, String>> = gPairs("pc:$hostId")
    override fun setProfileCache(hostId: String, v: List<Pair<String, String>>) = wPairs("pc:$hostId", v)
    override fun pinnedSessions(): List<SessionRef> {
        val a = arr("pinnedSessions")
        return List(a.length()) { i ->
            val o = a.getJSONObject(i)
            SessionRef(o.optString("hostId"), o.optString("profile"), o.optString("id"))
        }
    }
    override fun setPinnedSessions(v: List<SessionRef>) {
        val a = JSONArray(v.map { JSONObject().put("hostId", it.hostId).put("profile", it.profile).put("id", it.id) })
        wr("pinnedSessions", a.toString())
    }
    override fun pinnedTop(): List<String> = gList("pinnedTop")
    override fun setPinnedTop(ids: List<String>) = wList("pinnedTop", ids.distinct())
    override fun activeAddress(hostId: String): String? = transient[hostId]
    override fun setActiveAddress(hostId: String, url: String?) {
        if (url == null) transient.remove(hostId) else transient[hostId] = url
    }
    override fun forgetHost(hostId: String) {
        plain.keys.removeAll { k -> k.endsWith(":$hostId") || k.contains(":$hostId:") }
        transient.remove(hostId)
        setPinnedSessions(pinnedSessions().filter { it.hostId != hostId })
        save()
    }

    companion object {
        /** Keys stored in the DPAPI-encrypted file. */
        private val SECRET_KEYS = setOf("hostsJson")
    }
}
