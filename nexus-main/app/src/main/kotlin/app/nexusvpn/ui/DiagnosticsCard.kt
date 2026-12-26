package app.nexusvpn.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.nexusvpn.R
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.Redactor
import app.nexusvpn.core.diagnostics.SessionStats
import app.nexusvpn.core.diagnostics.SocketProtection
import app.nexusvpn.core.engine.EngineManager
import app.nexusvpn.core.engine.EnginePhase
import app.nexusvpn.core.session.NetworkGate
import app.nexusvpn.core.session.NetworkStatus
import app.nexusvpn.design.CardHeader
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.engine.AndroidEngineHost
import app.nexusvpn.engine.ConnectionClock
import app.nexusvpn.engine.ConnectionHistory
import app.nexusvpn.engine.EngineBridge
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/** Label and value rows. Only states and counts: no addresses, server names or credentials. */
@Composable
internal fun connectionDiagnosticRows(): List<Pair<Int, String>> {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val bridge: EngineBridge = koinInject()
    val history: ConnectionHistory = koinInject()
    val clock: ConnectionClock = koinInject()
    val engines: EngineManager<AndroidEngineHost> = koinInject()
    val state by bridge.machine.state.collectAsState()
    val blocking by bridge.blocking.collectAsState()
    val facts by bridge.facts.collectAsState()
    val error by bridge.lastError.collectAsState()
    val events by history.events.collectAsState()
    val since by clock.connectedSince.collectAsState()
    val engine by engines.status.collectAsState()

    var tick by remember { mutableStateOf(0L) }
    var network by remember { mutableStateOf(networkStatus(context)) }
    // Refreshes only while the screen is actually visible.
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                network = networkStatus(context)
                tick = SystemClock.elapsedRealtime()
                delay(2_000)
            }
        }
    }

    val tunnel = stringResource(
        when {
            blocking -> R.string.conn_diag_tun_blocking
            state == ConnectionState.CONNECTED -> R.string.conn_diag_tun_active
            state == ConnectionState.DISCONNECTED -> R.string.conn_diag_tun_none
            else -> R.string.conn_diag_unknown
        },
    )
    val net = stringResource(
        when (network) {
            NetworkStatus.NONE -> R.string.conn_diag_net_none
            NetworkStatus.CAPTIVE_PORTAL -> R.string.conn_diag_net_captive
            else -> R.string.conn_diag_net_ok
        },
    )
    // Read from the generated configuration; this is not a leak test.
    val dns = protection(facts?.dnsProtected)
    val ipv6 = protection(facts?.ipv6Protected)
    val connected = since?.let { DateUtils.formatElapsedTime(maxOf(0L, tick - it) / 1000) } ?: "—"
    val engineText = engine.type?.takeIf { engine.phase == EnginePhase.RUNNING }?.displayName
        ?: stringResource(R.string.conn_diag_engine_stopped)
    // The counters change without notifying Compose; the tick redraws them.
    val sockets = if (tick >= 0 && SocketProtection.succeeded + SocketProtection.failures > 0) {
        stringResource(R.string.conn_diag_socket_counts, SocketProtection.succeeded, SocketProtection.failures)
    } else {
        stringResource(R.string.conn_diag_socket_none)
    }

    return listOf(
        R.string.conn_diag_vpn to stateLabelText(state),
        R.string.conn_diag_tun to tunnel,
        R.string.conn_diag_engine to engineText,
        R.string.conn_diag_network to net,
        R.string.conn_diag_dns to dns,
        R.string.conn_diag_ipv6 to ipv6,
        R.string.conn_diag_duration to connected,
        R.string.conn_diag_reconnects to SessionStats.reconnects(events.map { it.state }).toString(),
        R.string.conn_diag_sockets to sockets,
        R.string.conn_diag_error to (error?.let { Redactor.maskHosts(Redactor.redact(it)) } ?: "—"),
    )
}

@Composable
private fun stateLabelText(state: ConnectionState): String = stringResource(stateLabel(state))

@Composable
private fun protection(value: Boolean?): String = stringResource(
    when (value) {
        true -> R.string.conn_diag_configured
        false -> R.string.conn_diag_not_configured
        null -> R.string.conn_diag_unknown
    },
)

@Composable
internal fun ConnectionDiagnosticsCard(rows: List<Pair<Int, String>>) {
    NexusCard(Modifier.fillMaxWidth()) {
        CardHeader(NexusIcons.Pulse, stringResource(R.string.conn_diag_title))
        Spacer(Modifier.height(10.dp))
        rows.forEach { (label, value) ->
            // Read as one item by screen readers; both sides wrap at large font sizes.
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(
                    value,
                    style = MaterialTheme.typography.labelMedium,
                    color = Nexus.palette.textSecondary,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun networkStatus(context: Context): NetworkStatus {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    return NetworkGate.status(
        cm.allNetworks.mapNotNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
            NetworkGate.Snapshot(
                internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
                captivePortal = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
            )
        },
    )
}
