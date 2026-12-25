package app.nexusvpn.core.config

import app.nexusvpn.core.config.SecurityCheck.Issue
import kotlin.test.Test
import kotlin.test.assertEquals

class SecurityCheckTest {
    private fun issuesOf(link: String) = SecurityCheck.issues((ProxyLinkParser.parse(link) as ParseResult.Ok).link.outbound)

    @Test fun tlsServerIsClean() = assertEquals(emptySet(), issuesOf("trojan://pw@example.com:443"))

    @Test fun insecureIsReported() =
        assertEquals(setOf(Issue.NO_CERTIFICATE_CHECK), issuesOf("trojan://pw@example.com:443?allowInsecure=1"))

    @Test fun plainTrojanIsReported() = assertEquals(setOf(Issue.UNENCRYPTED), issuesOf("trojan://pw@example.com:80?security=none"))

    @Test fun vlessEncryptionWithoutTlsIsNotReported() = assertEquals(
        emptySet<Issue>(),
        issuesOf("vless://11111111-1111-1111-1111-111111111111@example.com:80?security=none&encryption=mlkem768x25519plus.native.0rtt.AAAA"),
    )

    @Test fun socksIsUnencrypted() = assertEquals(setOf(Issue.UNENCRYPTED), issuesOf("socks://example.com:1080"))
}
