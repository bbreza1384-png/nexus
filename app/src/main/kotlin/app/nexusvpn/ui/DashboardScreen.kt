package app.nexusvpn.ui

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

    val subs = remember { subscriptionStore.list() }
    val summary = remember(subs) { UsageSummary.of(subs) }
    val serverCount = remember(state) { repo.list().size }

    Box(Modifier.fillMaxSize()) {
        TopArt(R.drawable.art_hero, Modifier.padding(top = 40.dp))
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

            PowerOrb(
                phase = phase,
                enabled = !busy && (running || autoBusy || selected != null),
                orbSize = 196.dp,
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

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp))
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
            if (state == ConnectionState.FAILED && e != null && !autoBusy) {
                NexusCard(Modifier.fillMaxWidth(), tint = p.danger) {
                    Text(stringResource(R.string.last_error, e), style = MaterialTheme.typography.bodyMedium, color = p.danger)
                }
            }
            val check = ipResult
            if (state == ConnectionState.CONNECTED && !checking && check != null && check.error != null) {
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
                    Stat(NexusIcons.Download, Color(0xFF3D7BFF), summary.download?.let { formatBytes(it) } ?: "—", stringResource(R.string.stat_downloaded))
                    Divider()
                    Stat(NexusIcons.Upload, Color(0xFFC13BFF), summary.upload?.let { formatBytes(it) } ?: "—", stringResource(R.string.stat_uploaded))
                    Divider()
                    Stat(
                        NexusIcons.Clock, p.success,
                        summary.daysLeft?.let { stringResource(R.string.days_value, it) } ?: "—",
                        stringResource(R.string.stat_expires),
                    )
                    Divider()
                    Stat(
                        NexusIcons.Bars, Color(0xFF8F93FF),
                        probe?.medianMs?.let { stringResource(R.string.lat_ms, it.toInt()) } ?: "—",
                        stringResource(R.string.stat_ping),
                    )
                }
            }

            NexusCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 12.dp, horizontal = 4.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    QuickAction(NexusIcons.Bolt, Color(0xFF3D4BFF), stringResource(R.string.quick_speed)) { onOpen("lab") }
                    QuickAction(NexusIcons.Layers, Color(0xFF1E90FF), stringResource(R.string.quick_compare)) { onOpen("servers/compare") }
                    QuickAction(NexusIcons.ShieldCheck, Color(0xFF12C8C0), stringResource(R.string.quick_security)) { onOpen("settings/security") }
                    QuickAction(NexusIcons.Gear, Color(0xFF8A3BFF), stringResource(R.string.quick_diag)) { onOpen("settings/diagnostics") }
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
                        PingBars(probe)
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
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // The logo doubles as the menu button.
        Image(
            painterResource(R.drawable.nexus_logo),
            contentDescription = stringResource(R.string.cd_menu),
            modifier = Modifier.height(42.dp).clickable(onClick = onMenu),
        )
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp))
            Text(stringResource(R.string.tagline), style = MaterialTheme.typography.labelSmall, color = p.textSecondary, maxLines = 1)
        }
        StatusPill(label, color)
        NexusIconButton(
            icon = NexusIcons.Bell,
            onClick = onBell,
            tint = p.textPrimary,
            description = stringResource(R.string.notif_channel),
        )
    }
}

@Composable
private fun RowScope.Stat(icon: String, color: Color, value: String, label: String) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        NexusIcon(icon, tint = color, iconSize = 24.dp, strokeWidth = 2.2f)
        Text(value, style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Content), maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Nexus.palette.textSecondary, maxLines = 1)
    }
}

@Composable
private fun Divider() {
    Box(Modifier.width(1.dp).fillMaxHeight().background(Nexus.palette.track))
}

@Composable
private fun RowScope.QuickAction(icon: String, color: Color, label: String, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconBadge(icon, color, size = 42.dp)
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, minLines = 2, maxLines = 2)
    }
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
