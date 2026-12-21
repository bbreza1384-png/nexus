package app.nexusvpn.ui

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.SplitMode
import app.nexusvpn.design.NexusCard
import app.nexusvpn.engine.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

private data class AppEntry(val label: String, val pkg: String)

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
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
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.dns_title), style = MaterialTheme.typography.titleMedium)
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
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.ipv6_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = s.ipv6, onCheckedChange = { update(s.copy(ipv6 = it)) })
                }
                Text(
                    stringResource(R.string.ipv6_note),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.split_title), style = MaterialTheme.typography.titleMedium)
                OptionRow(s.splitMode == SplitMode.OFF, stringResource(R.string.split_off)) { update(s.copy(splitMode = SplitMode.OFF)) }
                OptionRow(s.splitMode == SplitMode.EXCLUDE, stringResource(R.string.split_exclude)) { update(s.copy(splitMode = SplitMode.EXCLUDE)) }
                OptionRow(s.splitMode == SplitMode.INCLUDE, stringResource(R.string.split_include)) { update(s.copy(splitMode = SplitMode.INCLUDE)) }
                if (s.splitMode != SplitMode.OFF) {
                    Text(
                        stringResource(R.string.split_count, s.splitPackages.size),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    OutlinedButton(
                        onClick = { showApps = !showApps },
                        modifier = Modifier.padding(top = 8.dp),
                    ) { Text(stringResource(if (showApps) R.string.split_hide else R.string.split_choose)) }
                }
            }
        }
        if (showApps && s.splitMode != SplitMode.OFF) {
            items(apps, key = { it.pkg }) { app ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val on = app.pkg !in s.splitPackages
                            update(s.copy(splitPackages = if (on) s.splitPackages + app.pkg else s.splitPackages - app.pkg))
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = app.pkg in s.splitPackages,
                        onCheckedChange = { on ->
                            update(s.copy(splitPackages = if (on) s.splitPackages + app.pkg else s.splitPackages - app.pkg))
                        },
                    )
                    Text(app.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.kill_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.kill_note),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                OutlinedButton(
                    onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) } },
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(stringResource(R.string.kill_button)) }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.rules_title), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = s.directDomains,
                    onValueChange = { update(s.copy(directDomains = it)) },
                    label = { Text(stringResource(R.string.rules_direct)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = s.blockDomains,
                    onValueChange = { update(s.copy(blockDomains = it)) },
                    label = { Text(stringResource(R.string.rules_block)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item { DiagnosticsCard() }
        item {
            Text(stringResource(R.string.settings_apply_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DiagnosticsCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf("") }
    NexusCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.diag_title), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = {
            report = "…"
            scope.launch { report = withContext(Dispatchers.IO) { diagnose(context) } }
        }) { Text(stringResource(R.string.diag_run)) }
        Text(report, style = MaterialTheme.typography.bodySmall)
    }
}

private fun diagnose(context: Context): String {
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
    fun mark(ok: Boolean) = if (ok) "✅" else "❌"
    return "Network ${mark(physical)}\nVPN ${mark(vpn)}\nDNS ${mark(dns)}\nHTTP ${mark(http)}"
}

@Composable
private fun OptionRow(selected: Boolean, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyLarge)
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
