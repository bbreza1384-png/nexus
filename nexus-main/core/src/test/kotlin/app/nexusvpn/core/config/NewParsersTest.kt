package app.nexusvpn.core.config

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private fun parse(link: String): NexusProfile = assertNotNull(LinkParsers.find(link)).parse(link)

private fun b64(text: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())

class HttpSshSsrParserTest {
    @Test
    fun httpProxyWithCredentials() {
        val p = parse("http://user:p%40ss@203.0.113.5:8080#Home")
        assertEquals("http", p.protocol)
        assertEquals(8080, p.port)
        assertEquals("Home", p.name)
        assertEquals("p@ss", p.outbound["password"])
    }

    @Test
    fun webAddressIsNotAProxy() {
        assertTrue(!HttpProxyParser.looksLikeProxy("https://example.com/subscribe?token=1"))
        assertFailsWith<IllegalArgumentException> { parse("https://example.com/subscribe") }
    }

    @Test
    fun sshWithPasswordDefaultsToPort22AndWarnsWithoutHostKey() {
        val p = parse("ssh://root:secret@203.0.113.5#Box")
        assertEquals(22, p.port)
        assertEquals("root", p.outbound["user"])
        assertTrue(p.warnings.any { "host key" in it })
    }

    @Test
    fun sshWithoutSecretIsRefused() {
        assertFailsWith<IllegalArgumentException> { parse("ssh://root@203.0.113.5:22") }
    }

    @Test
    fun plainSsrBecomesShadowsocks() {
        val link = "ssr://" + b64("203.0.113.5:8388:origin:aes-256-gcm:plain:" + b64("pw") + "/?remarks=" + b64("Old"))
        val p = parse(link)
        assertEquals("shadowsocks", p.protocol)
        assertEquals("pw", p.outbound["password"])
        assertEquals("Old", p.name)
    }

    @Test
    fun realSsrIsRefused() {
        val link = "ssr://" + b64("203.0.113.5:8388:auth_aes128_md5:aes-256-cfb:tls1.2_ticket_auth:" + b64("pw"))
        assertFailsWith<IllegalArgumentException> { parse(link) }
    }

    @Test
    fun unsupportedSchemeExplainsWhy() {
        val error = assertFailsWith<IllegalArgumentException> { parse("brook://example") }
        assertTrue("Brook" in error.message.orEmpty())
    }
}

class DocumentImportTest {
    @Test
    fun clashProxyListIsImported() {
        val yaml = """
            proxies:
              - name: A
                type: trojan
                server: a.example.com
                port: 443
                password: pw
        """.trimIndent()
        val item = ImportReader.read(yaml).single()
        assertTrue(item is ImportItem.Ok, "expected Ok but got $item")
        assertEquals("trojan", item.link.protocol)
        assertEquals("a.example.com", item.link.server)
    }

    @Test
    fun singBoxConfigWithoutTunWarns() {
        val item = ImportReader.read("""{"outbounds":[{"type":"direct"}]}""").single()
        assertTrue(item is ImportItem.FullConfig, "expected FullConfig but got $item")
        assertTrue(item.warnings.isNotEmpty())
    }

    @Test
    fun brokenJsonFails() {
        assertTrue(ImportReader.read("{\"outbounds\":").single() is ImportItem.Failed)
    }
}
