package app.nexusvpn.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.nexusvpn.R
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.ConnectionStateMachine
import app.nexusvpn.design.NexusCard
import org.koin.compose.koinInject

private enum class Dest(val route: String, @StringRes val label: Int) {
    Dashboard("dashboard", R.string.nav_dashboard),
    Servers("servers", R.string.nav_servers),
    Subscriptions("subscriptions", R.string.nav_subscriptions),
    Settings("settings", R.string.nav_settings),
}

@Composable
fun NexusRoot() {
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    Scaffold(
        bottomBar = {
            NavigationBar {
                Dest.entries.forEach { d ->
                    NavigationBarItem(
                        selected = current?.destination?.route == d.route,
                        onClick = {
                            nav.navigate(d.route) {
                                popUpTo(Dest.Dashboard.route)
                                launchSingleTop = true
                            }
                        },
                        icon = {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        },
                        label = { Text(stringResource(d.label)) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Dest.Dashboard.route, modifier = Modifier.padding(padding)) {
            composable(Dest.Dashboard.route) { DashboardScreen() }
            composable(Dest.Servers.route) { InfoScreen(R.string.servers_pending) }
            composable(Dest.Subscriptions.route) { InfoScreen(R.string.subscriptions_pending) }
            composable(Dest.Settings.route) { InfoScreen(R.string.settings_pending) }
        }
    }
}

@Composable
private fun DashboardScreen() {
    val machine: ConnectionStateMachine = koinInject()
    val state by machine.state.collectAsState()
    Box(Modifier.fillMaxSize().padding(24.dp)) {
        NexusCard {
            Text(stringResource(stateLabel(state)), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.engine_pending),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun InfoScreen(@StringRes text: Int) {
    Box(Modifier.fillMaxSize().padding(24.dp)) {
        NexusCard { Text(stringResource(text), style = MaterialTheme.typography.bodyLarge) }
    }
}

@StringRes
private fun stateLabel(s: ConnectionState): Int = when (s) {
    ConnectionState.STOPPED -> R.string.state_stopped
    ConnectionState.STARTING -> R.string.state_starting
    ConnectionState.CONNECTING -> R.string.state_connecting
    ConnectionState.CONNECTED -> R.string.state_connected
    ConnectionState.RECONNECTING -> R.string.state_reconnecting
    ConnectionState.STOPPING -> R.string.state_stopping
    ConnectionState.FAILED -> R.string.state_failed
}
