package app.nexusvpn.core.config

/** Reads one document of one [InputFormat]. */
fun interface DocumentParser {
    fun read(text: String): List<ImportItem>
}

/** The single entry point of every import. A new document format is one detector case and one entry in [parsers]. */
object ImportReader {
    private val parsers: Map<InputFormat, DocumentParser> = mapOf(
        InputFormat.SHARE_LINKS to DocumentParser { LinkImport.parseMany(it) },
        InputFormat.SING_BOX_JSON to DocumentParser { listOf(fullConfig(it)) },
        InputFormat.WIREGUARD_CONF to DocumentParser { listOf(wireGuard(it)) },
        InputFormat.CLASH_YAML to ClashParser,
        InputFormat.XRAY_JSON to XrayParser,
        InputFormat.SURGE to SurgeParser,
        InputFormat.QUANTUMULT_X to QuantumultParser,
    )

    fun read(input: String): List<ImportItem> {
        val detected = try {
            FormatDetector.detect(input)
        } catch (e: StackOverflowError) {
            return listOf(ImportItem.Failed("Import", "This document is nested too deeply"))
        }
        val parser = parsers[detected.format]
            ?: return listOf(ImportItem.Failed("Import", FormatDetector.problem(detected.format) ?: "This format is not supported"))
        return try {
            parser.read(detected.text).map(::checked)
        } catch (e: RuntimeException) {
            listOf(ImportItem.Failed("Import", "This file could not be read. It may be damaged or incomplete"))
        }
    }

    /** A server without an address or a usable port could be saved but never connected. */
    private fun checked(item: ImportItem): ImportItem {
        if (item !is ImportItem.Ok) return item
        val link = item.link
        return when {
            link.server.isBlank() -> ImportItem.Failed(link.protocol, "The server address is missing")
            link.port !in 1..65535 -> ImportItem.Failed(link.protocol, "The server port is not valid")
            else -> item
        }
    }

    private fun wireGuard(text: String): ImportItem = try {
        val profile = WireGuard.fromConf(text)
        ImportItem.Ok(profile, Fingerprint.of(profile))
    } catch (e: IllegalArgumentException) {
        ImportItem.Failed("WireGuard", e.message ?: "Invalid configuration")
    }

    private fun fullConfig(json: String): ImportItem {
        val root = JsonReader.parse(json) as Map<*, *>
        fun empty(key: String) = (root[key] as? List<*>).isNullOrEmpty()
        if (empty("outbounds") && empty("endpoints")) {
            return ImportItem.Failed("sing-box JSON", "This configuration is incomplete: it has no outbounds")
        }
        // The same check runs before connecting; saying it now avoids a surprise later.
        val warnings = listOfNotNull(ConfigValidator.problem(json))
        return ImportItem.FullConfig(json, Fingerprint.sha256(json), warnings)
    }
}
