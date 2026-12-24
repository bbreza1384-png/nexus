package app.nexusvpn.core.health

import kotlin.test.Test
import kotlin.test.assertEquals

class ServerVerdictTest {
    @Test fun dnsComesFirst() = assertEquals(ServerVerdict.DNS_FAILED, ServerVerdicts.of(false, false, null, null, false))

    @Test fun plainServerWithTlsLink() =
        assertEquals(ServerVerdict.TLS_NOT_SPOKEN, ServerVerdicts.of(true, true, false, null, true))

    @Test fun wrongPath() = assertEquals(ServerVerdict.WEBSOCKET_REFUSED, ServerVerdicts.of(true, true, true, false, false))

    @Test fun allGood() = assertEquals(ServerVerdict.REACHABLE, ServerVerdicts.of(true, true, null, null, false))
}
