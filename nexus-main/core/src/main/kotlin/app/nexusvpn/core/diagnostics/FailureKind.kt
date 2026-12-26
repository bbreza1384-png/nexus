package app.nexusvpn.core.diagnostics

import app.nexusvpn.core.engine.EngineError
import app.nexusvpn.core.session.EngineBusyException
import app.nexusvpn.core.session.EngineStartAbortedException

enum class FailureKind {
    CONFIG, PERMISSION, ENGINE_BUSY, ENGINE_TIMEOUT, CANCELLED, DNS, TLS, AUTHENTICATION, NETWORK,
    NO_CONNECTIVITY, CRASH_LOOP, ENGINE;

    companion object {
        /** A best-effort label for diagnostics. It never decides how the session behaves. */
        fun of(cause: Throwable?): FailureKind {
            if (cause == null) return NO_CONNECTIVITY
            when (cause) {
                is EngineBusyException -> return ENGINE_BUSY
                is EngineStartAbortedException -> return CANCELLED
                is SecurityException -> return PERMISSION
                is EngineError.Unsupported, is EngineError.NoCompatibleEngine,
                is EngineError.AmbiguousEngine, is EngineError.UnknownEngine,
                is EngineError.InvalidConfiguration,
                -> return CONFIG
            }
            val text = (cause.message ?: "").lowercase()
            fun has(vararg words: String) = words.any { it in text }
            return when {
                has("crash loop") -> CRASH_LOOP
                has("did not start in time") -> ENGINE_TIMEOUT
                has("no connectivity") -> NO_CONNECTIVITY
                has("permission", "revoked") -> PERMISSION
                has("configuration", "decode config", "unknown field", "parse") -> CONFIG
                has("no such host", "dns", "resolve") -> DNS
                has("certificate", "x509", "tls", "handshake") -> TLS
                has("authentication", "unauthorized", "invalid user") -> AUTHENTICATION
                has("network is unreachable", "connection refused", "timeout", "timed out", "reset by peer") -> NETWORK
                else -> ENGINE
            }
        }
    }
}
