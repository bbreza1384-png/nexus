package app.nexusvpn.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.core.engine.EngineAvailability
import app.nexusvpn.core.engine.EngineFeature
import app.nexusvpn.core.engine.EngineManager
import app.nexusvpn.core.engine.EnginePhase
import app.nexusvpn.core.engine.EngineRegistry
import app.nexusvpn.core.engine.EngineType
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusRadio
import app.nexusvpn.engine.AndroidEngineHost
import app.nexusvpn.engine.SettingsStore
import org.koin.compose.koinInject

@Composable
fun EngineScreen(onBack: () -> Unit) {
    val store: SettingsStore = koinInject()
    val registry: EngineRegistry<AndroidEngineHost> = koinInject()
    val engines: EngineManager<AndroidEngineHost> = koinInject()
    val status by engines.status.collectAsState()
    var chosen by remember { mutableStateOf(store.load().engine) }
    fun choose(id: String) {
        chosen = id
        store.save(store.load().copy(engine = id))
    }

    Page(stringResource(R.string.engine_title), onBack) {
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                val running = status.type?.takeIf { status.phase == EnginePhase.RUNNING }
                Text(
                    if (running == null) stringResource(R.string.engine_none_running)
                    else stringResource(R.string.engine_running, running.displayName),
                    style = MaterialTheme.typography.titleMedium,
                )
                val error = status.error
                if (status.phase == EnginePhase.FAILED && error != null) {
                    Text(error, style = MaterialTheme.typography.bodySmall, color = Nexus.palette.warning)
                }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                EngineRow(chosen.isBlank(), stringResource(R.string.engine_auto), stringResource(R.string.engine_auto_note)) {
                    choose("")
                }
                for (type in EngineType.entries) {
                    val availability = registry.availability(type)
                    val available = availability is EngineAvailability.Available
                    val note = if (available) {
                        val features = registry.factory(type)?.descriptor?.capabilities?.features.orEmpty()
                        val names = features.map { stringResource(featureName(it)) }.joinToString(" · ")
                        stringResource(R.string.engine_available) + "\n" + names
                    } else {
                        stringResource(R.string.engine_not_available)
                    }
                    EngineRow(chosen == type.id, type.displayName, note, if (available) ({ choose(type.id) }) else null)
                }
            }
        }
    }
}

private fun featureName(feature: EngineFeature): Int = when (feature) {
    EngineFeature.TUN -> R.string.engine_feature_tun
    EngineFeature.IPV6_CAPTURE -> R.string.engine_feature_ipv6
    EngineFeature.ENCRYPTED_DNS -> R.string.engine_feature_dns
    EngineFeature.SPLIT_TUNNEL -> R.string.engine_feature_split
    EngineFeature.DOMAIN_RULES -> R.string.engine_feature_rules
    EngineFeature.TRAFFIC_STATS -> R.string.engine_feature_traffic
}

/** A null [onClick] shows the engine as unavailable. */
@Composable
private fun EngineRow(selected: Boolean, title: String, note: String, onClick: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        NexusRadio(selected)
        Column(Modifier.weight(1f)) {
            val p = Nexus.palette
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (onClick == null) p.textTertiary else p.textPrimary,
            )
            Text(note, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
        }
    }
}
