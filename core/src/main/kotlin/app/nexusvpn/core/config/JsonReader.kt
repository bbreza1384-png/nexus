package app.nexusvpn.core.config

/** Minimal JSON parser. Objects become LinkedHashMap, arrays List, integers Long, decimals Double. */
object JsonReader {
    /** Real configurations stay far below this; deeper input would overflow the stack. */
    private const val MAX_DEPTH = 64

    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value()
        p.skipWs()
        if (p.pos != text.length) throw IllegalArgumentException("Unexpected data after JSON value")
        return v
    }

    private class Parser(private val s: String) {
        var pos = 0
        private var depth = 0

        fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun fail(): Nothing = throw IllegalArgumentException("Invalid JSON at position $pos")

        fun value(): Any? {
            skipWs()
            if (pos >= s.length) fail()
            val c = s[pos]
            if (c == '{' || c == '[') {
                if (++depth > MAX_DEPTH) fail()
                val nested: Any = if (c == '{') obj() else arr()
                depth--
                return nested
            }
            return when {
                c == '"' -> str()
                c == 't' -> lit("true", true)
                c == 'f' -> lit("false", false)
                c == 'n' -> lit("null", null)
                c == '-' || c.isDigit() -> num()
                else -> fail()
            }
        }

        private fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, pos)) fail()
            pos += word.length
            return v
        }

        private fun obj(): Map<String, Any?> {
            pos++
            val m = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return m
            }
            while (true) {
                skipWs()
                if (pos >= s.length || s[pos] != '"') fail()
                val k = str()
                skipWs()
                if (pos >= s.length || s[pos] != ':') fail()
                pos++
                m[k] = value()
                skipWs()
                if (pos >= s.length) fail()
                val c = s[pos]
                if (c == ',') {
                    pos++
                } else if (c == '}') {
                    pos++
                    return m
                } else {
                    fail()
                }
            }
        }

        private fun arr(): List<Any?> {
            pos++
            val l = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return l
            }
            while (true) {
                l.add(value())
                skipWs()
                if (pos >= s.length) fail()
                val c = s[pos]
                if (c == ',') {
                    pos++
                } else if (c == ']') {
                    pos++
                    return l
                } else {
                    fail()
                }
            }
        }

        private fun str(): String {
            pos++
            val sb = StringBuilder()
            while (true) {
                if (pos >= s.length) fail()
                val c = s[pos++]
                if (c == '"') return sb.toString()
                if (c != '\\') {
                    sb.append(c)
                    continue
                }
                if (pos >= s.length) fail()
                val e = s[pos++]
                when (e) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'r' -> sb.append('\r')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'u' -> {
                        if (pos + 4 > s.length) fail()
                        sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
                        pos += 4
                    }
                    else -> sb.append(e)
                }
            }
        }

        private fun num(): Any {
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] in "+-.eE")) pos++
            val t = s.substring(start, pos)
            return t.toLongOrNull() ?: t.toDoubleOrNull() ?: fail()
        }
    }
}
