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
            parser.read(detected.text)
        } catch (e: RuntimeException) {
            listOf(ImportItem.Failed("Import", "This file could not be read. It may be damaged or incomplete"))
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
        val hasTun = (root["inbounds"] as? List<*>).orEmpty().any { (it as? Map<*, *>)?.get("type") == "tun" }
        val warnings = if (hasTun) {
            emptyList()
        } else {
            listOf("This configuration has no tun inbound, so device traffic will not go through the VPN")
        }
        return ImportItem.FullConfig(json, Fingerprint.sha256(json), warnings)
    }
}
