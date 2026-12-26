package app.nexusvpn.ui

import android.app.Activity
import android.content.ContextWrapper
import app.nexusvpn.design.IconBadge
import app.nexusvpn.design.NexusSwitch
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import app.nexusvpn.design.NexusIcon
import app.nexusvpn.design.NexusIconButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.SplitMode
import app.nexusvpn.core.engine.EngineType
import app.nexusvpn.design.CardHeader
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusGhostButton
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.NexusRadio
import app.nexusvpn.design.nexusCheckboxColors
import app.nexusvpn.design.nexusTextFieldColors
import app.nexusvpn.engine.SettingsStore
import app.nexusvpn.engine.SubscriptionScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import org.koin.compose.koinInject

private data class AppEntry(val label: String, val pkg: String)

private val DNS_NAMES = mapOf(
    "cloudflare" to R.string.dns_cloudflare,
    "google" to R.string.dns_google,
    "quad9" to R.string.dns_quad9,
    "custom" to R.string.dns_custom,
)

@Composable
fun SettingsScreen(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val p = Nexus.palette
    val store: SettingsStore = koinInject()
    var s by remember { mutableStateOf(store.load()) }
    fun update(n: AppSettings) {
        s = n
        store.save(n)
    }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    Page(stringResource(R.string.nav_settings), subtitle = stringResource(R.string.settings_subtitle)) {
        item {
            SectionCard(NexusIcons.Link, R.string.set_connection) {
                LinkRow(
                    stringResource(R.string.engine_title),
                    EngineType.fromId(s.engine)?.displayName ?: stringResource(R.string.engine_auto),
                ) { onOpen("settings/engine") }
                Line()
                LinkRow(stringResource(R.string.dns_title), stringResource(DNS_NAMES[s.dnsPreset] ?: R.string.dns_cloudflare)) { onOpen("settings/dns") }
                Line()
                SwitchRow(stringResource(R.string.ipv6_title), s.ipv6, stringResource(R.string.ipv6_note)) { update(s.copy(ipv6 = it)) }
                Line()
                LinkRow(stringResource(R.string.split_title), s.splitPackages.size.takeIf { s.splitMode != SplitMode.OFF }?.toString()) {
                    onOpen("settings/split")
                }
                Line()
                LinkRow(stringResource(R.string.rules_title)) { onOpen("settings/rules") }
                Line()
                var showKillSwitch by remember { mutableStateOf(false) }
                if (showKillSwitch) KillSwitchDialog { showKillSwitch = false }
                LinkRow(stringResource(R.string.kill_title)) { showKillSwitch = true }
            }
        }
        item {
            SectionCard(NexusIcons.Gear, R.string.set_general) {
                SwitchRow(stringResource(R.string.sub_interval_title), s.subscriptionMinutes > 0) {
                    val minutes = if (it) 720 else 0
                    update(s.copy(subscriptionMinutes = minutes))
                    SubscriptionScheduler.apply(context, minutes)
                }
                if (s.subscriptionMinutes > 0) {
                    LinkRow(stringResource(R.string.interval_row), intervalLabel(s.subscriptionMinutes)) {
                        onOpen("settings/interval")
                    }
                }
                Line()
                LinkRow(stringResource(R.string.nav_subscriptions)) { onOpen("subscriptions") }
            }
        }
        item {
            SectionCard(NexusIcons.Palette, R.string.set_appearance) {
                SwitchRow(stringResource(R.string.dark_mode), s.darkMode) {
                    update(s.copy(darkMode = it))
                    Appearance.dark = it
                }
                Line()
                SwitchRow("فارسی", s.persian) {
                    update(s.copy(persian = it))
                    context.findActivity()?.recreate()
                }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth(), onClick = { onOpen("settings/about") }, padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    IconBadge(NexusIcons.Info, Color(0xFF8A3BFF))
                    Column {
                        Text(stringResource(R.string.about_nexus), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.version_value, version), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        Text(stringResource(XRAY_LABEL), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun SectionCard(icon: String, title: Int, content: @Composable ColumnScope.() -> Unit) {
    NexusCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)) {
        Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBadge(icon, Color(0xFF6A3BFF), size = 40.dp)
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        }
        Line()
        content()
    }
}

@Composable
private fun Line() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Nexus.palette.track))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, note: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Nexus.palette.textSecondary)
        }
        NexusSwitch(checked, onChange)
    }
}

@Composable
fun DnsScreen(onBack: () -> Unit) {
    val store: SettingsStore = koinInject()
    var s by remember { mutableStateOf(store.load()) }
    var customText by remember { mutableStateOf(s.customDns) }
    fun update(n: AppSettings) {
        s = n
        store.save(n)
    }
    Page(stringResource(R.string.dns_title), onBack) {
        item {
            Group {
                DNS_NAMES.forEach { (key, name) -> OptionRow(s.dnsPreset == key, stringResource(name)) { update(s.copy(dnsPreset = key)) } }
                if (s.dnsPreset == "custom") {
                    val valid = AppSettings.isValidDns(customText)
                    OutlinedTextField(
                        value = customText,
                        onValueChange = {
                            customText = it
                            if (AppSettings.isValidDns(it)) update(s.copy(customDns = it.trim()))
                        },
                        label = { Text(stringResource(R.string.dns_custom_hint)) },
                        isError = customText.isNotEmpty() && !valid,
                        supportingText = { if (customText.isNotEmpty() && !valid) Text(stringResource(R.string.dns_invalid)) },
                        singleLine = true,
                        colors = nexusTextFieldColors(),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SplitScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store: SettingsStore = koinInject()
    var s by remember { mutableStateOf(store.load()) }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    fun update(n: AppSettings) {
        s = n
        store.save(n)
    }
    fun toggle(pkg: String) = update(s.copy(splitPackages = if (pkg in s.splitPackages) s.splitPackages - pkg else s.splitPackages + pkg))
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { loadApps(context) } }
    Page(stringResource(R.string.split_title), onBack) {
        item {
            Group {
                OptionRow(s.splitMode == SplitMode.OFF, stringResource(R.string.split_off)) { update(s.copy(splitMode = SplitMode.OFF)) }
                OptionRow(s.splitMode == SplitMode.EXCLUDE, stringResource(R.string.split_exclude)) { update(s.copy(splitMode = SplitMode.EXCLUDE)) }
                OptionRow(s.splitMode == SplitMode.INCLUDE, stringResource(R.string.split_include)) { update(s.copy(splitMode = SplitMode.INCLUDE)) }
            }
        }
        if (s.splitMode != SplitMode.OFF) {
            item { Text(stringResource(R.string.split_count, s.splitPackages.size), color = Nexus.palette.textSecondary) }
            items(apps, key = { it.pkg }) { app ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { toggle(app.pkg) }.padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = app.pkg in s.splitPackages, onCheckedChange = { toggle(app.pkg) }, colors = nexusCheckboxColors())
                    Text(app.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
fun RulesScreen(onBack: () -> Unit) {
    val store: SettingsStore = koinInject()
    var s by remember { mutableStateOf(store.load()) }
    fun update(n: AppSettings) {
        s = n
        store.save(n)
    }
    Page(stringResource(R.string.rules_title), onBack) {
        item {
            Group {
                OutlinedTextField(
                    value = s.directDomains,
                    onValueChange = { update(s.copy(directDomains = it)) },
                    label = { Text(stringResource(R.string.rules_direct)) },
                    colors = nexusTextFieldColors(),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = s.blockDomains,
                    onValueChange = { update(s.copy(blockDomains = it)) },
                    label = { Text(stringResource(R.string.rules_block)) },
                    colors = nexusTextFieldColors(),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun IntervalScreen(onBack: () -> Unit) {
    val store: SettingsStore = koinInject()
    val context = LocalContext.current
    var s by remember { mutableStateOf(store.load()) }
    fun choose(minutes: Int) {
        s = s.copy(subscriptionMinutes = minutes)
        store.save(s)
        SubscriptionScheduler.apply(context, minutes)
    }
    Page(stringResource(R.string.sub_interval_title), onBack) {
        item {
            Group {
                listOf(15, 30, 60, 180, 360, 720, 1440).forEach { m ->
                    OptionRow(s.subscriptionMinutes == m, intervalLabel(m)) { choose(m) }
                }
                OptionRow(s.subscriptionMinutes == 0, stringResource(R.string.sub_interval_off)) { choose(0) }
                Text(
                    stringResource(R.string.sub_interval_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = Nexus.palette.textSecondary,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun intervalLabel(minutes: Int): String =
    if (minutes < 60) stringResource(R.string.sub_interval_minutes, minutes)
    else stringResource(R.string.sub_interval_hours, minutes / 60)

private val XRAY_LABEL =
    if (app.nexusvpn.BuildConfig.XRAY_INCLUDED) R.string.xray_included_yes else R.string.xray_included_no

@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    Page(stringResource(R.string.diag_title), onBack) { item { DiagnosticsCard() } }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    Page(stringResource(R.string.about_title), onBack) {
        item {
            Group {
                Image(
                    painterResource(R.drawable.nexus_logo),
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.CenterHorizontally).height(96.dp).padding(bottom = 16.dp),
                )
                Text(stringResource(R.string.about_text, version), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(XRAY_LABEL), style = MaterialTheme.typography.bodyMedium)
                Text(
                    "sing-box · Jetpack Compose · Kotlin · SQLDelight · Koin · ZXing",
                    style = MaterialTheme.typography.bodySmall,
                    color = Nexus.palette.textSecondary,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

internal fun openVpnSettings(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
}

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) = NexusCard(Modifier.fillMaxWidth(), content = content)

@Composable
private fun LinkRow(label: String, value: String? = null, onClick: () -> Unit) {
    val p = Nexus.palette
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (value != null) Text(value, style = MaterialTheme.typography.labelMedium, color = p.textTertiary)
        NexusIcon(if (rtl) NexusIcons.ChevronLeft else NexusIcons.ChevronRight, tint = p.textSecondary, iconSize = 18.dp)
    }
}

@Composable
private fun Check(ok: Boolean, label: String, names: List<String> = emptyList()) {
    val p = Nexus.palette
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NexusIcon(if (ok) NexusIcons.Check else NexusIcons.Close, tint = if (ok) p.success else p.warning, iconSize = 20.dp)
        Column {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (names.isNotEmpty()) {
                Text(names.take(5).joinToString("، "), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
            }
        }
    }
}

private data class Diagnosis(val network: Boolean, val vpn: Boolean, val dns: Boolean, val http: Boolean)

@Composable
internal fun DiagnosticsCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = Nexus.palette
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Diagnosis?>(null) }
    NexusCard(Modifier.fillMaxWidth()) {
        CardHeader(NexusIcons.Pulse, stringResource(R.string.diag_title))
        val d = result
        if (d != null) {
            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DiagRow(stringResource(R.string.diag_network), d.network, stringResource(R.string.diag_ok), stringResource(R.string.diag_fail))
                DiagRow(stringResource(R.string.diag_vpn), d.vpn, stringResource(R.string.diag_active), stringResource(R.string.diag_inactive), neutralWhenOff = true)
                DiagRow(stringResource(R.string.diag_dns), d.dns, stringResource(R.string.diag_ok), stringResource(R.string.diag_fail))
                DiagRow(stringResource(R.string.diag_http), d.http, stringResource(R.string.diag_ok), stringResource(R.string.diag_fail))
            }
        } else if (running) {
            Text(stringResource(R.string.ip_checking), style = MaterialTheme.typography.bodyMedium, color = p.textSecondary, modifier = Modifier.padding(top = 14.dp))
        }
        NexusGhostButton(
            text = stringResource(R.string.diag_run),
            onClick = {
                running = true
                result = null
                scope.launch {
                    result = withContext(Dispatchers.IO) { diagnose(context) }
                    running = false
                }
            },
            enabled = !running,
            icon = NexusIcons.Pulse,
            modifier = Modifier.padding(top = 14.dp),
        )
    }
}

@Composable
private fun DiagRow(label: String, ok: Boolean, okText: String, failText: String, neutralWhenOff: Boolean = false) {
    val p = Nexus.palette
    val color = when {
        ok -> p.success
        neutralWhenOff -> p.textTertiary
        else -> p.danger
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(if (ok) okText else failText, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

private fun diagnose(context: Context): Diagnosis {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    @Suppress("DEPRECATION")
    val caps = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
    val physical = caps.any {
        !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
    val vpn = caps.any { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
    val dns = runCatching { InetAddress.getByName("www.gstatic.com") }.isSuccess
    val http = runCatching {
        val c = URL("https://www.gstatic.com/generate_204").openConnection() as HttpURLConnection
        c.connectTimeout = 5_000
        c.readTimeout = 5_000
        try { c.responseCode == 204 } finally { c.disconnect() }
    }.getOrDefault(false)
    return Diagnosis(physical, vpn, dns, http)
}

@Composable
private fun OptionRow(selected: Boolean, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        NexusRadio(selected)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

private fun loadApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    @Suppress("DEPRECATION")
    val found = pm.queryIntentActivities(intent, 0)
    return found
        .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .filter { it.pkg != context.packageName }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
}
