// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * A JSON value with its source offsets, from [JsonParser.parseSpans]. [start] is inclusive and [end]
 * exclusive (UTF-16 indexes into the parsed text); a string's span includes its quotes, a container's
 * runs from its opening to its closing bracket, and no span includes whitespace. The span text is the raw
 * literal (`1.0`, `1e3`, `-0`); [value] is the decoded form.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsonSpan.java.
 *
 * @property members OBJECT only: every member in source order, duplicates kept; else empty
 * @property elements ARRAY only: in source order; else empty
 * @property value a scalar decoded exactly as [JsonParser.parse] does; a container: `null`
 */
internal class JsonSpan(
    val kind: Kind,
    val start: Int,
    val end: Int,
    val members: List<Member>,
    val elements: List<JsonSpan>,
    val value: Any?,
) {
    enum class Kind { OBJECT, ARRAY, STRING, NUMBER, TRUE, FALSE, NULL }

    /** An object member: [key] is decoded, the key span is the quoted literal. */
    class Member(val key: String, val keyStart: Int, val keyEnd: Int, val value: JsonSpan)

    /** [bom] is true when the text starts with U+FEFF, which counts as index 0. */
    class Doc(val bom: Boolean, val root: JsonSpan)

    fun text(source: String): String = source.substring(start, end)

    /** What [JsonParser.parse] returns for this node; for duplicate keys the last one wins. */
    fun toValue(): Any? = when (kind) {
        Kind.OBJECT -> LinkedHashMap<String, Any?>().also { map -> for (m in members) map[m.key] = m.value.toValue() }
        Kind.ARRAY -> elements.mapTo(ArrayList(elements.size)) { it.toValue() }
        else -> value
    }
}

/**
 * Strict RFC 8259 / ECMA-404 JSON parser (common code, no platform JSON). [parse] returns `LinkedHashMap`
 * / `ArrayList` / `String` / `Int` / `Long` / `Double` / `Boolean` / `null`; [parseSpans] returns a
 * [JsonSpan] tree with source offsets. Invalid input throws a JS `SyntaxError` ([JsErrorException]).
 *
 * Numbers: an integer literal in `Int` range is `Int`, in `Long` range `Long`; anything with a fraction
 * or exponent, and integers beyond `Long`, is `Double` (upstream: `BigInteger`, not in common code; JS
 * numbers are doubles anyway). QUIRK Q519 (fixed): the literal `-0` is `-0.0` (upstream lost the sign;
 * `Object.is(JSON.parse('-0'), -0)` is `true`, 25.5.1).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsonParser.java.
 */
internal object JsonParser {

    fun parse(input: String?): Any? {
        if (input == null) throw JsErrorException.syntaxError("Unexpected end of JSON input")
        val state = ParseState(input)
        state.skipWs()
        val value = state.parseValue()
        state.skipWs()
        if (state.pos != input.length) throw state.syntaxError("Unexpected token after JSON value")
        return value
    }

    /**
     * Parses like [parse] but returns spans (UTF-16 indexes into [input]), keeping every duplicate key. A
     * leading U+FEFF is accepted here only and reported as [JsonSpan.Doc.bom]. Errors carry the same
     * messages and positions as [parse].
     */
    fun parseSpans(input: String?): JsonSpan.Doc {
        if (input == null) throw JsErrorException.syntaxError("Unexpected end of JSON input")
        val state = ParseState(input)
        val bom = input.isNotEmpty() && input[0] == '﻿'
        if (bom) state.pos = 1
        state.skipWs()
        val root = state.parseSpan()
        state.skipWs()
        if (state.pos != input.length) throw state.syntaxError("Unexpected token after JSON value")
        return JsonSpan.Doc(bom, root)
    }

    /** Per-call cursor; no shared state. */
    private class ParseState(val s: String) {
        val len = s.length
        var pos = 0

        fun syntaxError(message: String): JsErrorException = JsErrorException.syntaxError("$message at position $pos")

        fun skipWs() {
            while (pos < len) {
                val c = s[pos]
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++ else return
            }
        }

        fun parseValue(): Any? {
            if (pos >= len) throw syntaxError("Unexpected end of JSON input")
            return when (val c = s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                else -> if (c == '-' || c in '0'..'9') parseNumber() else throw syntaxError("Unexpected token '$c' in JSON")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < len && s[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                if (pos >= len || s[pos] != '"') throw syntaxError("Expected string key in object")
                val key = parseString()
                skipWs()
                if (pos >= len || s[pos] != ':') throw syntaxError("Expected ':' after object key")
                pos++
                skipWs()
                map[key] = parseValue() // duplicate keys: the last value wins (25.5.1)
                skipWs()
                if (pos >= len) throw syntaxError("Unexpected end of JSON input in object")
                when (s[pos]) {
                    ',' -> pos++ // a trailing comma fails on the next iteration's string-key check
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw syntaxError("Expected ',' or '}' in object")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < len && s[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                skipWs()
                list.add(parseValue())
                skipWs()
                if (pos >= len) throw syntaxError("Unexpected end of JSON input in array")
                when (s[pos]) {
                    ',' -> pos++ // a trailing comma fails in parseValue on `]`
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw syntaxError("Expected ',' or ']' in array")
                }
            }
        }

        fun parseString(): String {
            pos++
            val sb = StringBuilder()
            while (pos < len) {
                val c = s[pos]
                if (c == '"') {
                    pos++
                    return sb.toString()
                }
                if (c == '\\') {
                    pos++
                    if (pos >= len) throw syntaxError("Unexpected end of JSON input in string escape")
                    val esc = s[pos]
                    pos++
                    when (esc) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> sb.append(parseHex4())
                        else -> throw syntaxError("Invalid escape '\\$esc' in JSON string")
                    }
                    continue
                }
                if (c < ' ') throw syntaxError("Invalid control character in JSON string")
                sb.append(c)
                pos++
            }
            throw syntaxError("Unterminated JSON string")
        }

        private fun parseHex4(): Char {
            if (pos + 4 > len) throw syntaxError("Invalid \\u escape in JSON string")
            var v = 0
            for (i in 0 until 4) {
                val h = s[pos + i]
                val d = when (h) {
                    in '0'..'9' -> h - '0'
                    in 'a'..'f' -> 10 + (h - 'a')
                    in 'A'..'F' -> 10 + (h - 'A')
                    else -> throw syntaxError("Invalid hex digit '$h' in \\u escape")
                }
                v = (v shl 4) or d
            }
            pos += 4
            return v.toChar()
        }

        private fun digitAt(): Boolean = pos < len && s[pos] in '0'..'9'

        fun parseNumber(): Any {
            val start = pos
            var isFloat = false
            if (s[pos] == '-') {
                pos++
                if (pos >= len) throw syntaxError("Invalid number: bare '-'")
            }
            val c = s[pos]
            if (c == '0') {
                pos++
            } else if (c in '1'..'9') {
                pos++
                while (digitAt()) pos++
            } else {
                throw syntaxError("Invalid number")
            }
            if (pos < len && s[pos] == '.') {
                isFloat = true
                pos++
                val fracStart = pos
                while (digitAt()) pos++
                if (pos == fracStart) throw syntaxError("Invalid number: missing fraction digits")
            }
            if (pos < len && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < len && (s[pos] == '+' || s[pos] == '-')) pos++
                val expStart = pos
                while (digitAt()) pos++
                if (pos == expStart) throw syntaxError("Invalid number: missing exponent digits")
            }
            val lit = s.substring(start, pos)
            if (isFloat) return lit.toDouble()
            val v = lit.toLongOrNull() ?: return lit.toDouble() // beyond Long: Double
            if (v == 0L && lit[0] == '-') return -0.0 // QUIRK Q519 (fixed)
            return if (v >= Int.MIN_VALUE && v <= Int.MAX_VALUE) v.toInt() else v
        }

        fun parseBoolean(): Boolean {
            if (s[pos] == 't') {
                if (s.startsWith("true", pos)) {
                    pos += 4
                    return true
                }
                throw syntaxError("Invalid literal — expected 'true'")
            }
            if (s.startsWith("false", pos)) {
                pos += 5
                return false
            }
            throw syntaxError("Invalid literal — expected 'false'")
        }

        fun parseNull(): Any? {
            if (s.startsWith("null", pos)) {
                pos += 4
                return null
            }
            throw syntaxError("Invalid literal — expected 'null'")
        }

        // ---- spans: a separate traversal so parse() keeps its own hot path; same checks and messages

        fun parseSpan(): JsonSpan {
            if (pos >= len) throw syntaxError("Unexpected end of JSON input")
            val start = pos
            return when (val c = s[pos]) {
                '{' -> parseObjectSpan()
                '[' -> parseArraySpan()
                '"' -> scalar(JsonSpan.Kind.STRING, start, parseString())
                't', 'f' -> {
                    val b = parseBoolean()
                    scalar(if (b) JsonSpan.Kind.TRUE else JsonSpan.Kind.FALSE, start, b)
                }
                'n' -> scalar(JsonSpan.Kind.NULL, start, parseNull())
                else ->
                    if (c == '-' || c in '0'..'9') scalar(JsonSpan.Kind.NUMBER, start, parseNumber())
                    else throw syntaxError("Unexpected token '$c' in JSON")
            }
        }

        private fun scalar(kind: JsonSpan.Kind, start: Int, value: Any?) =
            JsonSpan(kind, start, pos, emptyList(), emptyList(), value)

        private fun parseObjectSpan(): JsonSpan {
            val start = pos
            pos++
            val members = ArrayList<JsonSpan.Member>()
            skipWs()
            if (pos < len && s[pos] == '}') {
                pos++
                return JsonSpan(JsonSpan.Kind.OBJECT, start, pos, emptyList(), emptyList(), null)
            }
            while (true) {
                skipWs()
                if (pos >= len || s[pos] != '"') throw syntaxError("Expected string key in object")
                val keyStart = pos
                val key = parseString()
                val keyEnd = pos
                skipWs()
                if (pos >= len || s[pos] != ':') throw syntaxError("Expected ':' after object key")
                pos++
                skipWs()
                members.add(JsonSpan.Member(key, keyStart, keyEnd, parseSpan()))
                skipWs()
                if (pos >= len) throw syntaxError("Unexpected end of JSON input in object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return JsonSpan(JsonSpan.Kind.OBJECT, start, pos, members, emptyList(), null)
                    }
                    else -> throw syntaxError("Expected ',' or '}' in object")
                }
            }
        }

        private fun parseArraySpan(): JsonSpan {
            val start = pos
            pos++
            val elements = ArrayList<JsonSpan>()
            skipWs()
            if (pos < len && s[pos] == ']') {
                pos++
                return JsonSpan(JsonSpan.Kind.ARRAY, start, pos, emptyList(), emptyList(), null)
            }
            while (true) {
                skipWs()
                elements.add(parseSpan())
                skipWs()
                if (pos >= len) throw syntaxError("Unexpected end of JSON input in array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return JsonSpan(JsonSpan.Kind.ARRAY, start, pos, emptyList(), elements, null)
                    }
                    else -> throw syntaxError("Expected ',' or ']' in array")
                }
            }
        }
    }
}
