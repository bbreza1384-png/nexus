package app.nexusvpn.core.diagnostics

import app.nexusvpn.core.Redactor
import app.nexusvpn.core.session.EngineBusyException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DiagnosticsTest {
    @Test fun theJournalNeverKeepsSecretsOrHosts() {
        val saved = mutableListOf<String>()
        val journal = EventJournal(persist = { saved.clear(); saved.addAll(it) }, clock = { 1 })
        journal.record(
            "attempt_failed",
            "dial my.server.example:443 (203.0.113.7) password=hunter2 vless://abc@host.example:1\nnext " +
                "12345678-1234-1234-1234-123456789012",
        )
        val line = saved.single()
        for (secret in listOf("my.server.example", "203.0.113.7", "hunter2", "abc@", "12345678-1234", "\n")) {
            assertFalse(secret in line, "leaked: $secret")
        }
    }

    @Test fun keysAreRedacted() {
        val text = Redactor.redact("bad key -----BEGIN OPENSSH PRIVATE KEY-----\nAAAAsecret\n-----END OPENSSH PRIVATE KEY-----")
        assertFalse("AAAAsecret" in text)
        assertFalse("topsecret" in Redactor.redact("""{"public_key":"topsecret","short_id":"topsecret"}"""))
    }

    @Test fun theJournalIsBoundedAndSurvivesAFailingDisk() {
        val journal = EventJournal(List(10) { "$it old" }, persist = { error("disk full") }, capacity = 5)
        journal.record("new")
        assertEquals(5, journal.lines().size)
    }

    @Test fun errorsAreClassified() {
        fun of(message: String) = FailureKind.of(IllegalStateException(message))
        assertEquals(FailureKind.CONFIG, of("decode config: unknown field"))
        assertEquals(FailureKind.TLS, of("x509: certificate signed by unknown authority"))
        assertEquals(FailureKind.DNS, of("lookup failed: no such host"))
        assertEquals(FailureKind.NO_CONNECTIVITY, of("no connectivity through the server"))
        assertEquals(FailureKind.CRASH_LOOP, of("Engine crash loop"))
        assertEquals(FailureKind.ENGINE_BUSY, FailureKind.of(EngineBusyException()))
        assertEquals(FailureKind.PERMISSION, FailureKind.of(SecurityException()))
    }
}
