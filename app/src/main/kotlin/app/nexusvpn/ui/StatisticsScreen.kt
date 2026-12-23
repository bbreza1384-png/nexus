package app.nexusvpn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nexusvpn.R
import app.nexusvpn.core.bench.HourUsage
import app.nexusvpn.core.bench.TrafficSeries
import app.nexusvpn.design.IconBadge
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.NexusMeter
import app.nexusvpn.design.SegmentedTabs
import app.nexusvpn.engine.SubscriptionStore
import app.nexusvpn.engine.TrafficStore
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Traffic this phone really sent through the tunnel, over time, plus the provider's monthly numbers. */
@Composable
fun StatisticsScreen(onOpen: (String) -> Unit) {
    val p = Nexus.palette
    val store: TrafficStore = koinInject()
    val subscriptions: SubscriptionStore = koinInject()
    var records by remember { mutableStateOf(store.records()) }
    val summary = remember { UsageSummary.of(subscriptions.list()) }
    var range by remember { mutableStateOf(0) }
    var customDays by remember { mutableStateOf(14) }
    var asking by remember { mutableStateOf(false) }
    var daysText by remember { mutableStateOf("14") }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            records = store.records()
        }
    }

    val hours = when (range) {
        0 -> 24
        1 -> 24 * 7
        2 -> 24 * 30
        else -> 24 * customDays
    }
    val nowHour = System.currentTimeMillis() / 3_600_000L
    val inWindow = TrafficSeries.window(records, nowHour, hours)

    Page(stringResource(R.string.nav_statistics), subtitle = stringResource(R.string.stats_subtitle)) {
        item {
            SegmentedTabs(
                labels = listOf("24h", "7d", "30d", stringResource(R.string.range_custom)),
                selected = range,
                onSelect = {
                    range = it
                    if (it == 3) asking = true
                },
            )
        }
        item {
            NexusCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
                UsageChart(records, nowHour, hours)
                if (inWindow.isEmpty()) {
                    Text(stringResource(R.string.stats_empty), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Total(NexusIcons.Download, Color(0xFF2A6BFF), formatBytes(inWindow.sumOf { it.received }), stringResource(R.string.stat_downloaded), Modifier.weight(1f))
                Total(NexusIcons.Upload, Color(0xFFB02BFF), formatBytes(inWindow.sumOf { it.sent }), stringResource(R.string.stat_uploaded), Modifier.weight(1f))
            }
        }
        item {
            val fraction = summary.fraction
            val used = summary.used
            val total = summary.total
            NexusCard(Modifier.fillMaxWidth(), onClick = { onOpen("subscriptions") }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Ring(fraction ?: 0f, if (fraction != null) "${(fraction * 100).toInt()}%" else "—")
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.monthly_usage), style = MaterialTheme.typography.titleLarge)
                        if (used != null && total != null) {
                            Text(stringResource(R.string.used_of, formatBytes(used), formatBytes(total)), style = MaterialTheme.typography.bodyMedium)
                            NexusMeter(fraction ?: 0f, Color(0xFF8A5BFF), Modifier.fillMaxWidth())
                        } else {
                            Text(stringResource(R.string.monthly_unknown), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        }
                    }
                }
            }
        }
    }

    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.range_custom)) },
            text = {
                OutlinedTextField(
                    value = daysText,
                    onValueChange = { text -> daysText = text.filter { it.isDigit() }.take(2) },
                    label = { Text(stringResource(R.string.range_days_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    customDays = (daysText.toIntOrNull() ?: customDays).coerceIn(1, 90)
                    asking = false
                }) { Text(stringResource(R.string.ok)) }
            },
        )
    }
}

@Composable
private fun Total(icon: String, color: Color, value: String, label: String, modifier: Modifier) {
    NexusCard(modifier, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconBadge(icon, color, size = 46.dp)
            Column {
                Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(label, style = MaterialTheme.typography.bodySmall, color = Nexus.palette.textSecondary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Ring(fraction: Float, label: String) {
    val p = Nexus.palette
    Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 11.dp.toPx()
            val topLeft = Offset(w, w)
            val arc = Size(size.width - w * 2, size.height - w * 2)
            drawArc(p.track, 0f, 360f, false, topLeft, arc, style = Stroke(w))
            val sweep = 360f * fraction.coerceIn(0f, 1f)
            val brush = Brush.linearGradient(listOf(Color(0xFF12C8FF), Color(0xFF2A2BFF), Color(0xFFB13CFF)))
            drawArc(brush, -90f, sweep, false, topLeft, arc, alpha = 0.3f, style = Stroke(w * 1.8f, cap = StrokeCap.Round))
            drawArc(brush, -90f, sweep, false, topLeft, arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text(label, style = MaterialTheme.typography.headlineSmall)
    }
}

/** Smooth area chart of total traffic with a bubble on the busiest point. */
@Composable
private fun UsageChart(records: List<HourUsage>, nowHour: Long, hours: Int) {
    val p = Nexus.palette
    val points = if (hours <= 24) hours else 28
    val values = TrafficSeries.buckets(records, nowHour, hours, points)
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = p.textSecondary, fontSize = 10.sp)
    val bubbleStyle = style.copy(color = Color.White, fontSize = 12.sp)
    val pattern = if (hours <= 24) "HH:00" else "M/d"

    // Time runs left to right in every language.
    Canvas(Modifier.fillMaxWidth().height(200.dp)) {
        val left = 48.dp.toPx()
        val right = size.width - 16.dp.toPx()
        val top = 36.dp.toPx()
        val bottom = size.height - 24.dp.toPx()
        val peak = values.maxOrNull() ?: 0L
        val max = maxOf(peak, 1_048_576L) * 1.15

        for (i in 0..2) {
            val y = bottom - (bottom - top) * i / 2f
            drawLine(p.track, Offset(left, y), Offset(right, y), 1.dp.toPx())
            val text = if (i == 0) "0" else formatBytes((max * i / 2).toLong())
            val layout = measurer.measure(text, style)
            drawText(layout, topLeft = Offset(0f, y - layout.size.height / 2f))
        }
        for (i in 0..4) {
            val x = left + (right - left) * i / 4f
            drawLine(p.track, Offset(x, top), Offset(x, bottom), 1.dp.toPx())
            val hour = nowHour - hours + 1 + (hours - 1L) * i / 4
            val layout = measurer.measure(SimpleDateFormat(pattern, Locale.US).format(Date(hour * 3_600_000L)), style)
            val tx = (x - layout.size.width / 2f).coerceAtMost(size.width - layout.size.width)
            drawText(layout, topLeft = Offset(tx, bottom + 6.dp.toPx()))
        }

        fun at(i: Int) = Offset(
            left + (right - left) * i / (values.size - 1).coerceAtLeast(1),
            bottom - ((bottom - top) * (values[i] / max)).toFloat(),
        )
        val line = Path()
        line.moveTo(at(0).x, at(0).y)
        for (i in 1 until values.size) {
            val a = at(i - 1)
            val b = at(i)
            val mx = (a.x + b.x) / 2f
            line.cubicTo(mx, a.y, mx, b.y, b.x, b.y)
        }
        val area = Path()
        area.addPath(line)
        area.lineTo(right, bottom)
        area.lineTo(left, bottom)
        area.close()
        val stroke = Brush.horizontalGradient(listOf(Color(0xFFB13CFF), Color(0xFF2A4BFF), Color(0xFF12C8FF)), startX = left, endX = right)
        drawPath(area, Brush.verticalGradient(listOf(Color(0xFF2A3BFF).copy(alpha = 0.55f), Color.Transparent), startY = top, endY = bottom))
        drawPath(line, stroke, alpha = 0.3f, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
        drawPath(line, stroke, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))

        if (peak > 0L) {
            val dot = at(values.indexOf(peak))
            drawLine(
                Color(0xFF9D7BFF), dot, Offset(dot.x, bottom), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
            )
            drawCircle(Color(0xFFB13CFF).copy(alpha = 0.4f), 10.dp.toPx(), dot)
            drawCircle(Color.White, 5.dp.toPx(), dot)
            val layout = measurer.measure(formatBytes(peak), bubbleStyle)
            val w = layout.size.width + 18.dp.toPx()
            val h = layout.size.height + 10.dp.toPx()
            val bx = (dot.x - w / 2f).coerceIn(0f, size.width - w)
            val by = (dot.y - h - 10.dp.toPx()).coerceAtLeast(0f)
            drawRoundRect(Color(0xFF3A18B8), Offset(bx, by), Size(w, h), CornerRadius(10.dp.toPx(), 10.dp.toPx()))
            drawText(layout, topLeft = Offset(bx + 9.dp.toPx(), by + 5.dp.toPx()))
        }
    }
}
