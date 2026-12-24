package app.nexusvpn.core

import kotlin.test.Test
import kotlin.test.assertEquals

class HostMaskTest {
    @Test fun masksNamesAndBothAddressKinds() {
        assertEquals("dial [host] failed", Redactor.maskHosts("dial example.com:443 failed"))
        assertEquals("dial [host] failed", Redactor.maskHosts("dial 203.0.113.7:443 failed"))
        assertEquals("dial [host] failed", Redactor.maskHosts("dial 2001:db8::1 failed"))
        assertEquals("dial [host] failed", Redactor.maskHosts("dial [2001:db8::1]:443 failed"))
    }
}
