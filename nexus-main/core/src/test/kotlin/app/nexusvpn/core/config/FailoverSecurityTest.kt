package app.nexusvpn.core.config

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FailoverSecurityTest {
    private val clean = mapOf("type" to "trojan", "tls" to mapOf("enabled" to true))
    private val noCheck = mapOf("type" to "trojan", "tls" to mapOf("enabled" to true, "insecure" to true))

    @Test fun insecureCandidateIsRejected() = assertTrue(SecurityCheck.isWeaker(noCheck, clean))

    @Test fun cleanCandidateIsAccepted() = assertFalse(SecurityCheck.isWeaker(clean, noCheck))

    @Test fun sameWeaknessTheUserChoseIsAccepted() = assertFalse(SecurityCheck.isWeaker(noCheck, noCheck))

    @Test fun uncheckedCandidateIsRejectedForACheckedServer() = assertTrue(SecurityCheck.isWeaker(null, clean))

    @Test fun uncheckedCandidateIsAcceptedForAnUncheckedServer() = assertFalse(SecurityCheck.isWeaker(null, null))
}
