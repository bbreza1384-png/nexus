package app.nexusvpn.ui

import android.content.Context
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import app.nexusvpn.design.CardHeader
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusButton
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusGhostButton
import app.nexusvpn.design.NexusIcon
import app.nexusvpn.design.NexusIconButton
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.NexusMeter
import app.nexusvpn.design.ScreenTitle
import app.nexusvpn.design.nexusCheckboxColors
import app.nexusvpn.design.nexusTextFieldColors
import app.nexusvpn.engine.SubscriptionRepository
import app.nexusvpn.engine.SubscriptionStore
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.net.URL
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Turns a failed subscription outcome into a message for the user. */
internal fun failureMessage(context: Context, f: SubscriptionRepository.Outcome.Failed): String = when (f.reason) {
    SubscriptionRepository.Reason.BAD_URL -> context.getString(R.string.sub_err_url)
    SubscriptionRepository.Reason.HTTP_NOT_ALLOWED -> context.getString(R.string.sub_http_blocked)
    SubscriptionRepository.Reason.NETWORK -> context.getString(R.string.sub_err_network, f.detail ?: "?")
    SubscriptionRepository.Reason.EMPTY -> context.getString(R.string.sub_err_empty)
}

private fun formatBytes(bytes: Long): String {
    val gb = bytes / 1_073_741_824.0
    return if (gb >= 1.0) {
        String.format(Locale.getDefault(), "%.1f GB", gb)
    } else {
        String.format(Locale.getDefault(), "%.0f MB", bytes / 1_048_576.0)
    }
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
                message = context.getString(R.string.sub_result, outcome.added, outcome.duplicates, outcome.skipped)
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp + LocalBottomBarPadding.current),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenTitle(stringResource(R.string.nav_subscriptions)) }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                CardHeader(NexusIcons.Layers, stringResource(R.string.sub_add_title))
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        allowHttp = false
                    },
                    label = { Text(stringResource(R.string.sub_add_hint)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                    colors = nexusTextFieldColors(),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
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
                    icon = NexusIcons.Import,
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
                NexusCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            Modifier.size(64.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) { NexusIcon(NexusIcons.Layers, tint = p.accentSoft, iconSize = 30.dp) }
                        Text(
                            stringResource(R.string.sub_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = p.textSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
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

@Composable
private fun SubscriptionCard(sub: SubscriptionStore.Sub, busy: Boolean, onUpdate: () -> Unit, onDelete: () -> Unit) {
    val p = Nexus.palette
    val host = remember(sub.url) { runCatching { URL(sub.url).host }.getOrDefault("") }
    val updated = remember(sub.updatedAt) {
        if (sub.updatedAt == 0L) "" else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(sub.updatedAt))
    }
    NexusCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(sub.title.ifEmpty { host }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    host,
                    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                    color = p.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            NexusIconButton(
                icon = NexusIcons.Trash,
                onClick = onDelete,
                tint = p.textTertiary,
                description = stringResource(R.string.cd_delete),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.sub_servers, sub.count) + if (updated.isNotEmpty()) " · " + stringResource(R.string.sub_updated, updated) else "",
            style = MaterialTheme.typography.bodySmall,
            color = p.textSecondary,
        )
        sub.notices.forEach {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = p.textSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        val total = sub.total
        val used = sub.used
        if (total != null && used != null) {
            Spacer(Modifier.height(12.dp))
            val fraction = (used.toDouble() / total.toDouble()).toFloat()
            NexusMeter(fraction, if (fraction > 0.9f) p.danger else if (fraction > 0.7f) p.warning else p.accentSoft, Modifier.fillMaxWidth())
            Text(
                stringResource(R.string.sub_usage, formatBytes(used), formatBytes(total)),
                style = MaterialTheme.typography.bodySmall,
                color = p.textSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        val expire = sub.expireEpochSeconds
        if (expire != null) {
            val daysLeft = (expire * 1000L - System.currentTimeMillis()) / 86_400_000L
            val expired = expire * 1000L < System.currentTimeMillis()
            Text(
                if (expired) stringResource(R.string.sub_expired) else stringResource(R.string.sub_expires_days, daysLeft.toInt()),
                style = MaterialTheme.typography.bodySmall,
                color = if (expired || daysLeft < 4) p.danger else p.textSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        val err = sub.lastError
        if (err != null) {
            Text(
                stringResource(R.string.sub_error, err),
                style = MaterialTheme.typography.bodySmall,
                color = p.danger,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        NexusGhostButton(
            text = if (busy) stringResource(R.string.sub_fetching) else stringResource(R.string.sub_update),
            onClick = onUpdate,
            enabled = !busy,
            icon = NexusIcons.Import,
            modifier = Modifier.padding(top = 14.dp),
        )
    }
}
