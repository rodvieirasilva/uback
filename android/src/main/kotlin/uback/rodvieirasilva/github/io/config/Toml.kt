package uback.rodvieirasilva.github.io.config

/**
 * Minimal TOML reader for UBack's config files: comments, bare/quoted/dotted
 * keys, strings, integers, floats, booleans, arrays (possibly multi-line),
 * inline tables, `[table]` and `[[array.of.tables]]`.
 *
 * Not supported (and not used by UBack): dates, multi-line strings, hex/octal
 * numbers. A parse error reports the 1-based line.
 */
object Toml {

    fun parse(input: String): Map<String, Any?> {
        val root = LinkedHashMap<String, Any?>()
        var current: MutableMap<String, Any?> = root
        var lineNumber = 0
        val lines = input.split('\n')
        var index = 0
        while (index < lines.size) {
            lineNumber = index + 1
            var line = stripComment(lines[index]).trim()
            index++
            if (line.isEmpty()) continue

            if (line.startsWith("[[")) {
                require(line.endsWith("]]")) { "line $lineNumber: unterminated [[table]]" }
                val path = keyPath(line.substring(2, line.length - 2), lineNumber)
                current = arrayTable(root, path, lineNumber)
                continue
            }
            if (line.startsWith("[")) {
                require(line.endsWith("]")) { "line $lineNumber: unterminated [table]" }
                val path = keyPath(line.substring(1, line.length - 1), lineNumber)
                current = table(root, path, lineNumber)
                continue
            }

            // Multi-line arrays / inline tables: keep reading until balanced.
            while (!isBalanced(line)) {
                if (index >= lines.size) error("line $lineNumber: unterminated value")
                line += "\n" + stripComment(lines[index])
                index++
            }
            val equals = equalsIndex(line)
            if (equals < 0) error("line $lineNumber: expected key = value")
            val keyPathParts = keyPath(line.substring(0, equals), lineNumber)
            val value = ValueParser(line.substring(equals + 1).trim(), lineNumber).parse()
            put(current, keyPathParts, value, lineNumber)
        }
        return root
    }

    // ------------------------------------------------------------- structure

    private fun table(
        root: MutableMap<String, Any?>,
        path: List<String>,
        line: Int,
    ): MutableMap<String, Any?> {
        var node = root
        for (segment in path) {
            val existing = node[segment]
            node = when (existing) {
                is MutableMap<*, *> -> @Suppress("UNCHECKED_CAST") (existing as MutableMap<String, Any?>)
                is List<*> -> {
                    val last = existing.lastOrNull()
                    last as? MutableMap<String, Any?>
                        ?: error("line $line: '$segment' is not a table")
                }
                null -> LinkedHashMap<String, Any?>().also { node[segment] = it }
                else -> error("line $line: '$segment' is already a value")
            }
        }
        return node
    }

    private fun arrayTable(
        root: MutableMap<String, Any?>,
        path: List<String>,
        line: Int,
    ): MutableMap<String, Any?> {
        val parent = table(root, path.dropLast(1), line)
        val key = path.last()
        val list: MutableList<Any?> = when (val existing = parent[key]) {
            null -> mutableListOf<Any?>().also { parent[key] = it }
            is MutableList<*> -> @Suppress("UNCHECKED_CAST") (existing as MutableList<Any?>)
            else -> error("line $line: '$key' is already a table")
        }
        val created = LinkedHashMap<String, Any?>()
        list.add(created)
        return created
    }

    private fun put(
        table: MutableMap<String, Any?>,
        path: List<String>,
        value: Any?,
        line: Int,
    ) {
        val parent = table(table, path.dropLast(1), line)
        parent[path.last()] = value
    }

    private fun keyPath(raw: String, line: Int): List<String> =
        ValueParser(raw, line).parseKeyPath()

    private fun equalsIndex(line: String): Int {
        var inString = false
        var quote = ' '
        for (i in line.indices) {
            val ch = line[i]
            if (inString) {
                if (ch == quote && (i == 0 || line[i - 1] != '\\')) inString = false
            } else if (ch == '"' || ch == '\'') {
                inString = true
                quote = ch
            } else if (ch == '=') {
                return i
            }
        }
        return -1
    }

    private fun isBalanced(line: String): Boolean {
        var depth = 0
        var inString = false
        var quote = ' '
        for (i in line.indices) {
            val ch = line[i]
            if (inString) {
                if (ch == quote && (i == 0 || line[i - 1] != '\\')) inString = false
                continue
            }
            when (ch) {
                '"', '\'' -> {
                    inString = true
                    quote = ch
                }
                '[', '{' -> depth++
                ']', '}' -> depth--
            }
        }
        return depth <= 0 && !inString
    }

    private fun stripComment(line: String): String {
        var inString = false
        var quote = ' '
        for (i in line.indices) {
            val ch = line[i]
            if (inString) {
                if (ch == quote && (i == 0 || line[i - 1] != '\\')) inString = false
            } else if (ch == '"' || ch == '\'') {
                inString = true
                quote = ch
            } else if (ch == '#') {
                return line.substring(0, i)
            }
        }
        return line
    }

    // ----------------------------------------------------------------- value

    private class ValueParser(private val text: String, private val line: Int) {
        private var pos = 0

        fun parse(): Any? {
            val value = parseValue()
            skipSpace()
            if (pos < text.length) error("line $line: unexpected '${text.substring(pos)}'")
            return value
        }

        fun parseKeyPath(): List<String> {
            val parts = mutableListOf<String>()
            while (true) {
                skipSpace()
                if (pos >= text.length) break
                parts += parseKey()
                skipSpace()
                if (pos < text.length && text[pos] == '.') pos++ else break
            }
            return parts
        }

        private fun parseValue(): Any? {
            skipSpace()
            if (pos >= text.length) error("line $line: missing value")
            return when (val ch = text[pos]) {
                '"' -> parseDoubleQuoted()
                '\'' -> parseSingleQuoted()
                '[' -> parseArray()
                '{' -> parseInlineTable()
                else -> parseBare(ch)
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val items = mutableListOf<Any?>()
            while (true) {
                skipSpaceAndNewlines()
                if (peek() == ']') {
                    pos++
                    return items
                }
                items.add(parseValue())
                skipSpaceAndNewlines()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return items
                    }
                    else -> error("line $line: expected ',' or ']' in array")
                }
            }
        }

        private fun parseInlineTable(): Map<String, Any?> {
            expect('{')
            val table = LinkedHashMap<String, Any?>()
            while (true) {
                skipSpaceAndNewlines()
                if (peek() == '}') {
                    pos++
                    return table
                }
                val key = parseKey()
                skipSpace()
                expect('=')
                table[key] = parseValue()
                skipSpaceAndNewlines()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return table
                    }
                    else -> error("line $line: expected ',' or '}' in inline table")
                }
            }
        }

        private fun parseKey(): String {
            skipSpace()
            return when (peek()) {
                '"' -> parseDoubleQuoted()
                '\'' -> parseSingleQuoted()
                else -> {
                    val start = pos
                    while (pos < text.length && (text[pos].isLetterOrDigit() || text[pos] in "-_")) pos++
                    if (start == pos) error("line $line: expected a key")
                    text.substring(start, pos)
                }
            }
        }

        private fun parseBare(first: Char): Any? {
            val start = pos
            while (pos < text.length && text[pos] !in ",]}\n") pos++
            val raw = text.substring(start, pos).trim()
            return when {
                raw == "true" -> true
                raw == "false" -> false
                raw.toLongOrNull() != null -> raw.toLong()
                raw.toDoubleOrNull() != null -> raw.toDouble()
                raw.isEmpty() -> error("line $line: missing value")
                else -> error("line $line: unsupported value '$raw'")
            }
        }

        private fun parseDoubleQuoted(): String {
            expect('"')
            val out = StringBuilder()
            while (pos < text.length) {
                val ch = text[pos++]
                if (ch == '"') return out.toString()
                if (ch == '\\' && pos < text.length) {
                    when (val esc = text[pos++]) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        else -> out.append(esc)
                    }
                } else {
                    out.append(ch)
                }
            }
            error("line $line: unterminated string")
        }

        private fun parseSingleQuoted(): String {
            expect('\'')
            val start = pos
            while (pos < text.length && text[pos] != '\'') pos++
            if (pos >= text.length) error("line $line: unterminated string")
            return text.substring(start, pos).also { pos++ }
        }

        private fun skipSpace() {
            while (pos < text.length && (text[pos] == ' ' || text[pos] == '\t')) pos++
        }

        private fun skipSpaceAndNewlines() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        private fun peek(): Char = if (pos < text.length) text[pos] else '\u0000'

        private fun expect(ch: Char) {
            if (peek() != ch) error("line $line: expected '$ch'")
            pos++
        }
    }
}
