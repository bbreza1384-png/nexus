package app.nexusvpn.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import app.nexusvpn.core.bench.GaugeScale
import app.nexusvpn.design.SpeedGauge
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.Redactor
import app.nexusvpn.design.CardHeader
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusButton
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusGhostButton
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.NexusMeter
import app.nexusvpn.design.ScreenTitle
import app.nexusvpn.engine.ConnectionHistory
import app.nexusvpn.engine.EngineBridge
import app.nexusvpn.engine.LabStore
import app.nexusvpn.engine.SpeedTester
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LabScreen() {
    val context = LocalContext.current
    val p = Nexus.palette
    val bridge: EngineBridge = koinInject()
    val store: LabStore = koinInject()
    val history: ConnectionHistory = koinInject()
    val state by bridge.machine.state.collectAsState()
    val events by history.events.collectAsState()
    val scope = rememberCoroutineScope()

    var results by remember { mutableStateOf(store.load()) }
    var step by remember { mutableStateOf<SpeedTester.Step?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var live by remember { mutableStateOf(0.0) }
    var traffic by remember { mutableStateOf(history.sessionTraffic()) }

    LaunchedEffect(state) {
        while (true) {
            traffic = history.sessionTraffic()
            delay(2_000)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp + LocalBottomBarPadding.current),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenTitle(stringResource(R.string.lab_title)) }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                CardHeader(NexusIcons.Bolt, stringResource(R.string.lab_speed))
                Text(
                    stringResource(if (state == ConnectionState.CONNECTED) R.string.lab_path_vpn else R.string.lab_path_direct),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary,
                    modifier = Modifier.padding(top = 10.dp),
                )
                val running = step
                val last = results.firstOrNull()
                val shown = if (running == null) last?.downMbps ?: 0.0 else live
                SpeedGauge(
                    fraction = GaugeScale.fraction(shown),
                    labels = GaugeScale.marks.map { it.toString() },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Text(
                    speed(shown.takeIf { it > 0.0 }),
                    style = MaterialTheme.typography.headlineMedium.copy(textDirection = TextDirection.Ltr),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SpeedTile(R.string.lab_download, speed(last?.downMbps), Modifier.weight(1f))
                    SpeedTile(R.string.lab_upload, speed(last?.upMbps), Modifier.weight(1f))
                }
                NexusButton(
                    text = if (running == null) stringResource(R.string.lab_start) else stringResource(stepLabel(running)),
                    onClick = {
                        if (running != null) {
                            job?.cancel()
                        } else {
                            step = SpeedTester.Step.LATENCY
                            val before = bridge.machine.state.value
                            job = scope.launch {
                                try {
                                    val r = SpeedTester.run({ step = it }, { live = it })
                                    // A path change during the test would mix two networks, so such a result is dropped.
                                    if (bridge.machine.state.value == before) {
                                        results = store.add(
                                            LabStore.Entry(
                                                System.currentTimeMillis(), before == ConnectionState.CONNECTED,
                                                r.latency.medianMs, r.latency.jitterMs, r.latency.lossPercent,
                                                r.dnsMs, r.downMbps, r.upMbps,
                                            ),
                                        )
                                    }
                                } finally {
                                    step = null
                                    live = 0.0
                                }
                            }
                        }
                    },
                    icon = if (running == null) NexusIcons.Bolt else NexusIcons.Close,
                    modifier = Modifier.fillMaxWidth(),
                )
                results.firstOrNull()?.let { r ->
                    Spacer(Modifier.height(14.dp))
                    Metric(R.string.lab_ping, millis(r.pingMs))
                    Metric(R.string.lab_jitter, millis(r.jitterMs))
                    Metric(R.string.lab_loss, "${r.lossPercent}%")
                    Metric(R.string.lab_dns, millis(r.dnsMs))
                }
            }
        }
        if (results.size > 1) {
            item {
                NexusCard(Modifier.fillMaxWidth()) {
                    CardHeader(NexusIcons.Pulse, stringResource(R.string.lab_history))
                    val best = results.maxOf { it.downMbps ?: 0.0 }.coerceAtLeast(0.1)
                    results.take(8).forEach { r ->
                        Spacer(Modifier.height(12.dp))
                        Metric(
                            if (r.vpn) R.string.lab_row_vpn else R.string.lab_row_direct,
                            stamp(r.at) + "  ·  " + speed(r.downMbps),
                        )
                        NexusMeter(((r.downMbps ?: 0.0) / best).toFloat(), if (r.vpn) p.accentSoft else p.textTertiary, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        traffic?.let { t ->
            item {
                NexusCard(Modifier.fillMaxWidth()) {
                    CardHeader(NexusIcons.Layers, stringResource(R.string.lab_usage))
                    Spacer(Modifier.height(12.dp))
                    Metric(R.string.lab_download, Formatter.formatShortFileSize(context, t.received))
                    Metric(R.string.lab_upload, Formatter.formatShortFileSize(context, t.sent))
                }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                CardHeader(NexusIcons.Clock, stringResource(R.string.lab_timeline))
                Spacer(Modifier.height(10.dp))
                if (events.isEmpty()) {
                    Text(stringResource(R.string.lab_no_events), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                }
                events.take(12).forEach { e -> Metric(stateLabel(e.state), stamp(e.at)) }
                NexusGhostButton(
                    text = stringResource(R.string.lab_report),
                    onClick = { shareText(context, report(context, state, bridge.lastError.value, events, results)) },
                    icon = NexusIcons.Share,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
        }
    }
}

@Composable
private fun SpeedTile(label: Int, value: String, modifier: Modifier) {
    val p = Nexus.palette
    Column(
        modifier.clip(MaterialTheme.shapes.medium).background(p.glassStrong).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
        Text(value, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr))
    }
}

@Composable
private fun Metric(label: Int, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelMedium, color = Nexus.palette.textSecondary)
    }
}

private fun speed(v: Double?) = if (v == null) "—" else String.format(Locale.US, "%.1f Mbps", v)

private fun millis(v: Long?) = if (v == null) "—" else "$v ms"

private fun stamp(at: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(at))

private fun stepLabel(s: SpeedTester.Step) = when (s) {
    SpeedTester.Step.LATENCY -> R.string.lab_step_ping
    SpeedTester.Step.DNS -> R.string.lab_step_dns
    SpeedTester.Step.DOWNLOAD -> R.string.lab_step_down
    SpeedTester.Step.UPLOAD -> R.string.lab_step_up
}

/** Plain-text diagnostic report. It holds no server addresses or credentials. */
private fun report(
    context: Context,
    state: ConnectionState,
    lastError: String?,
    events: List<ConnectionHistory.Event>,
    results: List<LabStore.Entry>,
): String {
    val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    val text = buildString {
        appendLine("Nexus $version · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("State: $state")
        // Error messages from the engine may name the server, so hosts and IP addresses are masked.
        if (lastError != null) appendLine("Last error: " + lastError.replace(HOST, "[host]"))
        appendLine("--- timeline")
        events.forEach { appendLine("${stamp(it.at)} ${it.state}") }
        appendLine("--- speed tests")
        results.forEach {
            appendLine(
                "${stamp(it.at)} vpn=${it.vpn} down=${speed(it.downMbps)} up=${speed(it.upMbps)} " +
                    "ping=${millis(it.pingMs)} loss=${it.lossPercent}% dns=${millis(it.dnsMs)}",
            )
        }
    }
    return Redactor.redact(text)
}

private val HOST = Regex("""(\[[0-9a-fA-F:]+]|\b(\d{1,3}\.){3}\d{1,3}\b|\b([A-Za-z0-9-]+\.)+[A-Za-z]{2,}\b)(:\d+)?""")

internal fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, null)) }
}
