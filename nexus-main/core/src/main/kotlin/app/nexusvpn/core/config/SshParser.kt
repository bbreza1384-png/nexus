package app.nexusvpn.core.config

/**
 * ssh://user:password@host:port?private_key=..&private_key_passphrase=..&host_key=..#name
 *
 * There is no official SSH share link format. Values are percent-encoded; a private key may also be base64.
 */
object SshParser : LinkParser {
    override val schemes = listOf("ssh")

    private val KEY = arrayOf("private_key", "privateKey", "pk")
    private val PASSPHRASE = arrayOf("private_key_passphrase", "passphrase")
    private val HOST_KEY = arrayOf("host_key", "hostKey")
    private val ALGORITHMS = arrayOf("host_key_algorithms", "hostKeyAlgorithms")
    private val VERSION = arrayOf("client_version", "clientVersion")
    private val PARAMS = (KEY + PASSPHRASE + HOST_KEY + ALGORITHMS + VERSION).toSet()

    override fun parse(link: String): NexusProfile {
        val u = LinkUrlParser.parse(link) ?: throw IllegalArgumentException("The SSH link is malformed")
        val userInfo = u.userInfo.orEmpty()
        val user = LinkUrlParser.percentDecode(userInfo.substringBefore(':'))
        require(user.isNotEmpty()) { "The SSH link has no user name" }
        val password = LinkUrlParser.percentDecode(userInfo.substringAfter(':', ""))
        val q = u.query
        val key = q.first(*KEY)?.let { privateKey(it) }
        require(password.isNotEmpty() || key != null) { "The SSH link has no password or private key" }
        val port = checkedPort(u.port ?: 22, "SSH")

        val warnings = mutableListOf("SSH carries TCP only, so UDP traffic will not work")
        val out = linkedMapOf<String, Any?>(
            "type" to "ssh",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
            "user" to user,
        )
        if (password.isNotEmpty()) out["password"] = password
        if (key != null) out["private_key"] = key
        q.first(*PASSPHRASE)?.let { out["private_key_passphrase"] = it }
        val hostKeys = list(q.first(*HOST_KEY))
        if (hostKeys.isEmpty()) {
            warnings += "This SSH link has no host key, so the server's identity is not checked"
        } else {
            out["host_key"] = hostKeys
        }
        list(q.first(*ALGORITHMS)).takeIf { it.isNotEmpty() }?.let { out["host_key_algorithms"] = it }
        q.first(*VERSION)?.let { out["client_version"] = it }
        warnIgnored(q, PARAMS, warnings)
        return NexusProfile("ssh", u.host, port, u.fragment, out, warnings)
    }

    private fun list(value: String?): List<String> =
        value.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun privateKey(value: String): String {
        if ("PRIVATE KEY" in value) return value
        val decoded = Base64Lite.decodeToString(value)
        require(decoded != null && "PRIVATE KEY" in decoded) { "The SSH private key is not a PEM key" }
        return decoded
    }
}
