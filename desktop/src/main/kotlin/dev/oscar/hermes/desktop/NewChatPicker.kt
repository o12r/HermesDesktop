package dev.oscar.hermes.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.Project

/**
 * Host -> profile -> project tree; a click creates the chat on that exact (host, profile, project).
 * Project null = Home (no project). Offline hosts are not offered. Desktop port of the phone's NewChatPicker.
 */
@Composable
fun NewChatPicker(hub: ChatController, onDismiss: () -> Unit, onPicked: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val reg = hub.conn.registry
    val groups = hub.hostGroups.filter { !it.offline }
    val none = groups.isEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(hub.tr("new_chat_pick_title", "New chat"), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                if (none) Text(
                    hub.tr("new_chat_none", "No online host to start a chat on."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                LazyColumn(Modifier.fillMaxWidth()) {
                    for (hg in groups) {
                        val hid = hg.host.id
                        item(key = "host:$hid", contentType = "host") {
                            Text(
                                reg.displayName(hg.host),
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                            )
                        }
                        for (pg in hg.profiles) {
                            val prof = pg.profile
                            item(key = "prof:$hid|$prof", contentType = "prof") {
                                Text(
                                    prof,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 12.dp, top = 6.dp),
                                )
                            }
                            val targets: List<Project?> = listOf<Project?>(null) + pg.projects.filter { !it.isHome && !it.archived }
                            for (p in targets) {
                                item(key = "target:$hid|$prof|${p?.id ?: "__home"}", contentType = "target") {
                                    Row(
                                        Modifier.fillMaxWidth().height(40.dp)
                                            .clickable {
                                                onDismiss()
                                                hub.newChatAt(hid, prof, p?.id)
                                                onPicked()
                                            }
                                            .padding(start = 28.dp, end = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Start,
                                    ) {
                                        Icon(Icons.Filled.Folder, null, Modifier.size(18.dp), tint = cs.secondary)
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            p?.name ?: hub.tr("home", "Home"),
                                            Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(hub.tr("cancel", "Cancel")) } },
    )
}
