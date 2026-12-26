package app.nexusvpn.engine

import android.os.SystemClock
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.ConnectionStateMachine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Remembers when the tunnel actually reached CONNECTED, for the whole life of the process.
 * It lives outside any screen so the connection timer stays correct when the user switches tabs or reopens the app.
 * [connectedSince] is a [SystemClock.elapsedRealtime] timestamp, or null whenever the state is not CONNECTED.
 */
class ConnectionClock(machine: ConnectionStateMachine) {
    private val _since = MutableStateFlow<Long?>(null)
    val connectedSince: StateFlow<Long?> = _since.asStateFlow()

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            machine.state.collect { s ->
                if (s == ConnectionState.CONNECTED) {
                    if (_since.value == null) _since.value = SystemClock.elapsedRealtime()
                } else {
                    _since.value = null
                }
            }
        }
    }
}
