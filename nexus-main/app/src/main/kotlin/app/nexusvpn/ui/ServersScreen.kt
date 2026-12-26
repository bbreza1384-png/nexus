package app.nexusvpn.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import app.nexusvpn.core.engine.EngineAvailability
import app.nexusvpn.core.engine.EngineRegistry
import app.nexusvpn.core.engine.EngineType
import app.nexusvpn.engine.AndroidEngineHost
import app.nexusvpn.core.config.HttpProxyParser
import app.nexusvpn.core.config.Protocols
import app.nexusvpn.core.config.CountryGuess
import app.nexusvpn.design.FlagBadge
import app.nexusvpn.design.IconBadge
import app.nexusvpn.design.SegmentedTabs
import android.net.VpnService
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import app.nexusvpn.core.health.ServerVerdict
import app.nexusvpn.engine.AutoConnector
import app.nexusvpn.engine.GroupStore
import app.nexusvpn.engine.ServerDoctor
import java.util.Locale
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.bench.ProbeResult
import app.nexusvpn.core.bench.Ranking
import app.nexusvpn.core.bench.ServerTester
import app.nexusvpn.core.bench.Target
import app.nexusvpn.design.CardHeader
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusButton
import app.nexusvpn.design.NexusCard
import app.nexusvpn.design.NexusGhostButton
import app.nexusvpn.design.NexusIcon
import app.nexusvpn.design.NexusIconButton
import app.nexusvpn.design.NexusIcons
import app.nexusvpn.design.NexusMeter
import app.nexusvpn.design.NexusRadio
import app.nexusvpn.design.SignalBars
import app.nexusvpn.design.StatusPill
import app.nexusvpn.design.nexusTextFieldColors
import app.nexusvpn.engine.EngineBridge
import app.nexusvpn.engine.ProbeStore
import app.nexusvpn.engine.ProfileRepository
import app.nexusvpn.engine.SettingsStore
import app.nexusvpn.engine.SocketConnector
import app.nexusvpn.engine.SubscriptionRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** The server list, as in the design: search, filter tabs, flag rows and one-tap automatic selection. */
@Composable
fun ServersScreen(onOpen: (String) -> Unit) {
    val p = Nexus.palette
    val context = LocalContext.current
    val repo: ProfileRepository = koinInject()
    val store: ProbeStore = koinInject()
    val bridge: EngineBridge = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val vpnState by bridge.machine.state.collectAsState()
    val vpnBlocking by bridge.blocking.collectAsState()
    val vpnBusy = vpnBlocking || (vpnState != ConnectionState.DISCONNECTED && vpnState != ConnectionState.ERROR)

    var servers by remember { mutableStateOf(repo.list()) }
    var selected by remember { mutableStateOf(repo.selectedId()) }
    var autoOn by remember { mutableStateOf(settingsStore.load().autoFastest) }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) }
    var testing by remember { mutableStateOf(false) }
    var testRound by remember { mutableStateOf(0) }
    var testTotal by remember { mutableStateOf(0) }
    var testStartedAt by remember { mutableStateOf(0L) }
    val results = remember { mutableStateMapOf<Long, ProbeResult>().also { it.putAll(store.load()) } }
    val subscriptionIds = remember(servers) { repo.subscriptionServerIds() }
    var tools by remember { mutableStateOf<ProfileRepository.Item?>(null) }

    fun setAuto(on: Boolean) {
        autoOn = on
        settingsStore.save(settingsStore.load().copy(autoFastest = on))
    }

    // Measures servers that have no result yet, and all of them again after "Auto Select".
    // Never while the VPN is up: that would measure the tunnel instead of the server.
    LaunchedEffect(testRound, vpnBusy) {
        if (vpnBusy) return@LaunchedEffect
        val targets = servers
            .filter { Protocols.canTcpTest(it.protocol) && (testRound > 0 || it.id !in results) }
            .map { Target(it.id, it.host, it.port) }
        if (targets.isEmpty()) return@LaunchedEffect
        testTotal = targets.size
        testStartedAt = System.currentTimeMillis()
        testing = true
        try {
            ServerTester(SocketConnector(), parallelism = 20, attempts = 2, timeoutMs = 2500, gapMs = 100)
                .testAll(targets, onResult = { r -> results[r.id] = r })
            runCatching { store.save(results.values.toList()) }
            if (autoOn && testRound > 0) {
                Ranking.fastest(servers.filter { Protocols.canTcpTest(it.protocol) }.mapNotNull { results[it.id] })?.let {
                    repo.select(it.id)
                    selected = it.id
                }
            }
        } finally {
            testing = false
        }
    }

    val needle = query.trim()
    val shown = servers
        .filter {
            when (tab) {
                1 -> it.id !in subscriptionIds
                2 -> it.id in subscriptionIds
                else -> true
            }
        }
        .filter { needle.isEmpty() || it.name.contains(needle, true) || it.protocol.contains(needle, true) || it.host.contains(needle, true) }
        // Best ping first; servers without an answer go to the bottom.
        .sortedBy { Ranking.score(results[it.id]) }

    Page(
        title = stringResource(R.string.nav_servers),
        subtitle = stringResource(R.string.servers_subtitle),
        art = R.drawable.art_globe,
        action = {
            NexusIconButton(
                icon = NexusIcons.Plus,
                onClick = { onOpen("servers/add") },
                tint = p.textPrimary,
                description = stringResource(R.string.add_server),
            )
        },
    ) {
        item { SearchField(query) { query = it } }
        item {
            SegmentedTabs(
                labels = listOf(stringResource(R.string.group_all), stringResource(R.string.tab_free), stringResource(R.string.tab_premium)),
                icons = listOf(NexusIcons.Globe, NexusIcons.Gift, NexusIcons.Crown),
                selected = tab,
                onSelect = { tab = it },
            )
        }
        if (servers.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NexusButton(
                        text = stringResource(
                            when {
                                testing -> R.string.auto_testing
                                autoOn -> R.string.auto_select_on
                                else -> R.string.auto_select
                            },
                        ),
                        onClick = {
                            setAuto(true)
                            if (!vpnBusy) testRound++
                        },
                        icon = NexusIcons.Bolt,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NexusGhostButton(
                        text = if (testing) {
                            stringResource(R.string.test_progress, results.values.count { it.testedAt >= testStartedAt }, testTotal)
                        } else {
                            stringResource(R.string.test_servers)
                        },
                        onClick = { testRound++ },
                        enabled = !testing && !vpnBusy,
                        icon = NexusIcons.Pulse,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (vpnBusy) {
                        Text(stringResource(R.string.test_disconnect_first), style = MaterialTheme.typography.bodySmall, color = p.warning)
                    }
                }
            }
        }
        if (servers.isEmpty()) {
            item {
                NexusCard(Modifier.fillMaxWidth(), onClick = { onOpen("servers/add") }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        IconBadge(NexusIcons.Plus, Color(0xFF3D4BFF))
                        Text(stringResource(R.string.add_server), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        items(shown, key = { it.id }) { s ->
            val on = s.id == selected
            NexusCard(
                Modifier.fillMaxWidth(),
                highlighted = on,
                padding = PaddingValues(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                corner = 18.dp,
                onClick = {
                    setAuto(false)
                    repo.select(s.id)
                    selected = s.id
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    FlagBadge(CountryGuess.of(s.name), size = 46.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (s.id == selected) Dot(p.success, 8.dp)
                            Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(s.protocol.uppercase(), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                    }
                    PingBars(results[s.id])
                    // The arrow opens the tools of this one server.
                    NexusIconButton(
                        icon = if (LocalLayoutDirection.current == LayoutDirection.Rtl) NexusIcons.ChevronLeft else NexusIcons.ChevronRight,
                        onClick = { tools = s },
                        tint = p.textPrimary,
                        description = stringResource(R.string.server_tools),
                    )
                }
            }
        }
    }

    tools?.let { server ->
        ServerToolsDialog(
            server = server,
            vpnBusy = vpnBusy,
            onDismiss = { tools = null },
            onChanged = {
                servers = repo.list()
                selected = repo.selectedId()
            },
        )
    }
}

/** Diagnose, favorite, share or delete one server, straight from the list. */
@Composable
private fun ServerToolsDialog(server: ProfileRepository.Item, vpnBusy: Boolean, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val p = Nexus.palette
    val context = LocalContext.current
    val repo: ProfileRepository = koinInject()
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var favorite by remember { mutableStateOf(server.favorite) }
    var confirmShare by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val registry: EngineRegistry<AndroidEngineHost> = koinInject()
    var engine by remember { mutableStateOf(server.preferredEngine) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(server.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NexusGhostButton(
                    text = stringResource(R.string.doctor_title),
                    onClick = {
                        val outbound = repo.outbound(server.id)
                        if (vpnBusy || outbound == null) {
                            message = context.getString(if (vpnBusy) R.string.test_disconnect_first else R.string.doctor_json)
                        } else {
                            message = context.getString(R.string.ip_checking)
                            scope.launch {
                                val r = ServerDoctor.examine(outbound)
                                message = if (r == null) context.getString(R.string.doctor_json) else listOfNotNull(
                                    context.getString(verdictText(r.verdict)), r.address?.let { "IP: $it" }, r.detail,
                                ).joinToString("\n\n")
                            }
                        }
                    },
                    icon = NexusIcons.Pulse,
                    modifier = Modifier.fillMaxWidth(),
                )
                NexusGhostButton(
                    text = (if (favorite) "✓ " else "") + stringResource(R.string.cd_favorite),
                    onClick = {
                        favorite = !favorite
                        repo.toggleFavorite(server.id, favorite)
                        onChanged()
                    },
                    icon = NexusIcons.Star,
                    modifier = Modifier.fillMaxWidth(),
                )
                // Each tap moves to the next choice: automatic, then every engine that can be used.
                val automatic = stringResource(R.string.engine_auto)
                NexusGhostButton(
                    text = stringResource(
                        R.string.engine_for_server,
                        engine?.let { EngineType.fromId(it)?.displayName ?: it } ?: automatic,
                    ),
                    onClick = {
                        val choices = listOf<String?>(null) +
                            registry.types().filter { registry.availability(it) is EngineAvailability.Available }
                                .map { it.id }
                        engine = choices[(choices.indexOf(engine) + 1) % choices.size]
                        repo.setPreferredEngine(server.id, engine)
                        onChanged()
                    },
                    icon = NexusIcons.Gear,
                    modifier = Modifier.fillMaxWidth(),
                )
                NexusGhostButton(
                    text = stringResource(if (confirmShare) R.string.export_confirm else R.string.cd_share),
                    onClick = {
                        if (confirmShare) repo.shareText(server.id)?.let { shareText(context, it) } else confirmShare = true
                    },
                    icon = NexusIcons.Share,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (confirmShare) {
                    Text(stringResource(R.string.export_warning), style = MaterialTheme.typography.bodySmall, color = p.warning)
                }
                NexusGhostButton(
                    text = stringResource(R.string.cd_delete) + if (confirmDelete) " ?" else "",
                    onClick = {
                        if (confirmDelete) {
                            repo.delete(server.id)
                            onChanged()
                            onDismiss()
                        } else {
                            confirmDelete = true
                        }
                    },
                    icon = NexusIcons.Trash,
                    modifier = Modifier.fillMaxWidth(),
                )
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    val p = Nexus.palette
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(p.glassStrong, shape)
            .border(1.dp, p.glassBorderTop, shape)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        NexusIcon(NexusIcons.Search, tint = p.textPrimary, iconSize = 22.dp, strokeWidth = 2f)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(stringResource(R.string.search_hint), style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = p.textPrimary),
                cursorBrush = SolidColor(p.accentSoft),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Importing, testing and managing servers. */
@Composable
fun AddServersScreen(onCompare: () -> Unit, onBack: () -> Unit) {
    val p = Nexus.palette
    val repo: ProfileRepository = koinInject()
    val store: ProbeStore = koinInject()
    val bridge: EngineBridge = koinInject()
    val subscriptions: SubscriptionRepository = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val context = LocalContext.current
    val vpnState by bridge.machine.state.collectAsState()
    val vpnBlocking by bridge.blocking.collectAsState()
    val vpnBusy = vpnBlocking || (vpnState != ConnectionState.DISCONNECTED && vpnState != ConnectionState.ERROR)

    var servers by remember { mutableStateOf(repo.list()) }
    var selected by remember { mutableStateOf(repo.selectedId()) }
    var input by remember { mutableStateOf("") }
    var report by remember { mutableStateOf<ProfileRepository.ImportReport?>(null) }
    val results = remember { mutableStateMapOf<Long, ProbeResult>().also { it.putAll(store.load()) } }
    var importing by remember { mutableStateOf(false) }
    var autoOn by remember { mutableStateOf(settingsStore.load().autoFastest) }
    var testing by remember { mutableStateOf(false) }
    var testStartedAt by remember { mutableStateOf(0L) }
    var testJob by remember { mutableStateOf<Job?>(null) }
    var sortBySpeed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val groupStore: GroupStore = koinInject()
    val auto: AutoConnector = koinInject()
    val autoPhase by auto.phase.collectAsState()
    val checks by auto.checks.collectAsState()
    var groups by remember { mutableStateOf(groupStore.load()) }
    var group by remember { mutableStateOf<String?>(null) }
    var grouping by remember { mutableStateOf<Long?>(null) }
    var groupName by remember { mutableStateOf("") }
    var doctor by remember { mutableStateOf<String?>(null) }

    fun reload() {
        servers = repo.list()
        selected = repo.selectedId()
    }

    fun setAuto(on: Boolean) {
        autoOn = on
        settingsStore.save(settingsStore.load().copy(autoFastest = on))
    }

    var query by remember { mutableStateOf("") }
    var pendingExport by remember { mutableStateOf<String?>(null) }

    fun importNow(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || importing) return
        val isLink = (text.startsWith("https://", ignoreCase = true) || text.startsWith("http://", ignoreCase = true)) &&
            text.none { it.isWhitespace() } && !HttpProxyParser.looksLikeProxy(text)
        if (isLink) {
            // A web link that is not an HTTP proxy is a subscription: download it and add every server it lists.
            importing = true
            scope.launch {
                val outcome = subscriptions.add(text, allowHttp = false)
                importing = false
                report = when (outcome) {
                    is SubscriptionRepository.Outcome.Done -> {
                        input = ""
                        ProfileRepository.ImportReport(outcome.added, outcome.duplicates, outcome.problems, outcome.warnings)
                    }
                    is SubscriptionRepository.Outcome.Failed ->
                        ProfileRepository.ImportReport(0, 0, listOf(failureMessage(context, outcome)))
                }
                reload()
            }
        } else {
            importing = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { repo.importText(text) } }
                importing = false
                // The text stays in the field when saving failed, so it can be tried again.
                if (result.isSuccess) input = ""
                report = result.getOrElse {
                    ProfileRepository.ImportReport(0, 0, listOf(context.getString(R.string.import_save_error)))
                }
                reload()
            }
        }
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let { importNow(it) } }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) { readTextFile(context, uri) }
            if (text == null) {
                report = ProfileRepository.ImportReport(0, 0, listOf(context.getString(R.string.import_file_error)))
            } else {
                importNow(text)
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) { readQrImage(context, uri) }
            if (text == null) {
                report = ProfileRepository.ImportReport(0, 0, listOf(context.getString(R.string.import_qr_error)))
            } else {
                importNow(text)
            }
        }
    }

    fun checkAll() {
        auto.checkAll(context, servers.map { it.id })
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) checkAll()
    }

    fun examine(id: Long) {
        val outbound = repo.outbound(id)
        if (vpnBusy || outbound == null) {
            doctor = context.getString(if (vpnBusy) R.string.test_disconnect_first else R.string.doctor_json)
            return
        }
        doctor = context.getString(R.string.ip_checking)
        scope.launch {
            val r = ServerDoctor.examine(outbound)
            doctor = if (r == null) context.getString(R.string.doctor_json) else listOfNotNull(
                context.getString(verdictText(r.verdict)), r.address?.let { "IP: $it" }, r.detail,
            ).joinToString("\n\n")
        }
    }

    fun startTest() {
        if (testing) return
        val targets = servers.filter { Protocols.canTcpTest(it.protocol) }.map { Target(it.id, it.host, it.port) }
        if (targets.isEmpty()) return
        testing = true
        testStartedAt = System.currentTimeMillis()
        testJob = scope.launch {
            try {
                ServerTester(SocketConnector(), parallelism = 20, attempts = 2, timeoutMs = 2500, gapMs = 100)
                    .testAll(targets, onResult = { r -> results[r.id] = r })
            } finally {
                testing = false
                runCatching { store.save(results.values.toList()) }
            }
        }
    }

    val sorted = if (sortBySpeed) servers.sortedBy { Ranking.score(results[it.id]) } else servers
    val needle = query.trim()
    val inGroup = if (group == null) sorted else sorted.filter { groups[it.id] == group }
    val shown = if (needle.isEmpty()) inGroup else inGroup.filter {
        it.name.contains(needle, true) || it.host.contains(needle, true) || it.protocol.contains(needle, true)
    }
    val progress = if (testing) results.values.count { it.testedAt >= testStartedAt } else 0
    val testable = servers.count { Protocols.canTcpTest(it.protocol) }

    // Real measurements only: the fastest servers that currently have a successful result.
    val chart = servers
        .mapNotNull { s -> results[s.id]?.takeIf { it.medianMs != null }?.let { s to it } }
        .sortedBy { Ranking.score(it.second) }
        .take(5)

    Page(stringResource(R.string.add_server), onBack) {
        item {
            NexusCard(Modifier.fillMaxWidth(), highlighted = autoOn, onClick = { setAuto(true) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    NexusRadio(selected = autoOn)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(stringResource(R.string.dash_auto_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.servers_auto_sub), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                    }
                    NexusIcon(NexusIcons.Bolt, tint = p.accentSoft, iconSize = 24.dp)
                }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.import_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 6,
                    colors = nexusTextFieldColors(),
                    shape = MaterialTheme.shapes.medium,
                )
                Spacer(Modifier.height(14.dp))
                NexusButton(
                    text = if (importing) stringResource(R.string.sub_fetching) else stringResource(R.string.import_button),
                    onClick = { importNow(input) },
                    enabled = input.isNotBlank() && !importing,
                    icon = NexusIcons.Import,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexusGhostButton(
                        text = stringResource(R.string.import_paste),
                        onClick = {
                            val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                            if (text.isNullOrBlank()) {
                                report = ProfileRepository.ImportReport(0, 0, listOf(context.getString(R.string.clipboard_empty)))
                            } else {
                                importNow(text)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    NexusGhostButton(
                        text = stringResource(R.string.import_scan),
                        onClick = {
                            scanner.launch(
                                ScanOptions()
                                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                    .setBeepEnabled(false)
                                    .setOrientationLocked(false),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                    NexusGhostButton(
                        text = stringResource(R.string.import_file),
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                NexusGhostButton(
                    text = stringResource(R.string.import_qr_image),
                    onClick = { imagePicker.launch("image/*") },
                    modifier = Modifier.fillMaxWidth(),
                )
                val r = report
                if (r != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.import_result, r.added, r.duplicates, r.failed.size),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (r.added > 0) p.success else p.textSecondary,
                    )
                    r.failed.take(3).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = p.danger)
                    }
                    r.warnings.take(3).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = p.warning)
                    }
                }
            }
        }
        item {
            NexusCard(Modifier.fillMaxWidth()) {
                CardHeader(NexusIcons.Bolt, stringResource(R.string.test_servers))
                Spacer(Modifier.height(14.dp))
                NexusButton(
                    text = if (testing) stringResource(R.string.test_cancel, progress, testable)
                    else stringResource(R.string.test_servers),
                    onClick = { if (testing) testJob?.cancel() else startTest() },
                    enabled = testing || (testable > 0 && !vpnBusy),
                    icon = if (testing) NexusIcons.Close else NexusIcons.Bolt,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (testing && testable > 0) {
                    Spacer(Modifier.height(12.dp))
                    NexusMeter((progress.toFloat() / testable), p.accentSoft, Modifier.fillMaxWidth())
                }
                Text(
                    if (vpnBusy) stringResource(R.string.test_disconnect_first) else stringResource(R.string.test_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (vpnBusy) p.warning else p.textSecondary,
                    modifier = Modifier.padding(top = 12.dp),
                )
                NexusGhostButton(
                    text = stringResource(if (sortBySpeed) R.string.sort_default else R.string.sort_speed),
                    onClick = { sortBySpeed = !sortBySpeed },
                    modifier = Modifier.padding(top = 14.dp),
                )
                val checking = autoPhase as? AutoConnector.Phase.Checking
                NexusGhostButton(
                    text = if (checking != null) stringResource(R.string.check_cancel, checking.index, checking.total)
                    else stringResource(R.string.check_all),
                    onClick = {
                        if (checking != null) {
                            auto.cancel()
                            bridge.stop(context)
                        } else {
                            val intent = VpnService.prepare(context)
                            if (intent != null) permission.launch(intent) else checkAll()
                        }
                    },
                    enabled = checking != null || (!vpnBusy && servers.isNotEmpty()),
                    modifier = Modifier.padding(top = 10.dp),
                )
                NexusGhostButton(
                    text = stringResource(R.string.compare_title),
                    onClick = onCompare,
                    enabled = servers.size > 1,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        if (chart.isNotEmpty()) {
            item {
                val best = chart.first().second.medianMs!!.coerceAtLeast(1L)
                NexusCard(Modifier.fillMaxWidth()) {
                    CardHeader(NexusIcons.Pulse, stringResource(R.string.chart_title))
                    Spacer(Modifier.height(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        chart.forEach { (server, r) ->
                            val ms = r.medianMs!!
                            val level = qualityLevel(r)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        server.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        stringResource(R.string.lat_ms, ms.toInt()),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = qualityColor(level),
                                    )
                                }
                                // Bar length is relative to the fastest server in this list.
                                NexusMeter(best.toFloat() / ms.toFloat(), qualityColor(level), Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
        if (servers.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.servers_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.textSecondary,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        if (servers.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.search_servers)) },
                    singleLine = true,
                    colors = nexusTextFieldColors(),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
                NexusGhostButton(
                    text = stringResource(R.string.export_all),
                    onClick = { pendingExport = shown.mapNotNull { repo.shareText(it.id) }.joinToString("\n") },
                    enabled = shown.isNotEmpty(),
                    icon = NexusIcons.Share,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        if (groups.isNotEmpty()) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf<String?>(null).plus(groups.values.distinct().sorted()).forEach { name ->
                        val label = name ?: stringResource(R.string.group_all)
                        NexusGhostButton(text = if (name == group) "✓ $label" else label, onClick = { group = name })
                    }
                }
            }
        }
        items(shown, key = { it.id }) { s ->
            val probe = results[s.id]
            val level = qualityLevel(probe)
            NexusCard(
                Modifier.fillMaxWidth(),
                highlighted = !autoOn && s.id == selected,
                onClick = {
                    setAuto(false)
                    repo.select(s.id)
                    reload()
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    NexusRadio(selected = !autoOn && s.id == selected)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            s.host + ":" + s.port,
                            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                            color = p.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill(s.protocol.uppercase(), p.accentSoft)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SignalBars(level, qualityColor(level))
                    }
                }
                Text(
                    latencyLabel(probe),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (level > 0) qualityColor(level) else p.textTertiary,
                    modifier = Modifier.padding(top = 12.dp),
                )
                checks[s.id]?.let { c ->
                    val speed = c.downMbps?.let { String.format(Locale.US, " · %.1f Mbps", it) }.orEmpty()
                    Text(
                        if (c.delayMs == null) stringResource(R.string.check_failed)
                        else stringResource(R.string.check_ok, c.delayMs.toInt()) + speed,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (c.delayMs == null) p.danger else p.success,
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                    NexusIconButton(
                        icon = NexusIcons.Pulse,
                        onClick = { examine(s.id) },
                        tint = p.textTertiary,
                        description = stringResource(R.string.doctor_title),
                    )
                    NexusIconButton(
                        icon = NexusIcons.Layers,
                        onClick = {
                            groupName = groups[s.id].orEmpty()
                            grouping = s.id
                        },
                        tint = if (s.id in groups) p.accentSoft else p.textTertiary,
                        description = stringResource(R.string.group_title),
                    )
                    NexusIconButton(
                        icon = NexusIcons.Star,
                        onClick = {
                            repo.toggleFavorite(s.id, !s.favorite)
                            reload()
                        },
                        tint = if (s.favorite) p.warning else p.textTertiary,
                        filled = s.favorite,
                        description = stringResource(R.string.cd_favorite),
                    )
                    NexusIconButton(
                        icon = NexusIcons.Share,
                        onClick = { pendingExport = repo.shareText(s.id) },
                        tint = p.textTertiary,
                        description = stringResource(R.string.cd_share),
                    )
                    NexusIconButton(
                        icon = NexusIcons.Trash,
                        onClick = {
                            repo.delete(s.id)
                            results.remove(s.id)
                            reload()
                        },
                        tint = p.textTertiary,
                        description = stringResource(R.string.cd_delete),
                    )
                }
            }
        }
    }

    doctor?.let { message ->
        AlertDialog(
            onDismissRequest = { doctor = null },
            title = { Text(stringResource(R.string.doctor_title)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { doctor = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
    grouping?.let { id ->
        AlertDialog(
            onDismissRequest = { grouping = null },
            title = { Text(stringResource(R.string.group_title)) },
            text = {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text(stringResource(R.string.group_hint)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    groups = groupStore.assign(id, groupName)
                    if (group !in groups.values) group = null
                    grouping = null
                }) { Text(stringResource(R.string.config_save)) }
            },
            dismissButton = { TextButton(onClick = { grouping = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    pendingExport?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingExport = null },
            title = { Text(stringResource(R.string.export_title)) },
            text = { Text(stringResource(R.string.export_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingExport = null
                    shareText(context, text)
                }) { Text(stringResource(R.string.export_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingExport = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private fun readTextFile(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            require(out.size() <= MAX_FILE_BYTES)
        }
        out.toString("UTF-8")
    }
}.getOrNull()

private const val MAX_FILE_BYTES = 4 * 1024 * 1024

private fun verdictText(v: ServerVerdict) = when (v) {
    ServerVerdict.DNS_FAILED -> R.string.doctor_dns
    ServerVerdict.PORT_CLOSED -> R.string.doctor_port
    ServerVerdict.TLS_NOT_SPOKEN -> R.string.doctor_no_tls
    ServerVerdict.TLS_FAILED -> R.string.doctor_tls
    ServerVerdict.WEBSOCKET_REFUSED -> R.string.doctor_ws
    ServerVerdict.REACHABLE -> R.string.doctor_ok
}

