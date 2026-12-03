package dev.oscar.hermes.desktop

import dev.oscar.hermes.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Desktop port of the phone's NtfySubscriber: streams <push url>/<topic>/json and shows each relay message as a
 * Windows tray balloon (DesktopTray.notify) while the window is hidden. Settings come from the Store (pushEnabled,
 * pushUrl, pushTopic, pushKindOn) and are re-read before each connection and per stream line.
 */
class NtfyDesktop(private val store: Store, private val ui: DesktopUi, private val scope: CoroutineScope) {
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()
    private var job: Job? = null
    @Volatile private var call: okhttp3.Call? = null
    private var lastId: String? = null
    private var lastKey = ""

    private data class Cfg(val on: Boolean, val base: String, val topic: String, val kinds: Map<String, Boolean>) {
        val ready get() = on && base.isNotBlank() && topic.isNotBlank()
    }
    private fun cfg() = Cfg(store.pushEnabled, store.pushUrl.trim().trimEnd('/'), store.pushTopic.trim().trim('/'),
        Store.PUSH_KINDS.associateWith { store.pushKindOn(it) })

    fun start() { synchronized(this) { if (job?.isActive != true) job = scope.launch(Dispatchers.IO) { loop() } } }
    fun stop() { synchronized(this) { job?.cancel(); job = null }; call?.cancel() }

    private suspend fun loop() {
        var attempt = 0
        while (true) {
            val c = cfg()
            if (!c.ready) { delay(15_000); attempt = 0; continue }
            try { connect(c) { attempt = 0 }; continue }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { /* dropped: back off */ }
            val base = (2_000L shl attempt.coerceIn(0, 5)).coerceAtMost(60_000L)
            delay((base * (0.8 + 0.4 * Random.nextDouble())).toLong().coerceIn(2_000L, 60_000L))
            attempt++
        }
    }

    private suspend fun connect(c: Cfg, onOpen: () -> Unit) {
        val key = c.base + "|" + c.topic
        if (key != lastKey) { lastKey = key; lastId = null }
        val url = c.base + "/" + c.topic + "/json" + (lastId?.let { "?since=$it" } ?: "")
        val ca = http.newCall(Request.Builder().url(url).header("Accept", "application/x-ndjson").build())
        call = ca
        val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { ca.cancel() }
        try {
            ca.execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP " + resp.code)
                val src = resp.body?.source() ?: throw IOException("empty body")
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = src.readUtf8Line() ?: throw IOException("stream closed")
                    if (cfg() != c) return
                    val o = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    when (o.optString("event")) {
                        "open" -> onOpen()
                        "message" -> {
                            val id = o.optString("id").ifBlank { null } ?: continue
                            lastId = id
                            val tags = o.optJSONArray("tags")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
                            deliver(tags.firstOrNull { it != "hermes" }.orEmpty(), o.optString("title"), o.optString("message"), c)
                        }
                    }
                }
            }
        } finally { handle?.dispose(); call = null }
    }

    private fun deliver(kind: String, title: String, message: String, c: Cfg) {
        if (c.kinds[kind] == false) return
        if (ui.windowVisible) return      // window on screen: the chat shows it itself
        DesktopTray.notify(title.ifBlank { "Hermes" }, message.take(300))
    }
}
