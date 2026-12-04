package dev.oscar.hermes.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.oscar.hermes.Chat
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Screen
import java.util.IdentityHashMap

/**
 * Open chats as tabs. ⏳ = Hermes working, ❓ = approval/clarify waiting, ✎ = unsent draft, 🔒 = read-only.
 * Click switches, × closes (the PC session is kept), ＋ opens the session list.
 * Drag-to-reorder from Android is not ported yet.
 */
@Composable
fun ChatTabs(hub: ChatController, ui: DesktopUi, index: Int, modifier: Modifier = Modifier, global: Boolean = false) {
    val reg = hub.conn.registry
    val multiHost = reg.hosts().size > 1
    val newChat = hub.s("new_chat")
    // Stable key per Chat object (survives the chat getting a session id later).
    val keys = remember { IdentityHashMap<Chat, String>() }
    fun keyOf(c: Chat): String = keys.getOrPut(c) { java.util.UUID.randomUUID().toString() }
    val pane = if (global) ui.layout.active else ui.layout.panes[index]
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyRow(state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier) {
        items(hub.tabs.filter { it.page == null }, key = { keyOf(it) }) { c ->
            val sel = pane.page == DesktopPage.Chat && pane.chat === c
            val label = buildString {
                if (multiHost && c.page == null) reg.host(c.hostId.ifEmpty { hub.activeHostId() })?.let { h ->
                    append(reg.displayName(h).take(12)).append(" · ")
                }
                if (c.readOnly && c.page == null) append("🔒 ")
                if (c.streaming) append("⏳ ")
                if (c.approval != null || c.clarify != null) append("❓ ")
                append(c.title?.takeIf { it.isNotBlank() } ?: newChat)
                if (!sel && c.draft.isNotBlank()) append(" ✎")
            }
            Box {
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                    InputChip(
                        selected = sel,
                        onClick = {
                            if (global) { hub.switchTo(c); ui.layout.openChatTarget(hub) }
                            else ui.layout.openTabIn(hub, c, index)
                        },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp)) },
                        leadingIcon = {
                            Box(Modifier.size(18.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                                contentAlignment = Alignment.Center) {
                                Text(c.profile.trim().take(1).uppercase().ifEmpty { "?" },
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        },
                        trailingIcon = {
                            Text("×", modifier = Modifier.clip(CircleShape).clickable { ui.layout.closeTabEverywhere(hub, c) }.padding(horizontal = 4.dp))
                        },
                        colors = InputChipDefaults.inputChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer))
                }
                if (!sel && c.unread) Box(Modifier.align(Alignment.TopEnd).size(8.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape))
            }
        }
        item(key = "plus") {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                InputChip(selected = false, onClick = { if (!global) ui.layout.focus = index; ui.layout.show(DesktopPage.Sessions) },
                    label = { Text("+") })
            }
        }
    }
}
