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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.design.NexusCard
import app.nexusvpn.engine.ProfileRepository
import org.koin.compose.koinInject

@Composable
fun ServersScreen() {
    val repo: ProfileRepository = koinInject()
    var servers by remember { mutableStateOf(repo.list()) }
    var selected by remember { mutableStateOf(repo.selectedId()) }
    var input by remember { mutableStateOf("") }
    var report by remember { mutableStateOf<ProfileRepository.ImportReport?>(null) }

    fun reload() {
        servers = repo.list()
        selected = repo.selectedId()
    }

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
        if (servers.isEmpty()) {
            item { Text(stringResource(R.string.servers_empty), style = MaterialTheme.typography.bodyMedium) }
        }
        items(servers, key = { it.id }) { s ->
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
                    }
                    TextButton(onClick = {
                        repo.toggleFavorite(s.id, !s.favorite)
                        reload()
                    }) { Text(if (s.favorite) "★" else "☆") }
                    TextButton(onClick = {
                        repo.delete(s.id)
                        reload()
                    }) { Text("✕") }
                }
            }
        }
    }
}
