package app.nexusvpn.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.painterResource
import app.nexusvpn.design.CardHeader
import kotlinx.coroutines.launch
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.layout.ContentScale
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
import app.nexusvpn.design.glow
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusIcon
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.engine.SettingsStore
import app.nexusvpn.engine.SubscriptionRepository
import app.nexusvpn.engine.SubscriptionScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

private enum class Dest(val route: String, @StringRes val label: Int, val icon: String) {
    Dashboard("dashboard", R.string.nav_home, NexusIcons.Home),
    Servers("servers", R.string.nav_servers, NexusIcons.Globe),
    Settings("settings", R.string.nav_settings, NexusIcons.Gear),
}

/** Which bottom tab is lit for a route. */
private fun tabOf(route: String?): Dest = when {
    // Statistics and the speed test are opened from the menu, so they belong to Home.
    route == null || route == Dest.Dashboard.route || route == "statistics" || route == "lab" -> Dest.Dashboard
    route.startsWith("servers") -> Dest.Servers
    else -> Dest.Settings
}

/** Entries of the three-line menu. */
private enum class MenuItem(val route: String, @StringRes val label: Int, val icon: String) {
    Statistics("statistics", R.string.nav_statistics, NexusIcons.Bars),
    Subscriptions("subscriptions", R.string.nav_subscriptions, NexusIcons.Crown),
    Speed("lab", R.string.lab_speed, NexusIcons.Pulse),
    Compare("servers/compare", R.string.compare_title, NexusIcons.Layers),
    Security("settings/security", R.string.security_title, NexusIcons.ShieldCheck),
    Diagnostics("settings/diagnostics", R.string.diag_title, NexusIcons.Bolt),
    About("settings/about", R.string.about_title, NexusIcons.Globe),
}

/** Height of the floating bottom bar. Screens add it to their bottom padding so content can scroll underneath it. */
internal val LocalBottomBarPadding = compositionLocalOf { 0.dp }

@Composable
fun NexusRoot() {
    val subscriptions: SubscriptionRepository = koinInject()
    val settings: SettingsStore = koinInject()
    LaunchedEffect(Unit) {
        // Quietly refresh old subscriptions while the app is open. Failures are stored on the subscription.
        while (true) {
            val minutes = settings.load().subscriptionMinutes
            if (minutes > 0) {
                try {
                    subscriptions.refreshStale(SubscriptionScheduler.maxAgeMs(minutes))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                }
            }
            delay(60_000)
        }
    }
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    val p = Nexus.palette
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val route = current?.destination?.route
    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = drawer.isOpen,
        drawerContent = {
            NexusMenu(route) { item ->
                scope.launch { drawer.close() }
                nav.navigate(item.route) {
                    popUpTo(Dest.Dashboard.route)
                    launchSingleTop = true
                }
            }
        },
    ) {
    NexusBackground {
        TopArtBackdrop()
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = p.textPrimary,
            bottomBar = {
                NexusNavBar(tabOf(current?.destination?.route)) { d ->
                    nav.navigate(d.route) {
                        popUpTo(Dest.Dashboard.route)
                        launchSingleTop = true
                    }
                }
            },
        ) { padding ->
            val open: (String) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
            val openMenu: () -> Unit = { scope.launch { drawer.open() } }
            CompositionLocalProvider(
                LocalBottomBarPadding provides padding.calculateBottomPadding(),
                LocalOpenMenu provides openMenu,
            ) {
            val back: () -> Unit = { nav.popBackStack() }
            Box(
                Modifier.fillMaxSize(),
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
                    composable(Dest.Dashboard.route) { DashboardScreen(open) }
                    composable(Dest.Servers.route) { ServersScreen(open) }
                    composable("servers/add") { AddServersScreen(onCompare = { nav.navigate("servers/compare") }, onBack = back) }
                    composable("statistics") { StatisticsScreen(open) }
                    composable("servers/compare") { CompareScreen(back) }
                    composable("subscriptions") { SubscriptionsScreen() }
                    composable("lab") { LabScreen(back) }
                    composable(Dest.Settings.route) { SettingsScreen(onOpen = { nav.navigate(it) }) }
                    composable("settings/dns") { DnsScreen(back) }
                    composable("settings/engine") { EngineScreen(back) }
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
}

/** The soft violet and blue light behind every screen. */
@Composable
private fun TopArtBackdrop() {
    if (!Nexus.palette.isDark) return
    Image(
        painterResource(R.drawable.art_bg),
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun NexusMenu(currentRoute: String?, onSelect: (MenuItem) -> Unit) {
    val p = Nexus.palette
    ModalDrawerSheet(drawerContainerColor = p.bgMid, drawerContentColor = p.textPrimary, modifier = Modifier.width(290.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.nexus_logo), contentDescription = null, modifier = Modifier.height(36.dp))
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            }
            MenuItem.entries.forEach { item ->
                NexusCard(Modifier.fillMaxWidth(), highlighted = currentRoute == item.route, onClick = { onSelect(item) }) {
                    CardHeader(item.icon, stringResource(item.label))
                }
            }
        }
    }
}

@Composable
private fun NexusNavBar(current: Dest, onSelect: (Dest) -> Unit) {
    val p = Nexus.palette
    val shape = RoundedCornerShape(34.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(p.bgBottom.copy(alpha = 0f), p.bgBottom.copy(alpha = 0.92f), p.bgBottom.copy(alpha = 0.96f)),
                ),
            )
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 8.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .glow(Color(0xFF2E2BFF), 34.dp, 8.dp, 0.35f)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(p.navFillTop, p.navFillBottom)), shape)
                .border(1.dp, Brush.verticalGradient(listOf(p.glassBorderTop, p.glassBorderBottom)), shape)
                .padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            Dest.entries.forEach { d ->
                NavItem(d, selected = current == d, onClick = { onSelect(d) }, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun NavItem(dest: Dest, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = Nexus.palette
    val tint by animateColorAsState(if (selected) p.textPrimary else p.textSecondary, tween(250), label = "navTint")
    val line by animateColorAsState(if (selected) Color(0xFF9D6BFF) else Color.Transparent, tween(250), label = "navLine")
    Column(
        modifier
            .clip(RoundedCornerShape(26.dp))
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier.size(30.dp).drawBehind {
                if (selected) {
                    val r = 24.dp.toPx()
                    drawCircle(Brush.radialGradient(listOf(Color(0xFF5A3BFF).copy(alpha = 0.65f), Color.Transparent), center, r), r, center)
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            NexusIcon(dest.icon, tint = tint, iconSize = 25.dp, strokeWidth = if (selected) 2.3f else 1.8f)
        }
        Text(
            stringResource(dest.label),
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.size(width = 34.dp, height = 2.dp).clip(CircleShape).background(line))
    }
}
