package dev.oscar.hermes.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.Chat
import dev.oscar.hermes.ChatController

/** One side of the window: any page; the Chat page shows [chat] (null = whatever hub.cur is when first shown). */
class Pane(page: DesktopPage) {
    var page by mutableStateOf(page)
    var chat by mutableStateOf<Chat?>(null)
    /** Single-pane only: the Chat page was opened from Sessions and shows a back arrow. */
    var back by mutableStateOf(false)
    fun copyFrom(o: Pane) { page = o.page; chat = o.chat; back = o.back }
}

/** Split-view state: up to [MAX] panes. Shown count = min(open, max setting, what fits the window width). */
class SplitState {
    companion object { const val MAX = 3; val MIN_PANE_WIDTH = 360.dp }
    val panes = List(MAX) { Pane(DesktopPage.Sessions) }
    /** Panes the user has opened (1..MAX); the shown count is further limited by [max] and [fit]. */
    var open by mutableStateOf(1)
    /** Appearance setting: largest pane count allowed (1..3). */
    var max by mutableStateOf(1)
    /** How many panes fit the current window width (set from the layout). */
    var fit by mutableStateOf(MAX)
    var focus by mutableStateOf(0)
    /** Appearance setting: one shared tab row above all panes instead of one per pane. */
    var globalTabs by mutableStateOf(false)
    /** Relative widths of the shown panes (equal by default). */
    val weights = mutableStateListOf(1f, 1f, 1f)

    val limit: Int get() = minOf(max, fit, MAX).coerceAtLeast(1)
    val count: Int get() = minOf(open, limit).coerceAtLeast(1)
    val split: Boolean get() = count > 1
    val active: Pane get() = panes[focus.coerceIn(0, count - 1)]
    fun shown(): List<Pane> = panes.take(count)
    fun shownChats(): List<Chat> = shown().filter { it.page == DesktopPage.Chat }.mapNotNull { it.chat }
    fun resetWeights() { for (k in weights.indices) weights[k] = 1f }

    /** Rail icon / Ctrl+N: open [p] in the focused pane. */
    fun show(p: DesktopPage) { active.page = p; active.back = false }

    /** Tab click: open [c] in the focused pane through the shared hub path (attach + reload). */
    fun openTab(hub: ChatController, c: Chat) {
        if (active.page == DesktopPage.Chat && active.chat === c) return
        hub.switchTo(c)
        active.chat = c; active.page = DesktopPage.Chat; active.back = false
    }

    /** Tab click in pane [i]: focus it and open [c] there (the same chat may show in several panes). */
    fun openTabIn(hub: ChatController, c: Chat, i: Int) {
        val k = i.coerceIn(0, count - 1)
        focus = k
        val p = panes[k]
        if (p.page == DesktopPage.Chat && p.chat === c) return
        hub.switchTo(c)
        p.chat = c; p.page = DesktopPage.Chat; p.back = false
    }

    /** x on a tab: close globally; panes that showed it fall back to Sessions. */
    fun closeTabEverywhere(hub: ChatController, c: Chat) {
        panes.forEach { if (it.page == DesktopPage.Chat && it.chat === c) { it.page = DesktopPage.Sessions; it.chat = null; it.back = false } }
        hub.closeTab(c)
    }

    /** A chat was just opened by [hub] (hub.cur) from the Sessions page in [from]: show it in that same pane. */
    fun openFromSessions(hub: ChatController, from: Pane? = null) = openChatTarget(hub)

    /** Single place for "a chat was opened (hub.cur)": goes to a shown Sessions pane (focused one first, else leftmost), else the focused pane; focuses it. */
    fun openChatTarget(hub: ChatController) {
        val n = count
        val f = focus.coerceIn(0, n - 1)
        val k = if (panes[f].page == DesktopPage.Sessions) f
            else (0 until n).firstOrNull { panes[it].page == DesktopPage.Sessions } ?: f
        val t = panes[k]
        t.chat = hub.cur; t.back = t.page == DesktopPage.Sessions; t.page = DesktopPage.Chat
        focus = k
    }

    /** Add a pane on the right (no-op at the limit). */
    fun openSplit() {
        val n = count
        if (n >= limit) return
        panes[n].page = DesktopPage.Sessions; panes[n].chat = null; panes[n].back = false
        open = n + 1; focus = n; resetWeights()
    }
    fun closePane(i: Int) {
        val n = count
        if (n <= 1) return
        val k = i.coerceIn(0, n - 1)
        for (x in k until n - 1) panes[x].copyFrom(panes[x + 1])
        open = n - 1; focus = focus.coerceIn(0, n - 2); resetWeights()
    }
    /** Ctrl+\ : add a pane while below the limit, otherwise close the focused one. */
    fun toggle() { if (count < limit) openSplit() else closePane(focus) }

    fun encode() = "$open|" + panes.joinToString("|") { it.page.name } + "|" + weights.joinToString(",")
    fun restore(s: String) {
        val p = s.split('|')
        if (p.size != MAX + 2) return
        fun pg(n: String) = DesktopPage.values().firstOrNull { it.name == n } ?: DesktopPage.Sessions
        val o = p[0].toIntOrNull() ?: return
        val w = p[MAX + 1].split(',').mapNotNull { it.toFloatOrNull() }
        open = o.coerceIn(1, MAX)
        // Every pane starts on the Sessions page; pane count and widths are kept.
        for (k in 0 until MAX) panes[k].page = DesktopPage.Sessions
        if (w.size == MAX && w.all { it > 0f }) for (k in 0 until MAX) weights[k] = w[k]
        focus = 0
    }
}

/** Draggable divider between shown panes [i] and [i]+1. [totalPx] = width of the pane row. Double-click resets to equal. */
@Composable
fun PaneDivider(st: SplitState, i: Int, totalPx: Float) {
    val minPx = with(LocalDensity.current) { SplitState.MIN_PANE_WIDTH.toPx() }
    Box(
        Modifier.width(7.dp).fillMaxHeight()
            .pointerInput(i, totalPx) { detectTapGestures(onDoubleTap = { st.resetWeights() }) }
            .pointerInput(i, totalPx) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val n = st.count
                    if (i + 1 >= n || totalPx <= 0f) return@detectDragGestures
                    val sum = (0 until n).sumOf { st.weights[it].toDouble() }.toFloat()
                    val minW = (minPx / totalPx * sum).coerceAtMost(sum / n)
                    val pair = st.weights[i] + st.weights[i + 1]
                    val a = (st.weights[i] + drag.x / totalPx * sum).coerceIn(minW, (pair - minW).coerceAtLeast(minW))
                    st.weights[i] = a; st.weights[i + 1] = pair - a
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
    }
}

@Composable
fun PaneHost(hub: ChatController, platform: DesktopPlatform, store: DesktopStore, ui: DesktopUi, index: Int, modifier: Modifier) {
    val st = ui.layout
    val pane = st.panes[index]
    val focused = st.count > 1 && st.focus == index
    Column(
        modifier.fillMaxSize().pointerInput(index) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.type == PointerEventType.Press && st.focus != index) st.focus = index
                }
            }
        },
    ) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(if (focused) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent))
        if (st.globalTabs) {
            if (st.count > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { st.closePane(index) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, hub.tr("desk_close_pane", "Close pane"), Modifier.size(16.dp))
                }
            }
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ChatTabs(hub, ui, index, Modifier.weight(1f))
            if (st.count > 1) IconButton(onClick = { st.closePane(index) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, hub.tr("desk_close_pane", "Close pane"), Modifier.size(16.dp))
            }
            if (index == st.count - 1 && st.count < st.limit) IconButton(onClick = { st.toggle() }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.VerticalSplit, hub.tr("desk_open_split", "Open split view"))
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (pane.page) {
                DesktopPage.Sessions -> SessionsPane(hub, onOpenHosts = { hub.openSettingsSection("conn") }) { st.openChatTarget(hub) }
                DesktopPage.Chat -> {
                    val c = pane.chat ?: hub.cur
                    LaunchedEffect(pane, pane.chat == null) { if (pane.chat == null) pane.chat = hub.cur }
                    ChatPane(hub, c, if (pane.back) ({ pane.page = DesktopPage.Sessions; pane.back = false }) else null,
                        onOpenModelSettings = { hub.settingsTarget = "model"; pane.page = DesktopPage.Settings; pane.back = false })
                }
                DesktopPage.Pc -> PcScreen(hub, platform, ui)
                DesktopPage.Admin -> AdminScreen(hub, platform, ui)
                DesktopPage.Settings -> SettingsScreen(hub, platform, store, ui)
                DesktopPage.Assets -> AssetsScreen(hub, platform, store, ui)
                DesktopPage.Modules -> ModulesScreen(hub, platform, store, ui)
            }
        }
    }
}
