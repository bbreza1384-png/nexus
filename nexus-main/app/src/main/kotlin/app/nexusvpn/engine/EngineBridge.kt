package app.nexusvpn.engine

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import app.nexusvpn.core.ConnectionStateMachine
import app.nexusvpn.core.security.ConfigFacts
import app.nexusvpn.core.session.NetworkStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Shared between the UI and the VPN service. The service is the only writer of connection state. */
class EngineBridge(val machine: ConnectionStateMachine) {
    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    /** What Android itself enforces. Only known while the service runs, on Android 10 and newer. */
    data class SystemProtection(val alwaysOn: Boolean, val lockdown: Boolean)

    /** True while the VPN interface is up without a working engine: tunneled apps have no network. */
    private val _blocking = MutableStateFlow(false)
    val blocking: StateFlow<Boolean> = _blocking.asStateFlow()

    private val _waiting = MutableStateFlow<NetworkStatus?>(null)
    val waiting: StateFlow<NetworkStatus?> = _waiting.asStateFlow()

    /** True while the service's last health check failed. */
    private val _degraded = MutableStateFlow(false)
    val degraded: StateFlow<Boolean> = _degraded.asStateFlow()
    fun setDegraded(value: Boolean) {
        _degraded.value = value
    }

    fun setStatus(blocking: Boolean, waiting: NetworkStatus?) {
        _blocking.value = blocking
        _waiting.value = waiting
    }

    private val _systemProtection = MutableStateFlow<SystemProtection?>(null)
    val systemProtection: StateFlow<SystemProtection?> = _systemProtection.asStateFlow()
    fun setSystemProtection(value: SystemProtection?) {
        _systemProtection.value = value
    }

    /** Read from the configuration the running engine was started with; null when no engine runs. */
    private val _facts = MutableStateFlow<ConfigFacts?>(null)
    val facts: StateFlow<ConfigFacts?> = _facts.asStateFlow()
    fun setFacts(value: ConfigFacts?) {
        _facts.value = value
    }

    private val _activeServer = MutableStateFlow<Long?>(null)
    val activeServer: StateFlow<Long?> = _activeServer.asStateFlow()
    fun setActive(id: Long?) {
        _activeServer.value = id
    }

    fun setError(message: String?) {
        _lastError.value = message
    }

    fun start(context: Context) {
        _lastError.value = null
        val intent = Intent(context, NexusVpnService::class.java).setAction(NexusVpnService.ACTION_START)
        ContextCompat.startForegroundService(context, intent)
    }

    fun retry(context: Context) {
        context.startService(Intent(context, NexusVpnService::class.java).setAction(NexusVpnService.ACTION_RETRY))
    }

    fun stop(context: Context) {
        val intent = Intent(context, NexusVpnService::class.java).setAction(NexusVpnService.ACTION_STOP)
        context.startService(intent)
    }
}
