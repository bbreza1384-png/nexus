package app.nexusvpn.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusCard
import app.nexusvpn.engine.ProbeStore
import app.nexusvpn.engine.ProfileRepository
import org.koin.compose.koinInject

/** Two servers side by side, using their last real test results. */
@Composable
fun CompareScreen(onBack: () -> Unit) {
    val p = Nexus.palette
    val repo: ProfileRepository = koinInject()
    val probes: ProbeStore = koinInject()
    val servers = remember { repo.list() }
    val results = remember { probes.load() }
    var picked by remember { mutableStateOf(listOf<Long>()) }
    Page(stringResource(R.string.compare_title), onBack, stringResource(R.string.compare_hint)) {
        val pair = picked.mapNotNull { id -> servers.firstOrNull { it.id == id } }
        if (pair.size == 2) {
            item {
                NexusCard(Modifier.fillMaxWidth()) {
                    Row { pair.forEach { Text(it.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
                    Spacer(Modifier.height(12.dp))
                    Row { pair.forEach { Text(it.protocol.uppercase(), Modifier.weight(1f), color = p.accentSoft) } }
                    Spacer(Modifier.height(8.dp))
                    Row {
                        pair.forEach {
                            Text(latencyLabel(results[it.id]), Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        items(servers, key = { it.id }) { s ->
            NexusCard(
                Modifier.fillMaxWidth(),
                highlighted = s.id in picked,
                onClick = { picked = if (s.id in picked) picked - s.id else (picked + s.id).takeLast(2) },
            ) {
                Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
