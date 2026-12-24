package app.nexusvpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.core.bench.ProbeResult
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusIcon
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.SignalBars
import app.nexusvpn.engine.SubscriptionStore
import java.util.Locale

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> String.format(Locale.US, "%.0f MB", bytes / 1_048_576.0)
    else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
}

/** The numbers providers report, added up over all subscriptions. A value nobody reported stays null. */
internal data class UsageSummary(
    val download: Long?,
    val upload: Long?,
    val used: Long?,
    val total: Long?,
    val daysLeft: Int?,
) {
    val remaining: Long? get() = if (total != null && used != null) (total - used).coerceAtLeast(0L) else null
    val fraction: Float? get() = if (total != null && used != null) (used.toDouble() / total.toDouble()).toFloat() else null

    companion object {
        fun of(subs: List<SubscriptionStore.Sub>): UsageSummary {
            fun sum(values: List<Long>) = if (values.isEmpty()) null else values.sum()
            val limited = subs.filter { it.total != null && it.used != null }
            val now = System.currentTimeMillis()
            val expiry = subs.mapNotNull { it.expireEpochSeconds }.map { it * 1000L }.filter { it > now }.minOrNull()
            return UsageSummary(
                download = sum(subs.mapNotNull { it.download }),
                upload = sum(subs.mapNotNull { it.upload }),
                used = sum(limited.mapNotNull { it.used }),
                total = sum(limited.mapNotNull { it.total }),
                daysLeft = expiry?.let { ((it - now) / 86_400_000L).toInt() },
            )
        }
    }
}

@Composable
internal fun Dot(color: Color, size: Dp = 10.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

@Composable
internal fun Chevron(size: Dp = 20.dp) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    NexusIcon(if (rtl) NexusIcons.ChevronLeft else NexusIcons.ChevronRight, tint = Nexus.palette.textPrimary, iconSize = size, strokeWidth = 2.2f)
}

/** Signal bars with the measured connect time. */
@Composable
internal fun PingBars(probe: ProbeResult?) {
    val level = qualityLevel(probe)
    val ms = probe?.medianMs
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SignalBars(level, qualityColor(level))
        Text(
            if (ms != null) stringResource(R.string.lat_ms, ms.toInt()) else "—",
            style = MaterialTheme.typography.labelMedium,
            color = qualityColor(level),
        )
    }
}
