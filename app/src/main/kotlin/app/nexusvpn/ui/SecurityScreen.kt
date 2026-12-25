package app.nexusvpn.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.core.config.SplitMode
import app.nexusvpn.core.diagnostics.EventJournal
import app.nexusvpn.core.config.SecurityCheck
import app.nexusvpn.core.security.SecurityEvaluator
import app.nexusvpn.core.security.SecurityInput
import app.nexusvpn.core.security.SecurityState
import app.nexusvpn.engine.SettingsStore
import app.nexusvpn.design.IconBadge
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusButton
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusIcon
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.engine.EngineBridge
import app.nexusvpn.engine.diagnosticsReport
import app.nexusvpn.engine.IpCheck
import app.nexusvpn.engine.ProfileRepository
import app.nexusvpn.engine.SubscriptionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.net.Inet6Address

/** Shield, four live protection checks and a diagnostics button. A check is only green when it is true right now. */
@Composable
fun SecurityScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val p = Nexus.palette
    val repo: ProfileRepository = koinInject()
    val subscriptions: SubscriptionStore = koinInject()
    val bridge: EngineBridge = koinInject()
    val state by bridge.machine.state.collectAsState()
    val protection by bridge.systemProtection.collectAsState()
    var showKillSwitch by remember { mutableStateOf(false) }
    if (showKillSwitch) KillSwitchDialog { showKillSwitch = false }
    var summary by remember { mutableStateOf<ProfileRepository.SecuritySummary?>(null) }
    var httpSubs by remember { mutableStateOf(0) }
    var ip by remember { mutableStateOf<IpCheck.Result?>(null) }
    var checking by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            httpSubs = subscriptions.list().count { it.allowHttp }
            summary = repo.securitySummary()
        }
    }
    // By id, not by name: a subscription can give the same name to several servers.
    var weak by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        weak = withContext(Dispatchers.IO) {
            repo.selected()?.let { repo.outbound(it.id) }?.let { SecurityCheck.issues(it).isNotEmpty() } ?: false
        }
    }
    val facts by bridge.facts.collectAsState()
    val blocking by bridge.blocking.collectAsState()
    val settingsStore: SettingsStore = koinInject()
    val report = SecurityEvaluator.evaluate(
        SecurityInput(
            state = state,
            blocking = blocking,
            facts = facts,
            splitTunneling = settingsStore.load().let { it.splitMode != SplitMode.OFF && it.splitPackages.isNotEmpty() },
            weakServer = weak,
            alwaysOn = protection?.alwaysOn,
            lockdown = protection?.lockdown,
            deviceHasIpv6 = remember(state) { deviceHasIpv6(context) },
        ),
    )
    val secure = report.overall == SecurityState.SECURE

    Page(
        stringResource(R.string.security_title),
        onBack,
        stringResource(if (secure) R.string.sec_secure else R.string.sec_not_secure),
    ) {
        item { ShieldHero(secure) }
        item { Protection(NexusIcons.Lock, Color(0xFF12C8C0), stringResource(R.string.sec_row_vpn), report.vpn) }
        item { Protection(NexusIcons.Server, Color(0xFF6A5BFF), stringResource(R.string.sec_row_dns), report.dns) }
        item { Protection(NexusIcons.ShieldCheck, Color(0xFF12C8C0), stringResource(R.string.sec_row_ipv6), report.ipv6) }
        item {
            Protection(NexusIcons.Power, Color(0xFF8A3BFF), stringResource(R.string.kill_title), report.killSwitch) {
                showKillSwitch = true
            }
        }
        item { Text(stringResource(R.string.sec_basis), style = MaterialTheme.typography.bodySmall) }
        item {
            NexusButton(
                text = stringResource(R.string.run_diagnostics),
                onClick = {
                    showDiagnostics = true
                    if (!checking) {
                        checking = true
                        scope.launch {
                            ip = IpCheck.fetch()
                            checking = false
                        }
                    }
                },
                icon = NexusIcons.Pulse,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            )
        }
        if (showDiagnostics) {
            item {
                NexusCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.ip_title), style = MaterialTheme.typography.titleMedium)
                    val r = ip
                    Text(
                        when {
                            checking || r == null -> stringResource(R.string.ip_checking)
                            r.error != null -> stringResource(R.string.ip_error, r.error)
                            else -> stringResource(R.string.ip_result, r.ip ?: "?", r.country ?: "?")
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                        color = p.textSecondary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            item { DiagnosticsCard() }
            item { EngineReportCard(bridge) }
        }
        summary?.let {
            item {
                NexusCard(Modifier.fillMaxWidth()) {
                    Note(true, stringResource(R.string.sec_storage))
                    Note(httpSubs == 0, stringResource(R.string.sec_http_subs, httpSubs))
                    Note(it.noCertificateCheck.isEmpty(), stringResource(R.string.sec_insecure, it.noCertificateCheck.size))
                    Note(it.unencrypted.isEmpty(), stringResource(R.string.sec_plain, it.unencrypted.size))
                    if (it.unchecked > 0) Text(stringResource(R.string.sec_unchecked, it.unchecked), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** Recent engine events, already redacted; shown so the user sees exactly what copying would share. */
@Composable
private fun EngineReportCard(bridge: EngineBridge) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val journal: EventJournal = koinInject()
    val state by bridge.machine.state.collectAsState()
    var copied by remember { mutableStateOf(false) }
    val report = remember(state, copied) { diagnosticsReport(context, bridge, journal) }
    NexusCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.report_title), style = MaterialTheme.typography.titleMedium)
        Text(
            report.trimEnd().lines().takeLast(12).joinToString("\n"),
            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
            modifier = Modifier.padding(vertical = 8.dp),
        )
        NexusButton(
            text = stringResource(if (copied) R.string.report_copied else R.string.report_copy),
            onClick = {
                clipboard.setText(AnnotatedString(report))
                copied = true
            },
            icon = NexusIcons.Check,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ShieldHero(secure: Boolean) {
    val color = if (secure) Color(0xFF12C8FF) else Color(0xFF7F83B8)
    val shield = remember { PathParser().parsePathString(NexusIcons.Shield).toPath() }
    val tick = remember { PathParser().parsePathString("M8.3 11.8 L11 14.5 L15.8 9.3").toPath() }
    Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.height / 2f
            drawCircle(Brush.radialGradient(listOf(Color(0xFF2A35FF).copy(alpha = 0.55f), Color.Transparent), center, r), r, center)
            drawCircle(color.copy(alpha = 0.25f), r * 0.86f, center, style = Stroke(1.dp.toPx()))
            drawCircle(color.copy(alpha = 0.40f), r * 0.68f, center, style = Stroke(1.dp.toPx()))
            val unit = size.height * 0.82f / 24f
            val origin = Offset(center.x - 12f * unit, center.y - 12f * unit)
            scale(unit, pivot = Offset.Zero) {
                drawContext.transform.translate(origin.x / unit, origin.y / unit)
                drawPath(shield, Brush.verticalGradient(listOf(Color(0xFF1B2BD8), Color(0xFF0B0F55)), 3f, 21f))
                drawPath(shield, color.copy(alpha = 0.35f), style = Stroke(1.6f, join = StrokeJoin.Round))
                drawPath(shield, color, style = Stroke(0.6f, join = StrokeJoin.Round))
                if (secure) drawPath(tick, Color.White, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/** Only SECURE gets the green tick; unknown and checking are never shown as protected. */
@Composable
private fun Protection(icon: String, color: Color, title: String, state: SecurityState, onClick: (() -> Unit)? = null) {
    val p = Nexus.palette
    val label = when (state) {
        SecurityState.SECURE -> R.string.sec_state_secure
        SecurityState.INSECURE -> R.string.sec_state_insecure
        SecurityState.UNKNOWN -> R.string.sec_state_unknown
        SecurityState.CHECKING -> R.string.sec_state_checking
        SecurityState.NOT_APPLICABLE -> R.string.sec_state_na
    }
    NexusCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBadge(icon, color, size = 52.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
            }
            when (state) {
                SecurityState.SECURE -> IconBadge(NexusIcons.Check, p.success, size = 30.dp)
                SecurityState.INSECURE -> IconBadge(NexusIcons.Close, p.warning, size = 30.dp)
                else -> Chevron()
            }
        }
    }
}

private fun deviceHasIpv6(context: Context): Boolean? = runCatching {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    @Suppress("DEPRECATION")
    cm.allNetworks.any { n ->
        cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == false &&
            cm.getLinkProperties(n)?.linkAddresses.orEmpty().any {
                val a = it.address
                a is Inet6Address && !a.isLinkLocalAddress && !a.isLoopbackAddress
            }
    }
}.getOrNull()

@Composable
private fun Note(ok: Boolean, label: String) {
    val p = Nexus.palette
    Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NexusIcon(if (ok) NexusIcons.Check else NexusIcons.Close, tint = if (ok) p.success else p.warning, iconSize = 20.dp)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
