package xyz.draumaz.tabletka.data.json

import java.util.TreeMap

sealed class JsonValue {
    data class Obj(val entries: Map<String, JsonValue>) : JsonValue() {
        operator fun get(key: String): JsonValue? = entries[key]
        fun str(key: String): String? = (entries[key] as? Str)?.value
        fun num(key: String): Double? = (entries[key] as? Num)?.value
        fun long(key: String): Long? = (entries[key] as? Num)?.value?.toLong()
        fun int(key: String): Int? = (entries[key] as? Num)?.value?.toInt()
        fun bool(key: String): Boolean? = (entries[key] as? Bool)?.value
        fun obj(key: String): Obj? = entries[key] as? Obj
        fun arr(key: String): Arr? = entries[key] as? Arr
        fun contains(key: String): Boolean = key in entries
    }

    data class Arr(val items: List<JsonValue>) : JsonValue() {
        val size: Int get() = items.size
        operator fun get(index: Int): JsonValue = items[index]
    }

    data class Str(val value: String) : JsonValue()
    data class Num(val value: Double) : JsonValue()
    data class Bool(val value: Boolean) : JsonValue()
    data object Null : JsonValue()
}

/** Zero-dependency RFC-8259 JSON parser and deterministic sorted-key serializer. */
object JsonCodec {
    fun parse(input: String): JsonValue {
        val s = if (input.startsWith("\uFEFF")) input.substring(1) else input
        return Parser(s).parseRoot()
    }

    fun stringify(value: JsonValue, pretty: Boolean = false, sortKeys: Boolean = false): String {
        val sb = StringBuilder()
        write(value, sb, pretty, sortKeys, 0)
        return sb.toString()
    }

    fun objOf(vararg pairs: Pair<String, JsonValue?>): JsonValue.Obj {
        val map = LinkedHashMap<String, JsonValue>()
        for ((k, v) in pairs) {
            if (v != null) map[k] = v
        }
        return JsonValue.Obj(map)
    }

    fun str(v: String?): JsonValue = if (v == null) JsonValue.Null else JsonValue.Str(v)
    fun num(v: Number?): JsonValue = if (v == null) JsonValue.Null else JsonValue.Num(v.toDouble())
    fun bool(v: Boolean?): JsonValue = if (v == null) JsonValue.Null else JsonValue.Bool(v)
    fun arr(items: List<JsonValue>): JsonValue.Arr = JsonValue.Arr(items)

    private fun write(v: JsonValue, sb: StringBuilder, pretty: Boolean, sortKeys: Boolean, depth: Int) {
        when (v) {
            is JsonValue.Null -> sb.append("null")
            is JsonValue.Bool -> sb.append(if (v.value) "true" else "false")
            is JsonValue.Num -> {
                val d = v.value
                if (!d.isFinite()) sb.append("null")
                else if (d == d.toLong().toDouble() && d in -9e15..9e15) sb.append(d.toLong())
                else sb.append(d.toString())
            }
            is JsonValue.Str -> writeString(v.value, sb)
            is JsonValue.Arr -> {
                if (v.items.isEmpty()) {
                    sb.append("[]")
                    return
                }
                sb.append('[')
                v.items.forEachIndexed { idx, item ->
                    if (idx > 0) sb.append(',')
                    if (pretty) {
                        sb.append('\n')
                        indent(sb, depth + 1)
                    }
                    write(item, sb, pretty, sortKeys, depth + 1)
                }
                if (pretty) {
                    sb.append('\n')
                    indent(sb, depth)
                }
                sb.append(']')
            }
            is JsonValue.Obj -> {
                val entries = if (sortKeys) TreeMap(v.entries) else v.entries
                if (entries.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append('{')
                var first = true
                for ((k, child) in entries) {
                    if (!first) sb.append(',')
                    first = false
                    if (pretty) {
                        sb.append('\n')
                        indent(sb, depth + 1)
                    }
                    writeString(k, sb)
                    sb.append(if (pretty) ": " else ":")
                    write(child, sb, pretty, sortKeys, depth + 1)
                }
                if (pretty) {
                    sb.append('\n')
                    indent(sb, depth)
                }
                sb.append('}')
            }
        }
    }

    private fun indent(sb: StringBuilder, depth: Int) {
        repeat(depth) { sb.append("  ") }
    }

    private fun writeString(s: String, sb: StringBuilder) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        sb.append('"')
    }

    private class Parser(private val s: String) {
        private var pos = 0

        fun parseRoot(): JsonValue {
            skipWs()
            val v = parseValue()
            skipWs()
            if (pos != s.length) throw IllegalArgumentException("Unexpected trailing JSON content at index $pos")
            return v
        }

        private var depth = 0
        private fun parseValue(): JsonValue {
            require(++depth <= 100) { "JSON nested too deeply" }
            return readValue().also { depth-- }
        }

        private fun readValue(): JsonValue {
            skipWs()
            if (pos >= s.length) throw IllegalArgumentException("Unexpected end of JSON input")
            return when (val ch = s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonValue.Str(parseString())
                't' -> expectLiteral("true", JsonValue.Bool(true))
                'f' -> expectLiteral("false", JsonValue.Bool(false))
                'n' -> expectLiteral("null", JsonValue.Null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '$ch' at index $pos")
            }
        }

        private fun parseObject(): JsonValue.Obj {
            pos++ // '{'
            skipWs()
            val map = LinkedHashMap<String, JsonValue>()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return JsonValue.Obj(map)
            }
            while (true) {
                skipWs()
                if (pos >= s.length || s[pos] != '"') {
                    throw IllegalArgumentException("Expected string key at index $pos")
                }
                val key = parseString()
                skipWs()
                if (pos >= s.length || s[pos] != ':') {
                    throw IllegalArgumentException("Expected ':' at index $pos")
                }
                pos++
                val valNode = parseValue()
                map[key] = valNode
                skipWs()
                when {
                    pos < s.length && s[pos] == ',' -> pos++
                    pos < s.length && s[pos] == '}' -> {
                        pos++
                        return JsonValue.Obj(map)
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun parseArray(): JsonValue.Arr {
            pos++ // '['
            skipWs()
            val list = mutableListOf<JsonValue>()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return JsonValue.Arr(list)
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                when {
                    pos < s.length && s[pos] == ',' -> pos++
                    pos < s.length && s[pos] == ']' -> {
                        pos++
                        return JsonValue.Arr(list)
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw IllegalArgumentException("Short unicode escape")
                                val hex = s.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape '\\$esc'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): JsonValue.Num {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos] in '0'..'9') pos++
            if (pos < s.length && s[pos] == '.') {
                pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            val token = s.substring(start, pos)
            val d = token.toDoubleOrNull() ?: throw IllegalArgumentException("Invalid number '$token'")
            return JsonValue.Num(d)
        }

        private fun expectLiteral(lit: String, out: JsonValue): JsonValue {
            if (s.startsWith(lit, pos)) {
                pos += lit.length
                return out
            }
            throw IllegalArgumentException("Expected '$lit' at index $pos")
        }

        private fun skipWs() {
            while (pos < s.length && (s[pos] == ' ' || s[pos] == '\t' || s[pos] == '\n' || s[pos] == '\r')) {
                pos++
            }
        }
    }
}
