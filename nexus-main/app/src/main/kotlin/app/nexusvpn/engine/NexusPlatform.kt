package app.nexusvpn.engine

import app.nexusvpn.core.diagnostics.SocketProtection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.system.OsConstants
import app.nexusvpn.core.Logger
import app.nexusvpn.core.engine.IpRange
import app.nexusvpn.core.engine.TunSpec
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import io.nekohasekai.libbox.NetworkInterface as LbInterface

/** Android side of libbox: tunnel creation, socket protection and network information. */
class NexusPlatform(
    private val service: VpnService,
    logger: Logger,
    /** Bound to one engine session by the caller; see TunnelSlot. */
    private val onOpenTun: (TunSpec) -> Int,
    onNetworkChange: () -> Unit = {},
) : PlatformInterface {

    private val cm: ConnectivityManager = service.getSystemService(ConnectivityManager::class.java)
    private val monitor = DefaultNetworkMonitor(service, service, logger, onNetworkChange)

    fun stopMonitor() = monitor.stop()

    fun applyUnderlyingNetwork() = monitor.applyUnderlying()

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!SocketProtection.record(service.protect(fd))) throw IllegalStateException("VpnService.protect failed for fd $fd")
    }

    override fun cancelNotification(identifier: String?, id: Int) {}

    override fun checkPlatformShell() {
        throw UnsupportedOperationException("platform shell is not supported")
    }

    override fun clearDNSCache() {}

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) {
        monitor.stop()
    }

    override fun closeNeighborMonitor(listener: NeighborUpdateListener?) {}

    override fun createBridge(options: BridgeOptions?): BridgeSession =
        throw UnsupportedOperationException("platform bridge is not supported")

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String?,
        sourcePort: Int,
        destinationAddress: String?,
        destinationPort: Int,
    ): ConnectionOwner = throw UnsupportedOperationException("connection owner lookup is not supported yet")

    @Suppress("DEPRECATION")
    override fun getInterfaces(): NetworkInterfaceIterator {
        val result = ArrayList<LbInterface>()
        for (n in cm.allNetworks) {
            val lp = cm.getLinkProperties(n) ?: continue
            val caps = cm.getNetworkCapabilities(n) ?: continue
            val name = lp.interfaceName ?: continue
            val javaIf = runCatching { java.net.NetworkInterface.getByName(name) }.getOrNull() ?: continue
            val iface = LbInterface()
            iface.setName(name)
            iface.setIndex(javaIf.index)
            iface.setMTU(runCatching { javaIf.mtu }.getOrDefault(1500))
            iface.setDNSServer(StringArray(lp.dnsServers.mapNotNull { it.hostAddress?.substringBefore('%') }))
            iface.setAddresses(
                StringArray(
                    javaIf.interfaceAddresses.mapNotNull { ia ->
                        ia.address?.hostAddress?.substringBefore('%')?.let { "$it/${ia.networkPrefixLength}" }
                    }
                )
            )
            iface.setGateway(StringArray(emptyList()))
            iface.setType(
                when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                    else -> Libbox.InterfaceTypeOther
                }
            )
            var flags = 0
            if (runCatching { javaIf.isUp }.getOrDefault(false)) flags = flags or OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            if (runCatching { javaIf.isLoopback }.getOrDefault(false)) flags = flags or OsConstants.IFF_LOOPBACK
            if (runCatching { javaIf.isPointToPoint }.getOrDefault(false)) flags = flags or OsConstants.IFF_POINTOPOINT
            if (runCatching { javaIf.supportsMulticast() }.getOrDefault(false)) flags = flags or OsConstants.IFF_MULTICAST
            iface.setFlags(flags)
            iface.setMetered(!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            result.add(iface)
        }
        return InterfaceArray(result)
    }

    override fun includeAllNetworks(): Boolean = false

    override fun localDNSTransport(): LocalDNSTransport? = null

    override fun lookupSFTPServer(): String = throw UnsupportedOperationException("not supported")

    override fun lookupUser(name: String?): PlatformUser = throw UnsupportedOperationException("not supported")

    override fun openShellSession(
        user: PlatformUser?,
        command: String?,
        args: StringIterator?,
        workingDir: String?,
        rows: Int,
        cols: Int,
    ): ShellSession = throw UnsupportedOperationException("not supported")

    override fun openTun(options: TunOptions): Int = onOpenTun(options.toSpec())

    override fun readSystemSSHHostKey(): String = throw UnsupportedOperationException("not supported")

    override fun readWIFIState(): WIFIState? = null

    override fun registerMyInterface(name: String?) {}

    override fun sendNotification(notification: Notification?) {}

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        monitor.start(listener)
    }

    override fun startNeighborMonitor(listener: NeighborUpdateListener?) {}

    override fun tailscaleHostname(): String = ""

    override fun underNetworkExtension(): Boolean = false

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun usePlatformBridge(): Boolean = false

    override fun usePlatformShell(): Boolean = false
}

/** The only place libbox's tun description is read. */
private fun TunOptions.toSpec(): TunSpec = TunSpec(
    mtu = getMTU(),
    autoRoute = getAutoRoute(),
    addresses4 = buildList {
        val i = getInet4Address()
        while (i.hasNext()) i.next().let { add(IpRange(it.address(), it.prefix())) }
    },
    addresses6 = buildList {
        val i = getInet6Address()
        while (i.hasNext()) i.next().let { add(IpRange(it.address(), it.prefix())) }
    },
    dnsServers = buildList {
        val i = getDNSServerAddress()
        while (i.hasNext()) add(i.next())
    },
    routes4 = buildList {
        val i = getInet4RouteAddress()
        while (i.hasNext()) i.next().let { add(IpRange(it.address(), it.prefix())) }
    },
    routes6 = buildList {
        val i = getInet6RouteAddress()
        while (i.hasNext()) i.next().let { add(IpRange(it.address(), it.prefix())) }
    },
    excludedRoutes = buildList {
        val x4 = getInet4RouteExcludeAddress()
        while (x4.hasNext()) x4.next().let { add(IpRange(it.address(), it.prefix())) }
        val x6 = getInet6RouteExcludeAddress()
        while (x6.hasNext()) x6.next().let { add(IpRange(it.address(), it.prefix())) }
    },
    includedPackages = buildList {
        val i = getIncludePackage()
        while (i.hasNext()) add(i.next())
    },
    excludedPackages = buildList {
        val i = getExcludePackage()
        while (i.hasNext()) add(i.next())
    },
)

class StringArray(private val items: List<String>) : StringIterator {
    private var i = 0
    override fun hasNext(): Boolean = i < items.size
    override fun len(): Int = items.size
    override fun next(): String = items[i++]
}

class InterfaceArray(private val items: List<LbInterface>) : NetworkInterfaceIterator {
    private var i = 0
    override fun hasNext(): Boolean = i < items.size
    override fun next(): LbInterface = items[i++]
}
