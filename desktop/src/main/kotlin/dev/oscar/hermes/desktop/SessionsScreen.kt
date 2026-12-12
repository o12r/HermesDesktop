@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)

package dev.oscar.hermes.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.material3.LinearProgressIndicator as PfProgress
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.awt.FileDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Formats
import dev.oscar.hermes.HostGroup
import dev.oscar.hermes.HostStatus
import dev.oscar.hermes.Internal
import dev.oscar.hermes.Msg
import dev.oscar.hermes.CloneSpec
import dev.oscar.hermes.Project
import dev.oscar.hermes.ProfileGroup
import dev.oscar.hermes.Session
import dev.oscar.hermes.SessionItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ---- Desktop port of the phone's SessionsScreen.kt (host -> profile -> project -> sessions). ----
// Shared logic (grouping data, actions, export-free API calls) is in :shared via ChatController.
// Strings: platform.string(key) when the Android bundle has the key, else the English fallback below.

/** Localised string; the fallback is used while the key is absent from the bundle (desktop-only copy). */
internal fun ChatController.tr(key: String, fallback: String, vararg a: Any): String {
    val s = platform.string(key, *a)
    if (s != key) return s
    return if (a.isEmpty()) fallback else String.format(fallback, *a)
}

/** Identifies one host + profile pair: every row, menu and dialog acts on its own pair. */
private data class HP(val hid: String, val prof: String)
private data class SR(val hp: HP, val s: Session)
private data class PR(val hp: HP, val p: Project)

private enum class SessAction { Pin, Export, Select, Move, Copy, Rename, Delete }
private enum class ProjAction { NewChatHere, SetDefault, Archive, ChangeFolder, Copy, Delete }
private enum class ProfAction { NewProject, NewChatHere, NewProfile, CloneProfile, Copy, Reorder }

/** What a "Copy to..." form copies: one session, one project (with its sessions) or a whole profile's content. */
private class CopySrc(val hp: HP, val sess: Session? = null, val proj: Project? = null)

private class PV(val pg: ProfileGroup, val groups: List<Pair<Project, List<SessionItem>>>)
private class HV(val hg: HostGroup, val profs: List<PV>)

/** Sub-agent rows are never shown on the sessions page (same rule as the gateway's default listing). */
private val hiddenSources = setOf("subagent", "sub-agent", "sub_agent")
private fun visibleSession(s: Session): Boolean = s.source !in hiddenSources

private fun selKey(hp: HP, id: String) = "${hp.hid}|${hp.prof}|$id"

/** Search text, Recent group and archived toggle survive switching pages (the pane leaves composition then). */
private object SessUi {
    val query = mutableStateOf("")
    val recentOpen = mutableStateOf(true)
    val showArchived = mutableStateOf(false)
}

internal fun fmtTok(n: Long): String = when {
    n >= 1_000_000 -> String.format(java.util.Locale.US, "%.1fM", n / 1_000_000.0).replace(".0M", "M")
    n >= 1_000 -> String.format(java.util.Locale.US, "%.1fk", n / 1_000.0).replace(".0k", "k")
    else -> n.toString()
}

/** Last path segment of a Windows or POSIX path. */
private fun folderName(path: String): String = path.trimEnd('\\', '/').substringAfterLast('\\').substringAfterLast('/')

/** A profile's projects with their sessions, Home last (same grouping and ordering as the phone). */
private fun sessGroupsOf(
    hub: ChatController, hid: String, pg: ProfileGroup, activeProject: String?, showArchived: Boolean,
): List<Pair<Project, List<SessionItem>>> {
    val sessions = pg.sessions.filter { visibleSession(it.session) }
    val byId = sessions.associateBy { it.session.id }
    val seen = mutableSetOf<String>()
    val list = pg.projects.filter { showArchived || !it.archived }.map { p ->
        p to p.sessionIds.mapNotNull { byId[it] }.also { l -> seen += l.map { it.session.id } }
    }
    // Not in a listed project: no project, or a hidden (archived) one. Such sessions fall to Home so none vanish.
    val rest = sessions.filter { it.session.id !in seen }
    val home = list.find { it.first.isHome }
    val homeP = home?.first
        ?: Project(if (pg.projects.isEmpty()) "__all" else "__home", "Home", null, true, false, false, emptyList())
    val order = compareByDescending<SessionItem> { hub.isSessPinned(hid, pg.profile, it.session.id) }
        .thenByDescending { it.session.lastActive ?: 0.0 }
    val homeList = (home?.second.orEmpty() + rest).distinctBy { it.session.id }.sortedWith(order)
    return list.filter { !it.first.isHome }.map { (p, l) -> p to l.sortedWith(order) }
        .sortedWith(
            compareByDescending<Pair<Project, List<SessionItem>>> { it.first.id == activeProject }
                .thenByDescending { it.second.firstOrNull()?.session?.lastActive ?: 0.0 }
        ) + listOf(homeP to homeList)
}

/** Markdown of a session: title, then **You** / **Hermes** blocks. Tool rows and MEDIA lines are dropped. */
internal fun sessionMarkdown(title: String, msgs: List<Msg>): String {
    val sb = StringBuilder("# ").append(title.ifBlank { "Hermes session" }).append("\n\n")
    for (m in msgs) {
        if (m.role != "user" && m.role != "assistant") continue
        val clean = Internal.clean(m.role, m.content) ?: continue
        val text = clean.lines().filterNot { it.trimStart().startsWith("MEDIA:") }.joinToString("\n").trim()
        if (text.isEmpty()) continue
        sb.append(if (m.role == "user") "**You**" else "**Hermes**").append("\n\n").append(text).append("\n\n")
    }
    return sb.toString()
}

private fun safeExportName(title: String): String =
    title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimEnd('.').take(80).ifBlank { "session" }

/** Text of the New chat button: where a new chat goes (project · host · profile). */
@Composable
private fun newChatLabel(hub: ChatController, target: Triple<String, String, String?>?): String {
    if (target == null || hub.needsNewChatPicker) return hub.tr("new_chat", "New chat")
    val (hid, prof, pid) = target
    val reg = hub.conn.registry
    val host = reg.host(hid)?.let { reg.displayName(it) } ?: hid
    val proj = pid?.let { id -> hub.projectsOf(hid, prof).find { it.id == id } }
    val projName = proj?.takeUnless { it.isHome }?.name ?: hub.tr("home", "Home")
    return hub.tr("new_chat_target", "New chat · %s · %s · %s", projName, host, prof)
}

/**
 * The Sessions page. Host -> profile -> project -> sessions, all collapsed at start.
 * Right-click on a row or header opens the same menu as its ⋮ button; Enter opens a session.
 */
/** Settings > Appearance: "Recent" group on top of the Sessions page (store keys showRecent, recentCount). */
object RecentPrefs {
    var show by androidx.compose.runtime.mutableStateOf(false)
    var count by androidx.compose.runtime.mutableStateOf(10)
}

@Composable
fun SessionsPane(hub: ChatController, onOpenHosts: (() -> Unit)? = null, onOpenChat: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { hub.refreshAll() }

    var query by SessUi.query
    var showArchived by SessUi.showArchived
    // Collapsed by default, keyed "hid" / "hid|prof" / "hid|prof|pid". Local to this page; nothing is persisted.
    val openHosts = remember { mutableStateMapOf<String, Boolean>() }
    val openProfiles = remember { mutableStateMapOf<String, Boolean>() }
    val openProjects = remember { mutableStateMapOf<String, Boolean>() }

    var renaming by remember { mutableStateOf<SR?>(null) }
    var deleting by remember { mutableStateOf<SR?>(null) }
    var moving by remember { mutableStateOf<SR?>(null) }
    var creating by remember { mutableStateOf<HP?>(null) }
    var profDlg by remember { mutableStateOf<Pair<HP, Boolean>?>(null) }   // (row, clone?)
    var copySrc by remember { mutableStateOf<CopySrc?>(null) }
    var deletingProject by remember { mutableStateOf<PR?>(null) }
    var changingFolder by remember { mutableStateOf<PR?>(null) }
    var picking by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var reorderHid by remember { mutableStateOf<String?>(null) }
    var anchor by remember { mutableStateOf<String?>(null) }   // last toggled row: start of a Shift range
    val listState = rememberLazyListState()
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun reqOf(k: String): FocusRequester = reqs.getOrPut(k) { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { rootFocus.requestFocus() } }

    // Multi-select works inside one host+profile pair; picking another pair drops the selection.
    var selMode by remember { mutableStateOf(false) }
    var selHp by remember { mutableStateOf<HP?>(null) }
    var sel by remember { mutableStateOf(setOf<String>()) }
    var deletingMany by remember { mutableStateOf<HP?>(null) }
    var movingMany by remember { mutableStateOf<HP?>(null) }

    val hostGroups = hub.hostGroups
    val pins = hub.sessPins.toList()           // read so the order follows pin changes
    val memo = remember { HashMap<String, Pair<List<Any?>, List<Pair<Project, List<SessionItem>>>>>() }
    val fab = hub.lastOpened()
    val q = query.trim().lowercase()
    val searching = q.isNotEmpty()
    var recentOpen by SessUi.recentOpen

    fun groupsFor(hid: String, pg: ProfileGroup): List<Pair<Project, List<SessionItem>>> {
        val key = "$hid|${pg.profile}"
        val activeOf = hub.proj.loadSnap(pg.profile, hid)?.third
        val gKey = listOf<Any?>(pg, activeOf, showArchived, pins)
        memo[key]?.takeIf { it.first == gKey }?.let { return it.second }
        return sessGroupsOf(hub, hid, pg, activeOf, showArchived).also { memo[key] = gKey to it }
    }
    fun hit(si: SessionItem): Boolean = !searching ||
        listOfNotNull(si.session.title, si.session.preview, si.session.id).any { it.lowercase().contains(q) }
    // A project whose name or folder matches shows with all of its sessions.
    fun pHit(p: Project): Boolean = searching && p.id != "__all" && !p.isHome &&
        listOfNotNull(p.name, p.path).any { it.lowercase().contains(q) }
    val views: List<HV> = hostGroups.map { hg ->
        val hid = hg.host.id
        val profs = hg.profiles.map { pg ->
            PV(pg, groupsFor(hid, pg).map { (p, l) -> p to (if (pHit(p)) l else l.filter { hit(it) }) }
                .filter { !searching || it.second.isNotEmpty() || pHit(it.first) })
        }.filter { !searching || it.groups.isNotEmpty() }
        HV(hg, profs)
    }.filter { !searching || it.profs.isNotEmpty() }

    fun pickedOf(hp: HP): List<Session> =
        hub.hostSessions["${hp.hid}|${hp.prof}"].orEmpty().filter { selKey(hp, it.id) in sel }

    // Selection is dropped when the active host changes; rows that vanished (deleted, moved away) leave it.
    val activeHidNow = hub.conn.registry.activeHostId
    LaunchedEffect(activeHidNow) { selMode = false; sel = emptySet(); anchor = null }
    val liveSel: Set<String> = selHp?.let { hp -> pickedOf(hp).map { selKey(hp, it.id) }.toSet() } ?: emptySet()
    LaunchedEffect(liveSel, selMode) {
        if (selMode && hostGroups.isNotEmpty() && !sel.all { it in liveSel }) {
            sel = sel.filter { it in liveSel }.toSet()
            if (sel.isEmpty()) { selMode = false; anchor = null }
        }
    }

    fun toggleSel(hp: HP, id: String) {
        val key = selKey(hp, id)
        if (selHp != hp) { selHp = hp; sel = emptySet() }
        sel = if (key in sel) sel - key else sel + key
        anchor = key
        if (sel.isEmpty()) selMode = false
    }

    fun recentList(): List<SessionItem> = if (RecentPrefs.show && !searching)
        hostGroups.flatMap { hg -> hg.profiles.flatMap { it.sessions } }.filter { visibleSession(it.session) }
            .sortedByDescending { it.session.lastActive ?: 0.0 }.take(RecentPrefs.count)
    else emptyList()

    /** Rows in display order: (focus key, pair, session). Keys of the Recent group start with "recent:". */
    fun navRows(): List<Triple<String, HP, Session>> {
        val out = ArrayList<Triple<String, HP, Session>>()
        if (recentOpen) for (si in recentList()) {
            val h = HP(si.hostId, si.profile)
            out += Triple("recent:" + selKey(h, si.session.id), h, si.session)
        }
        for (hv in views) {
            val hid = hv.hg.host.id
            if (!(searching || hid in hub.expandedHosts)) continue
            for (pv in hv.profs) {
                val prof = pv.pg.profile
                if (!(searching || "$hid|$prof" in hub.expandedProfiles)) continue
                val h = HP(hid, prof)
                for ((p, list) in pv.groups) {
                    val isOpen = p.id == "__all" || p.isHome || searching || hub.projectOpen(hid, prof, p.id)
                    if (isOpen) for (si in list) out += Triple(selKey(h, si.session.id), h, si.session)
                }
            }
        }
        return out
    }

    /** Up / Down: focus the neighbouring row; when it is not composed yet, scroll a little and retry once. */
    fun navigate(from: String, dir: Int) {
        val rows = navRows()
        val i = rows.indexOfFirst { it.first == from }
        val target = rows.getOrNull(i + dir)?.first ?: return
        scope.launch {
            val ok = runCatching { reqOf(target).requestFocus() }.isSuccess
            if (ok) return@launch
            listState.scrollBy(dir * 120f)
            withFrameNanos { }
            runCatching { reqOf(target).requestFocus() }
        }
    }

    fun newChat() {
        val t = hub.lastOpened()
        if (t == null || hub.needsNewChatPicker) picking = true
        else { hub.newChatAt(t.first, t.second, t.third); onOpenChat() }
    }

    fun openRow(hp: HP, s: Session) {
        if (selMode) toggleSel(hp, s.id)
        else { hub.openSession(hp.hid, hp.prof, s.id, s.title); onOpenChat() }
    }

    /** Click with modifiers: Ctrl toggles (enters multi-select), Shift selects the range from the last toggled row. */
    fun rowClick(hp: HP, s: Session, ctrl: Boolean, shift: Boolean) {
        if (shift && selHp == hp && anchor != null) {
            val order = navRows().filter { !it.first.startsWith("recent:") && it.second == hp }.map { it.first }
            val a = order.indexOf(anchor)
            val b = order.indexOf(selKey(hp, s.id))
            if (a >= 0 && b >= 0) {
                sel = sel + order.subList(minOf(a, b), maxOf(a, b) + 1)
                selMode = true
                return
            }
        }
        if (ctrl || shift) {
            if (!selMode) { selMode = true; selHp = hp; sel = emptySet() }
            toggleSel(hp, s.id)
            selMode = sel.isNotEmpty()
        } else openRow(hp, s)
    }

    /** Delete key: the whole selection while selecting, else the focused row. */
    fun deleteKey(hp: HP, s: Session) {
        val sh = selHp
        if (selMode && sh != null && pickedOf(sh).isNotEmpty()) deletingMany = sh else deleting = SR(hp, s)
    }

    fun exportSession(hp: HP, s: Session) {
        val title = s.title ?: s.preview ?: s.id
        scope.launch {
            val target = withContext(Dispatchers.IO) {
                val d = FileDialog(null as java.awt.Frame?, hub.tr("export_md", "Export as Markdown"), FileDialog.SAVE)
                d.file = safeExportName(title) + ".md"
                d.isVisible = true
                d.file?.let { f -> File(d.directory ?: "", f) }
            } ?: return@launch
            notice = hub.tr("export_working", "Exporting…")
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val msgs = hub.apiFor(hp.hid, hp.prof).messages(s.id)
                    target.apply { writeText(sessionMarkdown(title, msgs)) }
                }
            }
            res.onSuccess { f -> notice = hub.tr("export_done", "Exported to %s", f.absolutePath) }
                .onFailure { e -> notice = hub.tr("export_failed", "Export failed: %s", e.message ?: "?") }
        }
    }

    fun onSessAction(r: SR, a: SessAction) {
        when (a) {
            SessAction.Pin -> hub.setSessPinned(r.hp.hid, r.hp.prof, r.s.id, !hub.isSessPinned(r.hp.hid, r.hp.prof, r.s.id))
            SessAction.Export -> exportSession(r.hp, r.s)
            SessAction.Select -> { selHp = r.hp; sel = setOf(selKey(r.hp, r.s.id)); selMode = true }
            SessAction.Move -> moving = r
            SessAction.Copy -> copySrc = CopySrc(r.hp, sess = r.s)
            SessAction.Rename -> renaming = r
            SessAction.Delete -> deleting = r
        }
    }

    fun onProjAction(pr: PR, a: ProjAction) {
        val (hp, p) = pr
        when (a) {
            ProjAction.NewChatHere -> {
                hub.proj.newChatIn(p, hp.hid, hp.prof)
                onOpenChat()
            }
            ProjAction.SetDefault -> hub.proj.setActiveProject(if (p.id == hub.proj.loadSnap(hp.prof, hp.hid)?.third) null else p, hp.hid, hp.prof)
            ProjAction.Archive -> hub.proj.archiveProject(p, restore = p.archived, hostId = hp.hid, prof = hp.prof)
            ProjAction.ChangeFolder -> changingFolder = pr
            ProjAction.Copy -> copySrc = CopySrc(hp, proj = p)
            ProjAction.Delete -> deletingProject = pr
        }
    }

    fun onProfAction(hp: HP, a: ProfAction) {
        when (a) {
            ProfAction.NewProject -> creating = hp
            ProfAction.NewProfile -> profDlg = hp to false
            ProfAction.CloneProfile -> profDlg = hp to true
            ProfAction.Copy -> copySrc = CopySrc(hp)
            ProfAction.Reorder -> { selMode = false; sel = emptySet(); reorderHid = hp.hid }
            ProfAction.NewChatHere -> {
                hub.proj.newChatIn(null, hp.hid, hp.prof)
                onOpenChat()
            }
        }
    }

    LaunchedEffect(creating) { creating?.let { hub.pc.loadPcHome(it.hid) } }

    Column(Modifier.fillMaxSize().onKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown) false
        else if (ev.key == Key.Escape && (selMode || searching || reorderHid != null)) {
            if (reorderHid != null) reorderHid = null
            else if (selMode) { selMode = false; sel = emptySet(); anchor = null }
            else query = ""
            true
        } else if (ev.key == Key.F5 || (ev.isCtrlPressed && ev.key == Key.R)) {
            hub.refreshAll(); hub.conn.refreshSessions(); true
        } else if (ev.isCtrlPressed && ev.key == Key.F) {
            runCatching { searchFocus.requestFocus() }; true
        } else false
    }.focusRequester(rootFocus).focusable()) {
        // Phone HermesTopBar: 44dp, title (app name / "n selected"), selection actions, refresh at the end.
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (reorderHid != null) {
                Text(hub.tr("reorder_profiles", "Reorder profiles"), Modifier.weight(1f).padding(horizontal = 10.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
                TextButton(onClick = { reorderHid = null }) { Text(hub.tr("reorder_done", "Done")) }
            } else if (selMode) {
                val hp = selHp
                val n = if (hp != null) pickedOf(hp).size else 0
                IconButton(onClick = { selMode = false; sel = emptySet() }, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.Close, null) }
                Text(hub.tr("n_selected", "%d selected", n), Modifier.weight(1f).padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
                IconButton(onClick = { selHp?.let { movingMany = it } }, enabled = n > 0) {
                    Icon(Icons.Filled.Folder, hub.tr("move_to_project", "Move to project"))
                }
                IconButton(onClick = { selHp?.let { deletingMany = it } }, enabled = n > 0) {
                    Icon(Icons.Filled.Delete, hub.tr("delete", "Delete"))
                }
            } else {
                Text(hub.s("app_name"), Modifier.weight(1f).padding(horizontal = 10.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
                IconButton(onClick = { hub.refreshAll(); hub.conn.refreshSessions() }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Refresh, hub.tr("refresh", "Refresh"))
                }
            }
        }
        notice?.let { Text(it, Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.labelMedium, color = cs.primary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        if (hub.loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))

        val reorder = reorderHid
        if (reorder != null) ReorderProfiles(hub, reorder, Modifier.weight(1f).fillMaxWidth()) else
        Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            copySrc?.let { src -> item(key = "copy-form", contentType = "copy") { CopyForm(hub, src) { copySrc = null } } }
            if (hostGroups.isEmpty()) item(key = "none") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(hub.tr("desk_no_hosts", "No hosts yet. Add one on the Hosts page."), textAlign = TextAlign.Center,
                        color = cs.onSurfaceVariant)
                    if (onOpenHosts != null) Button(onClick = onOpenHosts) { Text(hub.tr("desk_open_hosts", "Open Hosts")) }
                }
            }
            item(key = "search", contentType = "search") {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).focusRequester(searchFocus),
                    placeholder = { Text(hub.tr("search_sessions", "Search chats")) }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, hub.tr("cancel", "Cancel")) } },
                    textStyle = MaterialTheme.typography.bodyMedium)
            }
            if (searching && hostGroups.isNotEmpty() && views.isEmpty()) item(key = "nomatch") {
                Text(hub.tr("sessions_no_match", "No chats match your search"), Modifier.fillMaxWidth().padding(24.dp),
                    textAlign = TextAlign.Center, color = cs.onSurfaceVariant)
            }
            if (RecentPrefs.show && !searching) {
                val recent = recentList()
                if (recent.isNotEmpty()) {
                    item(key = "recent:h", contentType = "prof") {
                        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp).height(IntrinsicSize.Min)
                            .background(cs.surface).clickable { recentOpen = !recentOpen }.padding(end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(4.dp).fillMaxHeight().background(cs.tertiary))
                            Icon(if (recentOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.padding(start = 8.dp, end = 6.dp).size(18.dp))
                            Text(hub.tr("recent_chats", "Recent chats"), style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold, color = cs.tertiary)
                        }
                        HorizontalDivider()
                    }
                    if (recentOpen) items(recent, key = { "recent:${it.hostId}|${it.profile}|${it.session.id}" }, contentType = { "sess" }) { si ->
                        val s = si.session
                        val sHp = HP(si.hostId, si.profile)
                        val rk = "recent:" + selKey(sHp, s.id)
                        RecentRow(
                            hub = hub, si = si, busy = s.id in hub.busyIds(si.hostId, si.profile),
                            pinned = hub.isSessPinned(si.hostId, si.profile, s.id), focus = reqOf(rk),
                            onOpen = { openRow(sHp, s) }, onNav = { navigate(rk, it) },
                            onDeleteKey = { deleting = SR(sHp, s) }, onAction = { onSessAction(SR(sHp, s), it) },
                        )
                    }
                }
            }
            for (hv in views) {
                val hg = hv.hg
                val hid = hg.host.id
                val hOpen = searching || hid in hub.expandedHosts
                val dim = if (hg.offline) 0.55f else 1f
                item(key = "host:$hid", contentType = "host") {
                    HostHeader(
                        name = hub.conn.registry.displayName(hg.host), status = hg.status, open = hOpen,
                        active = hid == hub.conn.registry.activeHostId, offlineLabel = hub.tr("host_offline", "offline"),
                        onToggle = { hub.toggleHost(hid) },
                    )
                }
                if (hOpen) {
                    for (pv in hv.profs) {
                        val pg = pv.pg
                        val prof = pg.profile
                        val hp = HP(hid, prof)
                        val pKey = "$hid|$prof"
                        val profOpen = searching || pKey in hub.expandedProfiles
                        val live: Set<String> = hub.conn.connection(hid)?.liveKeys?.get(prof).orEmpty()
                        val busy: Set<String> = hub.busyIds(hid, prof)
                        val projCount = pg.projects.count { !it.isHome && !it.archived }
                        item(key = "prof:$pKey", contentType = "prof") {
                            Column {
                                ProfileRow(
                                    hub = hub, prof = prof, open = profOpen, projCount = if (profOpen) projCount else null,
                                    live = live.isNotEmpty(), dim = dim,
                                    onToggle = { hub.toggleProfile(hid, prof) },
                                    onAction = { onProfAction(hp, it) },
                                )
                                profDlg?.takeIf { it.first == hp }?.let { (_, clone) -> NewProfileForm(hub, hp, clone) { profDlg = null } }
                            }
                        }
                        if (profOpen) {
                            for ((p, list) in pv.groups) {
                                val okey = "$pKey:${p.id}"
                                val isOpen = p.id == "__all" || p.isHome || searching || hub.projectOpen(hid, prof, p.id)
                                if (p.id != "__all" && !p.isHome) {
                                    item(key = "h:$okey", contentType = "proj") {
                                        ProjectRow(
                                            hub = hub, p = p, count = list.size, open = isOpen, dim = dim,
                                            active = p.id == hub.proj.loadSnap(prof, hid)?.third,
                                            fabPicked = fab == Triple(hid, prof, p.id),
                                            live = list.any { it.session.id in live },
                                            onToggle = { hub.toggleProject(hid, prof, p.id) },
                                            onAction = { onProjAction(PR(hp, p), it) },
                                        )
                                    }
                                }
                                if (isOpen) {
                                    items(list, key = { "s:$okey:${it.session.id}" }, contentType = { "sess" }) { si ->
                                        val s = si.session
                                        val sHp = HP(si.hostId, si.profile)
                                        SessionRow(
                                            hub = hub, s = s, isHome = p.isHome, dim = dim, focus = reqOf(selKey(sHp, s.id)),
                                            selected = selMode && selKey(sHp, s.id) in sel,
                                            selMode = selMode,
                                            busy = s.id in busy, live = s.id in live,
                                            pinned = hub.isSessPinned(hid, prof, s.id),
                                            ctx = hub.proj.sessionCtx[s.id],
                                            onClick = { ctrl, shift -> rowClick(sHp, s, ctrl, shift) },
                                            onNav = { navigate(selKey(sHp, s.id), it) },
                                            onDeleteKey = { deleteKey(sHp, s) },
                                            onAction = { onSessAction(SR(sHp, s), it) },
                                        )
                                    }
                                }
                            }
                            if (pg.projects.any { it.archived }) item(key = "arch:$pKey", contentType = "toggle") {
                                TextButton(onClick = { showArchived = !showArchived }, Modifier.padding(4.dp)) {
                                    Text(hub.tr(if (showArchived) "hide_archived" else "show_archived",
                                        if (showArchived) "Hide archived" else "Show archived"))
                                }
                            }
                        }
                    }
                }
            }
            item(key = "fab-space") { Spacer(Modifier.height(88.dp)) }
        }
        if (!selMode) ExtendedFloatingActionButton(
            onClick = { newChat() },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            icon = { Icon(Icons.Filled.Add, null) },
            text = { Text(newChatLabel(hub, fab), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
        }
    }

    // ---- Dialogs ----
    hub.proj.missingFolder?.let { m ->
        AlertDialog(
            onDismissRequest = { hub.proj.missingFolder = null },
            title = { Text(hub.tr("folder_missing_title", "Folder not found")) },
            text = { Text(hub.tr("folder_missing_text", "The folder %s does not exist.", m.path)) },
            confirmButton = {
                Button(onClick = {
                    hub.proj.missingFolder = null
                    hub.proj.createProject(m.name, m.path, mkdir = true, hostId = m.hostId, prof = m.prof)
                }) { Text(hub.tr("create_folder", "Create folder")) }
            },
            dismissButton = { TextButton(onClick = { hub.proj.missingFolder = null }) { Text(hub.tr("cancel", "Cancel")) } },
        )
    }

    deletingMany?.let { hp ->
        val list = pickedOf(hp)
        AlertDialog(
            onDismissRequest = { deletingMany = null },
            title = { Text(hub.tr("delete_n_sessions_q", "Delete %d sessions?", list.size)) },
            confirmButton = {
                TextButton(onClick = {
                    hub.proj.deleteMany(list, hp.hid, hp.prof); deletingMany = null; selMode = false; sel = emptySet()
                }) { Text(hub.tr("delete", "Delete")) }
            },
            dismissButton = { TextButton(onClick = { deletingMany = null }) { Text(hub.tr("cancel", "Cancel")) } },
        )
    }

    movingMany?.let { hp ->
        MoveDialog(
            hub = hub, targets = hub.proj.moveTargets(hp.hid, hp.prof), current = null,
            onPick = { p ->
                hub.proj.moveManyToProject(pickedOf(hp), p, hp.hid, hp.prof)
                movingMany = null; selMode = false; sel = emptySet()
            },
            onDismiss = { movingMany = null },
        )
    }

    moving?.let { r ->
        val targets = hub.proj.moveTargets(r.hp.hid, r.hp.prof)
        MoveDialog(
            hub = hub, targets = targets, current = targets.find { r.s.id in it.sessionIds },
            onPick = { p -> hub.proj.moveToProject(r.s, p, r.hp.hid, r.hp.prof); moving = null },
            onDismiss = { moving = null },
        )
    }

    creating?.let { hp -> NewProjectDialog(hub, hp) { creating = null } }

    changingFolder?.let { pr -> ChangeFolderDialog(hub, pr) { changingFolder = null } }

    deletingProject?.let { pr -> DeleteProjectDialog(hub, pr) { deletingProject = null } }

    renaming?.let { r -> RenameDialog(hub, r) { renaming = null } }

    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(hub.tr("delete_session_q", "Delete this session?")) },
            text = { Text(r.s.title ?: r.s.id) },
            confirmButton = { TextButton(onClick = { hub.msg.delete(r.s, r.hp.hid, r.hp.prof); deleting = null }) { Text(hub.tr("delete", "Delete")) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(hub.tr("cancel", "Cancel")) } },
        )
    }

    if (picking) NewChatPicker(hub, onDismiss = { picking = false }, onPicked = onOpenChat)
}

// ---- Rows ----

@Composable
private fun HostHeader(name: String, status: HostStatus, open: Boolean, active: Boolean, offlineLabel: String, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val offline = status == HostStatus.OFFLINE
    val dot = when (status) {
        HostStatus.ONLINE -> Color(0xFF2EBE50)
        HostStatus.CONNECTING -> cs.tertiary
        HostStatus.OFFLINE -> cs.outline
    }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().height(40.dp)
            .background(if (active) cs.primaryContainer.copy(alpha = 0.45f) else if (hovered) cs.surfaceVariant else cs.surfaceContainerHigh)
            .hoverable(hover)
            .clickable(onClick = onToggle)
            .padding(start = 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(dot, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(
            name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            color = if (offline) cs.outline else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (offline) Text(
            offlineLabel, Modifier.padding(end = 6.dp), style = MaterialTheme.typography.labelSmall, color = cs.outline,
        )
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(20.dp))
    }
    HorizontalDivider()
}

@Composable
private fun ProfileRow(
    hub: ChatController, prof: String, open: Boolean, projCount: Int?, live: Boolean, dim: Float,
    onToggle: () -> Unit, onAction: (ProfAction) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 34.dp).height(IntrinsicSize.Min).alpha(dim)
            .background(if (hovered) cs.surfaceVariant else cs.surface)
            .hoverable(hover)
            .onPointerEvent(PointerEventType.Press) { if (it.buttons.isSecondaryPressed) menu = true }
            .clickable(onClick = onToggle)
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(cs.primary))
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null,
            Modifier.padding(start = 8.dp, end = 6.dp).size(18.dp))
        Column {
            Text(prof, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = cs.primary)
            if (projCount != null) Text(
                hub.tr("projects_count", "Projects: %d", projCount), style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
        }
        Spacer(Modifier.weight(1f))
        if (live) Text("●", Modifier.padding(end = 4.dp), color = cs.tertiary, style = MaterialTheme.typography.labelMedium)
        Box {
            IconButton(onClick = { menu = true }, Modifier.size(32.dp)) { Icon(Icons.Filled.MoreVert, null, Modifier.size(18.dp)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(hub.tr("new_project", "New project")) },
                    leadingIcon = { Icon(Icons.Filled.CreateNewFolder, null) },
                    onClick = { menu = false; onAction(ProfAction.NewProject) },
                )
                DropdownMenuItem(
                    text = { Text(hub.tr("new_chat_here", "New chat here")) },
                    leadingIcon = { Icon(Icons.Filled.Add, null) },
                    onClick = { menu = false; onAction(ProfAction.NewChatHere) },
                )
                DropdownMenuItem(
                    text = { Text(hub.tr("prof_new", "New profile")) },
                    leadingIcon = { Icon(Icons.Filled.Add, null) },
                    onClick = { menu = false; onAction(ProfAction.NewProfile) },
                )
                DropdownMenuItem(
                    text = { Text(hub.tr("prof_clone", "Clone this profile")) },
                    onClick = { menu = false; onAction(ProfAction.CloneProfile) },
                )
                DropdownMenuItem(
                    text = { Text(hub.tr("copy_to", "Copy to…")) },
                    onClick = { menu = false; onAction(ProfAction.Copy) },
                )
                DropdownMenuItem(
                    text = { Text(hub.tr("reorder_profiles", "Reorder profiles")) },
                    onClick = { menu = false; onAction(ProfAction.Reorder) },
                )
            }
        }
    }
    HorizontalDivider()
}

@Composable
private fun ProjectRow(
    hub: ChatController, p: Project, count: Int, open: Boolean, dim: Float, active: Boolean, fabPicked: Boolean, live: Boolean,
    onToggle: () -> Unit, onAction: (ProjAction) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val base = if (active || fabPicked) cs.primaryContainer else cs.surfaceContainerLow
    Row(
        Modifier.fillMaxWidth().heightIn(min = 32.dp).height(IntrinsicSize.Min).alpha(dim)
            .background(if (hovered) cs.surfaceVariant else base)
            .hoverable(hover)
            .onPointerEvent(PointerEventType.Press) { if (it.buttons.isSecondaryPressed) menu = true }
            .clickable(onClick = onToggle)
            .padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(cs.secondary))
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null,
            Modifier.padding(start = 4.dp, end = 6.dp).size(16.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (p.isHome) hub.tr("home", "Home") else p.name, Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodySmall, color = cs.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(count.toString(), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        }
        if (live) Text("●", Modifier.padding(end = 4.dp), color = cs.tertiary, style = MaterialTheme.typography.labelMedium)
        Box {
            IconButton(onClick = { menu = true }, Modifier.size(32.dp)) { Icon(Icons.Filled.MoreVert, null, Modifier.size(18.dp)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                p.path?.let {
                    DropdownMenuItem(text = { Text(it, style = MaterialTheme.typography.labelSmall) }, enabled = false, onClick = {})
                }
                DropdownMenuItem(
                    text = { Text(hub.tr("new_chat_here", "New chat here")) },
                    leadingIcon = { Icon(Icons.Filled.Add, null) },
                    onClick = { menu = false; onAction(ProjAction.NewChatHere) },
                )
                if (!p.isHome && !p.isAuto) DropdownMenuItem(
                    text = { Text(hub.tr(if (active) "unset_default" else "set_default", if (active) "Unset default" else "Set as default")) },
                    leadingIcon = { Icon(Icons.Filled.Star, null) },
                    onClick = { menu = false; onAction(ProjAction.SetDefault) },
                )
                if (!p.isHome && !p.isAuto) DropdownMenuItem(
                    text = { Text(hub.tr(if (p.archived) "unarchive" else "archive", if (p.archived) "Unarchive" else "Archive")) },
                    leadingIcon = { Icon(Icons.Filled.Archive, null) },
                    onClick = { menu = false; onAction(ProjAction.Archive) },
                )
                if (!p.isHome && !p.isAuto) DropdownMenuItem(
                    text = { Text(hub.tr("pf_change_folder", "Change folder")) },
                    leadingIcon = { Icon(Icons.Filled.FolderOpen, null) },
                    onClick = { menu = false; onAction(ProjAction.ChangeFolder) },
                )
                if (!p.isHome && !p.isAuto) DropdownMenuItem(
                    text = { Text(hub.tr("copy_to", "Copy to…")) },
                    onClick = { menu = false; onAction(ProjAction.Copy) },
                )
                if (!p.isHome && !p.isAuto) DropdownMenuItem(
                    text = { Text(hub.tr("delete_project", "Delete project")) },
                    leadingIcon = { Icon(Icons.Filled.Delete, null) },
                    onClick = { menu = false; onAction(ProjAction.Delete) },
                )
            }
        }
    }
}

/** Menu entries of a session; [full] adds select-multiple and move (not offered in the Recent group). */
@Composable
private fun ColumnScope.SessionMenuItems(hub: ChatController, pinned: Boolean, full: Boolean, close: () -> Unit, onAction: (SessAction) -> Unit) {
    fun go(a: SessAction) { close(); onAction(a) }
    DropdownMenuItem(
        text = { Text(hub.tr(if (pinned) "unpin_session" else "pin_session", if (pinned) "Unpin" else "Pin")) },
        leadingIcon = { Icon(Icons.Filled.PushPin, null) }, onClick = { go(SessAction.Pin) },
    )
    DropdownMenuItem(
        text = { Text(hub.tr("export_md", "Export as Markdown")) },
        leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = { go(SessAction.Export) },
    )
    if (full) DropdownMenuItem(
        text = { Text(hub.tr("select_multiple", "Select multiple")) },
        leadingIcon = { Icon(Icons.Filled.Checklist, null) }, onClick = { go(SessAction.Select) },
    )
    if (full) DropdownMenuItem(text = { Text(hub.tr("move_to_project", "Move to project")) }, onClick = { go(SessAction.Move) })
    DropdownMenuItem(text = { Text(hub.tr("copy_to", "Copy to…")) }, onClick = { go(SessAction.Copy) })
    DropdownMenuItem(text = { Text(hub.tr("rename", "Rename")) }, onClick = { go(SessAction.Rename) })
    DropdownMenuItem(text = { Text(hub.tr("delete", "Delete")) }, onClick = { go(SessAction.Delete) })
}

/** Dropdown opened at the right-click point: [pos] is relative to the row, the menu hangs below a Box of the row's height [h] px. */
@Composable
private fun CursorMenu(open: Boolean, pos: Offset, h: Int, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val d = LocalDensity.current
    DropdownMenu(
        expanded = open, onDismissRequest = onDismiss,
        offset = DpOffset(with(d) { pos.x.toDp() }, with(d) { (pos.y - h).toDp() }),
        content = content,
    )
}

@Composable
private fun SessionRow(
    hub: ChatController, s: Session, isHome: Boolean, dim: Float, selected: Boolean, selMode: Boolean,
    busy: Boolean, live: Boolean, pinned: Boolean, ctx: Pair<Long, Long>?, focus: FocusRequester,
    onClick: (ctrl: Boolean, shift: Boolean) -> Unit, onNav: (Int) -> Unit, onDeleteKey: () -> Unit,
    onAction: (SessAction) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    var ctxOpen by remember { mutableStateOf(false) }
    var ctxPos by remember { mutableStateOf(Offset.Zero) }
    var h by remember { mutableStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    val mods = remember { BooleanArray(2) }   // ctrl, shift at the last press
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val time = s.lastActive?.let { Formats.fmtTime((it * 1000).toLong()) } ?: ""
    Box(Modifier.fillMaxWidth()) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 36.dp).alpha(dim).onSizeChanged { h = it.height }
            .background(
                when {
                    selected -> cs.primaryContainer
                    focused -> cs.secondaryContainer.copy(alpha = 0.5f)
                    hovered -> cs.surfaceVariant
                    else -> Color.Transparent
                },
            )
            .hoverable(hover)
            .onPointerEvent(PointerEventType.Press) {
                mods[0] = it.keyboardModifiers.isCtrlPressed; mods[1] = it.keyboardModifiers.isShiftPressed
                if (it.buttons.isSecondaryPressed) { ctxPos = it.changes.first().position; ctxOpen = true }
            }
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) false
                else when (ev.key) {
                    Key.Enter, Key.NumPadEnter -> { onClick(false, false); true }
                    Key.DirectionDown -> { onNav(1); true }
                    Key.DirectionUp -> { onNav(-1); true }
                    Key.Delete -> { onDeleteKey(); true }
                    else -> false
                }
            }
            .focusRequester(focus)
            .onFocusChanged { focused = it.hasFocus }
            // Double-click renames (not while selecting, where it would only delay single clicks).
            .combinedClickable(
                onDoubleClick = if (selMode) null else ({ onAction(SessAction.Rename) }),
                onClick = { onClick(mods[0], mods[1]) },
            )
            .padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Context used/max sits in the indent column, left of the title, under profile > project.
        Box(Modifier.width(if (isHome) 56.dp else 72.dp).padding(end = 6.dp), contentAlignment = Alignment.CenterEnd) {
            if (ctx != null) Text(
                fmtTok(ctx.first) + "/" + fmtTok(ctx.second),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1, softWrap = false,
                color = if (ctx.second > 0 && ctx.first * 100 / ctx.second >= 80) cs.error else cs.onSurfaceVariant,
            )
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (pinned) Icon(Icons.Filled.PushPin, null, Modifier.size(14.dp), tint = cs.primary)
            Text(
                (if (busy) "⏳ " else "") + (s.title ?: s.preview ?: s.id), Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text(time + " · " + s.count, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant, maxLines = 1)
        if (live) Text("●", Modifier.padding(start = 4.dp), color = cs.tertiary, style = MaterialTheme.typography.labelMedium)
        if (selMode) {
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                if (selected) Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
            }
        } else {
            Box {
                IconButton(onClick = { menu = true }, Modifier.size(32.dp)) { Icon(Icons.Filled.MoreVert, null, Modifier.size(18.dp)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    SessionMenuItems(hub, pinned, true, { menu = false }, onAction)
                }
            }
        }
    }
    CursorMenu(ctxOpen, ctxPos, h, { ctxOpen = false }) { SessionMenuItems(hub, pinned, true, { ctxOpen = false }, onAction) }
    }
}

/** A row of the Recent group: same right-click menu (pin, export, copy to, rename, delete) and keys as a session row. */
@Composable
private fun RecentRow(
    hub: ChatController, si: SessionItem, busy: Boolean, pinned: Boolean, focus: FocusRequester,
    onOpen: () -> Unit, onNav: (Int) -> Unit, onDeleteKey: () -> Unit, onAction: (SessAction) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val s = si.session
    var menu by remember { mutableStateOf(false) }
    var ctxPos by remember { mutableStateOf(Offset.Zero) }
    var h by remember { mutableStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val hostName = hub.conn.registry.host(si.hostId)?.let { hub.conn.registry.displayName(it) } ?: si.hostId
    val time = s.lastActive?.let { Formats.fmtTime((it * 1000).toLong()) } ?: ""
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).onSizeChanged { h = it.height }
                .background(if (focused) cs.secondaryContainer.copy(alpha = 0.5f) else if (hovered) cs.surfaceVariant else Color.Transparent)
                .hoverable(hover)
                .onPointerEvent(PointerEventType.Press) {
                    if (it.buttons.isSecondaryPressed) { ctxPos = it.changes.first().position; menu = true }
                }
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) false
                else when (ev.key) {
                    Key.Enter, Key.NumPadEnter -> { onOpen(); true }
                    Key.DirectionDown -> { onNav(1); true }
                    Key.DirectionUp -> { onNav(-1); true }
                    Key.Delete -> { onDeleteKey(); true }
                    else -> false
                }
            }
                .focusRequester(focus)
                .onFocusChanged { focused = it.hasFocus }
                .combinedClickable(onDoubleClick = { onAction(SessAction.Rename) }, onClick = onOpen)
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (pinned) Icon(Icons.Filled.PushPin, null, Modifier.size(14.dp), tint = cs.primary)
                    Text((if (busy) "⏳ " else "") + (s.title ?: s.preview ?: s.id), style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(si.profile + " · " + hostName, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
            }
            Text(time + " · " + s.count, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant, maxLines = 1)
        }
        CursorMenu(menu, ctxPos, h, { menu = false }) { SessionMenuItems(hub, pinned, false, { menu = false }, onAction) }
    }
}

/** Profile order editor for one host: move a profile up or down; the order is saved to that host at once. */
@Composable
private fun ReorderProfiles(hub: ChatController, hid: String, modifier: Modifier = Modifier) {
    val conn = hub.conn.connection(hid)
    val names = conn?.orderedProfiles?.map { it.first }.orEmpty()
    val order = remember(hid, names) { mutableStateListOf<String>().apply { addAll(names) } }
    val cs = MaterialTheme.colorScheme
    fun move(i: Int, d: Int) {
        val j = i + d
        if (j !in order.indices) return
        order.add(j, order.removeAt(i))
        conn?.saveProfileOrder(order.toList())
    }
    Column(modifier.verticalScroll(rememberScrollState())) {
        order.toList().forEachIndexed { i, prof ->
            Row(Modifier.fillMaxWidth().height(48.dp).background(cs.surface).padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(prof, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = cs.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { move(i, -1) }, enabled = i > 0) { Icon(Icons.Filled.ArrowUpward, hub.tr("desk_move_up", "Move up")) }
                IconButton(onClick = { move(i, 1) }, enabled = i < order.lastIndex) { Icon(Icons.Filled.ArrowDownward, hub.tr("desk_move_down", "Move down")) }
            }
            HorizontalDivider()
        }
    }
}

// ---- Dialogs ----

@Composable
private fun MoveDialog(hub: ChatController, targets: List<Project>, current: Project?, onPick: (Project) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(hub.tr("move_to_project", "Move to project")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                targets.forEach { p ->
                    val can = p.path != null || p.homeCwd != null
                    val enabled = can && p != current
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = enabled) { onPick(p) }.padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(if (p.isHome) hub.tr("home", "Home") else p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(p.path ?: p.homeCwd ?: hub.tr("move_no_folder", "No folder"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (p == current) Icon(Icons.Filled.Check, null)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(hub.tr("cancel", "Cancel")) } },
    )
}

/** Inline (non-modal) form under the profile row: the create runs as a job on the PC, the rest of the page stays usable. */
@Composable
private fun NewProfileForm(hub: ChatController, hp: HP, clone: Boolean, onDismiss: () -> Unit) {
    var name by remember(hp) { mutableStateOf("") }
    var sessions by remember(hp) { mutableStateOf(false) }
    var memory by remember(hp) { mutableStateOf(false) }
    var projects by remember(hp) { mutableStateOf(false) }
    val ctl = hub.skp
    val valid = Regex("[a-z0-9][a-z0-9_-]{0,63}").matches(name) && name != "default"
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (clone) hub.tr("prof_clone", "Clone this profile") + ": " + hp.prof else hub.tr("prof_new", "New profile"),
            style = MaterialTheme.typography.labelLarge)
        OutlinedTextField(value = name, onValueChange = { name = it.lowercase() }, singleLine = true, enabled = !ctl.profileBusy,
            modifier = Modifier.fillMaxWidth(), label = { Text(hub.tr("prof_name", "Profile name")) },
            supportingText = { Text(hub.tr("prof_name_help", "Lowercase letters, digits, - and _")) })
        if (clone) {
            Text(hub.tr("prof_clone_help", "Config, keys, skills and persona are always copied."), style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(sessions, { sessions = it }, enabled = !ctl.profileBusy)
                Text(hub.tr("prof_keep_sessions", "Clone sessions"), Modifier.padding(end = 16.dp))
                Checkbox(memory, { memory = it }, enabled = !ctl.profileBusy)
                Text(hub.tr("prof_keep_memory", "Clone memory"), Modifier.padding(end = 16.dp))
                Checkbox(projects, { projects = it }, enabled = !ctl.profileBusy)
                Text(hub.tr("prof_keep_projects", "Clone projects"))
            }
        }
        ctl.profileError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ctl.profileBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text(hub.tr("cancel", "Cancel")) }
            TextButton(enabled = valid && !ctl.profileBusy, onClick = {
                ctl.createProfile(hp.hid, name, if (clone) hp.prof else null, clone && sessions, clone && memory) {
                    if (clone && projects) hub.clone.start(CloneSpec(hp.hid, hp.prof, hp.hid, name,
                        projects = hub.projectsOf(hp.hid, hp.prof).filter { !it.isHome && !it.isAuto && !it.archived && it.path != null }))
                    onDismiss()
                }
            }) { Text(if (clone) hub.tr("prof_do_clone", "Clone") else hub.tr("prof_do_create", "Create")) }
        }
    }
}

/** Inline (non-modal) "Copy to..." panel: pick any host + profile (+ project for sessions); the client carries the data. */
@Composable
private fun CopyForm(hub: ChatController, src: CopySrc, onDismiss: () -> Unit) {
    val ctl = hub.clone
    val hosts = hub.conn.registry.hosts()
    var dstHost by remember(src) { mutableStateOf(src.hp.hid) }
    var dstProf by remember(src) { mutableStateOf(src.hp.prof) }
    var dstProj by remember(src) { mutableStateOf<Project?>(null) }
    var withConfig by remember(src) { mutableStateOf(false) }
    var withProjects by remember(src) { mutableStateOf(true) }
    var withSessions by remember(src) { mutableStateOf(true) }
    var withProjSessions by remember(src) { mutableStateOf(false) }
    val profiles = hub.profilesOf(dstHost)
    val targetProjects = hub.projectsOf(dstHost, dstProf).filter { !it.isHome && !it.isAuto && !it.archived && it.path != null }
    val srcProfSessions = hub.hostSessions["${src.hp.hid}|${src.hp.prof}"].orEmpty().filter { visibleSession(it) }
    val srcProjects = hub.projectsOf(src.hp.hid, src.hp.prof).filter { !it.isHome && !it.isAuto && !it.archived && it.path != null }
    val title = when {
        src.sess != null -> src.sess.title ?: src.sess.preview ?: src.sess.id
        src.proj != null -> src.proj.name
        else -> src.hp.prof
    }
    @Composable
    fun Pick(label: String, value: String, options: List<Pair<String, () -> Unit>>) {
        var open by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall)
            Box {
                OutlinedButton(onClick = { open = true }, enabled = !ctl.busy) { Text(value, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    for ((t, f) in options) DropdownMenuItem(text = { Text(t) }, onClick = { open = false; f() })
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(hub.tr("copy_to", "Copy to…") + ": " + title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Pick(hub.tr("copy_host", "Host"), hosts.firstOrNull { it.id == dstHost }?.let { hub.conn.registry.displayName(it) } ?: dstHost,
            hosts.map { h -> hub.conn.registry.displayName(h) to { dstHost = h.id; dstProf = hub.profilesOf(h.id).firstOrNull() ?: "default"; dstProj = null } })
        Pick(hub.tr("copy_profile", "Profile"), dstProf, profiles.map { p -> p to { dstProf = p; dstProj = null } })
        if (src.sess != null) Pick(hub.tr("copy_project", "Project"), dstProj?.name ?: hub.tr("copy_keep_folder", "Keep original folders"),
            listOf(hub.tr("copy_keep_folder", "Keep original folders") to { dstProj = null }) + targetProjects.map { p -> p.name to { dstProj = p } })
        if (src.proj != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(withProjSessions, { withProjSessions = it }, enabled = !ctl.busy)
            Text(hub.tr("copy_sessions", "Sessions") + " (${src.proj.sessionIds.size})", style = MaterialTheme.typography.bodySmall)
        }
        if (src.sess == null && src.proj == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(withConfig, { withConfig = it }, enabled = !ctl.busy)
                Text(hub.tr("copy_config", "Config, keys, skills, plugins"), Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(withProjects, { withProjects = it }, enabled = !ctl.busy)
                Text(hub.tr("copy_projects", "Projects") + " (${srcProjects.size})", Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodySmall)
                Checkbox(withSessions, { withSessions = it }, enabled = !ctl.busy)
                Text(hub.tr("copy_sessions", "Sessions") + " (${srcProfSessions.size})", style = MaterialTheme.typography.bodySmall)
            }
        }
        ctl.info?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        ctl.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ctl.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { ctl.clear(); onDismiss() }) { Text(hub.tr("cancel", "Cancel")) }
            TextButton(enabled = !ctl.busy, onClick = {
                val spec = when {
                    src.sess != null -> CloneSpec(src.hp.hid, src.hp.prof, dstHost, dstProf, listOf(src.sess.id), dstProj?.path)
                    src.proj != null -> CloneSpec(src.hp.hid, src.hp.prof, dstHost, dstProf, if (withProjSessions) src.proj.sessionIds else emptyList(), null, listOf(src.proj))
                    else -> CloneSpec(src.hp.hid, src.hp.prof, dstHost, dstProf,
                        if (withSessions) srcProfSessions.map { it.id } else emptyList(), null,
                        if (withProjects) srcProjects else emptyList(), withConfig)
                }
                ctl.start(spec)
            }) { Text(hub.tr("copy_do", "Copy")) }
        }
    }
}

private fun pfJoin(base: String, name: String) = if (base.endsWith("\\")) base + name else "$base\\$name"

/**
 * Folder browser for the PC of [hostId] (relay fs list, the same call as the PC files page): folders only, or type a path.
 * An empty path lists the drives and quick places.
 */
@Composable
private fun RemoteFolderPicker(hub: ChatController, hostId: String, start: String?, onPick: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var path by remember(hostId) { mutableStateOf("") }
    var typed by remember(hostId) { mutableStateOf("") }
    var parent by remember(hostId) { mutableStateOf<String?>(null) }
    var dirs by remember(hostId) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }   // name to full path
    var busy by remember(hostId) { mutableStateOf(false) }
    var err by remember(hostId) { mutableStateOf<String?>(null) }

    fun load(p: String, fallback: Boolean = false) {
        scope.launch {
            busy = true; err = null
            try {
                val j = hub.pc.fsJson("list", JSONObject().put("path", p), hostId)
                path = j.optString("path"); typed = path
                parent = if (j.isNull("parent")) null else j.optString("parent")
                val out = ArrayList<Pair<String, String>>()
                for (key in listOf("quick", "items")) {
                    if (key == "quick" && path.isNotEmpty()) continue
                    val a = j.optJSONArray(key) ?: continue
                    for (k in 0 until a.length()) {
                        val o = a.optJSONObject(k) ?: continue
                        if (key == "items" && !o.optBoolean("dir")) continue
                        val name = o.optString("name")
                        out += name to o.optString("path").ifBlank { pfJoin(path, name) }
                    }
                }
                dirs = out.distinctBy { it.second }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { if (fallback && p.isNotEmpty()) load("") else err = e.message ?: e.toString()
            } finally { busy = false }
        }
    }
    LaunchedEffect(hostId) { load(start.orEmpty(), fallback = true) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(hub.tr("pf_choose_folder", "Choose a PC folder")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { load(parent.orEmpty()) }, enabled = parent != null && !busy) { Text(hub.tr("pf_up", "Up")) }
                    OutlinedTextField(typed, { typed = it }, Modifier.weight(1f), singleLine = true, textStyle = MaterialTheme.typography.bodySmall,
                        trailingIcon = { IconButton(onClick = { load(typed.trim()) }) { Icon(Icons.Filled.Check, hub.tr("pf_go", "Go")) } })
                }
                if (busy) PfProgress(Modifier.fillMaxWidth())
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(dirs, key = { it.second }) { d ->
                        Row(Modifier.fillMaxWidth().clickable { load(d.second) }.padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Folder, null, Modifier.size(18.dp))
                            Text(d.first, Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = path.isNotEmpty(), onClick = { onPick(path) }) { Text(hub.tr("pf_select_folder", "Select this folder")) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(hub.tr("cancel", "Cancel")) } },
    )
}

@Composable
private fun NewProjectDialog(hub: ChatController, hp: HP, onDismiss: () -> Unit) {
    var name by remember(hp) { mutableStateOf("") }
    var folder by remember(hp) { mutableStateOf("") }
    var browse by remember(hp) { mutableStateOf(false) }
    if (browse) RemoteFolderPicker(
        hub, hp.hid, folder.ifBlank { hub.pc.pcHomeOf(hp.hid) },
        onPick = { folder = it; if (name.isBlank()) name = folderName(it); browse = false },
        onClose = { browse = false },
    ) else AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(hub.tr("new_project", "New project")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text(hub.tr("project_name", "Project name")) },
                )
                OutlinedTextField(
                    value = folder,
                    onValueChange = { v -> folder = v; if (name.isBlank()) name = folderName(v) },
                    singleLine = true,
                    label = { Text(hub.tr("project_folder", "Folder")) },
                    trailingIcon = { IconButton(onClick = { browse = true }) { Icon(Icons.Filled.FolderOpen, hub.tr("pf_browse", "Browse PC folders")) } },
                    supportingText = { Text(hub.tr("project_folder_help", "Folder on the host PC")) },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && folder.isNotBlank(),
                onClick = { hub.proj.createProject(name.trim(), folder.trim(), hostId = hp.hid, prof = hp.prof); onDismiss() },
            ) { Text(hub.tr("save", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(hub.tr("cancel", "Cancel")) } },
    )
}

@Composable
private fun ChangeFolderDialog(hub: ChatController, pr: PR, onDismiss: () -> Unit) {
    RemoteFolderPicker(
        hub, pr.hp.hid, pr.p.path ?: hub.pc.pcHomeOf(pr.hp.hid),
        onPick = { hub.proj.changeProjectFolder(pr.p, it.trim(), pr.hp.hid, pr.hp.prof); onDismiss() },
        onClose = onDismiss,
    )
}

@Composable
private fun DeleteProjectDialog(hub: ChatController, pr: PR, onDismiss: () -> Unit) {
    val p = pr.p
    var withFolder by remember(p.id) { mutableStateOf(false) }
    var withSessions by remember(p.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(hub.tr("delete_project_q", "Delete project %s?", p.name)) },
        text = {
            Column {
                Text(hub.tr("delete_project_note", "The project is removed. Its sessions move to Home unless you tick them."))
                if (p.sessionIds.isNotEmpty()) Row(
                    Modifier.fillMaxWidth().clickable { withSessions = !withSessions }.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(withSessions, { withSessions = it })
                    Text(
                        hub.tr("delete_project_sessions", "Also delete its %d sessions", p.sessionIds.size),
                        color = if (withSessions) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                }
                if (p.path != null) Row(
                    Modifier.fillMaxWidth().clickable { withFolder = !withFolder }.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(withFolder, { withFolder = it })
                    Column {
                        Text(
                            hub.tr("delete_project_folder", "Also delete the folder"),
                            color = if (withFolder) MaterialTheme.colorScheme.error else Color.Unspecified,
                        )
                        Text(p.path!!, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                hub.proj.deleteProject(p, withFolder, withSessions, pr.hp.hid, pr.hp.prof); onDismiss()
            }) { Text(hub.tr("delete", "Delete")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(hub.tr("cancel", "Cancel")) } },
    )
}

@Composable
private fun RenameDialog(hub: ChatController, r: SR, onDismiss: () -> Unit) {
    var t by remember(r.s.id) { mutableStateOf(r.s.title ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(hub.tr("rename", "Rename")) },
        text = { OutlinedTextField(value = t, onValueChange = { t = it }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = { hub.msg.rename(r.s, t, r.hp.hid, r.hp.prof); onDismiss() }) { Text(hub.tr("save", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(hub.tr("cancel", "Cancel")) } },
    )
}
