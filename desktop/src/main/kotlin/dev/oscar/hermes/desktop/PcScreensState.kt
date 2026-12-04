package dev.oscar.hermes.desktop

import dev.oscar.hermes.setAgentScreenMode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.oscar.hermes.AgentScreenMode
import dev.oscar.hermes.ApiClient
import dev.oscar.hermes.ApiException
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.PcScreen as PcScreenInfo
import dev.oscar.hermes.Str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Desktop port of the phone's ScreenController (screens part): PC screen list, virtual-display switches and the agent
 * screen mode, all through the relay of [hostId] (the PC page's host; phone: the active host).
 * Endpoints: POST /vdisplay/{status|screen-off|screen-on|dim|undim|screens|shot|off|mode}.
 */
class PcScreensState(val hub: ChatController) {
    var hostId by mutableStateOf("")
    /** null = unknown, "none" = driver not installed, else "ok". */
    var vdMode by mutableStateOf<String?>(null)
    var vdAgent by mutableStateOf(false)
    var vdScreenOff by mutableStateOf(false)
    var vdScreenOffAvailable by mutableStateOf(true)
    var vdAgentMode by mutableStateOf<AgentScreenMode?>(null)
    var vdModeError by mutableStateOf<String?>(null)
    var vdDimmed by mutableStateOf(false)
    var vdBusy by mutableStateOf(false)
    var vdAgents by mutableStateOf<Set<String>>(emptySet())
    var pcScreens by mutableStateOf<List<PcScreenInfo>>(emptyList())
    var screensBusy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)

    private val sid get() = hub.cur.id.orEmpty()

    /** Clears everything of the previous host. */
    fun resetForHost(id: String) { hostId = id; pcScreens = emptyList(); vdAgents = emptySet(); vdMode = null; vdAgent = false; vdScreenOff = false; vdDimmed = false; vdAgentMode = null }

    fun setAgentMode(mode: AgentScreenMode) = hub.scope.launch {
        val hid = hostId
        vdBusy = true; vdModeError = null
        try {
            val r = withContext(Dispatchers.IO) { hub.relayFor(hid).setAgentScreenMode(sid, mode) }
            if (r.ok) { vdAgentMode = r.mode ?: mode; r.warning?.let { message = it } } else vdModeError = r.error ?: "error"
        } catch (e: Exception) { vdModeError = e.message } finally { vdBusy = false }
    }

    fun loadScreens() = hub.scope.launch {
        val hid = hostId
        screensBusy = true
        try {
            val o = withContext(Dispatchers.IO) {
                hub.relayFor(hid).let { c -> c.http.newCall(c.request("/vdisplay/screens", JSONObject())).execute() }.use { r ->
                    if (!r.isSuccessful) throw ApiException("HTTP ${r.code}")
                    JSONObject(r.body!!.string())
                }
            }
            if (hid != hostId) return@launch
            val a = o.optJSONArray("screens") ?: JSONArray()
            fun JSONObject.optS(k: String) = optString(k).ifBlank { null }
            val raw = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { j ->
                PcScreenInfo(j.optString("name"), j.optString("kind"), j.optString("role"), j.optInt("index"), j.optBoolean("on"),
                    j.optInt("w"), j.optInt("h"), j.optInt("hz"), j.optS("session"), j.optS("profile"), j.optS("cwd"))
            }
            pcScreens = raw
            vdAgents = raw.mapNotNull { it.session }.toSet()
            // Name each agent screen after its session, grouped by that session's profile and project.
            val key = hub.relayKeyOf(hid) ?: return@launch
            val named = raw.filter { it.kind == "agent" }.groupBy { it.profile ?: "default" }.flatMap { (prof, list) ->
                val titles = runCatching { ApiClient(hub.relayBaseOf(hid), prof, key).sessions().associate { it.id to it.title } }.getOrDefault(emptyMap())
                val projs = runCatching {
                    val t = hub.conn.gatewayFor(hid, prof).call("projects.tree", JSONObject().put("preview_limit", 0).put("session_limit", 1000))
                    val n = t.optJSONArray("projects") ?: JSONArray()
                    (0 until n.length()).mapNotNull { n.optJSONObject(it) }.flatMap { p ->
                        val label = if (p.optBoolean("isNoProject")) hub.s(Str.home) else p.optString("label")
                        val ids = p.optJSONArray("sessionIds") ?: JSONArray()
                        (0 until ids.length()).map { ids.optString(it) to label }
                    }.toMap()
                }.getOrDefault(emptyMap())
                list.map { it.copy(title = titles[it.session], project = projs[it.session]) }
            }
            if (hid == hostId) pcScreens = raw.filter { it.kind != "agent" } + named
        } catch (e: Exception) { message = e.message } finally { screensBusy = false }
    }

    suspend fun screenShotBytes(name: String): ByteArray = withContext(Dispatchers.IO) {
        hub.relayFor(hostId).let { c -> c.http.newCall(c.request("/vdisplay/shot", JSONObject().put("display", name))).execute() }.use { r ->
            if (!r.isSuccessful) throw ApiException(runCatching { JSONObject(r.body!!.string()).optString("error") }.getOrNull()?.ifBlank { null } ?: "HTTP ${r.code}")
            r.body!!.bytes()
        }
    }

    fun closeAgentScreen(session: String) = hub.scope.launch {
        val hid = hostId
        screensBusy = true
        try {
            withContext(Dispatchers.IO) { hub.relayFor(hid).let { c -> c.http.newCall(c.request("/vdisplay/off", JSONObject().put("session", session))).execute() }.close() }
        } catch (e: Exception) { message = e.message } finally { screensBusy = false }
        if (session == hub.cur.id) vdAgent = false
        loadScreens()
    }

    fun vdisplay(op: String, display: String? = null) = hub.scope.launch {
        val hid = hostId
        vdBusy = true
        try {
            val o = withContext(Dispatchers.IO) {
                hub.relayFor(hid).let { c ->
                    c.http.newCall(c.request("/vdisplay/$op", JSONObject().put("session", sid).apply { display?.let { put("display", it) } })).execute().use { r ->
                        if (r.code == 404) return@withContext null
                        runCatching { JSONObject(r.body!!.string()) }.getOrDefault(JSONObject())
                    }
                }
            }
            if (hid == hostId) {
                vdMode = when {
                    o == null -> null
                    o.has("installed") && !o.optBoolean("installed") -> "none"
                    else -> "ok"
                }
                if (o != null && (op == "dim" || op == "undim")) {
                    if (o.optBoolean("ok")) vdDimmed = op == "dim"
                } else if (o != null) {
                    val m = o.optString("mode")
                    vdAgent = if (o.has("agent")) o.optBoolean("agent") else m == "extend"
                    vdScreenOff = if (o.has("screen_off")) o.optBoolean("screen_off") else m == "second-only"
                    if (o.has("user_screen_available")) vdScreenOffAvailable = o.optBoolean("user_screen_available")
                    if (o.has("agent_mode")) vdAgentMode = AgentScreenMode.fromJson(o.optJSONObject("agent_mode"))
                    o.optJSONObject("agents")?.let { a -> vdAgents = a.keys().asSequence().toSet() }
                }
                o?.optString("error")?.takeIf { it.isNotBlank() }?.let { message = it }
            }
        } catch (e: Exception) { message = e.message } finally { vdBusy = false }
        if (op.startsWith("screen-")) loadScreens()
    }
}
