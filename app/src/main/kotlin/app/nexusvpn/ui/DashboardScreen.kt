package app.nexusvpn.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.nexusvpn.core.config.Protocols
import app.nexusvpn.core.bench.ProbeResult
import app.nexusvpn.core.bench.ServerTester
import app.nexusvpn.core.bench.Target
import app.nexusvpn.engine.ConnectionHistory
import app.nexusvpn.engine.SocketConnector
import app.nexusvpn.engine.SpeedTester
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import app.nexusvpn.core.config.CountryGuess
import app.nexusvpn.design.NexusGhostButton
import app.nexusvpn.design.FlagBadge
import app.nexusvpn.design.IconBadge
import app.nexusvpn.design.NexusIconButton
import app.nexusvpn.design.NexusMeter
import app.nexusvpn.engine.SubscriptionStore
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.nexusvpn.R
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusIcon
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.OrbPhase
import app.nexusvpn.design.PowerOrb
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
fun DashboardScreen(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val p = Nexus.palette
    val bridge: EngineBridge = koinInject()
    val repo: ProfileRepository = koinInject()
    val probes: ProbeStore = koinInject()
    val clock: ConnectionClock = koinInject()
    val auto: AutoConnector = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val subscriptionStore: SubscriptionStore = koinInject()
    val history: ConnectionHistory = koinInject()
    val autoOn = remember { settingsStore.load().autoFastest }
    val autoPhase by auto.phase.collectAsState()
    val state by bridge.machine.state.collectAsState()
    val degraded by bridge.degraded.collectAsState()
    val error by bridge.lastError.collectAsState()
    val blocking by bridge.blocking.collectAsState()
    val since by clock.connectedSince.collectAsState()

    val activeId by bridge.activeServer.collectAsState()
    val selected = remember(state, activeId) { repo.list().firstOrNull { it.id == activeId } ?: repo.selected() }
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
                // Checked again while it fails, so the warning disappears once traffic goes through.
                while (true) {
                    val result = IpCheck.fetch()
                    ipResult = result
                    if (result.error == null) break
                    delay(10_000)
                }
            }
            ConnectionState.DISCONNECTED, ConnectionState.ERROR -> ipResult = null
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

    val running = state == ConnectionState.PREPARING || state == ConnectionState.CONNECTING ||
        state == ConnectionState.CONNECTED || state == ConnectionState.RECONNECTING ||
        state == ConnectionState.FAILING_OVER || blocking
    val busy = state == ConnectionState.STOPPING
    val autoBusy = autoPhase is AutoConnector.Phase.Testing || autoPhase is AutoConnector.Phase.Trying ||
        autoPhase is AutoConnector.Phase.Checking

    val phase = if (autoBusy) OrbPhase.WORKING else when (state) {
        ConnectionState.DISCONNECTED -> OrbPhase.IDLE
        ConnectionState.CONNECTED -> OrbPhase.ONLINE
        ConnectionState.ERROR -> OrbPhase.ERROR
        else -> OrbPhase.WORKING
    }
    val stateColor = when (phase) {
        OrbPhase.IDLE -> p.textTertiary
        OrbPhase.WORKING -> p.warning
        OrbPhase.ONLINE -> p.success
        OrbPhase.ERROR -> p.danger
    }
    val label = stringResource(
        when {
            autoBusy -> R.string.state_connecting
            blocking && state == ConnectionState.ERROR -> R.string.state_blocked
            else -> stateLabel(state)
        },
    )

    val subs = remember { subscriptionStore.list() }
    val summary = remember(subs) { UsageSummary.of(subs) }
    val serverCount = remember(state) { repo.list().size }

    // Live numbers. They are measured only while the screen is visible.
    var traffic by remember { mutableStateOf<ConnectionHistory.Traffic?>(null) }
    var rate by remember { mutableStateOf<ConnectionHistory.Traffic?>(null) }
    var livePing by remember(selected?.id, state) { mutableStateOf<Long?>(null) }
    val owner = LocalLifecycleOwner.current
    val online = state == ConnectionState.CONNECTED

    LaunchedEffect(state, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = history.sessionTraffic()
            var lastAt = SystemClock.elapsedRealtime()
            traffic = last
            rate = null
            while (true) {
                delay(1_000)
                val now = history.sessionTraffic()
                val at = SystemClock.elapsedRealtime()
                val before = last
                val ms = (at - lastAt).coerceAtLeast(1L)
                rate = if (now == null || before == null) null else ConnectionHistory.Traffic(
                    (now.received - before.received).coerceAtLeast(0L) * 1000L / ms,
                    (now.sent - before.sent).coerceAtLeast(0L) * 1000L / ms,
                )
                traffic = now
                last = now
                lastAt = at
            }
        }
    }

    LaunchedEffect(state, selected?.id, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (state == ConnectionState.CONNECTED) {
                SpeedTester.ping() // the first request pays for the handshake, so it is not shown
                while (true) {
                    livePing = SpeedTester.ping()
                    delay(3_000)
                }
            } else if (state == ConnectionState.DISCONNECTED || state == ConnectionState.ERROR) {
                val server = selected ?: return@repeatOnLifecycle
                if (!Protocols.canTcpTest(server.protocol)) return@repeatOnLifecycle
                while (true) {
                    ServerTester(SocketConnector()).testAll(
                        listOf(Target(server.id, server.host, server.port)),
                        onResult = { r -> livePing = r.medianMs },
                    )
                    delay(8_000)
                }
            }
        }
    }
    // While connected only a live value is shown; otherwise the last test fills the gap.
    val ping = livePing ?: if (online) null else probe?.medianMs
    val shownProbe = selected?.let { server -> ping?.let { ProbeResult(server.id, it, 1, 0, System.currentTimeMillis()) } }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HomeHeader(label, stateColor, onMenu = LocalOpenMenu.current, onBell = { openNotificationSettings(context) })

            val orbSize = 196.dp
            Box(Modifier.fillMaxWidth().height(orbSize), contentAlignment = Alignment.Center) {
                // The ring of the orb sits at 0.38 of its size from the centre.
                HeroScene(phase, orbSize * 0.38f, Modifier.matchParentSize())
                PowerOrb(
                    phase = phase,
                    enabled = !busy && (running || autoBusy || selected != null),
                    orbSize = orbSize,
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
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp))
                val ap = autoPhase
                val hint = when {
                    ap is AutoConnector.Phase.Testing -> stringResource(R.string.dash_auto_testing)
                    ap is AutoConnector.Phase.Trying -> stringResource(R.string.dash_auto_trying, ap.name, ap.index, ap.total)
                    state == ConnectionState.CONNECTED -> stringResource(R.string.dash_online_for, formatDuration(elapsed))
                    ap is AutoConnector.Phase.AllFailed && !running -> stringResource(R.string.dash_auto_failed)
                    blocking && state == ConnectionState.ERROR -> stringResource(R.string.dash_hint_blocked)
                    state == ConnectionState.ERROR -> stringResource(R.string.dash_hint_failed)
                    state == ConnectionState.STOPPING -> stringResource(R.string.state_stopping)
                    phase == OrbPhase.WORKING -> stringResource(R.string.dash_hint_working)
                    selected == null -> stringResource(R.string.dash_no_server)
                    else -> stringResource(R.string.dash_hint_idle)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NexusIcon(NexusIcons.Clock, tint = p.accentSoft, iconSize = 16.dp)
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                        color = p.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            val e = error
            if (state == ConnectionState.ERROR && e != null && !autoBusy) {
                NexusCard(Modifier.fillMaxWidth(), tint = p.danger) {
                    Text(stringResource(R.string.last_error, e), style = MaterialTheme.typography.bodyMedium, color = p.danger)
                    if (blocking) {
                        NexusGhostButton(
                            text = stringResource(R.string.retry_now),
                            onClick = { bridge.retry(context) },
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            // The same health check that decides about reconnecting, so the warning agrees with the state.
            if (state == ConnectionState.CONNECTED && degraded) {
                NexusCard(Modifier.fillMaxWidth(), tint = p.warning) {
                    Text(stringResource(R.string.dash_no_traffic), style = MaterialTheme.typography.bodyMedium, color = p.warning)
                }
            }

            val automatic = autoOn && !running && !autoBusy
            NexusCard(Modifier.fillMaxWidth(), onClick = { onOpen("servers") }, padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    IconBadge(if (automatic) NexusIcons.Bolt else NexusIcons.Globe, Color(0xFF3D4BFF), size = 56.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(stringResource(R.string.dash_selected), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                        if (automatic) {
                            Text(stringResource(R.string.dash_auto_title), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.dash_auto_sub), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        } else if (selected != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Dot(p.success)
                                Text(selected.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            StatusPill(selected.protocol.uppercase(), p.accentSoft)
                        } else {
                            Text(stringResource(R.string.dash_no_server), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Chevron()
                }
            }

            NexusCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 12.dp, horizontal = 4.dp)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                    val live = traffic.takeIf { state != ConnectionState.DISCONNECTED && state != ConnectionState.ERROR }
                    Stat(
                        NexusIcons.Download, Color(0xFF3D7BFF),
                        live?.let { formatBytes(it.received) } ?: "—",
                        stringResource(R.string.stat_downloaded),
                        rate?.takeIf { online }?.let { formatBytes(it.received) + "/s" },
                    )
                    Divider()
                    Stat(
                        NexusIcons.Upload, Color(0xFFC13BFF),
                        live?.let { formatBytes(it.sent) } ?: "—",
                        stringResource(R.string.stat_uploaded),
                        rate?.takeIf { online }?.let { formatBytes(it.sent) + "/s" },
                    )
                    Divider()
                    Stat(
                        NexusIcons.Bars, Color(0xFF8F93FF),
                        ping?.let { stringResource(R.string.lat_ms, it.toInt()) } ?: "—",
                        stringResource(R.string.stat_ping),
                        null,
                    )
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(NexusIcons.Layers, Color(0xFF6A3BFF), size = 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(stringResource(R.string.nav_servers), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.servers_subtitle), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                }
                Row(
                    Modifier
                        .clip(CircleShape)
                        .border(1.dp, p.border, CircleShape)
                        .clickable { onOpen("servers") }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(stringResource(R.string.view_all), style = MaterialTheme.typography.labelMedium)
                    Chevron(14.dp)
                }
            }

            NexusCard(
                Modifier.fillMaxWidth(),
                highlighted = selected != null,
                onClick = { onOpen(if (serverCount == 0) "servers/add" else "servers") },
                padding = PaddingValues(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (selected != null) {
                        FlagBadge(CountryGuess.of(selected.name), size = 52.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(selected.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val left = summary.remaining
                            Text(
                                selected.protocol.uppercase() +
                                    (if (left != null) "  •  " + stringResource(R.string.left_value, formatBytes(left)) else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textSecondary,
                            )
                            summary.fraction?.let { NexusMeter(it, Color(0xFF8A3BFF), Modifier.fillMaxWidth().padding(top = 2.dp)) }
                        }
                        PingBars(shownProbe)
                    } else {
                        IconBadge(NexusIcons.Plus, Color(0xFF3D4BFF))
                        Text(stringResource(R.string.add_server), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    }
                    Chevron()
                }
            }
            Spacer(Modifier.height(4.dp + LocalBottomBarPadding.current))
        }
    }
}

@Composable
private fun HomeHeader(label: String, color: Color, onMenu: () -> Unit, onBell: () -> Unit) {
    val p = Nexus.palette
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        NexusIconButton(
            icon = NexusIcons.Menu,
            onClick = onMenu,
            modifier = Modifier.size(36.dp),
            tint = p.textPrimary,
            description = stringResource(R.string.cd_menu),
        )
        Image(painterResource(R.drawable.nexus_logo), contentDescription = null, modifier = Modifier.height(34.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp))
            Text(
                stringResource(R.string.tagline),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = p.textSecondary,
                maxLines = 1,
            )
        }
        StatusPill(label, color)
        NexusIconButton(
            icon = NexusIcons.Bell,
            onClick = onBell,
            modifier = Modifier.size(36.dp),
            tint = p.textPrimary,
            description = stringResource(R.string.notif_channel),
        )
    }
}

@Composable
private fun RowScope.Stat(icon: String, color: Color, value: String, label: String, detail: String?) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        NexusIcon(icon, tint = color, iconSize = 24.dp, strokeWidth = 2.2f)
        Text(value, style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Content), maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Nexus.palette.textSecondary, maxLines = 1)
        // Always present, so the card does not change height when the speed appears.
        Text(
            detail ?: " ",
            style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
private fun Divider() {
    Box(Modifier.width(1.dp).fillMaxHeight().background(Nexus.palette.track))
}

private fun openNotificationSettings(context: android.content.Context) {
    runCatching {
        val intent = if (Build.VERSION.SDK_INT >= 26) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        }
        context.startActivity(intent)
    }
}

@StringRes
fun stateLabel(s: ConnectionState): Int = when (s) {
    ConnectionState.DISCONNECTED -> R.string.state_stopped
    ConnectionState.PREPARING -> R.string.state_starting
    ConnectionState.CONNECTING -> R.string.state_connecting
    ConnectionState.CONNECTED -> R.string.state_connected
    ConnectionState.RECONNECTING -> R.string.state_reconnecting
    ConnectionState.FAILING_OVER -> R.string.state_failing_over
    ConnectionState.STOPPING -> R.string.state_stopping
    ConnectionState.ERROR -> R.string.state_failed
}

/** Starts a connection: automatic (fastest working server) or straight to the selected server. */
private fun launchConnection(context: android.content.Context, auto: Boolean, connector: AutoConnector, bridge: EngineBridge) {
    if (auto) connector.begin(context) else bridge.start(context)
}
