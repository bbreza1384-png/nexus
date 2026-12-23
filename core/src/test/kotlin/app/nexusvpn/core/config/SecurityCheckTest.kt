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

    @Test fun socksIsUnencrypted() = assertEquals(setOf(Issue.UNENCRYPTED), issuesOf("socks://example.com:1080"))
}
