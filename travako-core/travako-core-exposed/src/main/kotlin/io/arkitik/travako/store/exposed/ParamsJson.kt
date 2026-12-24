package io.arkitik.travako.store.exposed

import io.arkitik.travako.InvalidJobSpec

/** Job params as one flat JSON object of strings (data-model.md `JobRecord.params`). */
internal object ParamsJson {
    /** The size of a MySQL `TEXT` column in bytes; the encoded text must fit, whatever the characters are. */
    const val MAX_BYTES = 65_535

    fun encode(params: Map<String, String>): String {
        val text = params.entries.joinToString(",", "{", "}") { "${quote(it.key)}:${quote(it.value)}" }
        val size = text.toByteArray(Charsets.UTF_8).size
        if (size > MAX_BYTES) throw InvalidJobSpec("params are $size bytes in UTF-8, more than the $MAX_BYTES allowed")
        return text
    }

    /** Throws [IllegalArgumentException] when [text] is not a flat JSON object of strings. */
    fun decode(text: String): Map<String, String> = JsonObjectReader(text).read()

    private fun quote(value: String): String = buildString {
        append('"')
        value.forEach { append(escaped(it)) }
        append('"')
    }

    private fun escaped(c: Char): String = when {
        c == '"' -> "\\\""
        c == '\\' -> "\\\\"
        c < ' ' -> "\\u%04x".format(c.code)
        else -> c.toString()
    }
}

/** Reads `{"k":"v",...}`; anything else is damaged text. */
private class JsonObjectReader(private val text: String) {
    private var pos = 0

    fun read(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        expect('{')
        if (!peekIs('}')) {
            do {
                val key = string()
                expect(':')
                result[key] = string()
            } while (consume(','))
        }
        expect('}')
        skipSpaces()
        require(pos == text.length) { "damaged params: text after the object" }
        return result
    }

    private fun skipSpaces() {
        while (pos < text.length && text[pos].isWhitespace()) pos++
    }

    private fun peekIs(c: Char): Boolean {
        skipSpaces()
        return pos < text.length && text[pos] == c
    }

    private fun consume(c: Char): Boolean = peekIs(c).also { if (it) pos++ }

    private fun expect(c: Char) = require(consume(c)) { "damaged params: expected '$c' at $pos" }

    private fun string(): String {
        expect('"')
        val out = StringBuilder()
        while (true) {
            require(pos < text.length) { "damaged params: unterminated string" }
            val c = text[pos++]
            when (c) {
                '"' -> return out.toString()
                '\\' -> out.append(escape())
                else -> out.append(c)
            }
        }
    }

    private fun escape(): Char {
        require(pos < text.length) { "damaged params: unterminated escape" }
        val c = text[pos++]
        if (c == 'u') return unicode()
        return requireNotNull(SIMPLE_ESCAPES[c]) { "damaged params: bad escape '\\$c'" }
    }

    private fun unicode(): Char {
        require(pos + HEX <= text.length) { "damaged params: short unicode escape" }
        val code = text.substring(pos, pos + HEX).toIntOrNull(HEX_RADIX)
            ?: throw IllegalArgumentException("damaged params: bad unicode escape")
        pos += HEX
        return code.toChar()
    }

    private companion object {
        val SIMPLE_ESCAPES = mapOf(
            '"' to '"', '\\' to '\\', '/' to '/', 'n' to '\n', 't' to '\t', 'r' to '\r', 'b' to '\b', 'f' to '\u000c',
        )
        const val HEX = 4
        const val HEX_RADIX = 16
    }
}
