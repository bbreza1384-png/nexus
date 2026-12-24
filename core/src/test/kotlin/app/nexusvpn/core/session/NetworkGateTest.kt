package app.nexusvpn.core.session

import app.nexusvpn.core.ConnectionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NetworkGateTest {
    private fun net(internet: Boolean = true, vpn: Boolean = false, captive: Boolean = false) =
        NetworkGate.Snapshot(internet, vpn, captive)

    @Test fun ourOwnVpnIsNotANetwork() = assertEquals(NetworkStatus.NONE, NetworkGate.status(listOf(net(vpn = true))))

    @Test fun captiveOnly() = assertEquals(NetworkStatus.CAPTIVE_PORTAL, NetworkGate.status(listOf(net(captive = true))))

    @Test fun oneUsableNetworkIsEnough() =
        assertEquals(NetworkStatus.AVAILABLE, NetworkGate.status(listOf(net(captive = true), net())))

    @Test fun storedStateNamesFromOlderVersionsStillLoad() {
        assertEquals(ConnectionState.DISCONNECTED, ConnectionState.fromStored("STOPPED"))
        assertEquals(ConnectionState.PREPARING, ConnectionState.fromStored("STARTING"))
        assertEquals(ConnectionState.ERROR, ConnectionState.fromStored("FAILED"))
        assertEquals(ConnectionState.FAILING_OVER, ConnectionState.fromStored("FAILING_OVER"))
        assertNull(ConnectionState.fromStored("nonsense"))
    }
}
