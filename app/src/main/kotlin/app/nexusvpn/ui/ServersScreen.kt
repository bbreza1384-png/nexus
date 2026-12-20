package app.nexusvpn.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.bench.ProbeResult
import app.nexusvpn.core.bench.Ranking
import app.nexusvpn.core.bench.ServerTester
import app.nexusvpn.core.bench.Target
import app.nexusvpn.design.NexusCard
import app.nexusvpn.engine.EngineBridge
import app.nexusvpn.engine.ProbeStore
import app.nexusvpn.engine.ProfileRepository
import app.nexusvpn.engine.SocketConnector
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.text.DateFormat
import java.util.Date

@Composable
fun ServersScreen() {
    val repo: ProfileRepository = koinInject()
    val store: ProbeStore = koinInject()
    val bridge: EngineBridge = koinInject()
    val vpnState by bridge.machine.state.collectAsState()
    val vpnBusy = vpnState != ConnectionState.STOPPED && vpnState != ConnectionState.FAILED

    var servers by remember { mutableStateOf(repo.list()) }
    var selected by remember { mutableStateOf(repo.selectedId()) }
    var input by remember { mutableStateOf("") }
    var report by remember { mutableStateOf<ProfileRepository.ImportReport?>(null) }
    val results = remember { mutableStateMapOf<Long, ProbeResult>().also { it.putAll(store.load()) } }
    var testing by remember { mutableStateOf(false) }
    var testStartedAt by remember { mutableStateOf(0L) }
    var testJob by remember { mutableStateOf<Job?>(null) }
    var sortBySpeed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun reload() {
        servers = repo.list()
        selected = repo.selectedId()
    }

    fun startTest() {
        if (testing) return
        val targets = servers.filter { it.protocol != "json" }.map { Target(it.id, it.host, it.port) }
        if (targets.isEmpty()) return
        testing = true
        testStartedAt = System.currentTimeMillis()
        testJob = scope.launch {
            try {
                ServerTester(SocketConnector()).testAll(targets, onResult = { r -> results[r.id] = r })
            } finally {
                testing = false
                runCatching { store.save(results.values.toList()) }
            }
        }
    }

    fun selectFastest() {
        val best = Ranking.fastest(servers.mapNotNull { results[it.id] })
        if (best != null) {
            repo.select(best.id)
            reload()
        }
    }

    val shown = if (sortBySpeed) servers.sortedBy { Ranking.score(results[it.id]) } else servers
    val progress = if (testing) results.values.count { it.testedAt >= testStartedAt } else 0
    val testable = servers.count { it.protocol != "json" }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.import_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 6,
                )
                Button(
                    onClick = {
                        report = repo.importText(input)
                        input = ""
                        reload()
                    },
                    enabled = input.isNotBlank(),
                    modifier = Modifier.padding(top = 12.dp),
                ) { Text(stringResource(R.string.import_button)) }
                val r = report
                if (r != null) {
                    Text(
                        stringResource(R.string.import_result, r.added, r.duplicates, r.failed.size),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    r.failed.take(3).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                Button(
                    onClick = { if (testing) testJob?.cancel() else startTest() },
                    enabled = testing || (testable > 0 && !vpnBusy),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (testing) stringResource(R.string.test_cancel, progress, testable)
                        else stringResource(R.string.test_servers)
                    )
                }
                if (vpnBusy) {
                    Text(
                        stringResource(R.string.test_disconnect_first),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                } else {
                    Text(
                        stringResource(R.string.test_note),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(onClick = { sortBySpeed = !sortBySpeed }) {
                        Text(stringResource(if (sortBySpeed) R.string.sort_default else R.string.sort_speed))
                    }
                    OutlinedButton(
                        onClick = { selectFastest() },
                        enabled = !testing && servers.any { Ranking.fastest(listOfNotNull(results[it.id])) != null },
                    ) { Text(stringResource(R.string.select_fastest)) }
                }
            }
        }
        if (servers.isEmpty()) {
            item { Text(stringResource(R.string.servers_empty), style = MaterialTheme.typography.bodyMedium) }
        }
        items(shown, key = { it.id }) { s ->
            NexusCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = s.id == selected,
                        onClick = {
                            repo.select(s.id)
                            reload()
                        },
                    )
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            s.protocol.uppercase() + " · " + s.host + ":" + s.port,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            latencyLabel(results[s.id]),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    TextButton(onClick = {
                        repo.toggleFavorite(s.id, !s.favorite)
                        reload()
                    }) { Text(if (s.favorite) "★" else "☆") }
                    TextButton(onClick = {
                        repo.delete(s.id)
                        results.remove(s.id)
                        reload()
                    }) { Text("✕") }
                }
            }
        }
    }
}

@Composable
private fun latencyLabel(r: ProbeResult?): String {
    if (r == null) return stringResource(R.string.lat_untested)
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(r.testedAt))
    val ms = r.medianMs
    val head = if (ms == null) {
        stringResource(R.string.lat_timeout)
    } else {
        stringResource(R.string.lat_ms, ms.toInt())
    }
    val loss = if (r.failures > 0 && ms != null) " · " + stringResource(R.string.lat_loss, r.failures, r.attempts) else ""
    return head + loss + " · " + stringResource(R.string.tested_at, time)
}
