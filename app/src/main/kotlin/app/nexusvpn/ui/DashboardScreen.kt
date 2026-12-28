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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.mutableStateListOf
import java.util.Locale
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
import androidx.compose.ui.graphics.Brush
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
    val downs = remember { mutableStateListOf<Float>() }
    val ups = remember { mutableStateListOf<Float>() }
    val pings = remember(selected?.id, state) { mutableStateListOf<Float>() }
    LaunchedEffect(state, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = history.sessionTraffic()
            var lastAt = SystemClock.elapsedRealtime()
            traffic = last
            rate = null
            downs.clear(); ups.clear()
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
                val r = rate
                if (r != null && online) {
                    downs.add(r.received.toFloat()); ups.add(r.sent.toFloat())
                    if (downs.size > 30) { downs.removeAt(0); ups.removeAt(0) }
                }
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
                    livePing?.let { pings.add(it.toFloat()) }
                    if (pings.size > 30) pings.removeAt(0)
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
            .map { it to tested[it.id] }
    }
    val chosenId = remember(state, picked) { repo.selected()?.id }
    val nextConnectHint = stringResource(R.string.home_next_connect)
    val openMenu = LocalOpenMenu.current
    val side = Modifier.padding(horizontal = 16.dp).fillMaxWidth()
    // The artwork is drawn for a near-black sky; light mode keeps the normal app background.
    val sky = if (p.isDark) Modifier.background(HOME_SKY) else Modifier

    // Dark mode is the designed screen itself, with the live values drawn on top of it.
    if (p.isDark) {
        val phaseNow = autoPhase
        val e = error
        val line = when {
            phaseNow is AutoConnector.Phase.Testing -> stringResource(R.string.dash_auto_testing)
            phaseNow is AutoConnector.Phase.Trying -> stringResource(R.string.dash_auto_trying, phaseNow.name, phaseNow.index, phaseNow.total)
            state == ConnectionState.CONNECTED && degraded -> stringResource(R.string.dash_no_traffic)
            state == ConnectionState.CONNECTED -> formatDuration(elapsed)
            state == ConnectionState.ERROR && e != null -> stringResource(R.string.last_error, e)
            state == ConnectionState.STOPPING -> stringResource(R.string.state_stopping)
            phase == OrbPhase.WORKING -> stringResource(R.string.dash_hint_working)
            selected == null -> stringResource(R.string.dash_no_server)
            else -> stringResource(R.string.dash_hint_idle)
        }
        val speed = rate.takeIf { online }
        FullHome(
            phase = phase,
            enabled = !busy && (running || autoBusy || selected != null),
            buttonText = stringResource(if (running || autoBusy) R.string.disconnect else R.string.connect),
            status = label,
            statusColor = stateColor,
            line = line,
            values = listOf(
                speed?.let { formatBytes(it.received) + "/s" } ?: "—",
                speed?.let { formatBytes(it.sent) + "/s" } ?: "—",
                ping?.let { stringResource(R.string.home_ping_ms, it.toInt()) } ?: "—",
            ),
            histories = listOf(downs, ups, pings),
            servers = shortlist.take(3).map { (server, tested) ->
                val current = server.id == selected?.id
                val country = CountryGuess.of(server.name)
                HomeServer(
                    name = cleanName(server.name),
                    country = country,
                    detail = listOfNotNull(country?.let { Locale("", it).displayCountry }, server.protocol.uppercase()).joinToString("  •  "),
                    ms = if (current) ping else tested?.medianMs,
                    onClick = {
                        settingsStore.save(settingsStore.load().copy(autoFastest = false))
                        autoOn = false
                        repo.select(server.id)
                        picked++
                        if (running && server.id != activeId) Toast.makeText(context, nextConnectHint, Toast.LENGTH_SHORT).show()
                    },
                )
            },
            onPower = {
                if (autoBusy) {
                    auto.cancel()
                    if (running) bridge.stop(context)
                } else if (running) {
                    bridge.stop(context)
                } else {
                    onConnectClicked()
                }
            },
            onStatus = { if (blocking && state == ConnectionState.ERROR) bridge.retry(context) },
            onMenu = openMenu,
            onServers = { onOpen(if (serverCount == 0) "servers/add" else "servers") },
            onSettings = { onOpen("settings") },
        )
        return
    }

    Box(Modifier.fillMaxSize().then(sky)) {
        if (p.isDark) {
            Image(painterResource(R.drawable.mock_backdrop), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            HomeAtmosphere(Modifier.fillMaxSize())
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 10.dp, bottom = LocalBottomBarPadding.current + 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          item {
          Column(verticalArrangement = Arrangement.spacedBy(13.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HomeHeader(onMenu = openMenu)

            val Hero: @Composable (OrbPhase, Boolean, Boolean, String, () -> Unit) -> Unit = { ph, stop, on, text, click ->
                if (p.isDark) MockHero(ph, on, text, click) else HomeHero(ph, stop, on, text, click)
            }
            Hero(
                phase,
                busy,
                !busy && (running || autoBusy || selected != null),
                stringResource(if (running || autoBusy) R.string.disconnect else R.string.connect),
                {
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

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("‹‹‹", color = Color(0xFFC53CFF), fontSize = 24.sp)
                StatusPill(label, stateColor)
                Text("›››", color = Color(0xFF19CFFF), fontSize = 24.sp)
            }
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
            val speed = rate.takeIf { online }
            fun total(label: String, bytes: Long?) = if (bytes == null) label else label + " · " + formatBytes(bytes)
            Row(side, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WaveStat(NexusIcons.Download, Color(0xFFC53CFF), total(stringResource(R.string.home_download), live?.received),
                    speed?.let { formatBytes(it.received) + "/s" } ?: "—", downs, Modifier.weight(1f))
                WaveStat(NexusIcons.Upload, Color(0xFF19CFFF), total(stringResource(R.string.home_upload), live?.sent),
                    speed?.let { formatBytes(it.sent) + "/s" } ?: "—", ups, Modifier.weight(1f))
                WaveStat(NexusIcons.Pulse, Color(0xFF3AA0FF), stringResource(R.string.stat_ping),
                    ping?.let { stringResource(R.string.home_ping_ms, it.toInt()) } ?: "—", pings, Modifier.weight(1f))
            }

            val automatic = autoOn && !running && !autoBusy
            val left = summary.remaining
            NexusCard(side, highlighted = true, corner = 26.dp, padding = PaddingValues(horizontal = 16.dp, vertical = 16.dp), onClick = { onOpen(if (serverCount == 0) "servers/add" else "servers") }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NexusIcon(if (automatic) NexusIcons.Bolt else NexusIcons.Server, tint = Color(0xFFC53CFF), iconSize = 28.dp, strokeWidth = 2f)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (serverCount == 0) R.string.add_server else R.string.nav_servers), style = MaterialTheme.typography.titleMedium)
                        val note = listOfNotNull(
                            if (automatic) stringResource(R.string.dash_auto_title) else null,
                            left?.let { stringResource(R.string.left_value, formatBytes(it)) },
                        ).joinToString("  •  ")
                        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
                    }
                    Text(stringResource(R.string.view_all), style = MaterialTheme.typography.labelLarge, color = p.textSecondary)
                    Chevron(16.dp)
                }
            }
          }
          }
            item {
                Row(side.padding(top = 5.dp, bottom = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.nav_servers), style = MaterialTheme.typography.titleMedium, color = p.textPrimary, modifier = Modifier.weight(1f))
                    Text(serverCount.toString(), style = MaterialTheme.typography.labelLarge, color = p.textSecondary)
                }
            }
            items(shortlist) { (server, tested) ->
                val current = server.id == selected?.id
                ServerRow(
                    name = cleanName(server.name),
                    country = CountryGuess.of(server.name),
                    protocol = server.protocol.uppercase(),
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
            item {
                if (p.isDark) {
                    Image(painterResource(R.drawable.mock_globe), contentDescription = null, modifier = Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                } else {
                    Horizon(Modifier.fillMaxWidth().height(124.dp).padding(top = 8.dp))
                }
            }
        }
    }
}

private val HOME_SKY = Color(0xFF010216)

/** Flag emoji are dropped from names, because the row already draws the flag. */
private fun cleanName(name: String): String =
    name.replace(Regex("[\\x{1F1E6}-\\x{1F1FF}]"), "").trim(' ', '-', '|').ifEmpty { name }

@Composable
private fun HomeHeader(onMenu: () -> Unit) {
    val p = Nexus.palette
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(58.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(15.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF5726C9), Color(0xFF172D86), Color(0xFF087FAD))))
                .border(1.dp, Color(0xFF8A78FF).copy(alpha = 0.55f), RoundedCornerShape(15.dp)),
            contentAlignment = Alignment.Center,
        ) {
            NexusIconButton(
                icon = NexusIcons.Menu,
                onClick = onMenu,
                modifier = Modifier.size(42.dp),
                tint = Color.White,
                description = stringResource(R.string.cd_menu),
            )
        }
        Spacer(Modifier.weight(1f))
        if (p.isDark) {
            Image(
                painterResource(R.drawable.mock_logo),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier.height(50.dp),
            )
            // Balances the menu button so that the logo sits in the middle.
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(44.dp))
        } else Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            Text("PRIVATE  •  FAST  •  SECURE", style = MaterialTheme.typography.labelSmall, color = p.textTertiary, letterSpacing = 1.15.sp)
        }
    }
}

/** The animated world map, orbit rings and the connect button, all driven by the real state. */
@Composable
private fun HomeHero(phase: OrbPhase, stopping: Boolean, enabled: Boolean, description: String, onClick: () -> Unit) {
    val strength by animateFloatAsState(
        when (phase) {
            OrbPhase.ONLINE -> 1f
            OrbPhase.WORKING -> 0.85f
            else -> 0.45f
        },
        tween(700),
        label = "rings",
    )
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.28f), contentAlignment = Alignment.Center) {
        val orb = maxWidth * 0.43f
        HeroScene(phase, orb * 0.38f, Modifier.fillMaxSize())
        val speed = when {
            stopping -> -1.6f
            phase == OrbPhase.WORKING -> 2.4f
            phase == OrbPhase.ONLINE -> 1f
            else -> 0.25f
        }
        OrbitRings(speed, strength, Modifier.size(orb * 1.72f))
        PowerOrb(phase = phase, enabled = enabled, orbSize = orb, onClick = onClick, description = description)
    }
}

@Composable
private fun ServerRow(name: String, country: String?, protocol: String, probe: ProbeResult?, checked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val glow by animateFloatAsState(if (checked) 1f else 0f, tween(450), label = "selected")
    val place = country?.let { Locale("", it).displayCountry }
    NexusCard(modifier.neonBorder(checked), highlighted = checked, corner = 23.dp, padding = PaddingValues(horizontal = 16.dp, vertical = 15.dp), onClick = onClick) {
        Row(Modifier.fillMaxWidth().landmark(country), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FlagBadge(country, size = 34.dp + 6.dp * glow)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(place, protocol).joinToString("  •  "), style = MaterialTheme.typography.labelSmall, color = Nexus.palette.textSecondary, maxLines = 1)
            }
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
