package app.nexusvpn.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.nexusvpn.R
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusBackground
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusIcon
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.ScreenTitle

private enum class Dest(val route: String, @StringRes val label: Int, val icon: String) {
    Dashboard("dashboard", R.string.nav_dashboard, NexusIcons.Shield),
    Servers("servers", R.string.nav_servers, NexusIcons.Globe),
    Subscriptions("subscriptions", R.string.nav_subscriptions, NexusIcons.Layers),
    Settings("settings", R.string.nav_settings, NexusIcons.Sliders),
}

@Composable
fun NexusRoot() {
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    val p = Nexus.palette
    NexusBackground {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = p.textPrimary,
            bottomBar = {
                NexusNavBar(current?.destination?.route) { d ->
                    nav.navigate(d.route) {
                        popUpTo(Dest.Dashboard.route)
                        launchSingleTop = true
                    }
                }
            },
        ) { padding ->
            NavHost(
                navController = nav,
                startDestination = Dest.Dashboard.route,
                modifier = Modifier.padding(padding),
                enterTransition = { fadeIn(tween(280)) + slideInVertically(tween(280)) { it / 24 } },
                exitTransition = { fadeOut(tween(140)) },
                popEnterTransition = { fadeIn(tween(280)) + slideInVertically(tween(280)) { it / 24 } },
                popExitTransition = { fadeOut(tween(140)) },
            ) {
                composable(Dest.Dashboard.route) { DashboardScreen() }
                composable(Dest.Servers.route) { ServersScreen() }
                composable(Dest.Subscriptions.route) { SubscriptionsScreen() }
                composable(Dest.Settings.route) { SettingsScreen() }
            }
        }
    }
}

@Composable
private fun NexusNavBar(currentRoute: String?, onSelect: (Dest) -> Unit) {
    val p = Nexus.palette
    val shape = RoundedCornerShape(32.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.verticalGradient(listOf(p.navFillTop, p.navFillBottom)), shape)
                .border(1.dp, Brush.verticalGradient(listOf(p.glassBorderTop, p.glassBorderBottom)), shape)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Dest.entries.forEach { d ->
                NavItem(d, selected = currentRoute == d.route, onClick = { onSelect(d) }, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun NavItem(dest: Dest, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = Nexus.palette
    val bg by animateColorAsState(if (selected) p.accent.copy(alpha = 0.18f) else Color.Transparent, tween(250), label = "navBg")
    val tint by animateColorAsState(if (selected) p.accentSoft else p.textTertiary, tween(250), label = "navTint")
    Column(
        modifier
            .clip(RoundedCornerShape(26.dp))
            .background(bg)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        NexusIcon(dest.icon, tint = tint, iconSize = 24.dp, strokeWidth = if (selected) 2f else 1.8f)
        Text(
            stringResource(dest.label),
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SubscriptionsScreen() {
    val p = Nexus.palette
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenTitle(stringResource(R.string.nav_subscriptions))
        NexusCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) { NexusIcon(NexusIcons.Layers, tint = p.accentSoft, iconSize = 34.dp) }
                Text(
                    stringResource(R.string.subscriptions_pending),
                    style = MaterialTheme.typography.bodyLarge,
                    color = p.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
