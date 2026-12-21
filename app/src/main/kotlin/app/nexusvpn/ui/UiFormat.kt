package app.nexusvpn.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import app.nexusvpn.R
import app.nexusvpn.core.bench.ProbeResult
import app.nexusvpn.design.Nexus
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Turns a real TCP connect time into a 0..4 signal level for the UI.
 * The thresholds are a presentation choice; the millisecond value itself is always shown next to it.
 */
internal fun qualityLevel(r: ProbeResult?): Int {
    val ms = r?.medianMs ?: return 0
    val base = when {
        ms < 120 -> 4
        ms < 250 -> 3
        ms < 500 -> 2
        else -> 1
    }
    return if (r.failures > 0) maxOf(1, base - 1) else base
}

@Composable
internal fun qualityColor(level: Int): Color {
    val p = Nexus.palette
    return when (level) {
        4, 3 -> p.success
        2 -> p.warning
        1 -> p.danger
        else -> p.textTertiary
    }
}

@Composable
internal fun latencyLabel(r: ProbeResult?): String {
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

internal fun formatDuration(totalSeconds: Long): String {
    val s = totalSeconds.coerceAtLeast(0L)
    return String.format(Locale.getDefault(), "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
}
