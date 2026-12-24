package app.nexusvpn.core.config

/** Small base64 decoder that accepts both the standard and URL-safe alphabets and ignores padding. */
object Base64Lite {
    fun decode(input: String): ByteArray? {
        val s = input.trim().trimEnd('=')
        var buffer = 0
        var bits = 0
        val out = java.io.ByteArrayOutputStream()
        for (ch in s) {
            val v = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '+', '-' -> 62
                '/', '_' -> 63
                '\n', '\r', ' ' -> continue
                else -> return null
            }
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        return out.toByteArray()
    }

    fun decodeToString(input: String): String? = decode(input)?.toString(Charsets.UTF_8)
}
