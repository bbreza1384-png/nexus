package app.nexusvpn.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.core.content.ContextCompat
import app.nexusvpn.R
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.config.Resolution
import app.nexusvpn.design.NexusCard
import app.nexusvpn.engine.ConfigRepository
import app.nexusvpn.engine.EngineBridge
import app.nexusvpn.engine.IpCheck
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
fun DashboardScreen() {
    val context = LocalContext.current
    val bridge: EngineBridge = koinInject()
    val repo: ConfigRepository = koinInject()
    val state by bridge.machine.state.collectAsState()
    val error by bridge.lastError.collectAsState()

    var input by remember { mutableStateOf("") }
    var resolution by remember { mutableStateOf(repo.resolved()) }
    var ipResult by remember { mutableStateOf<IpCheck.Result?>(null) }
    var checking by remember { mutableStateOf(false) }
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
        if (result.resultCode == Activity.RESULT_OK) bridge.start(context)
    }

    fun proceed() {
        val intent = VpnService.prepare(context)
        if (intent != null) vpnLauncher.launch(intent) else bridge.start(context)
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

    val running = state == ConnectionState.STARTING || state == ConnectionState.CONNECTING ||
        state == ConnectionState.CONNECTED || state == ConnectionState.RECONNECTING
    val busy = state == ConnectionState.STOPPING

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        NexusCard(Modifier.fillMaxWidth()) {
            Text(stringResource(stateLabel(state)), style = MaterialTheme.typography.headlineMedium)
            val e = error
            if (state == ConnectionState.FAILED && e != null) {
                Text(
                    stringResource(R.string.last_error, e),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Button(
            onClick = { if (running) bridge.stop(context) else onConnectClicked() },
            enabled = !busy && (running || resolution is Resolution.Ok),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (running) R.string.disconnect else R.string.connect))
        }

        NexusCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.config_title), style = MaterialTheme.typography.titleMedium)
            val res = resolution
            when (res) {
                is Resolution.Ok -> {
                    Text(res.summary, style = MaterialTheme.typography.bodyLarge)
                    res.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                is Resolution.Error -> Text(
                    res.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                null -> Text(stringResource(R.string.config_none), style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text(stringResource(R.string.config_hint)) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                minLines = 2,
                maxLines = 5,
                enabled = !running,
            )
            Row(
                modifier = Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = {
                        repo.save(input)
                        input = ""
                        resolution = repo.resolved()
                    },
                    enabled = input.isNotBlank() && !running,
                ) { Text(stringResource(R.string.config_save)) }
                OutlinedButton(
                    onClick = {
                        repo.clear()
                        resolution = null
                    },
                    enabled = resolution != null && !running,
                ) { Text(stringResource(R.string.config_remove)) }
            }
        }

        NexusCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.ip_title), style = MaterialTheme.typography.titleMedium)
            val r = ipResult
            if (checking) {
                Text(stringResource(R.string.ip_checking), style = MaterialTheme.typography.bodyMedium)
            } else if (r == null) {
                Text(stringResource(R.string.ip_hint), style = MaterialTheme.typography.bodyMedium)
            } else if (r.error != null) {
                Text(
                    stringResource(R.string.ip_error, r.error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Text(
                    stringResource(R.string.ip_result, r.ip ?: "?", r.country ?: "?"),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            OutlinedButton(
                onClick = { runIpCheck() },
                enabled = !checking,
                modifier = Modifier.padding(top = 12.dp),
            ) { Text(stringResource(R.string.ip_check)) }
        }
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
