package app.nexusvpn.core.config

/**
 * The part of YAML that Clash configurations use: block and flow collections, quotes, comments,
 * anchors, aliases and merge keys. Every scalar is returned as a String (null for ~ and null).
 */
internal object MiniYaml {
    private class Line(var indent: Int, var text: String)

    fun parse(source: String): Any? {
        val lines = source.replace("\t", "  ").lines().mapNotNull { raw ->
            val text = stripComment(raw).trimEnd()
            val body = text.trimStart()
            if (body.isEmpty() || body == "---" || body == "...") null else Line(text.length - body.length, body)
        }
        if (lines.isEmpty()) return null
        return Reader(lines).node(0)
    }

    private fun stripComment(line: String): String {
        var quote: Char? = null
        for ((i, c) in line.withIndex()) {
            val before = if (i == 0) ' ' else line[i - 1]
            when {
                quote != null -> if (c == quote) quote = null
                (c == '"' || c == '\'') && (before == ' ' || before in "{[,:") -> quote = c
                c == '#' && before == ' ' -> return line.substring(0, i)
            }
        }
        return line
    }

    private class Reader(private val lines: List<Line>) {
        private var at = 0
        private var depth = 0
        private val anchors = HashMap<String, Any?>()

        private fun isItem(t: String) = t == "-" || t.startsWith("- ")

        fun node(minIndent: Int): Any? {
            val line = lines.getOrNull(at) ?: return null
            if (line.indent < minIndent) return null
            require(++depth < 40) { "The YAML is nested too deeply" }
            val result = when {
                isItem(line.text) -> sequence(line.indent)
                line.text.startsWith("&") -> {
                    at++
                    value(line.text, line.indent)
                }
                keyEnd(line.text) >= 0 -> mapping(line.indent)
                else -> {
                    at++
                    value(line.text, line.indent)
                }
            }
            depth--
            return result
        }

        private fun sequence(indent: Int): List<Any?> {
            val result = mutableListOf<Any?>()
            while (at < lines.size && lines[at].indent == indent && isItem(lines[at].text)) {
                val line = lines[at]
                val rest = line.text.drop(1).trimStart()
                if (rest.isEmpty()) {
                    at++
                    result.add(node(indent + 1))
                } else {
                    // "- key: value" starts a mapping whose keys are aligned after the dash.
                    line.indent = indent + (line.text.length - rest.length)
                    line.text = rest
                    result.add(node(line.indent))
                }
            }
            return result
        }

        private fun mapping(indent: Int): Map<String, Any?> {
            val result = LinkedHashMap<String, Any?>()
            val merged = LinkedHashMap<String, Any?>()
            while (at < lines.size && lines[at].indent == indent && !isItem(lines[at].text)) {
                val text = lines[at].text
                val end = keyEnd(text)
                if (end < 0) break
                at++
                val key = unquote(text.substring(0, end).trim())
                var rest = text.substring(end + 1).trim()
                var anchor: String? = null
                if (rest.startsWith("&")) {
                    anchor = rest.substring(1).substringBefore(' ')
                    rest = rest.substringAfter(' ', "").trim()
                }
                val v = if (rest.isEmpty()) {
                    val next = lines.getOrNull(at)
                    // A list may sit at the same indentation as its key.
                    if (next != null && next.indent == indent && isItem(next.text)) node(indent) else node(indent + 1)
                } else {
                    value(rest, indent)
                }
                if (anchor != null) anchors[anchor] = v
                if (key == "<<") {
                    val sources = if (v is List<*>) v else listOf(v)
                    sources.forEach { s -> (s as? Map<*, *>)?.forEach { (k, x) -> merged.putIfAbsent(k.toString(), x) } }
                } else {
                    result[key] = v
                }
            }
            merged.forEach { (k, v) -> if (k !in result) result[k] = v }
            return result
        }

        private fun value(first: String, indent: Int): Any? {
            var text = first
            if (text.startsWith("!!")) text = text.substringAfter(' ', "")
            if (text.startsWith("&")) {
                val name = text.substring(1).substringBefore(' ')
                val rest = text.substringAfter(' ', "").trim()
                val v = if (rest.isEmpty()) node(indent) else value(rest, indent)
                anchors[name] = v
                return v
            }
            if (text.startsWith("*")) return anchors[text.substring(1).trim()]
            if (text.startsWith("|") || text.startsWith(">")) {
                val block = mutableListOf<String>()
                while (at < lines.size && lines[at].indent > indent) block.add(lines[at++].text)
                return block.joinToString("\n")
            }
            if (text.startsWith("{") || text.startsWith("[")) {
                while (!balanced(text) && at < lines.size) text += " " + lines[at++].text
                return Flow(text, anchors).read()
            }
            return scalar(text)
        }

        private fun keyEnd(t: String): Int {
            if (t.startsWith("{") || t.startsWith("[")) return -1
            var quote: Char? = null
            for ((i, c) in t.withIndex()) {
                when {
                    quote != null -> if (c == quote) quote = null
                    i == 0 && (c == '"' || c == '\'') -> quote = c
                    c == ':' && (i + 1 == t.length || t[i + 1] == ' ') -> return i
                }
            }
            return -1
        }

        private fun balanced(t: String): Boolean {
            var open = 0
            var quote: Char? = null
            for (c in t) {
                when {
                    quote != null -> if (c == quote) quote = null
                    c == '"' || c == '\'' -> quote = c
                    c == '{' || c == '[' -> open++
                    c == '}' || c == ']' -> open--
                }
            }
            return open <= 0
        }
    }

    private class Flow(private val s: String, private val anchors: Map<String, Any?>) {
        private var i = 0
        private var depth = 0

        private fun skip() {
            while (i < s.length && s[i] == ' ') i++
        }

        fun read(): Any? {
            skip()
            if (i >= s.length) return null
            require(++depth < 40) { "The YAML is nested too deeply" }
            val result = when (s[i]) {
                '{' -> map()
                '[' -> list()
                '"', '\'' -> unquote(quoted())
                else -> {
                    val start = i
                    while (i < s.length && s[i] !in ",}]" && !(s[i] == ':' && (i + 1 >= s.length || s[i + 1] == ' '))) i++
                    val t = s.substring(start, i).trim()
                    if (t.startsWith("*")) anchors[t.substring(1)] else scalar(t)
                }
            }
            depth--
            return result
        }

        private fun quoted(): String {
            val quote = s[i]
            val start = i++
            while (i < s.length && s[i] != quote) i += if (quote == '"' && s[i] == '\\') 2 else 1
            i = minOf(i + 1, s.length)
            return s.substring(start, i)
        }

        private fun map(): Map<String, Any?> {
            val result = LinkedHashMap<String, Any?>()
            i++
            while (true) {
                skip()
                require(i < s.length) { "The YAML has an unclosed {" }
                if (s[i] == '}') break
                val before = i
                val key = read()?.toString().orEmpty()
                skip()
                var v: Any? = null
                if (i < s.length && s[i] == ':') {
                    i++
                    v = read()
                }
                if (key == "<<") (v as? Map<*, *>)?.forEach { (k, x) -> result.putIfAbsent(k.toString(), x) } else result[key] = v
                skip()
                if (i < s.length && s[i] == ',') i++
                require(i > before) { "The YAML is not valid" }
            }
            i++
            return result
        }

        private fun list(): List<Any?> {
            val result = mutableListOf<Any?>()
            i++
            while (true) {
                skip()
                require(i < s.length) { "The YAML has an unclosed [" }
                if (s[i] == ']') break
                val before = i
                result.add(read())
                skip()
                if (i < s.length && s[i] == ',') i++
                require(i > before) { "The YAML is not valid" }
            }
            i++
            return result
        }
    }

    private fun scalar(t: String): Any? = when {
        t.startsWith("\"") || t.startsWith("'") -> unquote(t)
        t == "~" || t == "null" || t.isEmpty() -> null
        else -> t
    }

    private fun unquote(t: String): String {
        if (t.length >= 2 && t.first() == '\'' && t.last() == '\'') return t.substring(1, t.length - 1).replace("''", "'")
        if (t.length >= 2 && t.first() == '"' && t.last() == '"') {
            return try {
                // YAML writes emoji as \U0001F1E9, which JSON does not know.
                JsonReader.parse(Regex("""(?<!\\)\\U([0-9a-fA-F]{8})""").replace(t) {
                    String(Character.toChars(it.groupValues[1].toInt(16)))
                }) as String
            } catch (e: IllegalArgumentException) {
                t.substring(1, t.length - 1)
            }
        }
        return t
    }
}
