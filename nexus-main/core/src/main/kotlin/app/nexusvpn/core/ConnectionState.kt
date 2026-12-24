package app.nexusvpn.core

import app.nexusvpn.core.ConnectionEvent.*
import app.nexusvpn.core.ConnectionState.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ConnectionState {
    STOPPED, STARTING, CONNECTING, CONNECTED, RECONNECTING, STOPPING, FAILED
}

enum class ConnectionEvent {
    StartRequested, EngineStarted, TunnelEstablished, ConnectionLost,
    StopRequested, EngineStopped, ErrorOccurred
}

object ConnectionTransitions {
    /** Returns the next state, or null when the event is not valid in [state]. */
    fun next(state: ConnectionState, event: ConnectionEvent): ConnectionState? = when (state) {
        STOPPED -> if (event == StartRequested) STARTING else null
        STARTING -> when (event) {
            EngineStarted -> CONNECTING
            StopRequested -> STOPPING
            ErrorOccurred -> FAILED
            else -> null
        }
        CONNECTING -> when (event) {
            TunnelEstablished -> CONNECTED
            StopRequested -> STOPPING
            ErrorOccurred -> FAILED
            else -> null
        }
        CONNECTED -> when (event) {
            ConnectionLost -> RECONNECTING
            StopRequested -> STOPPING
            ErrorOccurred -> FAILED
            else -> null
        }
        RECONNECTING -> when (event) {
            TunnelEstablished -> CONNECTED
            StopRequested -> STOPPING
            ErrorOccurred -> FAILED
            else -> null
        }
        STOPPING -> when (event) {
            EngineStopped -> STOPPED
            ErrorOccurred -> FAILED
            else -> null
        }
        FAILED -> when (event) {
            StartRequested -> STARTING
            StopRequested -> STOPPING
            else -> null
        }
    }
}

/** Holds the single source of truth for the connection state. Only the engine layer should dispatch events. */
class ConnectionStateMachine(initial: ConnectionState = STOPPED) {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    /** Returns true if the event was accepted and the state changed. */
    fun dispatch(event: ConnectionEvent): Boolean {
        while (true) {
            val current = _state.value
            val next = ConnectionTransitions.next(current, event) ?: return false
            if (_state.compareAndSet(current, next)) return true
        }
    }
}
