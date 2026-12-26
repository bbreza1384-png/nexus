package app.nexusvpn.core.config

/** WireGuard, from a wireguard:// link or a wg-quick .conf file. sing-box runs it as an endpoint. */
object WireGuard {
    private val ALL_TRAFFIC = listOf("0.0.0.0/0", "::/0")

    internal class Peer(
        val host: String,
        val port: Int,
        val publicKey: String,
        val preSharedKey: String?,
        val allowedIps: List<String>,
        val keepalive: Int?,
        val reserved: List<Int>?,
    )

    internal fun profile(
        name: String?,
        privateKey: String,
        addresses: List<String>,
        mtu: Int?,
        peers: List<Peer>,
        warnings: MutableList<String>,
    ): NexusProfile {
        require(addresses.isNotEmpty()) { "The WireGuard configuration has no local address" }
        require(peers.isNotEmpty()) { "The WireGuard configuration has no peer" }
        val out = linkedMapOf<String, Any?>(
            "type" to "wireguard",
            "tag" to "proxy",
            "address" to addresses.map { prefix(it) },
            "private_key" to key(privateKey, "private key"),
        )
        if (mtu != null) {
            require(mtu in 576..65535) { "The WireGuard MTU is invalid" }
            out["mtu"] = mtu
        }
        out["peers"] = peers.map { p ->
            val peer = linkedMapOf<String, Any?>(
                "address" to p.host,
                "port" to p.port,
                "public_key" to key(p.publicKey, "public key"),
            )
            p.preSharedKey?.let { peer["pre_shared_key"] = key(it, "preshared key") }
            peer["allowed_ips"] = p.allowedIps.map { prefix(it) }
            p.keepalive?.takeIf { it != 0 }?.let {
                require(it in 1..65535) { "The WireGuard keepalive is invalid" }
                peer["persistent_keepalive_interval"] = it
            }
            p.reserved?.let { peer["reserved"] = it }
            peer
        }
        if (peers.flatMap { it.allowedIps }.none { it.trim() == "0.0.0.0/0" }) {
            warnings += "WireGuard AllowedIPs does not include 0.0.0.0/0, so some traffic may not get through"
        }
        return NexusProfile("wireguard", peers.first().host, peers.first().port, name, out, warnings, isEndpoint = true)
    }

    private fun key(value: String, label: String): String {
        val k = value.trim()
        require(Base64Lite.decode(k)?.size == 32) { "The WireGuard $label is invalid" }
        return k
    }

    private fun prefix(value: String): String {
        val v = value.trim()
        val ip = v.substringBefore('/')
        require(AppSettings.isValidDns(ip)) { "The WireGuard address \"$v\" is invalid" }
        val max = if (':' in ip) 128 else 32
        val bits = if ('/' in v) v.substringAfter('/').toIntOrNull() else max
        require(bits != null && bits in 0..max) { "The WireGuard address \"$v\" is invalid" }
        return "$ip/$bits"
    }

    private fun list(value: String?): List<String> = value.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** Three bytes written as "1,2,3" or as base64. */
    private fun reserved(value: String?): List<Int>? {
        if (value.isNullOrBlank()) return null
        val bytes = if (',' in value) {
            list(value).map { it.toIntOrNull() ?: -1 }
        } else {
            Base64Lite.decode(value)?.map { it.toInt() and 0xFF }.orEmpty()
        }
        require(bytes.size == 3 && bytes.all { it in 0..255 }) { "The WireGuard reserved value must be 3 bytes" }
        return bytes
    }

    private fun number(value: String?, label: String): Int? =
        if (value.isNullOrEmpty()) null else requireNotNull(value.toIntOrNull()) { "The WireGuard $label is invalid" }

    internal fun fromLink(link: String): NexusProfile {
        val u = LinkUrlParser.parse(link) ?: throw IllegalArgumentException("The WireGuard link is malformed")
        val q = u.query.mapKeys { it.key.lowercase().replace("_", "").replace("-", "") }
        val warnings = mutableListOf<String>()
        val peer = Peer(
            host = u.host,
            port = checkedPort(u.port, "WireGuard"),
            publicKey = q.first("publickey") ?: throw IllegalArgumentException("The WireGuard link has no public key"),
            preSharedKey = q.first("presharedkey", "psk"),
            // A share link that lists nothing means a full tunnel.
            allowedIps = list(q.first("allowedips")).ifEmpty { ALL_TRAFFIC },
            keepalive = number(q.first("keepalive", "persistentkeepalive"), "keepalive"),
            reserved = reserved(q.first("reserved")),
        )
        warnIgnored(
            q,
            setOf("publickey", "presharedkey", "psk", "allowedips", "keepalive", "persistentkeepalive", "reserved", "address", "ip", "mtu"),
            warnings,
        )
        return profile(
            u.fragment,
            LinkUrlParser.percentDecode(u.userInfo ?: ""),
            list(q.first("address", "ip")),
            number(q.first("mtu"), "MTU"),
            listOf(peer),
            warnings,
        )
    }

    private val AMNEZIA = setOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5")

    fun fromConf(text: String): NexusProfile {
        // Repeated keys, such as two Address lines, add up.
        val interfaceValues = linkedMapOf<String, String>()
        val peerValues = mutableListOf<LinkedHashMap<String, String>>()
        var section: MutableMap<String, String>? = null
        var interfaces = 0
        for (raw in text.lines()) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith(";")) continue
            if (line.startsWith("[")) {
                section = when (line.lowercase()) {
                    "[interface]" -> interfaceValues.also { interfaces++ }
                    "[peer]" -> LinkedHashMap<String, String>().also { peerValues.add(it) }
                    else -> throw IllegalArgumentException("Unknown WireGuard section $line")
                }
                continue
            }
            val eq = line.indexOf('=')
            require(eq > 0 && section != null) { "The WireGuard configuration has an invalid line" }
            val name = line.substring(0, eq).trim().lowercase()
            val value = line.substring(eq + 1).trim()
            val old = section[name]
            section[name] = if (old == null) value else "$old,$value"
        }
        require(interfaces == 1) { "Import one WireGuard configuration at a time" }
        require(interfaceValues.keys.none { it in AMNEZIA }) { "AmneziaWG is not supported by sing-box" }
        val warnings = mutableListOf<String>()
        val peers = peerValues.map { p ->
            val endpoint = p["endpoint"] ?: throw IllegalArgumentException("A WireGuard peer has no Endpoint")
            val hostPort = LinkUrlParser.splitHostPort(endpoint)
                ?: throw IllegalArgumentException("A WireGuard Endpoint is invalid")
            Peer(
                host = hostPort.first,
                port = checkedPort(hostPort.second, "WireGuard"),
                publicKey = p["publickey"] ?: throw IllegalArgumentException("A WireGuard peer has no PublicKey"),
                preSharedKey = p["presharedkey"],
                allowedIps = list(p["allowedips"]).also { require(it.isNotEmpty()) { "A WireGuard peer has no AllowedIPs" } },
                keepalive = number(p["persistentkeepalive"]?.takeIf { it != "off" }, "keepalive"),
                reserved = reserved(p["reserved"]),
            )
        }
        val used = setOf("privatekey", "address", "mtu")
        val usedByPeer = setOf("endpoint", "publickey", "presharedkey", "allowedips", "persistentkeepalive", "reserved")
        val ignored = interfaceValues.keys.filter { it !in used } + peerValues.flatMap { it.keys }.filter { it !in usedByPeer }
        if (ignored.isNotEmpty()) warnings += "Ignored WireGuard settings: " + ignored.distinct().joinToString(", ")
        return profile(
            null,
            interfaceValues["privatekey"] ?: throw IllegalArgumentException("The WireGuard configuration has no PrivateKey"),
            list(interfaceValues["address"]),
            number(interfaceValues["mtu"], "MTU"),
            peers,
            warnings,
        )
    }
}

object WireGuardParser : LinkParser {
    override val schemes = listOf("wireguard", "wg")

    override fun parse(link: String): NexusProfile = WireGuard.fromLink(link)
}
