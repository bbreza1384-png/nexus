package app.nexusvpn.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.nexusvpn.R
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.design.CardHeader
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusGhostButton
import app.nexusvpn.design.NexusIcon
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.OrbPhase
import app.nexusvpn.design.PowerOrb
import app.nexusvpn.design.SignalBars
import app.nexusvpn.design.StatusPill
import app.nexusvpn.engine.AutoConnector
import app.nexusvpn.engine.ConnectionClock
import app.nexusvpn.engine.EngineBridge
import app.nexusvpn.engine.IpCheck
import app.nexusvpn.engine.ProbeStore
import app.nexusvpn.engine.ProfileRepository
import app.nexusvpn.engine.SettingsStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
fun DashboardScreen() {
    val context = LocalContext.current
    val p = Nexus.palette
    val bridge: EngineBridge = koinInject()
    val repo: ProfileRepository = koinInject()
    val probes: ProbeStore = koinInject()
    val clock: ConnectionClock = koinInject()
    val auto: AutoConnector = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val autoOn = remember { settingsStore.load().autoFastest }
    val autoPhase by auto.phase.collectAsState()
    val state by bridge.machine.state.collectAsState()
    val error by bridge.lastError.collectAsState()
    val since by clock.connectedSince.collectAsState()

    val selected = remember(state) { repo.selected() }
    val probe = remember(selected?.id) { selected?.let { probes.load()[it.id] } }
    var ipResult by remember { mutableStateOf<IpCheck.Result?>(null) }
    var checking by remember { mutableStateOf(false) }
    var elapsed by remember { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()

    fun runIpCheck() {
        if (checking) return
        checking = true
        scope.launch {
            ipResult = IpCheck.fetch()
            checking = false
        }
    }

    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) launchConnection(context, autoOn, auto, bridge)
    }

    fun proceed() {
        val intent = VpnService.prepare(context)
        if (intent != null) vpnLauncher.launch(intent) else launchConnection(context, autoOn, auto, bridge)
    }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        proceed()
    }

    fun onConnectClicked() {
        val needsNotificationPermission = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsNotificationPermission) notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else proceed()
    }

    LaunchedEffect(state) {
        when (state) {
            ConnectionState.CONNECTED -> {
                delay(1500)
                runIpCheck()
            }
            ConnectionState.STOPPED, ConnectionState.FAILED -> ipResult = null
            else -> {}
        }
    }

    // The timer counts from the moment the engine really reached CONNECTED (see ConnectionClock).
    LaunchedEffect(since) {
        val start = since
        if (start == null) {
            elapsed = 0L
        } else {
            while (true) {
                elapsed = (SystemClock.elapsedRealtime() - start) / 1000L
                delay(1000L)
            }
        }
    }

    val running = state == ConnectionState.STARTING || state == ConnectionState.CONNECTING ||
        state == ConnectionState.CONNECTED || state == ConnectionState.RECONNECTING
    val busy = state == ConnectionState.STOPPING
    val autoBusy = autoPhase is AutoConnector.Phase.Testing || autoPhase is AutoConnector.Phase.Trying ||
        autoPhase is AutoConnector.Phase.Checking

    val phase = if (autoBusy) OrbPhase.WORKING else when (state) {
        ConnectionState.STOPPED -> OrbPhase.IDLE
        ConnectionState.CONNECTED -> OrbPhase.ONLINE
        ConnectionState.FAILED -> OrbPhase.ERROR
        else -> OrbPhase.WORKING
    }
    val stateColor = when (phase) {
        OrbPhase.IDLE -> p.textTertiary
        OrbPhase.WORKING -> p.warning
        OrbPhase.ONLINE -> p.success
        OrbPhase.ERROR -> p.danger
    }
    val label = stringResource(if (autoBusy && !running) R.string.state_connecting else stateLabel(state))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(painterResource(R.drawable.nexus_logo), contentDescription = null, modifier = Modifier.height(32.dp))
                Text(
                    stringResource(R.string.app_name),
                    style = TextStyle(
                        brush = Brush.horizontalGradient(listOf(p.textPrimary, p.accentSoft)),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }
            StatusPill(label, stateColor)
        }

        Spacer(Modifier.height(4.dp))
        PowerOrb(
            phase = phase,
            enabled = !busy && (running || autoBusy || selected != null),
            onClick = {
                if (autoBusy) {
                    auto.cancel()
                    if (running) bridge.stop(context)
                } else if (running) {
                    bridge.stop(context)
                } else {
                    onConnectClicked()
                }
            },
            description = stringResource(if (running || autoBusy) R.string.disconnect else R.string.connect),
        )

        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.headlineMedium)
            val ap = autoPhase
            val hint = when {
                ap is AutoConnector.Phase.Testing -> stringResource(R.string.dash_auto_testing)
                ap is AutoConnector.Phase.Trying -> stringResource(R.string.dash_auto_trying, ap.name, ap.index, ap.total)
                state == ConnectionState.CONNECTED -> stringResource(R.string.dash_online_for, formatDuration(elapsed))
                ap is AutoConnector.Phase.AllFailed && !running -> stringResource(R.string.dash_auto_failed)
                state == ConnectionState.FAILED -> stringResource(R.string.dash_hint_failed)
                state == ConnectionState.STOPPING -> stringResource(R.string.state_stopping)
                phase == OrbPhase.WORKING -> stringResource(R.string.dash_hint_working)
                selected == null -> stringResource(R.string.dash_no_server)
                else -> stringResource(R.string.dash_hint_idle)
            }
            Text(
                hint,
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                color = p.textSecondary,
                textAlign = TextAlign.Center,
            )
        }

        val e = error
        if (state == ConnectionState.FAILED && e != null && !autoBusy) {
            NexusCard(Modifier.fillMaxWidth(), tint = p.danger) {
                Text(
                    stringResource(R.string.last_error, e),
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.danger,
                )
            }
        }

        val check = ipResult
        if (state == ConnectionState.CONNECTED && !checking && check != null && check.error != null) {
            NexusCard(Modifier.fillMaxWidth(), tint = p.warning) {
                Text(stringResource(R.string.dash_no_traffic), style = MaterialTheme.typography.bodyMedium, color = p.warning)
            }
        }

        NexusCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.dash_selected), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
            Spacer(Modifier.height(12.dp))
            if (autoOn && !running && !autoBusy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) { NexusIcon(NexusIcons.Bolt, tint = p.accentSoft, iconSize = 26.dp) }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.dash_auto_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.dash_auto_sub), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                    }
                }
            } else if (selected != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) { NexusIcon(NexusIcons.Globe, tint = p.accentSoft, iconSize = 26.dp) }
                    Column(Modifier.weight(1f)) {
                        Text(selected.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(6.dp))
                        Row { StatusPill(selected.protocol.uppercase(), p.accentSoft) }
                    }
                    val ms = probe?.medianMs
                    if (ms != null) {
                        val level = qualityLevel(probe)
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SignalBars(level, qualityColor(level))
                            Text(
                                stringResource(R.string.lat_ms, ms.toInt()),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.textSecondary,
                            )
                        }
                    }
                }
            } else {
                Text(stringResource(R.string.dash_no_server), style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            }
        }

        NexusCard(Modifier.fillMaxWidth()) {
            CardHeader(NexusIcons.Pin, stringResource(R.string.ip_title))
            Spacer(Modifier.height(14.dp))
            val r = ipResult
            if (checking) {
                Text(stringResource(R.string.ip_checking), style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            } else if (r == null) {
                Text(stringResource(R.string.ip_hint), style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            } else if (r.error != null) {
                Text(stringResource(R.string.ip_error, r.error), style = MaterialTheme.typography.bodyMedium, color = p.danger)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.ip_label), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                        Text(
                            r.ip ?: "?",
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StatusPill(r.country ?: "?", p.accentSoft)
                }
            }
            Spacer(Modifier.height(14.dp))
            NexusGhostButton(
                text = stringResource(R.string.ip_check),
                onClick = { runIpCheck() },
                enabled = !checking,
                icon = NexusIcons.Pulse,
            )
        }
        Spacer(Modifier.height(8.dp + LocalBottomBarPadding.current))
    }
}

@StringRes
fun stateLabel(s: ConnectionState): Int = when (s) {
    ConnectionState.STOPPED -> R.string.state_stopped
    ConnectionState.STARTING -> R.string.state_starting
    ConnectionState.CONNECTING -> R.string.state_connecting
    ConnectionState.CONNECTED -> R.string.state_connected
    ConnectionState.RECONNECTING -> R.string.state_reconnecting
    ConnectionState.STOPPING -> R.string.state_stopping
    ConnectionState.FAILED -> R.string.state_failed
}

/** Starts a connection: automatic (fastest working server) or straight to the selected server. */
private fun launchConnection(context: android.content.Context, auto: Boolean, connector: AutoConnector, bridge: EngineBridge) {
    if (auto) connector.begin(context) else bridge.start(context)
}
