package dev.oscar.hermes.desktop

import dev.oscar.hermes.ApiException
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Inbox
import dev.oscar.hermes.PcRestart
import dev.oscar.hermes.Store
import dev.oscar.hermes.Str
import dev.oscar.hermes.optDoubleOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest

// Desktop port of the phone's feature-pcstats (PcPower / PcStatsFeature) and of the outbox download.
// Endpoints (relay of one host): GET /pc/stats, GET /pc/power/history, POST /pc/restart/{t}, POST /pc/power/{t|abort},
// GET /outbox/<name> (inbox file). Every call takes the host id explicitly: no "current host" is assumed.

/** One readable part of the PC power estimate, e.g. "CPU package". */
data class PcPowerPart(val name: String, val watts: Double, val source: String)

/** Whole-PC power estimate from GET /pc/stats "power". [watts] is the sum of the readable parts; [missing] lists unreadable sources. */
data class PcPowerInfo(val available: Boolean, val watts: Double?, val parts: List<PcPowerPart>, val missing: List<String>) {
    companion object {
        fun fromJson(j: JSONObject?): PcPowerInfo? {
            if (j == null) return null
            val parts = j.optJSONArray("parts")?.let { a ->
                List(a.length()) { i -> a.getJSONObject(i).let { p -> PcPowerPart(p.optString("name"), p.optDouble("watts", 0.0), p.optString("source")) } }
            } ?: emptyList()
            val missing = j.optJSONArray("sources_missing")?.let { a -> List(a.length()) { i -> a.optString(i) } } ?: emptyList()
            val total: Double? = if (j.isNull("watts_total_estimate")) null else j.optDouble("watts_total_estimate", Double.NaN).takeIf { !it.isNaN() }
            return PcPowerInfo(j.optBoolean("available", false) && total != null, total, parts, missing)
        }
    }
}

data class PcPowerPoint(val t: Long, val watts: Double)

/** One /pc/stats sample (percentages). */
data class PcStatSample(val cpu: Double?, val mem: Double?, val gpu: Double?, val ts: Long,
                        val gpus: List<Pair<String, Double>> = emptyList(), val power: PcPowerInfo? = null)

internal suspend fun pcFetchStats(hub: ChatController, hostId: String): PcStatSample? = withContext(Dispatchers.IO) {
    val key = hub.relayKeyOf(hostId) ?: return@withContext null
    runCatching {
        hub.relayFor(hostId).http.newCall(okhttp3.Request.Builder().url(hub.relayBaseOf(hostId).trimEnd('/') + "/pc/stats")
            .header("Authorization", "Bearer $key").build()).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val j = JSONObject(r.body!!.string())
            PcStatSample(j.optDoubleOrNull("cpu"), j.optDoubleOrNull("mem"), j.optDoubleOrNull("gpu"), j.optLong("ts", 0),
                j.optJSONArray("gpus")?.let { a -> List(a.length()) { a.getJSONObject(it).let { g -> g.optString("name") to g.optDouble("util", 0.0) } } } ?: emptyList(),
                PcPowerInfo.fromJson(j.optJSONObject("power")))
        }
    }.getOrNull()
}

internal suspend fun pcFetchPowerHistory(hub: ChatController, hostId: String): List<PcPowerPoint>? = withContext(Dispatchers.IO) {
    val key = hub.relayKeyOf(hostId) ?: return@withContext null
    runCatching {
        hub.relayFor(hostId).http.newCall(okhttp3.Request.Builder().url(hub.relayBaseOf(hostId).trimEnd('/') + "/pc/power/history")
            .header("Authorization", "Bearer $key").build()).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val a = JSONArray(r.body!!.string())
            List(a.length()) { i -> a.getJSONObject(i).let { PcPowerPoint(it.optLong("t", 0L), it.optDouble("watts", 0.0)) } }
        }
    }.getOrNull()
}

/** Restart gateway / relay / tray. Ok when accepted and, for relay/tray, /health answers again within 60 s. */
internal suspend fun pcRestart(hub: ChatController, t: PcRestart.Target, hostId: String): PcRestart.Outcome = withContext(Dispatchers.IO) {
    val key = hub.relayKeyOf(hostId) ?: return@withContext PcRestart.Outcome(false, hub.s(Str.err_set_key))
    val base = hub.relayBaseOf(hostId)
    val http = hub.relayFor(hostId).http
    val r = PcRestart.requestResult(http, base, key, t)
    if (!r.ok) return@withContext r
    if (t == PcRestart.Target.GATEWAY) PcRestart.Outcome(true)
    else if (PcRestart.waitHealthy(http, base, afterMs = 3000)) PcRestart.Outcome(true)
    else PcRestart.Outcome(false, hub.s(Str.rst_health_timeout))
}

internal suspend fun pcPower(hub: ChatController, t: PcRestart.PowerTarget, hostId: String): PcRestart.Outcome = withContext(Dispatchers.IO) {
    val key = hub.relayKeyOf(hostId) ?: return@withContext PcRestart.Outcome(false, hub.s(Str.err_set_key))
    PcRestart.powerResult(hub.relayFor(hostId).http, hub.relayBaseOf(hostId), key, t)
}

internal suspend fun pcPowerAbort(hub: ChatController, hostId: String): PcRestart.Outcome = withContext(Dispatchers.IO) {
    val key = hub.relayKeyOf(hostId) ?: return@withContext PcRestart.Outcome(false, hub.s(Str.err_set_key))
    PcRestart.powerAbortResult(hub.relayFor(hostId).http, hub.relayBaseOf(hostId), key)
}

/**
 * Downloads outbox file [name] of [hostId] into the cache (inbox/<hash of key>/<name>) and returns its file: uri.
 * Used by DesktopPlatform.fetchInbox. Cancelling the coroutine aborts the HTTP call and drops the partial copy.
 */
internal suspend fun pcFetchInbox(store: Store, cacheDir: File, name: String, key: String, hostId: String, progress: (Int) -> Unit): String {
    val enc = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
    val hash = MessageDigest.getInstance("SHA-1").digest((hostId + "|" + key).toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
    val dir = File(cacheDir, "inbox/$hash").apply { mkdirs() }
    val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "file" }
    val dest = File(dir, safe)
    if (dest.isFile) { progress(100); return dest.toURI().toString() }
    val req = Inbox.req(store, "/outbox/$enc", hostId) ?: throw ApiException("PC relay not reachable")
    val part = File(dir, "$safe.part")
    val call = Inbox.http.newBuilder().readTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build().newCall(req)
    try {
        coroutineScope {
            // Blocking reads do not see coroutine cancellation: this watcher cancels the call instead.
            val watcher = launch(Dispatchers.IO) { try { awaitCancellation() } finally { call.cancel() } }
            try {
                withContext(Dispatchers.IO) {
                    call.execute().use { r ->
                        if (!r.isSuccessful) throw ApiException("Download failed (HTTP ${r.code})")
                        val body = r.body!!
                        val len = body.contentLength()
                        part.outputStream().use { out ->
                            val src = body.byteStream(); val buf = ByteArray(64 * 1024); var got = 0L; var last = -1
                            while (true) {
                                val n = src.read(buf); if (n < 0) break
                                out.write(buf, 0, n); got += n
                                if (len > 0) { val p = (got * 100 / len).toInt(); if (p != last) { last = p; progress(p) } }
                            }
                        }
                    }
                }
            } finally { watcher.cancel() }
        }
        if (!part.renameTo(dest)) { part.copyTo(dest, overwrite = true); part.delete() }
    } catch (e: Throwable) {
        part.delete(); throw e
    }
    return dest.toURI().toString()
}
