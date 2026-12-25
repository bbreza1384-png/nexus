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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import app.nexusvpn.design.NexusRadio
import android.app.Activity
import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import app.nexusvpn.core.config.CountryGuess
import app.nexusvpn.design.NexusGhostButton
import app.nexusvpn.design.FlagBadge
import app.nexusvpn.design.NexusIconButton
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
    var autoOn by remember { mutableStateOf(settingsStore.load().autoFastest) }
    var picked by remember { mutableStateOf(0) } // bumps when a server is chosen on this screen
    val autoPhase by auto.phase.collectAsState()
    val state by bridge.machine.state.collectAsState()
    val degraded by bridge.degraded.collectAsState()
    val error by bridge.lastError.collectAsState()
    val blocking by bridge.blocking.collectAsState()
    val since by clock.connectedSince.collectAsState()

    val activeId by bridge.activeServer.collectAsState()
    val selected = remember(state, activeId, picked) { repo.list().firstOrNull { it.id == activeId } ?: repo.selected() }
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

    // The selected server first, then the fastest of the others according to the last test.
    val shortlist = remember(state, picked) {
        val tested = probes.load()
        val chosenId = repo.selected()?.id
        repo.list()
            .sortedWith(compareBy({ it.id != chosenId }, { tested[it.id]?.medianMs ?: Long.MAX_VALUE }))
            .take(3)
            .map { it to tested[it.id] }
    }
    val chosenId = remember(state, picked) { repo.selected()?.id }
    val nextConnectHint = stringResource(R.string.home_next_connect)
    val openMenu = LocalOpenMenu.current
    val side = Modifier.padding(horizontal = 16.dp).fillMaxWidth()
    // The artwork is drawn for a near-black sky; light mode keeps the normal app background.
    val sky = if (p.isDark) Modifier.background(HOME_SKY) else Modifier

    Box(Modifier.fillMaxSize().then(sky)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HomeHeader(online, onMenu = openMenu, onShield = { onOpen("settings/security") })

            HomeHero(
                phase = phase,
                enabled = !busy && (running || autoBusy || selected != null),
                description = stringResource(if (running || autoBusy) R.string.disconnect else R.string.connect),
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
            )

            StatusPill(label, stateColor)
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
            Row(side, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                NexusIcon(NexusIcons.Clock, tint = p.textSecondary, iconSize = 16.dp)
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                    textAlign = TextAlign.Center,
                )
            }

            val e = error
            if (state == ConnectionState.ERROR && e != null && !autoBusy) {
                NexusCard(side, tint = p.danger) {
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
                NexusCard(side, tint = p.warning) {
                    Text(stringResource(R.string.dash_no_traffic), style = MaterialTheme.typography.bodyMedium, color = p.warning)
                }
            }

            val live = traffic.takeIf { state != ConnectionState.DISCONNECTED && state != ConnectionState.ERROR }
            Row(side, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat(NexusIcons.Download, Color(0xFF0AA8FF), stringResource(R.string.home_download), live?.let { formatBytes(it.received) } ?: "—")
                Stat(NexusIcons.Upload, Color(0xFFA81CF5), stringResource(R.string.home_upload), live?.let { formatBytes(it.sent) } ?: "—")
                Stat(NexusIcons.Pulse, p.success, stringResource(R.string.stat_ping), ping?.let { stringResource(R.string.home_ping_ms, it.toInt()) } ?: "—")
            }

            val automatic = autoOn && !running && !autoBusy
            NexusCard(
                side.padding(vertical = 2.dp),
                highlighted = true,
                corner = 20.dp,
                padding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                onClick = { onOpen(if (serverCount == 0) "servers/add" else "servers") },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    NexusIcon(if (automatic) NexusIcons.Bolt else NexusIcons.Server, tint = p.textSecondary, iconSize = 36.dp, strokeWidth = 2f)
                    if (selected != null && !automatic) FlagBadge(CountryGuess.of(selected.name), size = 30.dp)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.dash_selected), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                        Text(
                            when {
                                automatic -> stringResource(R.string.dash_auto_title)
                                selected != null -> cleanName(selected.name)
                                else -> stringResource(R.string.add_server)
                            },
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (selected != null && !automatic) {
                            val left = summary.remaining
                            Text(
                                selected.protocol.uppercase() +
                                    (if (left != null) "  •  " + stringResource(R.string.left_value, formatBytes(left)) else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.textSecondary,
                            )
                        }
                    }
                    Chevron()
                }
            }

            if (shortlist.isNotEmpty()) {
                Row(side, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NexusIcon(NexusIcons.Server, tint = p.textSecondary, iconSize = 24.dp, strokeWidth = 2f)
                    Text(stringResource(R.string.nav_servers), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Row(
                        Modifier.clip(CircleShape).clickable { onOpen("servers") }.padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(stringResource(R.string.view_all), style = MaterialTheme.typography.labelLarge, color = p.textSecondary)
                        Chevron(16.dp)
                    }
                }
                shortlist.forEach { (server, tested) ->
                    val current = server.id == selected?.id
                    ServerRow(
                        name = cleanName(server.name),
                        country = CountryGuess.of(server.name),
                        probe = if (current) shownProbe else tested,
                        checked = !autoOn && server.id == chosenId,
                        modifier = side,
                        onClick = {
                            settingsStore.save(settingsStore.load().copy(autoFastest = false))
                            autoOn = false
                            repo.select(server.id)
                            picked++
                            if (running && server.id != activeId) Toast.makeText(context, nextConnectHint, Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }
            Spacer(Modifier.height(4.dp + LocalBottomBarPadding.current))
        }
    }
}

private val HOME_SKY = Color(0xFF010216)

/** Flag emoji are dropped from names, because the row already draws the flag. */
private fun cleanName(name: String): String =
    name.replace(Regex("[\\x{1F1E6}-\\x{1F1FF}]"), "").trim(' ', '-', '|').ifEmpty { name }

@Composable
private fun HomeHeader(online: Boolean, onMenu: () -> Unit, onShield: () -> Unit) {
    val p = Nexus.palette
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(48.dp)) {
        NexusIconButton(
            icon = NexusIcons.Menu,
            onClick = onMenu,
            modifier = Modifier.align(Alignment.CenterStart),
            tint = Color(0xFF9B1CF5),
            description = stringResource(R.string.cd_menu),
        )
        // The wordmark is silver, so light mode writes the name instead.
        if (p.isDark) {
            Image(
                painterResource(R.drawable.nexus_wordmark),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier.height(32.dp).align(Alignment.Center),
            )
        } else {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, modifier = Modifier.align(Alignment.Center))
        }
        NexusIconButton(
            icon = NexusIcons.ShieldCheck,
            onClick = onShield,
            modifier = Modifier.align(Alignment.CenterEnd),
            tint = if (online) p.success else p.textTertiary,
            description = stringResource(R.string.security_title),
        )
    }
}

/**
 * The world map with the connect button on it. The numbers are positions in the 864 x 530 artwork.
 * The map is dim and grey while there is no connection and lights up with it.
 */
@Composable
private fun HomeHero(phase: OrbPhase, enabled: Boolean, description: String, onClick: () -> Unit) {
    val dark = Nexus.palette.isDark
    val glow by animateFloatAsState(
        when (phase) {
            OrbPhase.ONLINE -> 1f
            OrbPhase.WORKING -> 0.75f
            else -> 0f
        },
        tween(700),
        label = "heroGlow",
    )
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(864f / 530f), contentAlignment = Alignment.TopCenter) {
        val unit = maxWidth / 864f
        val orbSize = unit * 374f
        if (dark) {
            Image(
                painterResource(R.drawable.home_map),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
                alpha = 0.55f + 0.45f * glow,
                colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.3f + 0.7f * glow) }),
            )
        }
        PowerOrb(
            phase = phase,
            enabled = enabled,
            orbSize = orbSize,
            onClick = onClick,
            description = description,
            modifier = Modifier.offset(y = unit * 332f - orbSize / 2),
        )
    }
}

@Composable
private fun RowScope.Stat(icon: String, color: Color, label: String, value: String) {
    val p = Nexus.palette
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .weight(1f)
            .clip(shape)
            .background(p.glass, shape)
            .border(1.dp, p.glassBorderBottom, shape)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NexusIcon(icon, tint = color, iconSize = 24.dp, strokeWidth = 2.8f)
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = p.textSecondary, maxLines = 1)
            val cut = value.lastIndexOf(' ')
            Text(
                buildAnnotatedString {
                    if (cut < 0) {
                        append(value)
                    } else {
                        append(value.substring(0, cut))
                        withStyle(SpanStyle(fontSize = 11.sp)) { append(value.substring(cut)) }
                    }
                },
                style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ServerRow(name: String, country: String?, probe: ProbeResult?, checked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    NexusCard(modifier, corner = 14.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FlagBadge(country, size = 26.dp)
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            PingBars(probe)
            NexusRadio(selected = checked)
        }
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
