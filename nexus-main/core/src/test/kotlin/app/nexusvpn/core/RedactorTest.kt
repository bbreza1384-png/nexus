package app.nexusvpn.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RedactorTest {
    @Test
    fun redactsProxyLinks() {
        val out = Redactor.redact("failed: vless://abc@host.example:443?security=reality#name end")
        assertEquals("failed: vless://[redacted] end", out)
    }

    @Test
    fun redactsUuids() {
        val out = Redactor.redact("id=123e4567-e89b-12d3-a456-426614174000")
        assertFalse(out.contains("123e4567"))
    }

    @Test
    fun leavesNormalTextAlone() {
        assertEquals("engine started", Redactor.redact("engine started"))
    }
}
