package app.nexusvpn.core

import app.nexusvpn.core.ConnectionEvent.*
import app.nexusvpn.core.ConnectionState.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ConnectionState {
    DISCONNECTED, PREPARING, CONNECTING, CONNECTED, RECONNECTING, FAILING_OVER, STOPPING, ERROR;

    companion object {
        /** Reads a stored name, including the names used up to version 0.5.0. */
        fun fromStored(name: String?): ConnectionState? = when (name) {
            "STOPPED" -> DISCONNECTED
            "STARTING" -> PREPARING
            "FAILED" -> ERROR
            else -> entries.firstOrNull { it.name == name }
        }
    }
}

enum class ConnectionEvent {
    StartRequested, EngineStarted, TunnelEstablished, ConnectionLost, FailoverStarted, RetryRequested,
    StopRequested, EngineStopped, ErrorOccurred
}

object ConnectionTransitions {
    /** Returns the next state, or null when the event is not valid in [state]. */
    fun next(state: ConnectionState, event: ConnectionEvent): ConnectionState? = when (state) {
        DISCONNECTED -> if (event == StartRequested) PREPARING else null
        PREPARING -> when (event) {
            EngineStarted -> CONNECTING
            StopRequested -> STOPPING
            ErrorOccurred -> ERROR
            else -> null
        }
        CONNECTING -> when (event) {
            TunnelEstablished -> CONNECTED
            StopRequested -> STOPPING
            ErrorOccurred -> ERROR
            else -> null
        }
        CONNECTED -> when (event) {
            ConnectionLost -> RECONNECTING
            StopRequested -> STOPPING
            ErrorOccurred -> ERROR
            else -> null
        }
        RECONNECTING -> when (event) {
            TunnelEstablished -> CONNECTED
            FailoverStarted -> FAILING_OVER
            StopRequested -> STOPPING
            ErrorOccurred -> ERROR
            else -> null
        }
        FAILING_OVER -> when (event) {
            TunnelEstablished -> CONNECTED
            StopRequested -> STOPPING
            ErrorOccurred -> ERROR
            else -> null
        }
        STOPPING -> when (event) {
            EngineStopped -> DISCONNECTED
            ErrorOccurred -> ERROR
            else -> null
        }
        ERROR -> when (event) {
            StartRequested -> PREPARING
            RetryRequested -> RECONNECTING
            StopRequested -> STOPPING
            else -> null
        }
    }
}

/** Holds the single source of truth for the connection state. Only the engine layer should dispatch events. */
class ConnectionStateMachine(initial: ConnectionState = DISCONNECTED) {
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
