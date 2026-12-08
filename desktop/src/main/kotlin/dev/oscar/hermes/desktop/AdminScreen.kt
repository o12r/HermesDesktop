package dev.oscar.hermes.desktop

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.key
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
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import dev.oscar.hermes.HubSort
import dev.oscar.hermes.SkillPluginController
import dev.oscar.hermes.formatInstalls
import dev.oscar.hermes.hubInstalls
import dev.oscar.hermes.sortHubSkills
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
internal suspend fun admDashGet(hub: ChatController, host: String, prof: String, path: String): Pair<String?, String?> =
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
internal suspend fun admDashPut(hub: ChatController, host: String, prof: String, path: String, body: JSONObject): String? =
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

/** Horizontal chip row: the mouse wheel scrolls it sideways (events are only consumed when the row can scroll). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun WheelRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val st = rememberScrollState()
    val sc = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth()
        .onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, androidx.compose.ui.input.pointer.PointerEventPass.Main) { ev ->
            if (ev.changes.none { it.isConsumed }) {
                val sd = ev.changes.firstOrNull()?.scrollDelta
                val d = if ((sd?.x ?: 0f) != 0f) sd!!.x else (sd?.y ?: 0f)
                if (d != 0f && st.maxValue > 0) { sc.launch { st.dispatchRawDelta(d * 60f) }; ev.changes.forEach { it.consume() } }
            }
        }
        .horizontalScroll(st).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

private val ADMIN_SECTIONS = listOf(
    Triple("skills", "admin_skills", "Skills"), Triple("memory", "admin_memory", "Memory"), Triple("tools", "admin_tools", "Tools"),
    Triple("plugins", "admin_plugins", "Plugins"), Triple("usage", "admin_usage", "Usage"), Triple("cron", "admin_cron", "Cron"),
    Triple("env", "admin_env", "Env"), Triple("mcp", "admin_mcp", "MCP"), Triple("logs", "admin_logs", "Logs"))

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun AdminScreen(hub: ChatController, platform: DesktopPlatform, ui: DesktopUi) {
    @Suppress("UNUSED_VARIABLE") val rev = ui.langRevision + ui.hostRevision   // re-read strings / host list on change
    // Like the phone: the page shows one host (chips only with several hosts), then "All profiles" + one chip per profile.
    // Host, section and the profile picked per host live in AdminPrefs, so they survive navigation.
    val hosts = hub.conn.registry.hosts()
    val section = AdminPrefs.section
    var hid = AdminPrefs.host
    if (hosts.none { it.id == hid }) { hid = hosts.firstOrNull()?.id.orEmpty(); AdminPrefs.host = hid }
    LaunchedEffect(hid) { hub.skp.resetForHost() }
    val profiles = hub.profilesOf(hid).ifEmpty { listOf("default") }
    val shownProf = AdminPrefs.profile[hid].orEmpty().takeIf { it in profiles }.orEmpty()   // "" = all profiles
    val pairs = profiles.filter { shownProf.isEmpty() || it == shownProf }.map { hid to it }
    // Single-profile calls (hub / catalog search) use the selected profile chip; only "All profiles" falls back to the first one.
    val one = shownProf.ifEmpty { profiles.first() }
    val bodyScroll = rememberScrollState()
    val wheelScope = rememberCoroutineScope()
    LaunchedEffect(section, hid) { bodyScroll.scrollTo(0) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      // The header (title + chips) is not part of the scrolled body; the wheel over it scrolls the body, so it is not a dead zone.
      // Main pass + "not consumed yet": the horizontal chip rows keep their own wheel scrolling.
      Column(
        Modifier.fillMaxWidth().onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, androidx.compose.ui.input.pointer.PointerEventPass.Main) { ev ->
            if (ev.changes.any { it.isConsumed }) return@onPointerEvent
            val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
            if (dy != 0f) { wheelScope.launch { bodyScroll.dispatchRawDelta(dy * 60f) }; ev.changes.forEach { it.consume() } }
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(hub.tr("admin", "Admin"), Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { AdminPrefs.refresh++ }) { Icon(Icons.Default.Refresh, hub.tr("desk_as_refresh", "Refresh")) }
        }
        if (hosts.size > 1) WheelRow { HostChips(hub, hid) { AdminPrefs.host = it } }
        WheelRow {
            FilterChip(selected = shownProf.isEmpty(), onClick = { AdminPrefs.profile[hid] = "" }, label = { Text(hub.tr("admin_profile_all", "All profiles")) })
            profiles.forEach { pr -> FilterChip(selected = shownProf == pr, onClick = { AdminPrefs.profile[hid] = pr }, label = { Text(pr) }) }
        }
        WheelRow {
            ADMIN_SECTIONS.forEach { (id, key, en) ->
                FilterChip(selected = section == id, onClick = { AdminPrefs.section = id }, label = { Text(hub.tr(key, en)) })
            }
        }
      }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                "skills" -> AdminSkills(hub, hid, pairs, one, bodyScroll, AdminPrefs.refresh)
                "plugins" -> AdminPlugins(hub, hid, pairs, one, bodyScroll, AdminPrefs.refresh)
                // The dash sections load and scroll themselves; profile "" = all profiles. Refresh recreates (= reloads) them.
                else -> key(AdminPrefs.refresh, hid, shownProf, section) { AdminDashSection(hub, section, hid, shownProf, Modifier.fillMaxSize()) }
            }
            if (section == "skills" || section == "plugins") VerticalScrollbar(rememberScrollbarAdapter(bodyScroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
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

/** Host chips: the host the page (and its hub / catalog searches) runs against. */
@Composable
private fun HostChips(hub: ChatController, selected: String, onPick: (String) -> Unit) {
    hub.conn.registry.hosts().forEach { h ->
        FilterChip(selected = selected == h.id, onClick = { onPick(h.id) }, label = { Text(hub.admHostName(h.id)) })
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

/** Loading / error+Retry / empty states of an installed list, shared by skills and plugins. Returns true when the rows should show. */
@Composable
private fun ListStates(hub: ChatController, loading: Boolean, empty: Boolean, errors: List<String>, onRetry: () -> Unit): Boolean {
    if (empty && loading) { AdmLoading(hub.tr("admin_loading", "Loading\u2026")); return false }
    if (empty && errors.isNotEmpty()) {
        AdmCenterMessage(hub.admLoadError(errors.joinToString("; ")), true, hub.tr("admin_retry", "Retry"), onRetry); return false
    }
    if (!empty && errors.isNotEmpty()) AdmErrorText(hub.tr("admin_skipped", "Skipped (could not load): %1\$s", errors.joinToString("; ")))
    if (empty && !loading) { AdmCenterMessage(hub.tr("admin_empty", "Nothing to show"), false); return false }
    return true
}

// ---------------------------------------------------------------- skills

@Composable
private fun AdminSkills(hub: ChatController, hid: String, pairs: List<Pair<String, String>>, one: String,
                        scroll: androidx.compose.foundation.ScrollState, refresh: Int) {
    val ctl = hub.skp
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("installed") }
    var reload by remember { mutableStateOf(0) }
    var filter by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, Row2>?>(null) }
    var install by remember { mutableStateOf<JSONObject?>(null) }
    var open by remember { mutableStateOf<Pair<AdmSkillTarget, String>?>(null) }
    var toggle by remember { mutableStateOf<Row2?>(null) }
    var hubSort by remember { mutableStateOf(HubSort.Relevance) }
    val lists = remember { mutableStateMapOf<String, List<Row2>>() }
    val errors = remember { mutableStateMapOf<String, String>() }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(pairs.joinToString(), reload, refresh, tab) {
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
    LaunchedEffect(open) { scroll.scrollTo(0) }

    fun write(label: String, runs: List<() -> Unit>) {
        scope.launch {
            val errs = mutableListOf<String>()
            runs.forEach { r -> admWait(ctl, r)?.let { errs += it } }
            status = if (errs.isEmpty()) (if (ctl.lastTotal > 0) hub.tr("skl_done", "Done on %1\$d of %2\$d profile(s).", ctl.lastOk, ctl.lastTotal) else label)
                else errs.joinToString("; ")
            reload++
        }
    }

    open?.let { (t, p) ->
        AdmSkillDetail(hub, hid, scroll, p, t, onBack = { open = null; reload++ }, onChanged = { reload++ })
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = tab == "installed", onClick = { tab = "installed" }, label = { Text(hub.tr("desk_as_installed", "Installed")) })
            FilterChip(selected = tab == "hub", onClick = { tab = "hub" }, label = { Text(hub.tr("desk_as_hub", "Skill hub")) })
            AdmInfoIcon(hub, hub.tr("skl_detail_info_title", "Skill details"),
                hub.tr("skl_detail_info_text", "SKILL.md is shown rendered. Install, update and uninstall run the hermes CLI on the PC for the selected profile, or for all profiles when the box is ticked. Installs can take up to two minutes."))
            Spacer(Modifier.weight(1f))
            if (tab == "installed") {
                OutlinedButton(enabled = !ctl.busy, onClick = {
                    write(hub.tr("skl_update", "Update"), conn(hub).map { h -> { ctl.updateSkill(h, null, true, "") } })
                }) { Text(hub.tr("skl_update", "Update") + " \u00b7 " + hub.tr("desk_as_all_hosts", "All hosts, all profiles")) }
            }
        }
        Busy(hub)
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        if (tab == "installed") {
            OutlinedTextField(filter, { filter = it }, label = { Text(hub.tr("desk_as_filter", "Filter by name or description")) },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            val needle = filter.trim().lowercase()
            val all = lists.filterKeys { k -> pairs.any { "${it.first}|${it.second}" == k } }.values.flatten()
            val errs = errors.filterKeys { k -> pairs.any { "${it.first}|${it.second}" == k } }.map { (k, e) ->
                val hp = k.split("|", limit = 2); hub.admPairTag(hp[0], hp.getOrElse(1) { "" }) + ": " + e }
            if (ListStates(hub, loading, all.isEmpty(), errs) { reload++ }) {
                val rows = all.filter {
                    needle.isEmpty() || it.o.admText("name").lowercase().contains(needle) || it.o.admText("description").lowercase().contains(needle)
                }
                // Grouped by category (sorted; uncategorized last-named group shows the "Uncategorized" label), rows by name.
                rows.groupBy { it.o.admText("category") }.toSortedMap().forEach { (cat, list) ->
                    Text(if (cat.isBlank()) hub.tr("admin_category_other", "Uncategorized") else cat, style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                    list.sortedWith(compareBy({ it.o.admText("name").lowercase() }, { it.host }, { it.prof })).forEach { r ->
                        val enabled = r.o.optBoolean("enabled")
                        val managed = r.o.admText("provenance") != "bundled"
                        Card(Modifier.fillMaxWidth().clickable { open = AdmSkillTarget(r.o.admText("name"), r.o, true) to r.prof }) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(r.o.admText("name"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    AdmFlag(if (enabled) hub.tr("admin_enabled", "on") else hub.tr("admin_disabled", "off"),
                                        if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                                    if (r.o.optBoolean("locked")) AdmFlag(hub.tr("admin_locked", "locked"), MaterialTheme.colorScheme.tertiary)
                                }
                                r.o.admText("description").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                                val used = r.o.optInt("usage", 0)
                                val meta = listOfNotNull(hub.admPairTag(r.host, r.prof), r.o.admText("provenance").takeIf { it.isNotBlank() },
                                    if (used > 0) hub.tr("admin_used_n", "used %1\$d\u00d7", used) else null).joinToString(" \u00b7 ")
                                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row {
                                    TextButton(onClick = { toggle = r }) { Text(hub.tr("skl_switches", "Profiles")) }
                                    if (managed) {
                                        TextButton(enabled = !ctl.busy, onClick = { confirm = "update" to r }) { Text(hub.tr("skl_update", "Update")) }
                                        TextButton(enabled = !ctl.busy, onClick = { confirm = "uninstall" to r }) { Text(hub.tr("skl_uninstall", "Uninstall")) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, label = { Text(hub.tr("desk_as_search_hub", "Search skill hubs")) }, singleLine = true,
                    modifier = Modifier.weight(1f))
                Button(enabled = query.isNotBlank() && hid.isNotBlank() && !ctl.hubSkillsBusy, onClick = {
                    scope.launch { ctl.searchSkills(hid, query.trim(), one) }
                }) { Text(hub.tr("desk_as_search", "Search")) }
            }
            val hits = ctl.hubSkills
            val hubErr = ctl.hubSkillsError
            if (!hits.isNullOrEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Triple(HubSort.Relevance, "skl_sort_relevance", "Relevance"), Triple(HubSort.Downloads, "skl_sort_downloads", "Downloads"),
                    Triple(HubSort.Name, "skl_sort_name", "Name")).forEach { (mode, key, fallback) ->
                    FilterChip(selected = hubSort == mode, onClick = { hubSort = mode }, label = { Text(hub.tr(key, fallback)) })
                }
            }
            when {
                ctl.hubSkillsBusy -> AdmLoading()
                hubErr != null -> AdmCenterMessage(hub.tr("admin_error", "Could not load: %1\$s", hubErr), true)
                hits == null -> AdmCenterMessage(hub.tr("skl_hub_hint", "Search the skill hubs configured on the PC."), false)
                hits.isEmpty() -> AdmCenterMessage(hub.tr("skl_hub_none", "No skills found."), false)
            }
            if (!ctl.hubSkillsBusy && hubErr == null) hits?.let { sortHubSkills(it, hubSort) }?.forEach { h ->
                Card(Modifier.fillMaxWidth().clickable { open = AdmSkillTarget(h.admText("name"), h, false) to one }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(h.admText("name"), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            h.admText("description").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                            Text(hub.tr("skl_source_trust", "Source: %1\$s · trust: %2\$s", h.admText("source"), h.admText("trust_level")) +
                                (h.hubInstalls()?.let { " · " + hub.tr("skl_installs", "%1\$s installs", formatInstalls(it)) } ?: ""),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(enabled = !ctl.busy, onClick = { install = h }) { Text(hub.tr("skl_install", "Install")) }
                    }
                }
            }
        }
    }

    toggle?.let { r -> AdmToggleDialog(hub, hid, true, r.o, hub.profilesOf(hid).ifEmpty { listOf("default") }) { toggle = null; reload++ } }
    confirm?.let { (kind, r) ->
        val name = r.o.admText("name"); val tag = hub.admPairTag(r.host, r.prof)
        val label = if (kind == "update") hub.tr("skl_update", "Update") else hub.tr("skl_uninstall", "Uninstall")
        var all by remember(confirm) { mutableStateOf(false) }
        val into = if (all) hub.tr("admin_all_profiles", "All profiles") else tag
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(if (kind == "update") hub.tr("skl_update_title", "Update skill?") else hub.tr("skl_uninstall_title", "Uninstall skill?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (kind == "update") hub.tr("skl_update_body", "Update %1\$s in %2\$s?", name, into) else hub.tr("skl_uninstall_body", "Uninstall %1\$s from %2\$s?", name, into))
                    AdmCheckRow(all, hub.tr("skl_all_profiles", "Apply to all profiles")) { all = it }
                }
            },
            confirmButton = { TextButton(onClick = {
                confirm = null
                if (kind == "update") write(label, listOf { ctl.updateSkill(r.host, name, all, r.prof) })
                else write(label, listOf { ctl.uninstallSkill(r.host, name, all, r.prof) })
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
private fun AdminPlugins(hub: ChatController, hid: String, pairs: List<Pair<String, String>>, one: String,
                         scroll: androidx.compose.foundation.ScrollState, refresh: Int) {
    val ctl = hub.skp
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("installed") }
    var reload by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var ident by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<Row2?>(null) }
    var install by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<Row2?>(null) }
    val lists = remember { mutableStateMapOf<String, List<Row2>>() }
    val errors = remember { mutableStateMapOf<String, String>() }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(pairs.joinToString(), reload, refresh, tab) {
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
    LaunchedEffect(open) { scroll.scrollTo(0) }

    fun write(label: String, runs: List<() -> Unit>) {
        scope.launch {
            val errs = mutableListOf<String>()
            runs.forEach { r -> admWait(ctl, r)?.let { errs += it } }
            status = if (errs.isEmpty()) (if (ctl.lastTotal > 0) hub.tr("skl_done", "Done on %1\$d of %2\$d profile(s).", ctl.lastOk, ctl.lastTotal) else label)
                else errs.joinToString("; ")
            reload++
        }
    }

    open?.let { r ->
        AdmPluginDetail(hub, hid, scroll, r.prof, r.o.admText("name"), onBack = { open = null; reload++ })
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = tab == "installed", onClick = { tab = "installed" }, label = { Text(hub.tr("desk_as_installed", "Installed")) })
            FilterChip(selected = tab == "catalog", onClick = { tab = "catalog" }, label = { Text(hub.tr("desk_as_catalog", "Catalog")) })
            AdmInfoIcon(hub, hub.tr("plg_info_title", "Plugins"),
                hub.tr("plg_info_text", "Switches and installs run the hermes CLI on the PC. Installs skip pip dependencies; if a plugin needs them, install them on the PC."))
        }
        Busy(hub)
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        if (tab == "installed") {
            val all = lists.filterKeys { k -> pairs.any { "${it.first}|${it.second}" == k } }.values.flatten()
            val errs = errors.filterKeys { k -> pairs.any { "${it.first}|${it.second}" == k } }.map { (k, e) ->
                val hp = k.split("|", limit = 2); hub.admPairTag(hp[0], hp.getOrElse(1) { "" }) + ": " + e }
            if (ListStates(hub, loading, all.isEmpty(), errs) { reload++ }) {
                all.sortedWith(compareBy({ it.o.admText("name").lowercase() }, { it.host }, { it.prof })).forEach { r ->
                    val name = r.o.admText("name")
                    Card(Modifier.fillMaxWidth().clickable { open = r }) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Switch(checked = r.o.optBoolean("enabled"), enabled = !ctl.busy, onCheckedChange = { on ->
                                    write(name, listOf { ctl.setPluginEnabled(r.host, name, on, false, r.prof) })
                                })
                            }
                            Text(hub.admPairTag(r.host, r.prof) + " · " + hub.tr("admin_version", "version %1\$s", r.o.admText("version")) + " · " +
                                hub.tr("plg_source", "source: %1\$s", r.o.admText("source")),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            r.o.admText("description").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                            r.o.admText("error").takeIf { it.isNotBlank() }?.let { AdmErrorText(hub.tr("admin_error", "Could not load: %1\$s", it)) }
                            TextButton(enabled = !ctl.busy, onClick = { removing = r }) { Text(hub.tr("desk_as_remove", "Remove")) }
                        }
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(ident, { ident = it }, label = { Text(hub.tr("desk_as_plugin_ident", "Git URL or owner/repo")) }, singleLine = true,
                    modifier = Modifier.weight(1f))
                Button(enabled = ident.isNotBlank() && !ctl.busy, onClick = { install = ident.trim() }) { Text(hub.tr("plg_install", "Install")) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, label = { Text(hub.tr("desk_as_search_catalog", "Search plugin catalog")) }, singleLine = true,
                    modifier = Modifier.weight(1f))
                Button(enabled = query.isNotBlank() && hid.isNotBlank() && !ctl.catalogBusy, onClick = {
                    scope.launch { ctl.searchCatalog(hid, query.trim(), one) }
                }) { Text(hub.tr("desk_as_search", "Search")) }
            }
            val hits = ctl.catalogPlugins
            val catErr = ctl.catalogError
            when {
                ctl.catalogBusy -> AdmLoading()
                catErr != null -> AdmCenterMessage(hub.tr("admin_error", "Could not load: %1\$s", catErr), true)
                hits == null -> AdmCenterMessage(hub.tr("desk_as_catalog_hint", "Search the plugin catalog."), false)
                hits.isEmpty() -> AdmCenterMessage(hub.tr("desk_as_none", "No results."), false)
            }
            if (!ctl.catalogBusy && catErr == null) hits?.forEach { h ->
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
        var all by remember(removing) { mutableStateOf(false) }
        val into = if (all) hub.tr("admin_all_profiles", "All profiles") else hub.admPairTag(r.host, r.prof)
        AlertDialog(onDismissRequest = { removing = null }, title = { Text(hub.tr("plg_remove_title", "Remove plugin?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hub.tr("plg_remove_body", "Remove %1\$s from %2\$s?", name, into))
                    AdmCheckRow(all, hub.tr("plg_all_profiles", "Apply to all profiles")) { all = it }
                }
            },
            confirmButton = { TextButton(onClick = {
                removing = null
                write(hub.tr("desk_as_remove", "Remove"), listOf { ctl.removePlugin(r.host, name, all, r.prof) })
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
