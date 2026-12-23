package app.nexusvpn.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.unit.Dp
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
import app.nexusvpn.engine.SettingsStore
import app.nexusvpn.engine.SubscriptionRepository
import org.koin.compose.koinInject

private enum class Dest(val route: String, @StringRes val label: Int, val icon: String) {
    Servers("servers", R.string.nav_servers, NexusIcons.Globe),
    Subscriptions("subscriptions", R.string.nav_subscriptions, NexusIcons.Layers),
    Dashboard("dashboard", R.string.nav_dashboard, NexusIcons.Home),
    Lab("lab", R.string.nav_lab, NexusIcons.Pulse),
    Settings("settings", R.string.nav_settings, NexusIcons.Sliders),
}

private val Hexagon = GenericShape { size, _ ->
    moveTo(size.width * 0.5f, 0f)
    lineTo(size.width, size.height * 0.25f)
    lineTo(size.width, size.height * 0.75f)
    lineTo(size.width * 0.5f, size.height)
    lineTo(0f, size.height * 0.75f)
    lineTo(0f, size.height * 0.25f)
    close()
}

/** Height of the floating bottom bar. Screens add it to their bottom padding so content can scroll underneath it. */
internal val LocalBottomBarPadding = compositionLocalOf { 0.dp }

@Composable
fun NexusRoot() {
    val subscriptions: SubscriptionRepository = koinInject()
    val settings: SettingsStore = koinInject()
    LaunchedEffect(Unit) {
        // Quietly refresh old subscriptions. Failures are stored on the subscription.
        val hours = settings.load().subscriptionHours
        if (hours > 0) runCatching { subscriptions.refreshStale(hours * 3_600_000L) }
    }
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
            CompositionLocalProvider(LocalBottomBarPadding provides padding.calculateBottomPadding()) {
            val back: () -> Unit = { nav.popBackStack() }
            Box(
                Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
                contentAlignment = Alignment.TopCenter,
            ) {
                NavHost(
                    navController = nav,
                    startDestination = Dest.Dashboard.route,
                    // Keeps lines readable on tablets and in landscape.
                    modifier = Modifier.widthIn(max = 640.dp),
                    enterTransition = { fadeIn(tween(280)) + slideInVertically(tween(280)) { it / 24 } },
                    exitTransition = { fadeOut(tween(140)) },
                    popEnterTransition = { fadeIn(tween(280)) + slideInVertically(tween(280)) { it / 24 } },
                    popExitTransition = { fadeOut(tween(140)) },
                ) {
                    composable(Dest.Dashboard.route) { DashboardScreen() }
                    composable(Dest.Servers.route) { ServersScreen(onCompare = { nav.navigate("servers/compare") }) }
                    composable("servers/compare") { CompareScreen(back) }
                    composable(Dest.Subscriptions.route) { SubscriptionsScreen() }
                    composable(Dest.Lab.route) { LabScreen() }
                    composable(Dest.Settings.route) { SettingsScreen(onOpen = { nav.navigate(it) }) }
                    composable("settings/dns") { DnsScreen(back) }
                    composable("settings/split") { SplitScreen(back) }
                    composable("settings/rules") { RulesScreen(back) }
                    composable("settings/interval") { IntervalScreen(back) }
                    composable("settings/security") { SecurityScreen(back) }
                    composable("settings/diagnostics") { DiagnosticsScreen(back) }
                    composable("settings/about") { AboutScreen(back) }
                }
            }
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
            .background(
                Brush.verticalGradient(
                    listOf(p.bgBottom.copy(alpha = 0f), p.bgBottom.copy(alpha = 0.92f), p.bgBottom.copy(alpha = 0.92f)),
                ),
            )
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 10.dp),
    ) {
        Row(
            Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.verticalGradient(listOf(p.navFillTop, p.navFillBottom)), shape)
                .border(1.dp, Brush.verticalGradient(listOf(p.glassBorderTop, p.glassBorderBottom)), shape)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Dest.entries.forEach { d ->
                if (d == Dest.Dashboard) {
                    Spacer(Modifier.weight(1f))
                } else {
                    val selected = currentRoute?.startsWith(d.route) == true
                    NavItem(d, selected = selected, onClick = { onSelect(d) }, modifier = Modifier.weight(1f))
                }
            }
        }
        val home = currentRoute == Dest.Dashboard.route
        val label = stringResource(Dest.Dashboard.label)
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-12).dp)
                .size(width = 62.dp, height = 68.dp)
                .clip(Hexagon)
                .background(Brush.verticalGradient(listOf(p.accentEnd, p.accent)))
                .border(if (home) 2.dp else 0.dp, if (home) Color.White.copy(alpha = 0.7f) else Color.Transparent, Hexagon)
                .clickable(role = Role.Tab) { onSelect(Dest.Dashboard) }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            NexusIcon(Dest.Dashboard.icon, tint = Color.White, iconSize = 28.dp, strokeWidth = 2f)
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
