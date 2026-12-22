package app.nexusvpn.ui

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import app.nexusvpn.design.CardHeader
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusGhostButton
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.NexusRadio
import app.nexusvpn.design.ScreenTitle
import app.nexusvpn.design.nexusCheckboxColors
import app.nexusvpn.design.nexusSwitchColors
import app.nexusvpn.design.nexusTextFieldColors
import app.nexusvpn.engine.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import org.koin.compose.koinInject

private data class AppEntry(val label: String, val pkg: String)

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val p = Nexus.palette
    val store: SettingsStore = koinInject()
    var s by remember { mutableStateOf(store.load()) }
    var customText by remember { mutableStateOf(s.customDns) }
    var showApps by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }

    fun update(n: AppSettings) {
        s = n
        store.save(n)
    }

    LaunchedEffect(showApps) {
        if (showApps && apps.isEmpty()) apps = withContext(Dispatchers.IO) { loadApps(context) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp + LocalBottomBarPadding.current),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenTitle(stringResource(R.string.nav_settings), subtitle = stringResource(R.string.settings_apply_note)) }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                CardHeader(NexusIcons.Globe, stringResource(R.string.dns_title))
                Spacer(Modifier.height(8.dp))
                OptionRow(s.dnsPreset == "cloudflare", stringResource(R.string.dns_cloudflare)) { update(s.copy(dnsPreset = "cloudflare")) }
                OptionRow(s.dnsPreset == "google", stringResource(R.string.dns_google)) { update(s.copy(dnsPreset = "google")) }
                OptionRow(s.dnsPreset == "quad9", stringResource(R.string.dns_quad9)) { update(s.copy(dnsPreset = "quad9")) }
                OptionRow(s.dnsPreset == "custom", stringResource(R.string.dns_custom)) { update(s.copy(dnsPreset = "custom")) }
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
                        supportingText = {
                            if (customText.isNotEmpty() && !valid) Text(stringResource(R.string.dns_invalid))
                        },
                        singleLine = true,
                        colors = nexusTextFieldColors(),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CardHeader(NexusIcons.Bolt, stringResource(R.string.ipv6_title), Modifier.weight(1f))
                    Switch(checked = s.ipv6, onCheckedChange = { update(s.copy(ipv6 = it)) }, colors = nexusSwitchColors())
                }
                Text(
                    stringResource(R.string.ipv6_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                CardHeader(NexusIcons.Layers, stringResource(R.string.split_title))
                Spacer(Modifier.height(8.dp))
                OptionRow(s.splitMode == SplitMode.OFF, stringResource(R.string.split_off)) { update(s.copy(splitMode = SplitMode.OFF)) }
                OptionRow(s.splitMode == SplitMode.EXCLUDE, stringResource(R.string.split_exclude)) { update(s.copy(splitMode = SplitMode.EXCLUDE)) }
                OptionRow(s.splitMode == SplitMode.INCLUDE, stringResource(R.string.split_include)) { update(s.copy(splitMode = SplitMode.INCLUDE)) }
                if (s.splitMode != SplitMode.OFF) {
                    Text(
                        stringResource(R.string.split_count, s.splitPackages.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    NexusGhostButton(
                        text = stringResource(if (showApps) R.string.split_hide else R.string.split_choose),
                        onClick = { showApps = !showApps },
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
        if (showApps && s.splitMode != SplitMode.OFF) {
            items(apps, key = { it.pkg }) { app ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable {
                            val on = app.pkg !in s.splitPackages
                            update(s.copy(splitPackages = if (on) s.splitPackages + app.pkg else s.splitPackages - app.pkg))
                        }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = app.pkg in s.splitPackages,
                        onCheckedChange = { on ->
                            update(s.copy(splitPackages = if (on) s.splitPackages + app.pkg else s.splitPackages - app.pkg))
                        },
                        colors = nexusCheckboxColors(),
                    )
                    Text(app.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                CardHeader(NexusIcons.Shield, stringResource(R.string.kill_title))
                Text(
                    stringResource(R.string.kill_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary,
                    modifier = Modifier.padding(top = 10.dp),
                )
                NexusGhostButton(
                    text = stringResource(R.string.kill_button),
                    onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) } },
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                CardHeader(NexusIcons.Sliders, stringResource(R.string.rules_title))
                Spacer(Modifier.height(12.dp))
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
        item { DiagnosticsCard() }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                CardHeader(NexusIcons.Clock, stringResource(R.string.sub_interval_title))
                Spacer(Modifier.height(8.dp))
                listOf(6, 12, 24).forEach { h ->
                    OptionRow(s.subscriptionHours == h, stringResource(R.string.sub_interval_hours, h)) { update(s.copy(subscriptionHours = h)) }
                }
                OptionRow(s.subscriptionHours == 0, stringResource(R.string.sub_interval_off)) { update(s.copy(subscriptionHours = 0)) }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                CardHeader(NexusIcons.Shield, stringResource(R.string.about_title))
                val version = remember {
                    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
                }
                Text(
                    stringResource(R.string.about_text, version),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }
}

private data class Diagnosis(val network: Boolean, val vpn: Boolean, val dns: Boolean, val http: Boolean)

@Composable
private fun DiagnosticsCard() {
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
