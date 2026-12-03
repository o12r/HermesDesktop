package dev.oscar.hermes.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.ChatController
import dev.oscar.hermes.PcRestart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ceil

/** Per-host stats history (last 300 samples) and power history; filled while a host's stats panel is on screen. */
private object PcHistory {
    val stats = mutableStateMapOf<String, List<PcStatSample>>()
    val power = mutableStateMapOf<String, List<PcPowerPoint>>()
}

private const val POWER_WINDOW_MS = 300_000L
private const val POWER_DELAY_S = 15

/** Small (i) button opening a text dialog. */
@Composable
internal fun PcInfoIcon(hub: ChatController, title: String, text: String) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, Modifier.size(28.dp)) {
        Icon(Icons.Default.Info, title, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { open = false }) { Text(hub.tr("ok", "OK")) } })
}

/** Live PC resource usage of [hostId]: CPU / memory / GPU, power estimate, history graphs (tap to expand). */
@Composable
fun PcStatsPanel(hub: ChatController, hostId: String) {
    var expanded by remember(hostId) { mutableStateOf(false) }
    val history = PcHistory.stats[hostId].orEmpty()
    val last = history.lastOrNull()
    // Polls only while shown; restarts per host (the panel is keyed by host).
    LaunchedEffect(hostId) {
        var tick = 0
        while (true) {
            pcFetchStats(hub, hostId)?.let { s -> PcHistory.stats[hostId] = (PcHistory.stats[hostId].orEmpty() + s).takeLast(300) }
            if (tick++ % 5 == 0) pcFetchPowerHistory(hub, hostId)?.let { PcHistory.power[hostId] = it }
            delay(1000)
        }
    }
    Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(hub.s("pc_stats"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.weight(1f))
                PcStatValue(hub, "CPU", last?.cpu)
                PcStatValue(hub, hub.s("pc_mem"), last?.mem)
                val gl = last?.gpus.orEmpty()
                if (gl.size > 1) gl.forEachIndexed { i, g -> PcStatValue(hub, hub.s("pc_gpu") + i, g.second) }
                else PcStatValue(hub, hub.s("pc_gpu"), last?.gpu)
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, hub.s("pc_stats_expand"),
                    Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            PcPowerRow(hub, last?.power, PcHistory.power[hostId].orEmpty())
            if (expanded) {
                HorizontalDivider()
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PcStatGraph(hub, "CPU", history.map { it.cpu }, MaterialTheme.colorScheme.primary)
                    PcStatGraph(hub, hub.s("pc_mem"), history.map { it.mem }, MaterialTheme.colorScheme.secondary)
                    val names = last?.gpus.orEmpty().map { it.first }
                    if (names.isEmpty()) PcStatGraph(hub, hub.s("pc_gpu"), history.map { it.gpu }, MaterialTheme.colorScheme.tertiary)
                    else names.forEachIndexed { i, n ->
                        PcStatGraph(hub, hub.s("pc_gpu") + i + " · " + n, history.map { s -> s.gpus.getOrNull(i)?.second },
                            if (i % 2 == 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun PcStatValue(hub: ChatController, label: String, pct: Double?) {
    val v = pct?.let { it.toInt().toString() + "%" } ?: hub.s("pc_na")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Last 60 samples on a fixed 0..100% axis; the newest sample sits at the right edge. */
@Composable
private fun PcStatGraph(hub: ChatController, label: String, values: List<Double?>, color: Color) {
    val pts = values.mapNotNull { it }.takeLast(60)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(pts.lastOrNull()?.let { it.toInt().toString() + "%" } ?: hub.s("pc_na"), style = MaterialTheme.typography.labelMedium, color = color)
        }
        if (pts.isEmpty()) return
        val grid = MaterialTheme.colorScheme.outlineVariant
        Canvas(Modifier.fillMaxWidth().height(72.dp).padding(top = 2.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))) {
            val h = size.height
            listOf(0f, 0.5f, 1f).forEach { f -> drawLine(grid, Offset(0f, h * f), Offset(size.width, h * f), strokeWidth = 1f) }
            val step = size.width / maxOf(1, 59)
            val x0 = size.width - (pts.size - 1) * step
            val line = Path(); val area = Path()
            pts.forEachIndexed { i, v ->
                val x = x0 + i * step
                val y = h * (1f - (v / 100.0).coerceIn(0.0, 1.0).toFloat())
                if (i == 0) { line.moveTo(x, y); area.moveTo(x, h); area.lineTo(x, y) } else { line.lineTo(x, y); area.lineTo(x, y) }
            }
            area.lineTo(size.width, h); area.close()
            drawPath(area, color.copy(alpha = 0.18f))
            drawPath(line, color, style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Power estimate row: watts (labelled as estimate) or "not available" with (i); tap a shown value to expand parts + 5-minute chart. */
@Composable
private fun PcPowerRow(hub: ChatController, power: PcPowerInfo?, history: List<PcPowerPoint>) {
    var expanded by remember { mutableStateOf(false) }
    val shown: Double? = if (power != null && power.available) power.watts else null
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).let { m -> if (shown != null) m.clickable { expanded = !expanded } else m }, verticalAlignment = Alignment.CenterVertically) {
                Text(hub.s("pwr_label"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (shown != null) {
                    Text(" " + String.format(Locale.ROOT, "%.1f W", shown), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    Text(" " + hub.s("pwr_estimate"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.weight(1f))
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, hub.s("pwr_expand"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                } else Text(" " + hub.s("pwr_na"), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            val missing = power?.missing.orEmpty()
            val intro = hub.s("pwr_info_text")
            PcInfoIcon(hub, hub.s("pwr_info_title"), if (missing.isEmpty()) intro else intro + "\n\n" + hub.s("pwr_missing_head") + missing.joinToString("") { "\n• $it" })
        }
        if (shown != null && expanded) {
            Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                power?.parts.orEmpty().forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(String.format(Locale.ROOT, "%.1f W", p.watts), style = MaterialTheme.typography.labelMedium)
                    }
                    Text(p.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PcPowerGraph(hub, history)
            }
        }
    }
}

/** 5-minute line chart: newest sample at the right edge, 0..top W scale (top = max rounded up to 10 W, min 10). */
@Composable
private fun PcPowerGraph(hub: ChatController, points: List<PcPowerPoint>) {
    if (points.isEmpty()) {
        Text(hub.s("pwr_chart_wait"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val start = points.last().t - POWER_WINDOW_MS
    val mx = points.maxOf { it.watts }
    val top = if (mx <= 0.0) 10.0 else (ceil(mx / 10.0) * 10.0).coerceAtLeast(10.0)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val color = MaterialTheme.colorScheme.primary
    Column {
        Text(hub.s("pwr_chart_caption", top.toInt()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Canvas(Modifier.fillMaxWidth().height(72.dp).padding(top = 2.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))) {
            val h = size.height; val w = size.width
            listOf(0f, 0.5f, 1f).forEach { f -> drawLine(grid, Offset(0f, h * f), Offset(w, h * f), strokeWidth = 1f) }
            val line = Path(); val area = Path(); var lastX = 0f
            points.forEachIndexed { i, p ->
                val x = (p.t - start).toFloat() / POWER_WINDOW_MS * w
                val y = h * (1f - (p.watts / top).coerceIn(0.0, 1.0).toFloat())
                if (i == 0) { line.moveTo(x, y); area.moveTo(x, h); area.lineTo(x, y) } else { line.lineTo(x, y); area.lineTo(x, y) }
                lastX = x
            }
            area.lineTo(lastX, h); area.close()
            drawPath(area, color.copy(alpha = 0.18f))
            drawPath(line, color, style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/**
 * Restart gateway / relay / tray, and whole-PC restart / shut down of [hostId]. Each action asks first; shutdown asks twice.
 * A reboot or shutdown can be cancelled for [POWER_DELAY_S] s after it was sent (the cancel goes to the same host).
 */
@Composable
fun PcRestartCard(hub: ChatController, hostId: String) {
    var pending by remember { mutableStateOf<PcRestart.Target?>(null) }
    var busy by remember { mutableStateOf<PcRestart.Target?>(null) }
    var result by remember { mutableStateOf<PcRestart.Outcome?>(null) }
    var powerAsk by remember { mutableStateOf<PcRestart.PowerTarget?>(null) }
    var powerSure by remember { mutableStateOf(false) }
    var powerBusy by remember { mutableStateOf(false) }
    var powerKind by remember { mutableStateOf<PcRestart.PowerTarget?>(null) }
    var powerLeft by remember { mutableStateOf(0) }
    var powerCancelled by remember { mutableStateOf(false) }
    var powerErr by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(powerKind) {
        if (powerKind != null) {
            powerLeft = POWER_DELAY_S
            while (powerLeft > 0) { delay(1000); powerLeft-- }
            powerKind = null
        }
    }
    val locked = busy != null || powerBusy || powerKind != null
    fun labelOf(t: PcRestart.Target) = hub.s(when (t) { PcRestart.Target.GATEWAY -> "rst_gateway"; PcRestart.Target.RELAY -> "rst_relay"; PcRestart.Target.TRAY -> "rst_tray" })
    Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(hub.s("rst_title"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                PcInfoIcon(hub, hub.s("rst_info_title"), hub.s("rst_info_text"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PcRestart.Target.values().forEach { t ->
                    OutlinedButton(onClick = { pending = t }, enabled = !locked) { Text(labelOf(t), maxLines = 1) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { powerAsk = PcRestart.PowerTarget.REBOOT }, enabled = !locked) { Text(hub.s("rst_pc_restart"), maxLines = 1) }
                OutlinedButton(onClick = { powerAsk = PcRestart.PowerTarget.SHUTDOWN }, enabled = !locked) { Text(hub.s("rst_pc_shutdown"), maxLines = 1) }
            }
            if (busy != null || powerBusy) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(" " + hub.s("rst_busy"), style = MaterialTheme.typography.labelSmall)
            }
            powerKind?.let { k ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hub.s(if (k == PcRestart.PowerTarget.REBOOT) "rst_power_pending_restart" else "rst_power_pending_shutdown", powerLeft),
                        style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        scope.launch {
                            val r = pcPowerAbort(hub, hostId)
                            if (r.ok) { powerKind = null; powerCancelled = true; powerErr = null } else { powerCancelled = false; powerErr = r.error ?: hub.s("rst_power_fail") }
                        }
                    }) { Text(hub.s("rst_power_cancel")) }
                }
            }
            if (powerCancelled) Text(hub.s("rst_power_cancelled"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            powerErr?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
            result?.let { r ->
                Text(if (r.ok) hub.s("rst_ok") else r.error ?: hub.s("rst_fail"), style = MaterialTheme.typography.labelSmall,
                    color = if (r.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            }
        }
    }
    pending?.let { t ->
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text(hub.s("rst_confirm_title", labelOf(t))) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null; busy = t; result = null
                    scope.launch { result = pcRestart(hub, t, hostId); busy = null }
                }) { Text(hub.s("rst_confirm_yes")) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(hub.s("rst_cancel")) } })
    }
    powerAsk?.let { p ->
        if (p == PcRestart.PowerTarget.SHUTDOWN && !powerSure) {
            AlertDialog(onDismissRequest = { powerAsk = null },
                title = { Text(hub.s("rst_power_shutdown_title")) }, text = { Text(hub.s("rst_power_shutdown_text")) },
                confirmButton = { TextButton(onClick = { powerSure = true }) { Text(hub.s("rst_power_next")) } },
                dismissButton = { TextButton(onClick = { powerAsk = null }) { Text(hub.s("rst_cancel")) } })
        } else {
            val reboot = p == PcRestart.PowerTarget.REBOOT
            AlertDialog(onDismissRequest = { powerAsk = null; powerSure = false },
                title = { Text(hub.s(if (reboot) "rst_power_restart_title" else "rst_power_shutdown2_title")) },
                text = { Text(hub.s(if (reboot) "rst_power_restart_text" else "rst_power_shutdown2_text")) },
                confirmButton = {
                    TextButton(onClick = {
                        powerAsk = null; powerSure = false; powerBusy = true; powerCancelled = false; powerErr = null
                        scope.launch {
                            val r = pcPower(hub, p, hostId)
                            powerBusy = false
                            if (r.ok) powerKind = p else powerErr = r.error ?: hub.s("rst_power_fail")
                        }
                    }) { Text(hub.s(if (reboot) "rst_confirm_yes" else "rst_power_shutdown_yes")) }
                },
                dismissButton = { TextButton(onClick = { powerAsk = null; powerSure = false }) { Text(hub.s("rst_cancel")) } })
        }
    }
}
