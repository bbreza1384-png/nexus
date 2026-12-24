package app.nexusvpn.engine

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import app.nexusvpn.core.ConnectionStateMachine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Shared between the UI and the VPN service. The service is the only writer of connection state. */
class EngineBridge(val machine: ConnectionStateMachine) {
    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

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

    fun stop(context: Context) {
        val intent = Intent(context, NexusVpnService::class.java).setAction(NexusVpnService.ACTION_STOP)
        context.startService(intent)
    }
}
