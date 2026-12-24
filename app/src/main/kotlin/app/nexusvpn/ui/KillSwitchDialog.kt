package app.nexusvpn.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.engine.EngineBridge
import org.koin.compose.koinInject

/** What Android itself reports about Always-on VPN. Null when the app cannot know. */
@Composable
internal fun killSwitchStatusText(value: EngineBridge.SystemProtection?): String = stringResource(
    when {
        value == null -> R.string.kill_status_unknown
        value.alwaysOn && value.lockdown -> R.string.kill_status_on
        value.alwaysOn -> R.string.kill_status_partial
        else -> R.string.kill_status_off
    },
)

/** The setup steps for Always-on VPN and "Block connections without VPN". Only the user can switch them on. */
@Composable
fun KillSwitchDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val bridge: EngineBridge = koinInject()
    val protection by bridge.systemProtection.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.kill_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(killSwitchStatusText(protection), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.kill_step_1))
                Text(stringResource(R.string.kill_step_2))
                Text(stringResource(R.string.kill_step_3))
                Text(stringResource(R.string.kill_app_limits), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { openVpnSettings(context) }) { Text(stringResource(R.string.kill_button)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.kill_close)) } },
    )
}
