package dev.oscar.hermes.desktop

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Store
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// ---- Settings parity with the phone (SettingsGroups.kt): connection, default effort, context, models,
// delegation, advanced delegation, push. Settings the PC holds per host are shown with a host selector
// (there is no "current" host/profile); "apply to all hosts" runs every host in parallel. ----

private val OPT_EFFORTS get() = Store.EFFORTS

private fun JSONObject?.sv(k: String): String =
    this?.opt(k)?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()

private fun JSONObject?.entry(): Pair<String?, String?> =
    (this?.sv("provider")?.ifBlank { null }) to (this?.sv("model")?.ifBlank { null })

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)

/** Outlined button over a dropdown; options = (value, label). */
@Composable
internal fun SettingsChoice(current: String, options: List<Pair<String, String>>, modifier: Modifier = Modifier.fillMaxWidth(), onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(options.firstOrNull { it.first == current }?.second ?: current, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (v, label) -> DropdownMenuItem(text = { Text((if (v == current) "\u2713 " else "") + label) }, onClick = { open = false; onPick(v) }) }
        }
    }
}

private fun ChatController.effortOpts(): List<Pair<String, String>> =
    OPT_EFFORTS.map { it to it.ifBlank { tr("default_", "Default") } }

/** Model picker over the hub's model list ((provider, model); null/null = server default). */
@Composable
private fun ModelPick(hub: ChatController, value: Pair<String?, String?>, label: String, onPick: (String?, String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val opts = hub.proj.modelOptions
    val expanded = remember(open) { mutableStateMapOf<String, Boolean>() }
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(value.second ?: hub.tr("server_default", "Server default"), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(open, { open = false }) {
                DropdownMenuItem(text = { Text(hub.tr("server_default", "Server default")) }, onClick = { open = false; onPick(null, null) })
                if (opts == null) DropdownMenuItem(text = { Text(hub.tr("loading_models", "Loading models...")) }, onClick = {}, enabled = false)
                // Collapsed per provider (like the phone); the provider holding the current pick is highlighted.
                opts?.choices?.groupBy { it.providerName }?.forEach { (prov, ms) ->
                    val isCur = value.second != null && ms.any { it.provider == value.first && it.model == value.second }
                    val isOpen = expanded[prov] == true
                    DropdownMenuItem(
                        text = { Text((if (isOpen) "▾ " else "▸ ") + prov + "  (" + ms.size + ")", style = MaterialTheme.typography.labelLarge,
                            color = if (isCur) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                        onClick = { expanded[prov] = !isOpen })
                    if (isOpen) ms.forEach { m ->
                        val sel = isCur && m.provider == value.first && m.model == value.second
                        DropdownMenuItem(text = { Text(m.model, color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 40.dp, end = 12.dp),
                            onClick = { open = false; onPick(m.provider, m.model) })
                    }
                }
            }
        }
    }
}

@Composable
private fun HostSelector(hub: ChatController, host: String, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        hub.conn.registry.hosts().forEach { h ->
            FilterChip(selected = host == h.id, onClick = { onPick(h.id) }, label = { Text(hub.admHostName(h.id)) })
        }
    }
}

@Composable
private fun Err(text: String?) {
    if (text != null) Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

// ---------------------------------------------------------------- entry point

/** Body pieces for the grouped Settings menu: [group] is a phone group id ("conn", "push", "look", "chat", "model"). */
@Composable
internal fun SettingsParityGroup(group: String, hub: ChatController, store: DesktopStore) {
    when (group) {
        "conn" -> ConnectionSection(hub, store)
        "push" -> PushSection(hub, store)
        "look" -> DisplaySection(hub, store)
        "chat" -> PerHostSettings(hub, "chat")
        "model" -> { EffortDefaultSection(hub, store); PerHostSettings(hub, "model") }
    }
}

// ---------------------------------------------------------------- connection / reply notify

@Composable
private fun ConnectionSection(hub: ChatController, store: DesktopStore) {
    var lan by remember { mutableStateOf(store.allowLan) }
    var reply by remember { mutableStateOf(store.replyNotifyOn()) }
    var confirm by remember { mutableStateOf(false) }
    Title(hub.tr("desk_set_connection", "Connection and notifications"))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(hub.tr("allow_lan", "Allow plain HTTP on the local network"), style = MaterialTheme.typography.bodyMedium)
            Text(hub.tr("allow_lan_help", ""), style = MaterialTheme.typography.bodySmall)
        }
        Switch(lan, { on -> if (on) confirm = true else { lan = false; store.allowLan = false } })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(hub.tr("reply_notify", "Reply notifications"), style = MaterialTheme.typography.bodyMedium)
            Text(hub.tr("reply_notify_help", ""), style = MaterialTheme.typography.bodySmall)
        }
        Switch(reply, { reply = it; store.setReplyNotifyOn(it) })
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text(hub.tr("allow_lan", "Allow plain HTTP on the local network")) },
        text = { Text(hub.tr("allow_lan_warn", "")) },
        confirmButton = { TextButton(onClick = { confirm = false; lan = true; store.allowLan = true }) { Text(hub.tr("allow_lan_ok", "I understand, enable")) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(hub.tr("cancel", "Cancel")) } })
}

// ---------------------------------------------------------------- default effort

@Composable
private fun EffortDefaultSection(hub: ChatController, store: DesktopStore) {
    var eff by remember { mutableStateOf(store.defaultEffort()) }
    Title(hub.tr("default_effort", "Default thinking effort"))
    Text(hub.tr("default_effort_info", ""), style = MaterialTheme.typography.bodySmall)
    SettingsChoice(eff, hub.effortOpts()) { eff = it; store.setDefaultEffort(it) }
}

// ---------------------------------------------------------------- clock / font size

@Composable
private fun DisplaySection(hub: ChatController, store: DesktopStore) {
    var clock by remember { mutableStateOf(store.clock.let { if (it == "auto") "system" else it }) }
    var pct by remember { mutableStateOf((store.fontScale * 100).toInt().toFloat()) }
    Title(hub.tr("clock_format", "Time format"))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("system" to hub.tr("clock_system", "Follow system"), "12" to hub.tr("clock_12", "12-hour"), "24" to hub.tr("clock_24", "24-hour")).forEach { (id, label) ->
            FilterChip(selected = clock == id, onClick = { clock = id; store.clock = id }, label = { Text(label) })
        }
    }
    Text(hub.tr("font_size", "Text size: %1\$d%%", pct.toInt()), style = MaterialTheme.typography.labelLarge)
    Slider(pct, { pct = it }, valueRange = 50f..150f, onValueChangeFinished = { hub.chooseFontScale(pct.toInt() / 100f) }, modifier = Modifier.fillMaxWidth())
    Text(hub.tr("font_preview", "Preview: The quick brown fox"), fontSize = (14f * pct / 100f).sp)
}

// ---------------------------------------------------------------- per-host settings (host selector)

@Composable
private fun PerHostSettings(hub: ChatController, part: String = "all") {
    val hosts = hub.conn.registry.hosts()
    var host by remember { mutableStateOf(hosts.firstOrNull()?.id.orEmpty()) }
    if (hosts.none { it.id == host }) host = hosts.firstOrNull()?.id.orEmpty()
    if (host.isBlank()) return
    val p = hub.proj
    LaunchedEffect(host) {
        p.loadCtxSettings(hostId = host); p.loadModelSettings(hostId = host, profile = hub.defaultProfileOf(host))
        p.loadDelegSettings(hostId = host)
        if (p.modelOptions == null) p.loadMeta()
    }
    Title(hub.tr("desk_set_pc_settings", "PC settings (per host)"))
    HostSelector(hub, host) { host = it }
    if (part == "all" || part == "chat") ContextBlock(hub, host)
    if (part == "all" || part == "model") {
        ModelBlock(hub, host)
        DelegationBlock(hub, host)
        AdvancedDelegationBlock(hub, host)
    }
}

private val CTX_FIELDS = listOf("compression_model" to "ctx_comp_model", "compression_provider" to "ctx_comp_provider",
    "context_length" to "ctx_length", "threshold" to "ctx_threshold", "target_ratio" to "ctx_target", "protect_last_n" to "ctx_keep_last")

@Composable
private fun ContextBlock(hub: ChatController, host: String) {
    val p = hub.proj
    val cur = p.ctxSettings
    val edit = remember(cur, host) { mutableStateMapOf<String, String>().apply { CTX_FIELDS.forEach { (k, _) -> put(k, cur.sv(k)) } } }
    val scope = rememberCoroutineScope()
    Text(hub.tr("ctx_all_profiles", "Context settings"), style = MaterialTheme.typography.titleSmall)
    if (p.ctxBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Err(p.ctxError)
    if (cur != null) {
        ModelPick(hub, edit["compression_provider"]?.ifBlank { null }.let { it to edit["compression_model"]?.ifBlank { null } }, hub.tr("ctx_comp_model", "Compression model")) { pv, m ->
            edit["compression_provider"] = pv.orEmpty(); edit["compression_model"] = m.orEmpty() }
        CTX_FIELDS.filter { it.first != "compression_model" && it.first != "compression_provider" }.forEach { (k, label) ->
            OutlinedTextField(edit[k].orEmpty(), { edit[k] = it }, label = { Text(hub.tr(label, k)) }, singleLine = true,
                enabled = !p.ctxBusy, modifier = Modifier.fillMaxWidth())
        }
        fun diff(): JSONObject {
            val o = JSONObject()
            CTX_FIELDS.forEach { (k, _) -> val v = edit[k].orEmpty().trim(); if (v != cur.sv(k)) o.put(k, if (v.isEmpty()) JSONObject.NULL else v) }
            return o
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !p.ctxBusy, onClick = { val o = diff(); if (o.length() > 0) p.loadCtxSettings(o, host) }) { Text(hub.tr("save", "Save")) }
            OutlinedButton(enabled = !p.ctxBusy, onClick = {
                val o = diff()
                if (o.length() > 0) scope.launch { hub.conn.registry.hosts().map { h -> p.loadCtxSettings(JSONObject(o.toString()), h.id) }.joinAll() }
            }) { Text(hub.tr("desk_apply_all_hosts", "Apply to all hosts")) }
        }
    }
}

@Composable
private fun ModelBlock(hub: ChatController, host: String) {
    val p = hub.proj
    val cur = p.modelSettings
    val ctx = p.ctxSettings
    val prof = hub.defaultProfileOf(host)
    fun ctxStr(k: String) = ctx.sv(k).ifBlank { null }
    var comp by remember(ctx, host) { mutableStateOf(ctxStr("compression_provider") to ctxStr("compression_model")) }
    val compInAux = cur?.optJSONObject("auxiliary")?.has("compression") == true
    val slots = remember(cur, host) { mutableStateMapOf<String, Pair<String?, String?>>().apply {
        put("main", cur?.optJSONObject("main").entry()); put("delegation", cur?.optJSONObject("delegation").entry())
        cur?.optJSONObject("auxiliary")?.let { aux -> aux.keys().forEach { t -> put("aux:$t", aux.optJSONObject(t).entry()) } }
    } }
    val effs = remember(cur, host) { mutableStateMapOf<String, String>().apply {
        put("main", cur?.optJSONObject("main").sv("reasoning_effort").ifBlank { hub.store.effortFor(host) })
        put("delegation", cur?.optJSONObject("delegation").sv("reasoning_effort"))
        put("aux:compression", cur?.optJSONObject("auxiliary")?.optJSONObject("compression").sv("reasoning_effort"))
        cur?.optJSONObject("auxiliary")?.let { aux -> aux.keys().forEach { t -> put("aux:$t", aux.optJSONObject(t).sv("reasoning_effort")) } }
    } }
    var saving by remember { mutableStateOf(false) }
    var confirmAllHosts by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val busy = saving || p.modelBusy
    Text(hub.tr("models_this_host", "Default models for host %1\$s", hub.admHostName(host)), style = MaterialTheme.typography.bodySmall)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Err(p.modelError)
    if (cur == null) return

    @Composable fun Slot(slot: String, label: String, pick: Pair<String?, String?>, onPick: (String?, String?) -> Unit) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1.4f)) { ModelPick(hub, pick, label, onPick) }
            Column(Modifier.weight(1f)) {
                Text(hub.tr("effort_short", "Thinking"), style = MaterialTheme.typography.bodySmall)
                SettingsChoice(effs[slot].orEmpty(), hub.effortOpts()) { e -> effs[slot] = e; if (slot == "main") hub.store.setEffortFor(host, e) }
            }
        }
    }
    Slot("main", hub.tr("model_main", "Main model"), slots["main"] ?: (null to null)) { pv, m -> slots["main"] = pv to m }
    Slot("delegation", hub.tr("model_delegation", "Delegation model"), slots["delegation"] ?: (null to null)) { pv, m -> slots["delegation"] = pv to m }
    if (ctx != null && !compInAux) Slot("aux:compression", hub.tr("ctx_comp_model", "Compression model"), comp) { pv, m -> comp = pv to m }
    val auxKeys = slots.keys.filter { it.startsWith("aux:") }.sorted()
    if (auxKeys.isNotEmpty()) Text(hub.tr("model_auxiliary", "Auxiliary models"), style = MaterialTheme.typography.titleSmall)
    auxKeys.forEach { k -> Slot(k, k.removePrefix("aux:"), slots[k] ?: (null to null)) { pv, m -> slots[k] = pv to m } }

    fun entryJson(slot: String, e: Pair<String?, String?>?) = JSONObject()
        .put("model", e?.second?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
        .put("provider", e?.first?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
        .put("reasoning_effort", effs[slot]?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
    fun body(): JSONObject {
        val o = JSONObject()
        o.put("main", entryJson("main", slots["main"])); o.put("delegation", entryJson("delegation", slots["delegation"]))
        val aux = JSONObject()
        slots.keys.filter { it.startsWith("aux:") }.forEach { k -> aux.put(k.removePrefix("aux:"), entryJson(k, slots[k])) }
        if (!compInAux && ctx != null) aux.put("compression", JSONObject().put("reasoning_effort", effs["aux:compression"]?.takeIf { it.isNotBlank() } ?: JSONObject.NULL))
        return o.put("auxiliary", aux)
    }
    val compChanged = ctx != null && !compInAux && (comp.first != ctxStr("compression_provider") || comp.second != ctxStr("compression_model"))
    val compBody = JSONObject().put("compression_provider", comp.first ?: JSONObject.NULL).put("compression_model", comp.second ?: JSONObject.NULL)
    fun save(hosts: List<String>, all: Boolean) {
        saving = true
        scope.launch {
            try {
                // Every host in parallel (each host's own default profile; all=true also writes its other profiles).
                hosts.map { h -> launch {
                    p.loadModelSettings(JSONObject(body().toString()), hub.defaultProfileOf(h), all, h).join()
                    p.loadMeta(h, hub.defaultProfileOf(h)).join()
                    if (compChanged) p.loadCtxSettings(JSONObject(compBody.toString()), h).join()
                } }.joinAll()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { p.modelError = e.message ?: e.javaClass.simpleName
            } finally { saving = false }
        }
    }
    // Default models are written to every profile of the host: there is no separate "apply to all" action.
    Button(enabled = !busy, onClick = { save(listOf(host), true) }, modifier = Modifier.fillMaxWidth()) { Text(hub.tr("save", "Save")) }
    OutlinedButton(enabled = !busy, onClick = { confirmAllHosts = true }, modifier = Modifier.fillMaxWidth()) { Text(hub.tr("desk_apply_all_hosts", "Apply to all hosts")) }
    if (confirmAllHosts) AlertDialog(onDismissRequest = { confirmAllHosts = false }, title = { Text(hub.tr("desk_apply_all_hosts", "Apply to all hosts")) },
        text = { Text(hub.tr("models_apply_all_confirm", "Overwrite the model settings of every profile with the ones shown here?")) },
        confirmButton = { TextButton(onClick = { confirmAllHosts = false; save(hub.conn.registry.hosts().map { it.id }, true) }) { Text(hub.tr("save", "Save")) } },
        dismissButton = { TextButton(onClick = { confirmAllHosts = false }) { Text(hub.tr("cancel", "Cancel")) } })
}

@Composable
private fun DelegationBlock(hub: ChatController, host: String) {
    val p = hub.proj
    val cur = p.delegSettings
    val fields = listOf("max_concurrent_children" to "deleg_max_children", "max_spawn_depth" to "deleg_max_depth", "child_timeout_seconds" to "deleg_child_timeout")
    val edit = remember(cur, host) { mutableStateMapOf<String, String>().apply { fields.forEach { (k, _) -> put(k, cur.sv(k)) } } }
    var effort by remember(cur, host) { mutableStateOf(cur.sv("reasoning_effort")) }
    val scope = rememberCoroutineScope()
    Text(hub.tr("deleg_title", "Delegation (sub-agents)"), style = MaterialTheme.typography.titleSmall)
    Text(hub.tr("deleg_info", ""), style = MaterialTheme.typography.bodySmall)
    if (p.delegBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Err(p.delegError)
    if (cur == null) return
    fields.forEach { (k, label) ->
        OutlinedTextField(edit[k].orEmpty(), { edit[k] = it }, label = { Text(hub.tr(label, k)) }, singleLine = true, enabled = !p.delegBusy, modifier = Modifier.fillMaxWidth())
    }
    Text(hub.tr("deleg_effort", "Sub-agent thinking effort"), style = MaterialTheme.typography.bodySmall)
    SettingsChoice(effort, hub.effortOpts()) { effort = it }
    fun build(): JSONObject? {
        val o = JSONObject().put("reasoning_effort", if (effort.isBlank()) JSONObject.NULL else effort)
        for ((k, _) in fields) {
            val v = edit[k].orEmpty().trim()
            if (v.isEmpty()) { o.put(k, JSONObject.NULL); continue }
            val n: Any? = if (k == "child_timeout_seconds") v.toDoubleOrNull() else v.toIntOrNull()
            if (n == null) { p.delegError = hub.tr("deleg_bad_number", "Enter a valid number"); return null }
            o.put(k, n)
        }
        return o
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !p.delegBusy, onClick = { build()?.let { p.loadDelegSettings(it, host) } }) { Text(hub.tr("save", "Save")) }
        OutlinedButton(enabled = !p.delegBusy, onClick = {
            build()?.let { o -> scope.launch { hub.conn.registry.hosts().map { h -> p.loadDelegSettings(JSONObject(o.toString()), h.id) }.joinAll() } }
        }) { Text(hub.tr("desk_apply_all_hosts", "Apply to all hosts")) }
    }
}

// ---------------------------------------------------------------- advanced delegation (routing editor)

@Composable
private fun AdvancedDelegationBlock(hub: ChatController, host: String) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Text((if (open) "\u25BE  " else "\u25B8  ") + hub.tr("advdeleg_title", "Advanced delegation"), modifier = Modifier.weight(1f))
    }
    if (open) AdvancedDelegationBody(hub, host)
}

@Composable
private fun AdvancedDelegationBody(hub: ChatController, host: String) {
    val p = hub.proj
    val profiles = hub.profilesOf(host)
    var sel by remember(host) { mutableStateOf(hub.defaultProfileOf(host)) }
    if (sel !in profiles) sel = profiles.first()
    LaunchedEffect(host, sel) { p.loadAdvDeleg(sel, null, host) }
    val cur = p.advDeleg
    val ready = cur != null && cur.optString("profile") == sel
    val defLbl = hub.tr("default_", "Default")
    val noneLbl = hub.tr("advdeleg_none", "None")
    val others = cur?.optJSONArray("others")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    val allProfiles = listOf(sel) + others.filter { it != sel }
    val effortKeys = cur?.optJSONArray("efforts")?.let { a -> (0 until a.length()).map { a.optString(it) } }?.takeIf { it.isNotEmpty() }
        ?: listOf("none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra")
    val effortOpts = listOf("" to defLbl) + effortKeys.map { it to it }
    val tierOpts = listOf("" to defLbl, "normal" to hub.tr("advdeleg_tier_normal", "Normal"), "fast" to hub.tr("advdeleg_tier_fast", "Fast"),
        "ultrafast" to hub.tr("advdeleg_tier_ultrafast", "Ultra fast"))
    val mm = cur?.optJSONObject("model_map")
    val pr = cur?.optJSONObject("profile_routes")
    var mode by remember(cur) { mutableStateOf(cur?.optString("mode").orEmpty().ifBlank { "default" }) }
    val routes = remember(cur) { mutableStateListOf<JSONObject>().apply {
        mm?.optJSONArray("options")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(JSONObject(it.toString())) } } } }
    var routeDefault by remember(cur) { mutableStateOf(mm?.optString("default").orEmpty()) }
    val profs = remember(cur) { mutableStateMapOf<String, String>().apply {
        pr?.optJSONArray("profiles")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { put(it.optString("name"), it.optString("description")) } } } }
    var profDefault by remember(cur) { mutableStateOf(pr?.optString("default").orEmpty()) }
    var dlg by remember { mutableStateOf<Pair<Int, JSONObject>?>(null) }
    var confirmAll by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun body(all: Boolean): JSONObject {
        val opts = JSONArray(); routes.forEach { opts.put(it) }
        val names = routes.map { it.optString("name") }
        val profArr = JSONArray(); val profNames = profs.keys.toList()
        profNames.forEach { n -> profArr.put(JSONObject().put("name", n).put("description", profs[n].orEmpty())) }
        return JSONObject().put("mode", mode)
            .put("model_map", JSONObject().put("options", opts).put("default", if (routeDefault in names) routeDefault else ""))
            .put("profile_routes", JSONObject().put("profiles", profArr).put("default", if (profDefault in profNames) profDefault else ""))
            .put("all_profiles", all)
    }

    Text(hub.tr("advdeleg_info", ""), style = MaterialTheme.typography.bodySmall)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        profiles.forEach { n -> FilterChip(selected = sel == n, onClick = { sel = n }, label = { Text(n) }) }
    }
    if (p.advBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Err(p.advError)
    if (!ready) return
    Text(hub.tr("advdeleg_mode", "Mode"), style = MaterialTheme.typography.bodySmall)
    SettingsChoice(mode, listOf("default" to hub.tr("advdeleg_mode_default", "Default"), "model_map" to hub.tr("advdeleg_mode_model", "Model routes"),
        "profile_routes" to hub.tr("advdeleg_mode_profile", "Profile routes"))) { mode = it }
    if (mode == "model_map") {
        Text(hub.tr("advdeleg_routes", "Model routes"), style = MaterialTheme.typography.titleSmall)
        if (routes.isEmpty()) Text(hub.tr("advdeleg_no_routes", "No routes yet."), style = MaterialTheme.typography.bodySmall)
        routes.forEachIndexed { i, r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.optString("name"), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(r.optString("description"), style = MaterialTheme.typography.bodySmall)
                    Text(listOf(r.optString("provider"), r.optString("model")).filter { it.isNotBlank() }.joinToString(" \u00B7 "), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { dlg = i to JSONObject(r.toString()) }) { Text(hub.tr("advdeleg_edit", "Edit")) }
                TextButton(onClick = { if (routeDefault == r.optString("name")) routeDefault = ""; routes.removeAt(i) }) { Text(hub.tr("advdeleg_delete", "Delete")) }
            }
        }
        OutlinedButton(onClick = { dlg = -1 to JSONObject() }) { Text(hub.tr("advdeleg_add_route", "Add route")) }
        Text(hub.tr("advdeleg_default_route", "Default route"), style = MaterialTheme.typography.bodySmall)
        SettingsChoice(routeDefault, listOf("" to noneLbl) + routes.map { it.optString("name") to it.optString("name") }) { routeDefault = it }
    }
    if (mode == "profile_routes") {
        Text(hub.tr("advdeleg_profiles", "Profile routes"), style = MaterialTheme.typography.titleSmall)
        allProfiles.forEach { n ->
            val on = n in profs
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = on, onCheckedChange = { c -> if (c) profs[n] = profs[n] ?: "" else { profs.remove(n); if (profDefault == n) profDefault = "" } })
                Text(n, style = MaterialTheme.typography.bodyMedium)
            }
            if (on) OutlinedTextField(profs[n].orEmpty(), { profs[n] = it }, label = { Text(hub.tr("advdeleg_profile_desc", "Description")) },
                singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        Text(hub.tr("advdeleg_profile_default", "Default profile"), style = MaterialTheme.typography.bodySmall)
        SettingsChoice(profDefault, listOf("" to noneLbl) + profs.keys.toList().map { it to it }) { profDefault = it }
    }
    Text(hub.tr("advdeleg_save_note", ""), style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !p.advBusy, onClick = { p.loadAdvDeleg(sel, body(false), host) }) { Text(hub.tr("save", "Save")) }
        OutlinedButton(enabled = !p.advBusy, onClick = { confirmAll = true }) { Text(hub.tr("advdeleg_apply_all", "Apply to all profiles")) }
    }
    dlg?.let { (idx, start) ->
        RouteDialog(hub, start, effortOpts, tierOpts, onDone = { r ->
            if (idx < 0) routes.add(r) else {
                val old = routes[idx].optString("name"); routes[idx] = r
                if (routeDefault == old) routeDefault = r.optString("name")
            }
            dlg = null
        }, onDismiss = { dlg = null })
    }
    if (confirmAll) AlertDialog(onDismissRequest = { confirmAll = false }, title = { Text(hub.tr("advdeleg_apply_all_title", "Apply to all profiles?")) },
        text = { Text(hub.tr("advdeleg_apply_all_text", "")) },
        confirmButton = { TextButton(onClick = { confirmAll = false; p.loadAdvDeleg(sel, body(true), host) }) { Text(hub.tr("advdeleg_apply", "Apply")) } },
        dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(hub.tr("cancel", "Cancel")) } })
}

@Composable
private fun RouteDialog(hub: ChatController, start: JSONObject, effortOpts: List<Pair<String, String>>, tierOpts: List<Pair<String, String>>,
                        onDone: (JSONObject) -> Unit, onDismiss: () -> Unit) {
    val isNew = start.length() == 0
    var name by remember { mutableStateOf(start.optString("name")) }
    var desc by remember { mutableStateOf(start.optString("description")) }
    var pair by remember { mutableStateOf(start.optString("provider").ifBlank { null } to start.optString("model").ifBlank { null }) }
    var effort by remember { mutableStateOf(start.optString("reasoning_effort")) }
    var tier by remember { mutableStateOf(start.optString("service_tier")) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (isNew) hub.tr("advdeleg_route_new", "New route") else hub.tr("advdeleg_route_edit", "Edit route")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(hub.tr("advdeleg_route_name", "Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it }, label = { Text(hub.tr("advdeleg_route_desc", "Description")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ModelPick(hub, pair, hub.tr("advdeleg_route_model", "Model")) { pv, m -> pair = pv?.takeIf { it.isNotBlank() } to m?.takeIf { it.isNotBlank() } }
                Text(hub.tr("advdeleg_effort", "Thinking effort"), style = MaterialTheme.typography.bodySmall)
                SettingsChoice(effort, effortOpts) { effort = it }
                Text(hub.tr("advdeleg_tier", "Service tier"), style = MaterialTheme.typography.bodySmall)
                SettingsChoice(tier, tierOpts) { tier = it }
                Err(err)
            }
        },
        confirmButton = { TextButton(onClick = {
            val n = name.trim(); val d = desc.trim(); val pv = pair.first.orEmpty().trim(); val md = pair.second.orEmpty().trim()
            if (n.isEmpty() || d.isEmpty() || pv.isEmpty() || md.isEmpty()) { err = hub.tr("advdeleg_need_fields", "Fill in name, description and model"); return@TextButton }
            val r = JSONObject(start.toString())
            r.put("name", n); r.put("description", d); r.put("provider", pv); r.put("model", md)
            if (effort.isBlank()) r.remove("reasoning_effort") else r.put("reasoning_effort", effort)
            if (tier.isBlank()) r.remove("service_tier") else r.put("service_tier", tier)
            onDone(r)
        }) { Text(hub.tr("save", "Save")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(hub.tr("cancel", "Cancel")) } })
}

// ---------------------------------------------------------------- push (ntfy)

private val PUSH_TOPIC_RE = Regex("[-_A-Za-z0-9]{1,64}")
private val PUSH_URL_RE = Regex("https?://[^\\s/?#]+[^\\s?#]*")
private const val TOPIC_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
private fun randomTopic(): String { val r = java.security.SecureRandom(); return (1..24).map { TOPIC_CHARS[r.nextInt(TOPIC_CHARS.length)] }.joinToString("") }

/** Push (ntfy) settings: stored in the desktop store, copied to the PC relay of the active host like on the phone;
 *  the desktop's own subscriber (NtfyDesktop) reads the same values. */
@Composable
private fun PushSection(hub: ChatController, st: DesktopStore) {
    val p = hub.proj
    var enabled by remember { mutableStateOf(st.pushEnabled) }
    var url by remember { mutableStateOf(st.pushUrl) }
    var topic by remember { mutableStateOf(st.pushTopic) }
    val kinds = remember { mutableStateMapOf<String, Boolean>().apply { Store.PUSH_KINDS.forEach { put(it, st.pushKindOn(it)) } } }
    var urlErr by remember { mutableStateOf<String?>(null) }
    var topicErr by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { p.loadPush() }
    LaunchedEffect(p.pushCfg) {
        enabled = st.pushEnabled; url = st.pushUrl; topic = st.pushTopic
        Store.PUSH_KINDS.forEach { kinds[it] = st.pushKindOn(it) }
    }
    fun commitUrl() {
        val u = url.trim().trimEnd('/')
        if (u == st.pushUrl) { urlErr = null; return }
        if (!PUSH_URL_RE.matches(u)) { urlErr = hub.tr("pushui_url_bad", "Invalid URL"); return }
        urlErr = null; st.pushUrl = u; url = u; p.savePush()
    }
    fun commitTopic() {
        val v = topic.trim()
        if (v == st.pushTopic) { topicErr = null; return }
        if (v.isNotEmpty() && !PUSH_TOPIC_RE.matches(v)) { topicErr = hub.tr("pushui_topic_bad", "Invalid topic"); return }
        topicErr = null; st.pushTopic = v; topic = v; p.savePush()
    }
    Title(hub.tr("pushui_title", "Push notifications (ntfy)"))
    Text(hub.tr("pushui_info", ""), style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(hub.tr("pushui_enable", "Enable push"), modifier = Modifier.weight(1f))
        Switch(enabled, { on ->
            if (on && topic.isBlank()) { topic = randomTopic(); st.pushTopic = topic }
            enabled = on; st.pushEnabled = on; p.savePush()
        })
    }
    OutlinedTextField(url, { url = it; urlErr = null }, label = { Text(hub.tr("pushui_url", "ntfy server")) }, singleLine = true, enabled = !p.pushBusy,
        isError = urlErr != null, supportingText = { urlErr?.let { Text(it) } }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(topic, { topic = it; topicErr = null }, label = { Text(hub.tr("pushui_topic", "Topic")) }, singleLine = true, enabled = !p.pushBusy,
        isError = topicErr != null, supportingText = { topicErr?.let { Text(it) } }, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !p.pushBusy, onClick = { commitUrl(); commitTopic() }) { Text(hub.tr("save", "Save")) }
        OutlinedButton(enabled = !p.pushBusy, onClick = { topicErr = null; topic = randomTopic(); st.pushTopic = topic; p.savePush() }) {
            Text(hub.tr("pushui_topic_random", "Random topic")) }
    }
    Text(hub.tr("pushui_events", "Events"), style = MaterialTheme.typography.bodyMedium)
    listOf("reply" to "pushui_kind_reply", "approval" to "pushui_kind_approval", "cron" to "pushui_kind_cron", "subagent" to "pushui_kind_subagent").forEach { (k, label) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(hub.tr(label, k), modifier = Modifier.weight(1f))
            Switch(kinds[k] == true, { on -> kinds[k] = on; st.setPushKindOn(k, on); p.savePush() }, enabled = !p.pushBusy)
        }
    }
    OutlinedButton(onClick = { p.testPush() }, enabled = enabled && topic.isNotBlank() && !p.pushBusy) { Text(hub.tr("pushui_test", "Send test")) }
    if (p.pushBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
    p.pushTestResult?.let { Text(hub.tr("pushui_test_ok", "Test sent (HTTP %1\$d)", it), style = MaterialTheme.typography.bodySmall) }
    Err(p.pushError)
}
