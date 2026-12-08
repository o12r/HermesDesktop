package dev.oscar.hermes.desktop

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// ---- Detail pages / dialogs of the desktop Admin page (port of Android AdminSkillsPlugins.kt + ToggleDialog). ----

/** Admin page state kept across navigation (process lifetime): host, section and the profile picked per host. */
internal object AdminPrefs {
    var host by mutableStateOf("")
    var section by mutableStateOf("skills")
    /** hostId -> picked profile; missing or "" = All profiles (the first open starts on ALL, like the phone). */
    val profile = mutableStateMapOf<String, String>()
    /** Bumped by the unified Refresh button of the top bar. */
    var refresh by mutableStateOf(0)
}

/** A skill opened in the detail page: [row] is its Installed row, or the hub search result when [installed] is false. */
internal class AdmSkillTarget(val name: String, val row: JSONObject, val installed: Boolean)

@Composable
internal fun AdmFlag(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.16f), contentColor = color, shape = RoundedCornerShape(6.dp), modifier = Modifier.padding(start = 6.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
internal fun AdmTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
}

@Composable
internal fun AdmMuted(text: String, maxLines: Int = 3) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun AdmErrorText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun AdmCheckRow(checked: Boolean, label: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 6.dp))
    }
}

/** Centered spinner (+ optional caption). */
@Composable
internal fun AdmLoading(caption: String? = null) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator()
            caption?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Centered message with an optional Retry button. */
@Composable
internal fun AdmCenterMessage(text: String, error: Boolean, retryLabel: String? = null, onRetry: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyMedium,
            color = if (error) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        if (retryLabel != null) Button(onClick = onRetry) { Text(retryLabel) }
    }
}

/** Error text of a failed load: the 503 "dashboard still starting" hint or the message. */
internal fun ChatController.admLoadError(err: String): String =
    if (err.contains("still starting", ignoreCase = true) || err.contains("503")) tr("admin_starting", "The dashboard is still starting on the PC \u2014 retry in a moment.")
    else tr("admin_error", "Could not load: %1\$s", err)

/** Small (i) button opening a text dialog. */
@Composable
internal fun AdmInfoIcon(hub: ChatController, title: String, text: String) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, Modifier.size(28.dp)) {
        Icon(Icons.Default.Info, title, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { open = false }) { Text(hub.tr("ok", "OK")) } })
}

/** The "write in flight / last error / done n of m" footer of the detail pages. */
@Composable
private fun AdmWriteFooter(hub: ChatController, showDone: Boolean) {
    val ctl = hub.skp
    if (ctl.busy) Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        AdmMuted(hub.tr("skl_busy", "Working on the PC. This can take up to two minutes."), 2)
    }
    val err = ctl.error
    if (!ctl.busy && err != null) AdmErrorText(hub.tr("admin_error", "Could not load: %1\$s", err))
    if (showDone && !ctl.busy && err == null && ctl.lastTotal > 0) AdmMuted(hub.tr("skl_done", "Done on %1\$d of %2\$d profile(s).", ctl.lastOk, ctl.lastTotal), 1)
}

@Composable
private fun AdmBackBar(hub: ChatController, title: String, subtitle: String?, onBack: () -> Unit, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, hub.tr("back", "Back")) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing()
    }
}

// ---------------------------------------------------------------- skill detail

/**
 * One skill: rendered SKILL.md, file list with a file viewer, and install / update / uninstall (confirm first, optional
 * all-profiles scope). Installed skills also open the per-profile switches. [prof] is the profile of the page (installed
 * rows carry their own, which wins).
 */
@Composable
internal fun AdmSkillDetail(hub: ChatController, hid: String, scroll: ScrollState, shownProf: String, target: AdmSkillTarget, onBack: () -> Unit, onChanged: () -> Unit) {
    val ctl = hub.skp
    val scope = rememberCoroutineScope()
    val prof = target.row.admText("profile").ifBlank { shownProf }
    var installed by remember { mutableStateOf(target.installed) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var switches by remember { mutableStateOf(false) }
    val provenance = target.row.admText("provenance")
    val managed = provenance != "bundled"
    LaunchedEffect(target.name, prof, installed) { if (installed) ctl.loadSkillDetail(hid, target.name, prof) }
    val detail = ctl.skillDetail?.takeIf { it.optString("name") == target.name }
    val file = ctl.skillFile
    val copy = hub.tr("copy", "Copy")
    Column(Modifier.fillMaxSize()) {
        AdmBackBar(hub, target.name, if (installed) provenance.ifBlank { prof } else hub.tr("skl_not_installed_tag", "Not installed"), onBack) {
            AdmInfoIcon(hub, hub.tr("skl_detail_info_title", "Skill details"),
                hub.tr("skl_detail_info_text", "SKILL.md is shown rendered. Install, update and uninstall run the hermes CLI on the PC for the selected profile, or for all profiles when the box is ticked. Installs can take up to two minutes."))
            if (installed) OutlinedButton(onClick = { switches = true }) { Text(hub.tr("skl_switches", "Profiles")) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!installed) {
                target.row.admText("description").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(hub.tr("skl_source_trust", "Source: %1\$s \u00b7 trust: %2\$s", target.row.admText("source"), target.row.admText("trust_level")),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AdmMuted(hub.tr("skl_not_installed", "Not installed on this profile. Install it below."), 3)
            } else if (file != null) {
                OutlinedButton(onClick = { ctl.closeSkillFile() }) { Text(hub.tr("skl_back_md", "Back to SKILL.md")) }
                Text(file.path, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
                when {
                    file.error.isNotBlank() -> AdmErrorText(hub.tr("admin_error", "Could not load: %1\$s", file.error))
                    file.text.isEmpty() -> AdmLoading()
                    file.path.endsWith(".md", ignoreCase = true) -> ChatMarkdown(file.text, copy)
                    else -> ChatCodeBlock(file.path.substringAfterLast('.', ""), file.text, copy)
                }
            } else if (detail == null) {
                val e = ctl.skillDetailError
                if (e != null) AdmCenterMessage(hub.admLoadError(e), true, hub.tr("admin_retry", "Retry")) { scope.launch { ctl.loadSkillDetail(hid, target.name, prof) } }
                else AdmLoading()
            } else {
                ChatMarkdown(detail.optString("markdown"), copy)
                AdmTitle(hub.tr("skl_files", "Files"))
                val files = detail.optJSONArray("files")
                (0 until (files?.length() ?: 0)).forEach { i ->
                    val p = files?.optString(i).orEmpty()
                    if (p.isNotBlank()) Text(p, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.fillMaxWidth().clickable { scope.launch { ctl.loadSkillFile(hid, target.name, p, prof) } }.padding(vertical = 6.dp))
                }
            }
        }
        // Actions: disabled while a write is in flight; the relay can take up to two minutes per profile.
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AdmWriteFooter(hub, showDone = true)
            if (!installed) {
                Button(enabled = !ctl.busy, onClick = { dialog = "install" }) { Text(hub.tr("skl_install", "Install")) }
            } else if (managed) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(enabled = !ctl.busy, onClick = { dialog = "update" }) { Text(hub.tr("skl_update", "Update")) }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(enabled = !ctl.busy, onClick = { dialog = "uninstall" }) { Text(hub.tr("skl_uninstall", "Uninstall")) }
                }
            }
        }
    }
    if (switches && installed) {
        AdmToggleDialog(hub, hid, true, target.row, hub.profilesOf(hid).ifEmpty { listOf("default") }) { switches = false; onChanged() }
    }
    dialog?.let { kind ->
        var all by remember { mutableStateOf(false) }
        val source = target.row.admText("source")
        val trust = target.row.admText("trust_level")
        val into = if (all) hub.tr("admin_all_profiles", "All profiles") else prof
        AlertDialog(
            onDismissRequest = { if (!ctl.busy) dialog = null },
            title = { Text(when (kind) {
                "install" -> hub.tr("skl_install_title", "Install skill?")
                "update" -> hub.tr("skl_update_title", "Update skill?")
                else -> hub.tr("skl_uninstall_title", "Uninstall skill?")
            }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(when (kind) {
                        "install" -> hub.tr("skl_install_body", "Install %1\$s from %2\$s (trust: %3\$s) into %4\$s?", target.name, source, trust, into)
                        "update" -> hub.tr("skl_update_body", "Update %1\$s in %2\$s?", target.name, into)
                        else -> hub.tr("skl_uninstall_body", "Uninstall %1\$s from %2\$s?", target.name, into)
                    })
                    AdmCheckRow(all, if (kind == "install") hub.tr("skl_all_profiles_install", "Install to all profiles") else hub.tr("skl_all_profiles", "Apply to all profiles")) { all = it }
                }
            },
            confirmButton = {
                TextButton(enabled = !ctl.busy, onClick = {
                    dialog = null
                    when (kind) {
                        "install" -> ctl.installSkill(hid, target.row.admText("identifier").ifBlank { target.name }, all, prof) { installed = true; onChanged() }
                        "update" -> ctl.updateSkill(hid, target.name, all, prof) { onChanged(); scope.launch { ctl.loadSkillDetail(hid, target.name, prof) } }
                        else -> ctl.uninstallSkill(hid, target.name, all, prof) { onChanged(); onBack() }
                    }
                }) { Text(when (kind) {
                    "install" -> hub.tr("skl_install", "Install")
                    "update" -> hub.tr("skl_update", "Update")
                    else -> hub.tr("skl_uninstall", "Uninstall")
                }) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(hub.tr("cancel", "Cancel")) } })
    }
}

// ---------------------------------------------------------------- plugin detail

/** Plugin detail: manifest, README, registered items, files; remove with confirm and all-profiles scope. */
@Composable
internal fun AdmPluginDetail(hub: ChatController, hid: String, scroll: ScrollState, prof: String, name: String, onBack: () -> Unit) {
    val ctl = hub.skp
    val scope = rememberCoroutineScope()
    var confirmRemove by remember { mutableStateOf(false) }
    LaunchedEffect(name, prof) { ctl.loadPluginDetail(hid, name, prof) }
    val d = ctl.pluginDetail?.takeIf { it.optString("name") == name }
    val copy = hub.tr("copy", "Copy")
    Column(Modifier.fillMaxSize()) {
        AdmBackBar(hub, name, prof, onBack) {
            AdmInfoIcon(hub, hub.tr("plg_detail_info_title", "Plugin details"),
                hub.tr("plg_detail_info_text", "Shows the plugin.yaml manifest, README, registered items and files of the installed plugin."))
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val e = ctl.pluginDetailError
            when {
                d == null && e != null -> AdmCenterMessage(hub.admLoadError(e), true, hub.tr("admin_retry", "Retry")) { scope.launch { ctl.loadPluginDetail(hid, name, prof) } }
                d == null -> AdmLoading()
                else -> {
                    if (d.optBoolean("dashboard")) AdmMuted(hub.tr("plg_dashboard", "Has a dashboard panel (open it on the PC)."), 1)
                    AdmTitle(hub.tr("plg_manifest", "plugin.yaml"))
                    ChatCodeBlock("yaml", d.admText("manifest"), copy)
                    AdmTitle(hub.tr("plg_registers", "Registered items"))
                    val regs = d.optJSONArray("registers")
                    if (regs == null || regs.length() == 0) AdmMuted(hub.tr("plg_no_registers", "No register_* calls found."), 2)
                    else (0 until regs.length()).forEach { i ->
                        val r = regs.optJSONObject(i) ?: return@forEach
                        Text(r.admText("kind") + "  \u00b7  " + r.admText("file"), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                    AdmTitle(hub.tr("plg_readme", "README"))
                    val readme = d.admText("readme")
                    if (readme.isBlank()) AdmMuted(hub.tr("plg_no_readme", "No README."), 1) else ChatMarkdown(readme, copy)
                    AdmTitle(hub.tr("plg_files", "Files"))
                    val files = d.optJSONArray("files")
                    (0 until (files?.length() ?: 0)).forEach { i ->
                        Text(files?.optString(i).orEmpty(), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AdmWriteFooter(hub, showDone = false)
            Button(enabled = !ctl.busy, onClick = { confirmRemove = true }) { Text(hub.tr("plg_remove", "Remove")) }
        }
    }
    if (confirmRemove) {
        var all by remember { mutableStateOf(false) }
        val into = if (all) hub.tr("admin_all_profiles", "All profiles") else prof
        AlertDialog(
            onDismissRequest = { if (!ctl.busy) confirmRemove = false },
            title = { Text(hub.tr("plg_remove_title", "Remove plugin?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hub.tr("plg_remove_body", "Remove %1\$s from %2\$s?", name, into))
                    AdmCheckRow(all, hub.tr("plg_all_profiles", "Apply to all profiles")) { all = it }
                }
            },
            confirmButton = {
                TextButton(enabled = !ctl.busy, onClick = {
                    confirmRemove = false
                    ctl.removePlugin(hid, name, all, prof) { onBack() }
                }) { Text(hub.tr("plg_remove", "Remove")) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(hub.tr("cancel", "Cancel")) } })
    }
}

// ---------------------------------------------------------------- per-profile toggle dialog

/** One profile's switch state: [enabled] is null while loading, when missing, or after a failed fetch. */
private data class AdmProfileToggle(
    val loading: Boolean = true, val enabled: Boolean? = null, val missing: Boolean = false,
    val busy: Boolean = false, val error: String = "", val toggleError: String = "")

/**
 * Detail of one skill / toolset with a Switch per profile; every change asks first, then PUTs it to the PC.
 * [isSkill] picks skills/toggle, otherwise tools/toolsets/<name>; [item] is the tapped row (name, label, description, enabled).
 */
@Composable
internal fun AdmToggleDialog(hub: ChatController, hid: String, isSkill: Boolean, item: JSONObject, profiles: List<String>, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val name = item.admText("name")
    val label = item.admText("label").ifBlank { name }
    val path = if (isSkill) "skills" else "tools/toolsets"
    val states = remember(name) { mutableStateMapOf<String, AdmProfileToggle>().also { m -> profiles.forEach { p -> m[p] = AdmProfileToggle() } } }
    var pending by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    LaunchedEffect(name, profiles) {
        coroutineScope {
            profiles.forEach { p ->
                launch {
                    val (text, err) = admDashGet(hub, hid, p, path)
                    val arr = text?.let { runCatching { JSONArray(it) }.getOrNull() }
                    val cur = states[p]
                    if (cur?.busy == true) return@launch
                    if (arr == null) { states[p] = AdmProfileToggle(loading = false, error = err ?: "invalid response"); return@launch }
                    val o = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { it.optString("name") == name }
                    states[p] = if (o == null) AdmProfileToggle(loading = false, missing = true) else AdmProfileToggle(loading = false, enabled = o.optBoolean("enabled"))
                }
            }
        }
    }
    suspend fun put(p: String, want: Boolean): String? =
        if (isSkill) admDashPut(hub, hid, p, "skills/toggle", JSONObject().put("name", name).put("enabled", want))
        else admDashPut(hub, hid, p, "tools/toolsets/" + name, JSONObject().put("enabled", want))
    fun commit(p: String, want: Boolean) {
        val targets = if (p == "*") profiles.filter { states[it]?.missing != true && states[it]?.loading != true && states[it]?.error.isNullOrBlank() } else listOf(p)
        targets.forEach { q -> states[q] = (states[q] ?: AdmProfileToggle(loading = false)).copy(busy = true, toggleError = "") }
        scope.launch {
            coroutineScope {
                targets.forEach { q ->
                    launch {
                        val err = put(q, want)
                        val now = states[q] ?: AdmProfileToggle(loading = false)
                        states[q] = now.copy(busy = false, enabled = if (err == null) want else now.enabled, toggleError = err.orEmpty())
                    }
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val on = item.optBoolean("enabled")
                    AdmFlag(if (on) hub.tr("admin_enabled", "on") else hub.tr("admin_disabled", "off"),
                        if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                }
                item.admText("description").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                AdmTitle(hub.tr("admin_profiles_switch", "Enabled per profile"))
                if (profiles.size > 1) {
                    val usable = profiles.mapNotNull { states[it] }.filter { !it.missing && it.error.isBlank() }
                    val ready = usable.isNotEmpty() && usable.none { it.loading || it.enabled == null }
                    val busyAny = usable.any { it.busy }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(hub.tr("admin_all_profiles", "All profiles"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (!ready || busyAny) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Switch(checked = usable.all { it.enabled == true }, onCheckedChange = { pending = "*" to it })
                    }
                }
                profiles.forEach { p ->
                    val st = states[p] ?: AdmProfileToggle()
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            when {
                                st.loading || st.busy -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                st.missing -> AdmMuted(hub.tr("admin_not_listed", "Not listed"), 1)
                                else -> Switch(checked = st.enabled == true, enabled = st.enabled != null, onCheckedChange = { pending = p to it })
                            }
                        }
                        if (st.error.isNotBlank()) AdmMuted(hub.tr("admin_error", "Could not load: %1\$s", st.error), 2)
                        if (st.toggleError.isNotBlank()) AdmMuted(hub.tr("admin_toggle_failed", "Could not change: %1\$s", st.toggleError), 2)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(hub.tr("admin_close", "Close")) } })
    pending?.let { (p, want) ->
        val who = if (p == "*") hub.tr("admin_all_profiles", "All profiles") else p
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(hub.tr("admin_confirm_title", "Change setting?")) },
            text = { Text(if (want) hub.tr("admin_confirm_on", "Enable %1\$s for profile %2\$s?", label, who) else hub.tr("admin_confirm_off", "Disable %1\$s for profile %2\$s?", label, who)) },
            confirmButton = { TextButton(onClick = { pending = null; commit(p, want) }) { Text(hub.tr("admin_confirm_ok", "Confirm")) } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(hub.tr("cancel", "Cancel")) } })
    }
}
