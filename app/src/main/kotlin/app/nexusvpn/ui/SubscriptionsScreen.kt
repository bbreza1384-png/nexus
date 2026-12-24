package app.nexusvpn.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import app.nexusvpn.core.config.CountryGuess
import app.nexusvpn.design.FlagBadge
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusButton
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusGhostButton
import app.nexusvpn.design.NexusIcon
import app.nexusvpn.design.NexusIconButton
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.NexusMeter
import app.nexusvpn.design.nexusCheckboxColors
import app.nexusvpn.engine.SubscriptionRepository
import app.nexusvpn.engine.SubscriptionStore
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.net.URL
import java.text.DateFormat
import java.util.Date

/** Turns a failed subscription outcome into a message for the user. */
internal fun failureMessage(context: Context, f: SubscriptionRepository.Outcome.Failed): String = when (f.reason) {
    SubscriptionRepository.Reason.BAD_URL -> context.getString(R.string.sub_err_url)
    SubscriptionRepository.Reason.HTTP_NOT_ALLOWED -> context.getString(R.string.sub_http_blocked)
    SubscriptionRepository.Reason.NETWORK -> context.getString(R.string.sub_err_network, f.detail ?: "?")
    SubscriptionRepository.Reason.EMPTY -> listOfNotNull(context.getString(R.string.sub_err_empty), f.detail).joinToString("\n")
}

@Composable
fun SubscriptionsScreen() {
    val context = LocalContext.current
    val p = Nexus.palette
    val repo: SubscriptionRepository = koinInject()
    val scope = rememberCoroutineScope()

    var subs by remember { mutableStateOf(repo.list()) }
    var input by remember { mutableStateOf("") }
    var allowHttp by remember { mutableStateOf(false) }
    var busyId by remember { mutableStateOf<Long?>(null) }
    var adding by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<SubscriptionStore.Sub?>(null) }

    val trimmed = input.trim()
    val isHttp = trimmed.startsWith("http://", ignoreCase = true)
    val looksLikeUrl = (trimmed.startsWith("https://", ignoreCase = true) || isHttp) && trimmed.none { it.isWhitespace() }

    fun show(outcome: SubscriptionRepository.Outcome) {
        when (outcome) {
            is SubscriptionRepository.Outcome.Done -> {
                val summary = context.getString(R.string.sub_result, outcome.added, outcome.duplicates, outcome.skipped)
                message = (listOf(summary) + outcome.warnings.take(3)).joinToString("\n")
                messageIsError = false
            }
            is SubscriptionRepository.Outcome.Failed -> {
                message = failureMessage(context, outcome)
                messageIsError = true
            }
        }
        subs = repo.list()
    }

    val doomed = pendingDelete
    if (doomed != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.sub_delete_title)) },
            text = { Text(stringResource(R.string.sub_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    val removed = repo.delete(doomed.id)
                    pendingDelete = null
                    subs = repo.list()
                    message = context.getString(R.string.sub_deleted, removed)
                    messageIsError = false
                }) { Text(stringResource(R.string.sub_delete_confirm), color = p.danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.sub_delete_cancel)) }
            },
        )
    }

    val active = subs.any { sub ->
        val expire = sub.expireEpochSeconds
        expire == null || expire * 1000L > System.currentTimeMillis()
    }
    val clipboard = LocalClipboardManager.current

    Page(stringResource(R.string.nav_subscriptions)) {
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    CrownHexagon()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(if (active) R.string.plan_premium else R.string.plan_free), style = MaterialTheme.typography.titleLarge)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Dot(if (active) p.success else p.textTertiary)
                            Text(
                                stringResource(if (active) R.string.plan_active else R.string.plan_none),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) p.success else p.textSecondary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                val fieldShape = RoundedCornerShape(26.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(fieldShape)
                        .border(1.dp, p.border, fieldShape)
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NexusIcon(NexusIcons.Link, tint = p.accentSoft, iconSize = 22.dp)
                    Box(Modifier.weight(1f)) {
                        if (input.isEmpty()) Text(stringResource(R.string.sub_add_hint), style = MaterialTheme.typography.bodyMedium, color = p.textSecondary, maxLines = 1)
                        BasicTextField(
                            value = input,
                            onValueChange = {
                                input = it
                                allowHttp = false
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = p.textPrimary, textDirection = TextDirection.Ltr),
                            cursorBrush = SolidColor(p.accentSoft),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    NexusIconButton(
                        icon = NexusIcons.Copy,
                        onClick = {
                            input = clipboard.getText()?.text.orEmpty()
                            allowHttp = false
                        },
                        tint = p.accentSoft,
                        description = stringResource(R.string.import_paste),
                    )
                }
                if (isHttp) {
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.sub_http_warning), style = MaterialTheme.typography.bodySmall, color = p.warning)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = allowHttp, onCheckedChange = { allowHttp = it }, colors = nexusCheckboxColors())
                        Text(stringResource(R.string.sub_http_confirm), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Spacer(Modifier.height(14.dp))
                NexusButton(
                    text = if (adding) stringResource(R.string.sub_fetching) else stringResource(R.string.sub_add_button),
                    onClick = {
                        adding = true
                        message = null
                        scope.launch {
                            val outcome = repo.add(trimmed, allowHttp)
                            adding = false
                            if (outcome is SubscriptionRepository.Outcome.Done) input = ""
                            show(outcome)
                        }
                    },
                    enabled = looksLikeUrl && !adding && (!isHttp || allowHttp),
                    icon = NexusIcons.Plus,
                    modifier = Modifier.fillMaxWidth(),
                )
                val m = message
                if (m != null) {
                    Text(
                        m,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (messageIsError) p.danger else p.success,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
        if (subs.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.sub_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }
        items(subs, key = { it.id }) { sub ->
            SubscriptionCard(
                sub = sub,
                busy = busyId == sub.id,
                onUpdate = {
                    busyId = sub.id
                    message = null
                    scope.launch {
                        val outcome = repo.refresh(sub.id)
                        busyId = null
                        show(outcome)
                    }
                },
                onDelete = { pendingDelete = sub },
            )
        }
    }
}

/** The glowing hexagon with a crown from the plan card. */
@Composable
private fun CrownHexagon() {
    Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            fun hexagon(scale: Float): Path {
                val path = Path()
                for (i in 0 until 6) {
                    val a = Math.toRadians(-90.0 + i * 60.0)
                    val x = center.x + size.width / 2f * scale * cos(a).toFloat()
                    val y = center.y + size.height / 2f * scale * sin(a).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                return path
            }
            val violet = Color(0xFF7A2BFF)
            drawPath(hexagon(1f), violet.copy(alpha = 0.25f), style = Stroke(10.dp.toPx(), join = StrokeJoin.Round))
            drawPath(hexagon(0.94f), Brush.verticalGradient(listOf(Color(0xFF3A1AA8), Color(0xFF1B0F6A))))
            drawPath(hexagon(0.94f), Color(0xFF9D5BFF), style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
        }
        NexusIcon(NexusIcons.Crown, tint = Color(0xFFD9C4FF), iconSize = 40.dp, strokeWidth = 2f)
    }
}

@Composable
private fun SquareIcon(icon: String) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.size(42.dp).clip(shape).background(Color(0xFF2317A8).copy(alpha = 0.55f), shape),
        contentAlignment = Alignment.Center,
    ) { NexusIcon(icon, tint = Color(0xFF7F9BFF), iconSize = 24.dp, strokeWidth = 2f) }
}

@Composable
private fun SubscriptionCard(sub: SubscriptionStore.Sub, busy: Boolean, onUpdate: () -> Unit, onDelete: () -> Unit) {
    val p = Nexus.palette
    val host = remember(sub.url) { runCatching { URL(sub.url).host }.getOrDefault("") }
    val updated = remember(sub.updatedAt) {
        if (sub.updatedAt == 0L) "" else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(sub.updatedAt))
    }
    NexusCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FlagBadge(CountryGuess.of(sub.title), size = 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(sub.title.ifEmpty { host }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    host,
                    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                    color = p.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(Modifier.clip(CircleShape).border(1.dp, p.border, CircleShape)) {
                NexusIconButton(
                    icon = NexusIcons.Trash,
                    onClick = onDelete,
                    tint = p.accentSoft,
                    description = stringResource(R.string.cd_delete),
                )
            }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(1.dp).background(p.track))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SquareIcon(NexusIcons.Server)
                SquareIcon(NexusIcons.Refresh)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.sub_servers, sub.count) + if (updated.isNotEmpty()) " · " + stringResource(R.string.sub_updated, updated) else "",
                    style = MaterialTheme.typography.bodySmall,
                )
                val total = sub.total
                val used = sub.used
                if (total != null && used != null) {
                    val fraction = (used.toDouble() / total.toDouble()).toFloat()
                    NexusMeter(fraction, if (fraction > 0.9f) p.danger else Color(0xFF8A5BFF), Modifier.fillMaxWidth())
                    Text(stringResource(R.string.sub_usage, formatBytes(used), formatBytes(total)), style = MaterialTheme.typography.bodySmall)
                }
                val expire = sub.expireEpochSeconds
                if (expire != null) {
                    val daysLeft = (expire * 1000L - System.currentTimeMillis()) / 86_400_000L
                    val expired = expire * 1000L < System.currentTimeMillis()
                    Text(
                        if (expired) stringResource(R.string.sub_expired) else stringResource(R.string.sub_expires_days, daysLeft.toInt()),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (expired || daysLeft < 4) p.danger else p.textSecondary,
                    )
                }
            }
        }
        val err = sub.lastError
        if (err != null) {
            Text(
                stringResource(R.string.sub_error, err),
                style = MaterialTheme.typography.bodySmall,
                color = p.danger,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        NexusGhostButton(
            text = if (busy) stringResource(R.string.sub_fetching) else stringResource(R.string.sub_update),
            onClick = onUpdate,
            enabled = !busy,
            icon = NexusIcons.Refresh,
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        )
    }
}
