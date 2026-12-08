package dev.oscar.hermes.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

// ---- Desktop port of the phone's read-only admin sections: memory, tools, usage, env, mcp, logs, cron. ----
// Data comes from GET /dash/<path> on the host's relay (same call and paths as the phone's AdminApi / dashPath).

/** One fetch result: [body] on success, else [error] (+ HTTP [code], 503 = dashboard still starting). */
private class AsRes(val body: String?, val error: String, val code: Int)

private fun asPath(section: String, logFile: String): String = when (section) {
    "tools" -> "tools/toolsets"
    "usage" -> "analytics/usage"
    "cron" -> "cron/jobs"
    "mcp" -> "mcp/servers"
    "logs" -> "logs?file=" + logFile
    else -> section
}

private fun asQuery(path: String, prof: String): String {
    if (prof.isBlank() || prof == "default") return ""
    return (if (path.contains('?')) "&" else "?") + "profile=" + URLEncoder.encode(prof, "UTF-8")
}

private fun asErr(code: Int, body: String): String =
    runCatching { JSONObject(body).optString("error") }.getOrDefault("").ifBlank { if (code == 503) "dashboard still starting on the PC" else "HTTP $code" }

private suspend fun asGet(hub: ChatController, host: String, prof: String, path: String): AsRes =
    withContext(Dispatchers.IO) {
        val key = hub.relayKeyOf(host) ?: return@withContext AsRes(null, hub.s("err_set_key"), 0)
        runCatching {
            val req = Request.Builder().url(hub.relayBaseOf(host).trimEnd('/') + "/dash/" + path + asQuery(path, prof))
                .header("Authorization", "Bearer $key").build()
            hub.relayFor(host).http.newCall(req).execute().use { r ->
                val t = r.body?.string().orEmpty()
                if (r.isSuccessful) AsRes(t, "", r.code) else AsRes(null, asErr(r.code, t), r.code)
            }
        }.getOrElse { AsRes(null, it.message ?: it.javaClass.simpleName, 0) }
    }

@Composable
internal fun AdminDashSection(hub: ChatController, section: String, hostId: String, profile: String, modifier: Modifier = Modifier) {
    var logFile by remember { mutableStateOf("agent") }
    var reload by remember { mutableStateOf(0) }
    var res by remember { mutableStateOf<AsRes?>(null) }
    val path = asPath(section, logFile)
    LaunchedEffect(section, logFile, hostId, profile, reload) {
        res = null
        res = asGet(hub, hostId, profile, path)
    }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (section == "logs") {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(Triple("agent", "admin_log_agent", "Agent"), Triple("errors", "admin_log_errors", "Errors"),
                        Triple("gateway", "admin_log_gateway", "Gateway")).forEach { (id, k, en) ->
                        FilterChip(selected = logFile == id, onClick = { logFile = id }, label = { Text(hub.tr(k, en)) })
                    }
                }
            } else Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { reload++ }) { Text(hub.tr("desk_adm_refresh", "Refresh")) }
        }
        val r = res
        val body = r?.body?.trimStart().orEmpty()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                r == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator()
                        Text(hub.tr("admin_loading", "Loading…"), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                r.body == null -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (r.code == 503) hub.tr("admin_starting", "The dashboard is still starting on the PC — retry in a moment.")
                        else hub.tr("admin_error", "Could not load: %1\$s", r.error.ifBlank { "HTTP ${r.code}" }),
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 12.dp))
                    Button(onClick = { reload++ }) { Text(hub.tr("admin_retry", "Retry")) }
                }
                body.isEmpty() || (body[0] != '{' && body[0] != '[') -> AsEmpty(hub)
                else -> {
                    val parsed: Any? = runCatching { if (body[0] == '[') JSONArray(body) else JSONObject(body) }.getOrNull()
                    val o = (parsed as? JSONObject) ?: JSONObject()
                    // Tools may arrive as a bare array or wrapped; accept both.
                    val a = (parsed as? JSONArray) ?: o.optJSONArray("toolsets") ?: o.optJSONArray("items") ?: JSONArray()
                    if (parsed == null) AsEmpty(hub) else when (section) {
                        "memory" -> AsMemory(hub, o)
                        "tools" -> AsTools(hub, a)
                        "cron" -> AsCron(hub, o)
                        "env" -> AsEnv(hub, o)
                        "mcp" -> AsMcp(hub, o)
                        "logs" -> AsLogs(hub, o)
                        else -> AsUsage(hub, o)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- helpers

@Composable
private fun AsEmpty(hub: ChatController) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Text(hub.tr("admin_empty", "Nothing to show"), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun AsFlag(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.16f), contentColor = color, shape = RoundedCornerShape(6.dp), modifier = Modifier.padding(start = 6.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
private fun AsTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
}

@Composable
private fun AsMuted(text: String, maxLines: Int = 3) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun AsSmall(text: String, mono: Boolean = false) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontFamily = if (mono) FontFamily.Monospace else null)
}

@Composable
private fun AsOnOff(hub: ChatController, on: Boolean) =
    AsFlag(if (on) hub.tr("admin_enabled", "on") else hub.tr("admin_disabled", "off"),
        if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)

@Composable
private fun AsStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
    }
}

private fun asTxt(o: JSONObject, k: String): String = if (o.isNull(k)) "" else o.optString(k)

private fun asObjs(o: JSONObject, k: String): List<JSONObject> = asObjs(o.optJSONArray(k))

private fun asObjs(a: JSONArray?): List<JSONObject> =
    if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }

private fun asStrs(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }

private fun asProfTag(o: JSONObject): String = asTxt(o, "profile").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()

private fun asNum(n: Long): String = when {
    n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
    n >= 1_000 -> String.format(Locale.US, "%.1fk", n / 1_000.0)
    else -> n.toString()
}

private fun asCost(d: Double): String = "$" + String.format(Locale.US, "%.3f", d)

private val asPad = PaddingValues(12.dp)

// ---------------------------------------------------------------- memory

@Composable
private fun AsMemory(hub: ChatController, o: JSONObject) {
    val providers = remember(o) { asObjs(o, "providers") }
    val files = remember(o) { o.optJSONObject("builtin_files") ?: JSONObject() }
    val active = o.optString("active")
    LazyColumn(Modifier.fillMaxSize(), contentPadding = asPad, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { AsTitle(hub.tr("admin_providers", "Providers")) }
        item {
            AsMuted(if (active.isBlank()) hub.tr("admin_none_active", "No active memory provider")
            else hub.tr("admin_active_provider", "Active: %1\$s", active), 2)
        }
        items(providers) { p ->
            val available = p.optBoolean("available")
            val configured = p.optBoolean("configured")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.optString("name") + asProfTag(p), style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        AsFlag(if (available) hub.tr("admin_available", "available") else hub.tr("admin_unavailable", "unavailable"),
                            if (available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        AsFlag(if (configured) hub.tr("admin_configured", "configured") else hub.tr("admin_unavailable", "unavailable"),
                            if (configured) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline)
                    }
                    val d = p.optString("description")
                    if (d.isNotBlank()) AsMuted(d)
                    val st = p.optString("status")
                    if (st.isNotBlank()) AsSmall(hub.tr("admin_provider_status", "Status: %1\$s", st))
                }
            }
        }
        item { AsTitle(hub.tr("admin_builtin_files", "Built-in files")) }
        val names = files.keys().asSequence().toList()
        if (names.isEmpty()) item { AsMuted(hub.tr("admin_empty", "Nothing to show"), 1) }
        items(names) { k ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(k, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(hub.tr("admin_chars", "%1\$d chars", files.optLong(k, 0L)),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- tools (read-only; the phone's toggle dialog is per-profile writes handled elsewhere)

@Composable
private fun AsTools(hub: ChatController, a: JSONArray) {
    val list = remember(a) { asObjs(a) }
    if (list.isEmpty()) { AsEmpty(hub); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = asPad, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(list) { o ->
            val enabled = o.optBoolean("enabled")
            val available = o.optBoolean("available")
            val configured = o.optBoolean("configured")
            val tools = asStrs(o.optJSONArray("tools"))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(o.optString("label").ifBlank { o.optString("name") }, style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        AsOnOff(hub, enabled)
                        AsFlag(if (available) hub.tr("admin_available", "available") else hub.tr("admin_unavailable", "unavailable"),
                            if (available) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error)
                        AsFlag(if (configured) hub.tr("admin_configured", "configured") else hub.tr("admin_unavailable", "unavailable"),
                            if (configured) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(o.optString("name") + " · " + o.optString("platform_label", o.optString("platform")) + asProfTag(o),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f))
                        AsSmall(hub.tr("admin_tools_n", "%1\$d tools", tools.size))
                    }
                    val d = o.optString("description")
                    if (d.isNotBlank()) AsMuted(d, 2)
                    if (tools.isNotEmpty()) Text(tools.joinToString(", "), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- usage

@Composable
private fun AsUsage(hub: ChatController, o: JSONObject) {
    val totals = remember(o) { o.optJSONObject("totals") ?: JSONObject() }
    val daily = remember(o) { asObjs(o, "daily") }
    val byModel = remember(o) { asObjs(o, "by_model") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AsMuted(hub.tr("admin_period", "Last %1\$d days", o.optInt("period_days", 30)), 1)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AsTitle(hub.tr("admin_totals", "Totals"))
                Row(Modifier.fillMaxWidth()) {
                    AsStat(hub.tr("admin_in", "Input"), asNum(totals.optLong("total_input")), Modifier.weight(1f))
                    AsStat(hub.tr("admin_out", "Output"), asNum(totals.optLong("total_output")), Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
                    AsStat(hub.tr("admin_cache", "Cache read"), asNum(totals.optLong("total_cache_read")), Modifier.weight(1f))
                    AsStat(hub.tr("admin_cost", "Est. cost (reference only)"), asCost(totals.optDouble("total_estimated_cost", 0.0)), Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
                    AsStat(hub.tr("admin_sessions_count", "Sessions"), totals.optLong("total_sessions").toString(), Modifier.weight(1f))
                    AsStat(hub.tr("admin_api_calls", "API calls"), totals.optLong("total_api_calls").toString(), Modifier.weight(1f))
                }
            }
        }
        AsDaily(hub, daily)
        AsTitle(hub.tr("admin_by_model", "By model"))
        byModel.forEach { m ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.optString("model"), style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(asCost(m.optDouble("estimated_cost", 0.0)), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    AsMuted(hub.tr("admin_in_out", "In %1\$s · out %2\$s", asNum(m.optLong("input_tokens")), asNum(m.optLong("output_tokens"))), 1)
                    AsMuted(hub.tr("admin_usage_meta", "%1\$s sessions · %2\$s calls", m.optLong("sessions").toString(), m.optLong("api_calls").toString()), 1)
                }
            }
        }
        if (byModel.isEmpty()) AsMuted(hub.tr("admin_empty", "Nothing to show"), 1)
    }
}

/** Stacked bar chart of the daily input/output tokens. */
@Composable
private fun AsDaily(hub: ChatController, days: List<JSONObject>) {
    if (days.isEmpty()) return
    val maxV = days.maxOf { it.optLong("input_tokens") + it.optLong("output_tokens") }.coerceAtLeast(1L)
    val inColor = MaterialTheme.colorScheme.secondary
    val outColor = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AsTitle(hub.tr("admin_daily", "Daily tokens"))
            Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                val slot = size.width / days.size
                val w = (slot * 0.62f).coerceAtLeast(1.5f)
                listOf(0f, 0.5f, 1f).forEach { fr ->
                    val y = (size.height - 1f) * fr
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                days.forEachIndexed { i, d ->
                    val hOut = size.height * (d.optLong("output_tokens").toFloat() / maxV)
                    val hIn = size.height * (d.optLong("input_tokens").toFloat() / maxV)
                    val x = i * slot + (slot - w) / 2f
                    if (hOut > 0f) drawRect(outColor, Offset(x, size.height - hOut), Size(w, hOut))
                    if (hIn > 0f) drawRect(inColor, Offset(x, size.height - hOut - hIn), Size(w, hIn))
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Text(days.first().optString("day"), style = MaterialTheme.typography.labelSmall, color = label)
                Spacer(Modifier.weight(1f))
                Text(days.last().optString("day"), style = MaterialTheme.typography.labelSmall, color = label)
            }
        }
    }
}

// ---------------------------------------------------------------- cron (read-only, like the phone)

@Composable
private fun AsCron(hub: ChatController, o: JSONObject) {
    val list = remember(o) { asObjs(o, "jobs") }
    if (list.isEmpty()) { AsEmpty(hub); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = asPad, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(list) { j ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(asTxt(j, "name").ifBlank { asTxt(j, "id") }, style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        AsOnOff(hub, j.optBoolean("enabled"))
                    }
                    asTxt(j, "schedule_display").takeIf { it.isNotBlank() }?.let { AsMuted(hub.tr("admin_schedule", "Schedule: %1\$s", it), 1) }
                    asTxt(j, "next_run_at").takeIf { it.isNotBlank() }?.let { AsMuted(hub.tr("admin_next_run", "Next: %1\$s", it), 1) }
                    asTxt(j, "last_run_at").takeIf { it.isNotBlank() }?.let { AsMuted(hub.tr("admin_last_run", "Last: %1\$s", it), 1) }
                    val meta = buildList {
                        asTxt(j, "last_status").takeIf { it.isNotBlank() }?.let { add(hub.tr("admin_last_status", "Last status: %1\$s", it)) }
                        asTxt(j, "profile").takeIf { it.isNotBlank() }?.let { add(it) }
                    }.joinToString(" · ")
                    if (meta.isNotBlank()) AsSmall(meta)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- env (names and is-set only)

@Composable
private fun AsEnv(hub: ChatController, o: JSONObject) {
    val list = remember(o) { asObjs(o, "vars").sortedWith(compareByDescending<JSONObject> { it.optBoolean("is_set") }.thenBy { asTxt(it, "name") }) }
    if (list.isEmpty()) { AsEmpty(hub); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = asPad, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { AsMuted(hub.tr("admin_env_hidden", "Values are never shown here, only names and whether each is set."), 2) }
        items(list) { v ->
            val set = v.optBoolean("is_set")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(asTxt(v, "name"), style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        AsFlag(if (set) hub.tr("admin_env_set", "set") else hub.tr("admin_env_unset", "not set"),
                            if (set) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    }
                    val label = asTxt(v, "provider_label").ifBlank { asTxt(v, "category") }
                        .let { l -> listOf(l, asTxt(v, "profile")).filter { it.isNotBlank() }.joinToString(" · ") }
                    if (label.isNotBlank()) AsSmall(label)
                    val d = asTxt(v, "description")
                    if (d.isNotBlank()) AsMuted(d, 2)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- MCP servers

@Composable
private fun AsMcp(hub: ChatController, o: JSONObject) {
    val list = remember(o) { asObjs(o, "servers") }
    if (list.isEmpty()) { AsEmpty(hub); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = asPad, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(list) { s ->
            val tools = s.optJSONArray("tools")?.let { asStrs(it) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(asTxt(s, "name"), style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        AsOnOff(hub, s.optBoolean("enabled"))
                    }
                    val meta = buildList {
                        asTxt(s, "profile").takeIf { it.isNotBlank() }?.let { add(it) }
                        asTxt(s, "transport").takeIf { it.isNotBlank() }?.let { add(hub.tr("admin_mcp_transport", "Transport: %1\$s", it)) }
                        asTxt(s, "source").takeIf { it.isNotBlank() }?.let { add(hub.tr("admin_mcp_source", "Source: %1\$s", it)) }
                        asTxt(s, "auth").takeIf { it.isNotBlank() }?.let { add(it) }
                        tools?.let { add(hub.tr("admin_tools_n", "%1\$d tools", it.size)) }
                    }.joinToString(" · ")
                    if (meta.isNotBlank()) AsSmall(meta)
                    if (!tools.isNullOrEmpty()) AsMuted(tools.joinToString(", "), 2)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- logs (bounded tail, selectable monospace)

@Composable
private fun AsLogs(hub: ChatController, o: JSONObject) {
    val lines = remember(o) { asStrs(o.optJSONArray("lines")) }
    if (lines.isEmpty()) { AsEmpty(hub); return }
    val text = remember(lines) { lines.joinToString("\n") }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        AsMuted(hub.tr("admin_log_lines", "Latest %1\$d lines", lines.size), 1)
        if (o.optBoolean("truncated")) AsMuted(hub.tr("admin_log_trimmed", "Older lines were trimmed"), 1)
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
            SelectionContainer {
                Text(text, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
