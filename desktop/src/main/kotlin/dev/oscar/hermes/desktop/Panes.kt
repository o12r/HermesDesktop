package dev.oscar.hermes.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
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

/** Split-view state: two panes, which one is focused, and whether the right one is shown. */
class SplitState {
    val panes = listOf(Pane(DesktopPage.Sessions), Pane(DesktopPage.Sessions))
    var split by mutableStateOf(false)
    var focus by mutableStateOf(0)
    val active: Pane get() = panes[if (split) focus.coerceIn(0, 1) else 0]
    fun shown(): List<Pane> = if (split) panes else listOf(panes[0])
    fun shownChats(): List<Chat> = shown().filter { it.page == DesktopPage.Chat }.mapNotNull { it.chat }

    /** Rail icon / Ctrl+N: open [p] in the focused pane. */
    fun show(p: DesktopPage) { active.page = p; active.back = false }

    /** Tab click: open [c] in the focused pane through the shared hub path (attach + reload). */
    fun openTab(hub: ChatController, c: Chat) {
        if (active.page == DesktopPage.Chat && active.chat === c) return
        hub.switchTo(c)
        active.chat = c; active.page = DesktopPage.Chat; active.back = false
    }

    /** A chat was just opened by [hub] (hub.cur) from the Sessions page in [from]: place it per the split rules. */
    fun openFromSessions(hub: ChatController, from: Pane) {
        val c = hub.cur
        val target = if (split) panes[1 - panes.indexOf(from).coerceAtLeast(0)] else from
        target.chat = c; target.page = DesktopPage.Chat; target.back = !split
    }

    fun openSplit() {
        if (split) return
        panes[1].page = DesktopPage.Sessions; panes[1].chat = null; panes[1].back = false
        split = true; focus = 1
    }
    fun closePane(i: Int) {
        if (!split) return
        if (i == 0) panes[0].copyFrom(panes[1])
        split = false; focus = 0
    }
    fun toggle() { if (split) closePane(focus) else openSplit() }

    fun encode() = "$split|${panes[0].page.name}|${panes[1].page.name}"
    fun restore(s: String) {
        val p = s.split('|')
        if (p.size != 3) return
        fun pg(n: String) = DesktopPage.values().firstOrNull { it.name == n } ?: DesktopPage.Sessions
        panes[0].page = pg(p[1]); panes[1].page = pg(p[2]); split = p[0] == "true"; focus = 0
    }
}

@Composable
fun PaneHost(hub: ChatController, platform: DesktopPlatform, store: DesktopStore, ui: DesktopUi, index: Int, modifier: Modifier) {
    val st = ui.layout
    val pane = st.panes[index]
    val focused = st.split && st.focus == index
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
        if (st.split) Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(hub.tr(pane.page.key, pane.page.fallback), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            IconButton(onClick = { st.closePane(index) }, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Close, hub.tr("desk_close_pane", "Close pane"), Modifier.size(16.dp))
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (pane.page) {
                DesktopPage.Sessions -> SessionsPane(hub) { st.openFromSessions(hub, pane) }
                DesktopPage.Chat -> {
                    val c = pane.chat ?: hub.cur
                    LaunchedEffect(pane, pane.chat == null) { if (pane.chat == null) pane.chat = hub.cur }
                    ChatPane(hub, c, if (pane.back) ({ pane.page = DesktopPage.Sessions; pane.back = false }) else null)
                }
                DesktopPage.Pc -> PcScreen(hub, platform, ui)
                DesktopPage.Admin -> AdminScreen(hub, platform, ui)
                DesktopPage.Settings -> SettingsScreen(hub, platform, store, ui)
            }
        }
    }
}
