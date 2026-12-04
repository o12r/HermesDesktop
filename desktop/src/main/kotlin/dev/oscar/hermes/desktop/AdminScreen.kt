package dev.oscar.hermes.desktop

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.SkillPluginController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

// ---- Desktop port of the phone's feature-admin skills / plugins management. ----
// Every host and profile is handled identically and in parallel: installed lists are loaded for every
// host|profile pair at once, each row acts on its own pair, installs choose their targets in a dialog.
// Skill/plugin writes go through :shared SkillPluginController exactly as the phone does.

internal fun ChatController.admHostName(id: String): String =
    conn.registry.host(id)?.let { conn.registry.displayName(it) } ?: id

internal fun ChatController.admPairTag(host: String, prof: String): String = admHostName(host) + " / " + prof

internal fun JSONObject.admText(k: String): String = if (isNull(k)) "" else optString(k)

/** Every host + profile pair (hosts in registry order, profiles of each host). */
internal fun ChatController.admPairs(): List<Pair<String, String>> =
    conn.registry.hosts().flatMap { h -> profilesOf(h.id).map { h.id to it } }

/** One install target: (hostId, all profiles?, profile). */
private data class Target(val label: String, val parts: List<Triple<String, Boolean, String>>)

private fun admTargets(hub: ChatController): List<Target> {
    val hosts = hub.conn.registry.hosts()
    val out = mutableListOf<Target>()
    out += Target(hub.tr("desk_as_all_hosts", "All hosts, all profiles"), hosts.map { Triple(it.id, true, "") })
    hosts.forEach { h ->
        out += Target(hub.tr("desk_as_all_profiles_of", "All profiles of %1\$s", hub.admHostName(h.id)), listOf(Triple(h.id, true, "")))
        hub.profilesOf(h.id).forEach { p -> out += Target(hub.admPairTag(h.id, p), listOf(Triple(h.id, false, p))) }
    }
    return out
}

/** Starts one shared-controller write and waits until it finished; returns its error text (null = ok). */
private suspend fun admWait(ctl: SkillPluginController, start: () -> Unit): String? {
    start()
    delay(100)
    while (ctl.busy) delay(250)
    return ctl.error
}

private fun admProfQuery(prof: String) = if (prof.isBlank() || prof == "default") "" else "?profile=" + URLEncoder.encode(prof, "UTF-8")

private fun admErr(code: Int, body: String): String =
    runCatching { JSONObject(body).optString("error") }.getOrDefault("").ifBlank { if (code == 503) "dashboard still starting on the PC" else "HTTP $code" }

/** GET /dash/<path> of [prof] on [host] (same call as the phone's AdminApi): body text or an error. */
private suspend fun admDashGet(hub: ChatController, host: String, prof: String, path: String): Pair<String?, String?> =
    withContext(Dispatchers.IO) {
        val key = hub.relayKeyOf(host) ?: return@withContext null to hub.s("err_set_key")
        runCatching {
            val req = Request.Builder().url(hub.relayBaseOf(host).trimEnd('/') + "/dash/" + path + admProfQuery(prof))
                .header("Authorization", "Bearer $key").build()
            hub.relayFor(host).http.newCall(req).execute().use { r ->
                val t = r.body?.string().orEmpty()
                if (r.isSuccessful) t to null else null to admErr(r.code, t)
            }
        }.getOrElse { null to (it.message ?: it.javaClass.simpleName) }
    }

/** PUT /dash/skills/toggle; returns an error text or null. */
private suspend fun admDashPut(hub: ChatController, host: String, prof: String, path: String, body: JSONObject): String? =
    withContext(Dispatchers.IO) {
        val key = hub.relayKeyOf(host) ?: return@withContext hub.s("err_set_key")
        runCatching {
            val req = Request.Builder().url(hub.relayBaseOf(host).trimEnd('/') + "/dash/" + path + admProfQuery(prof))
                .header("Authorization", "Bearer $key")
                .put(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            hub.relayFor(host).http.newCall(req).execute().use { r ->
                val t = r.body?.string().orEmpty()
                if (r.isSuccessful) null else admErr(r.code, t)
            }
        }.getOrElse { it.message ?: it.javaClass.simpleName }
    }

private data class Row2(val host: String, val prof: String, val o: JSONObject)

@Composable
fun AdminScreen(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi) {
    @Suppress("UNUSED_VARIABLE") val rev = ui.langRevision + ui.hostRevision   // re-read strings / host list on change
    var section by remember { mutableStateOf("skills") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(hub.tr("admin", "Admin"), Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = section == "skills", onClick = { section = "skills" }, label = { Text(hub.tr("admin_skills", "Skills")) })
            FilterChip(selected = section == "plugins", onClick = { section = "plugins" }, label = { Text(hub.tr("admin_plugins", "Plugins")) })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (section == "skills") AdminSkills(hub) else AdminPlugins(hub)
        }
    }
}

@Composable
private fun Busy(hub: ChatController) {
    val ctl = hub.skp
    if (ctl.busy) Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(hub.tr("skl_busy", "Working on the PC. This can take up to two minutes."), style = MaterialTheme.typography.bodySmall)
    } else ctl.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

/** Host chips: picks the host a hub/catalog search runs against. */
@Composable
private fun HostChips(hub: ChatController, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        hub.conn.registry.hosts().forEach { h ->
            FilterChip(selected = selected == h.id, onClick = { onPick(h.id) }, label = { Text(hub.admHostName(h.id)) })
        }
    }
}

/** Install dialog: pick targets (one pair, all profiles of a host, everything) and confirm. */
@Composable
private fun InstallDialog(hub: ChatController, title: String, body: String, withEnable: Boolean,
                          onDismiss: () -> Unit, onConfirm: (Target, Boolean) -> Unit) {
    val targets = remember { admTargets(hub) }
    var idx by remember { mutableStateOf(minOf(1, targets.lastIndex)) }
    var open by remember { mutableStateOf(false) }
    var enable by remember { mutableStateOf(true) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body, style = MaterialTheme.typography.bodyMedium)
                Text(hub.tr("desk_as_install_to", "Install to"), style = MaterialTheme.typography.labelLarge)
                Box {
                    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(targets.getOrNull(idx)?.label.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(open, { open = false }) {
                        targets.forEachIndexed { i, t -> DropdownMenuItem(text = { Text(t.label) }, onClick = { open = false; idx = i }) }
                    }
                }
                if (withEnable) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(enable, { enable = it }); Text(hub.tr("desk_as_enable_after", "Enable after install"))
                }
            }
        },
        confirmButton = { TextButton(enabled = targets.isNotEmpty(), onClick = { targets.getOrNull(idx)?.let { onConfirm(it, enable) } }) {
            Text(hub.tr("skl_install", "Install")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(hub.tr("cancel", "Cancel")) } })
}

// ---------------------------------------------------------------- skills

@Composable
private fun AdminSkills(hub: ChatController) {
    val ctl = hub.skp
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("installed") }
    var reload by remember { mutableStateOf(0) }
    var filter by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var hubHost by remember { mutableStateOf(hub.conn.registry.hosts().firstOrNull()?.id.orEmpty()) }
    var status by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, Row2>?>(null) }
    var install by remember { mutableStateOf<JSONObject?>(null) }
    val pairs = hub.admPairs()
    val lists = remember { mutableStateMapOf<String, List<Row2>>() }
    val errors = remember { mutableStateMapOf<String, String>() }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(pairs.joinToString(), reload, tab) {
        if (tab != "installed") return@LaunchedEffect
        loading = true
        coroutineScope {
            pairs.forEach { (h, p) ->
                launch {
                    val key = "$h|$p"
                    val (text, err) = admDashGet(hub, h, p, "skills")
                    val arr = text?.let { runCatching { JSONArray(it) }.getOrNull() }
                    if (arr != null) {
                        lists[key] = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { Row2(h, p, it) }
                        errors.remove(key)
                    } else errors[key] = err ?: "invalid response"
                }
            }
        }
        loading = false
    }

    fun write(label: String, runs: List<() -> Unit>) {
        scope.launch {
            val errs = mutableListOf<String>()
            runs.forEach { r -> admWait(ctl, r)?.let { errs += it } }
            status = if (errs.isEmpty()) label else errs.joinToString("; ")
            reload++
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = tab == "installed", onClick = { tab = "installed" }, label = { Text(hub.tr("desk_as_installed", "Installed")) })
            FilterChip(selected = tab == "hub", onClick = { tab = "hub" }, label = { Text(hub.tr("desk_as_hub", "Skill hub")) })
            Spacer(Modifier.weight(1f))
            if (tab == "installed") {
                OutlinedButton(enabled = !ctl.busy, onClick = {
                    write(hub.tr("skl_update", "Update"), conn(hub).map { h -> { ctl.updateSkill(h, null, true, "") } })
                }) { Text(hub.tr("skl_update", "Update") + " · " + hub.tr("desk_as_all_hosts", "All hosts, all profiles")) }
                TextButton(onClick = { reload++ }) { Text(hub.tr("desk_as_refresh", "Refresh")) }
            }
        }
        Busy(hub)
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        if (tab == "installed") {
            OutlinedTextField(filter, { filter = it }, label = { Text(hub.tr("desk_as_filter", "Filter by name or description")) },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            errors.forEach { (k, e) ->
                val hp = k.split("|", limit = 2)
                Text(hub.admPairTag(hp[0], hp.getOrElse(1) { "" }) + ": " + e, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            val needle = filter.trim().lowercase()
            val rows = lists.values.flatten().filter {
                needle.isEmpty() || it.o.admText("name").lowercase().contains(needle) || it.o.admText("description").lowercase().contains(needle)
            }.sortedWith(compareBy({ it.o.admText("name").lowercase() }, { it.host }, { it.prof }))
            rows.forEach { r ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.o.admText("name"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Switch(checked = r.o.optBoolean("enabled"), enabled = !ctl.busy, onCheckedChange = { on ->
                                scope.launch {
                                    val err = admDashPut(hub, r.host, r.prof, "skills/toggle", JSONObject().put("name", r.o.admText("name")).put("enabled", on))
                                    status = err
                                    reload++
                                }
                            })
                        }
                        Text(hub.admPairTag(r.host, r.prof) + r.o.admText("category").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        r.o.admText("description").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                        Row {
                            TextButton(enabled = !ctl.busy, onClick = { confirm = "update" to r }) { Text(hub.tr("skl_update", "Update")) }
                            TextButton(enabled = !ctl.busy, onClick = { confirm = "uninstall" to r }) { Text(hub.tr("skl_uninstall", "Uninstall")) }
                        }
                    }
                }
            }
        } else {
            HostChips(hub, hubHost) { hubHost = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, label = { Text(hub.tr("desk_as_search_hub", "Search skill hubs")) }, singleLine = true,
                    modifier = Modifier.weight(1f))
                Button(enabled = query.isNotBlank() && hubHost.isNotBlank() && !ctl.hubSkillsBusy, onClick = {
                    scope.launch { ctl.searchSkills(hubHost, query.trim(), hub.profilesOf(hubHost).first()) }
                }) { Text(hub.tr("desk_as_search", "Search")) }
            }
            if (ctl.hubSkillsBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            ctl.hubSkillsError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            val hits = ctl.hubSkills
            if (hits != null && hits.isEmpty()) Text(hub.tr("desk_as_none", "No results."), style = MaterialTheme.typography.bodyMedium)
            hits?.forEach { h ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(h.admText("name"), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            h.admText("description").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                            Text(hub.tr("skl_source_trust", "Source: %1\$s · trust: %2\$s", h.admText("source"), h.admText("trust_level")),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(enabled = !ctl.busy, onClick = { install = h }) { Text(hub.tr("skl_install", "Install")) }
                    }
                }
            }
        }
    }

    confirm?.let { (kind, r) ->
        val name = r.o.admText("name"); val tag = hub.admPairTag(r.host, r.prof)
        val label = if (kind == "update") hub.tr("skl_update", "Update") else hub.tr("skl_uninstall", "Uninstall")
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text("$label: $name") },
            text = { Text(tag) },
            confirmButton = { TextButton(onClick = {
                confirm = null
                if (kind == "update") write(label, listOf { ctl.updateSkill(r.host, name, false, r.prof) })
                else write(label, listOf { ctl.uninstallSkill(r.host, name, false, r.prof) })
            }) { Text(label) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(hub.tr("cancel", "Cancel")) } })
    }
    install?.let { h ->
        val ident = h.admText("identifier").ifBlank { h.admText("name") }
        InstallDialog(hub, hub.tr("skl_install", "Install") + ": " + h.admText("name"),
            h.admText("source") + " · " + h.admText("trust_level"), withEnable = false, onDismiss = { install = null }) { t, _ ->
            install = null
            write(hub.tr("skl_install", "Install"), t.parts.map { (host, all, p) -> { ctl.installSkill(host, ident, all, p) } })
        }
    }
}

private fun conn(hub: ChatController): List<String> = hub.conn.registry.hosts().map { it.id }

// ---------------------------------------------------------------- plugins

@Composable
private fun AdminPlugins(hub: ChatController) {
    val ctl = hub.skp
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("installed") }
    var reload by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var ident by remember { mutableStateOf("") }
    var catHost by remember { mutableStateOf(hub.conn.registry.hosts().firstOrNull()?.id.orEmpty()) }
    var status by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<Row2?>(null) }
    var install by remember { mutableStateOf<String?>(null) }
    val pairs = hub.admPairs()
    val lists = remember { mutableStateMapOf<String, List<Row2>>() }
    val errors = remember { mutableStateMapOf<String, String>() }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(pairs.joinToString(), reload, tab) {
        if (tab != "installed") return@LaunchedEffect
        loading = true
        coroutineScope {
            pairs.forEach { (h, p) ->
                launch {
                    val key = "$h|$p"
                    try {
                        lists[key] = ctl.fetchPlugins(h, p).map { Row2(h, p, it) }
                        errors.remove(key)
                    } catch (e: CancellationException) { throw e
                    } catch (e: Exception) { errors[key] = e.message ?: e.javaClass.simpleName }
                }
            }
        }
        loading = false
    }

    fun write(label: String, runs: List<() -> Unit>) {
        scope.launch {
            val errs = mutableListOf<String>()
            runs.forEach { r -> admWait(ctl, r)?.let { errs += it } }
            status = if (errs.isEmpty()) label else errs.joinToString("; ")
            reload++
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = tab == "installed", onClick = { tab = "installed" }, label = { Text(hub.tr("desk_as_installed", "Installed")) })
            FilterChip(selected = tab == "catalog", onClick = { tab = "catalog" }, label = { Text(hub.tr("desk_as_catalog", "Catalog")) })
            Spacer(Modifier.weight(1f))
            if (tab == "installed") TextButton(onClick = { reload++ }) { Text(hub.tr("desk_as_refresh", "Refresh")) }
        }
        Busy(hub)
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        if (tab == "installed") {
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            errors.forEach { (k, e) ->
                val hp = k.split("|", limit = 2)
                Text(hub.admPairTag(hp[0], hp.getOrElse(1) { "" }) + ": " + e, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            val rows = lists.values.flatten().sortedWith(compareBy({ it.o.admText("name").lowercase() }, { it.host }, { it.prof }))
            rows.forEach { r ->
                val name = r.o.admText("name")
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Switch(checked = r.o.optBoolean("enabled"), enabled = !ctl.busy, onCheckedChange = { on ->
                                write(name, listOf { ctl.setPluginEnabled(r.host, name, on, false, r.prof) })
                            })
                        }
                        Text(hub.admPairTag(r.host, r.prof) + " · " + r.o.admText("version") + " · " + r.o.admText("source"),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        r.o.admText("description").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                        r.o.admText("error").takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        TextButton(enabled = !ctl.busy, onClick = { removing = r }) { Text(hub.tr("desk_as_remove", "Remove")) }
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(ident, { ident = it }, label = { Text(hub.tr("desk_as_plugin_ident", "Git URL or owner/repo")) }, singleLine = true,
                    modifier = Modifier.weight(1f))
                Button(enabled = ident.isNotBlank() && !ctl.busy, onClick = { install = ident.trim() }) { Text(hub.tr("plg_install", "Install")) }
            }
            HostChips(hub, catHost) { catHost = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, label = { Text(hub.tr("desk_as_search_catalog", "Search plugin catalog")) }, singleLine = true,
                    modifier = Modifier.weight(1f))
                Button(enabled = query.isNotBlank() && catHost.isNotBlank() && !ctl.catalogBusy, onClick = {
                    scope.launch { ctl.searchCatalog(catHost, query.trim(), hub.profilesOf(catHost).first()) }
                }) { Text(hub.tr("desk_as_search", "Search")) }
            }
            if (ctl.catalogBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            ctl.catalogError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            val hits = ctl.catalogPlugins
            if (hits != null && hits.isEmpty()) Text(hub.tr("desk_as_none", "No results."), style = MaterialTheme.typography.bodyMedium)
            hits?.forEach { h ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(h.admText("name"), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            h.admText("description").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                            Text(h.admText("repo"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(enabled = !ctl.busy, onClick = { install = h.admText("repo").ifBlank { h.admText("name") } }) { Text(hub.tr("plg_install", "Install")) }
                    }
                }
            }
        }
    }

    removing?.let { r ->
        val name = r.o.admText("name")
        AlertDialog(onDismissRequest = { removing = null }, title = { Text(hub.tr("desk_as_remove", "Remove") + ": " + name) },
            text = { Text(hub.admPairTag(r.host, r.prof)) },
            confirmButton = { TextButton(onClick = {
                removing = null
                write(hub.tr("desk_as_remove", "Remove"), listOf { ctl.removePlugin(r.host, name, false, r.prof) })
            }) { Text(hub.tr("desk_as_remove", "Remove")) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(hub.tr("cancel", "Cancel")) } })
    }
    install?.let { id ->
        InstallDialog(hub, hub.tr("plg_install", "Install"), id, withEnable = true, onDismiss = { install = null }) { t, enable ->
            install = null
            write(hub.tr("plg_install", "Install"), t.parts.map { (host, all, p) -> { ctl.installPlugin(host, id, enable, all, p) } })
        }
    }
}
