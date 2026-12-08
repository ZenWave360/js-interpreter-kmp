// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

import kotlin.test.assertEquals

/**
 * Parse-tree assertions in a compact golden form: [ser] collapses single-child nodes and drops node types, the
 * expected side is written in a lenient JSON ([fromJson]: single quotes, unquoted keys and tokens). Both sides
 * go through [toJson] so only the shape and the literal values are compared.
 *
 * Upstream: karate-js/src/test/java/io/karatelabs/js/NodeUtils.java (`LenientJsonParser`, `ser`, `tree`; the
 * `Terms.literalValue` stand-in only strips quotes from strings and reads numbers, as the tests need).
 */
internal object NodeUtils {

    /**
     * Lenient JSON: strict JSON shapes, single-quoted strings, unquoted keys, top-level bare tokens as strings,
     * and array/object elements that aren't a JSON shape as trimmed strings (up to the next `,]` / `,}`).
     */
    fun fromJson(s: String): Any? = LenientJsonParser(s).parseTop()

    fun toJson(o: Any?): String = StringBuilder().also { writeJson(it, o) }.toString()

    private fun writeJson(sb: StringBuilder, o: Any?) {
        when (o) {
            null -> sb.append("null")
            is String -> {
                sb.append('"')
                for (c in o) {
                    when (c) {
                        '"' -> sb.append("\\\"")
                        '\\' -> sb.append("\\\\")
                        '\n' -> sb.append("\\n")
                        else -> sb.append(c)
                    }
                }
                sb.append('"')
            }
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in o) {
                    if (!first) sb.append(',')
                    first = false
                    writeJson(sb, k.toString())
                    sb.append(':')
                    writeJson(sb, v)
                }
                sb.append('}')
            }
            is List<*> -> {
                sb.append('[')
                o.forEachIndexed { i, v ->
                    if (i > 0) sb.append(',')
                    writeJson(sb, v)
                }
                sb.append(']')
            }
            is Double -> sb.append(formatDouble(o))
            else -> sb.append(o.toString())
        }
    }

    /** Same text on JVM and JS: integral doubles keep their `.0`. */
    private fun formatDouble(d: Double): String =
        if (d == kotlin.math.floor(d) && kotlin.math.abs(d) < 1e15) "${d.toLong()}.0" else d.toString()

    private class LenientJsonParser(private val s: String) {
        private var p = 0

        fun parseTop(): Any? {
            skipWs()
            if (p >= s.length) return ""
            val c = s[p]
            if (c == '[' || c == '{' || c == '"' || c == '\'') return value()
            // Bare top-level token: typed if it looks like a number / true / false / null, else the raw string.
            return interpretBare(s)
        }

        // value nested inside an array/object; stops at a boundary char of `terminators`
        private fun valueOrBare(terminators: String): Any? {
            skipWs()
            if (p >= s.length) error("unexpected end at $p in: $s")
            val c = s[p]
            if (c == '{' || c == '[' || c == '"' || c == '\'') return value()
            val start = p
            var depth = 0
            while (p < s.length) {
                val ch = s[p]
                if (depth == 0 && terminators.indexOf(ch) >= 0) break
                if (ch == '[' || ch == '{') depth++ else if (ch == ']' || ch == '}') depth--
                p++
            }
            return interpretBare(s.substring(start, p).trim())
        }

        private fun value(): Any? {
            val c = s[p]
            return when (c) {
                '{' -> obj()
                '[' -> arr()
                '"', '\'' -> str(c)
                else -> error("unexpected '$c' at $p in: $s")
            }
        }

        private fun interpretBare(tok: String): Any? {
            if (tok.isEmpty()) return tok
            return when (tok) {
                "true" -> true
                "false" -> false
                "null" -> null
                else -> if (looksNumeric(tok)) parseNumber(tok) ?: tok else tok
            }
        }

        private fun looksNumeric(tok: String): Boolean {
            var i = 0
            val n = tok.length
            if (i < n && tok[i] == '-') i++
            if (i >= n) return false
            if (tok[i] < '0' || tok[i] > '9') return false
            while (i < n) {
                val c = tok[i]
                if ((c < '0' || c > '9') && c != '.' && c != 'e' && c != 'E' && c != '+' && c != '-') return false
                i++
            }
            return true
        }

        private fun obj(): Map<String, Any?> {
            p++
            val m = LinkedHashMap<String, Any?>()
            skipWs()
            if (p < s.length && s[p] == '}') {
                p++
                return m
            }
            while (true) {
                skipWs()
                val key = keyName()
                skipWs()
                if (p >= s.length || s[p] != ':') error("expected ':' at $p in: $s")
                p++
                m[key] = valueOrBare(",}")
                skipWs()
                if (p >= s.length) error("unterminated object at $p in: $s")
                val c = s[p]
                if (c == ',') {
                    p++
                    continue
                }
                if (c == '}') {
                    p++
                    return m
                }
                error("expected ',' or '}' at $p in: $s")
            }
        }

        private fun arr(): List<Any?> {
            p++
            val list = ArrayList<Any?>()
            skipWs()
            if (p < s.length && s[p] == ']') {
                p++
                return list
            }
            while (true) {
                list.add(valueOrBare(",]"))
                skipWs()
                if (p >= s.length) error("unterminated array at $p in: $s")
                val c = s[p]
                if (c == ']') {
                    p++
                    return list
                }
                // permissive: skip an optional ',' and keep reading, so two adjacent values become two elements
                if (c == ',') p++
            }
        }

        private fun keyName(): String {
            if (p >= s.length) error("expected key at $p")
            val c = s[p]
            if (c == '"' || c == '\'') return str(c)
            val start = p
            while (p < s.length) {
                val ch = s[p]
                if (ch.isLetterOrDigit() || ch == '_' || ch == '$' || ch == '-' || ch == '.') p++ else break
            }
            if (start == p) error("expected key at $p in: $s")
            return s.substring(start, p)
        }

        private fun str(q: Char): String {
            p++
            val sb = StringBuilder()
            while (p < s.length) {
                val c = s[p]
                if (c == q) {
                    p++
                    return sb.toString()
                }
                if (c == '\\') {
                    p++
                    if (p >= s.length) error("dangling escape")
                    when (val e = s[p++]) {
                        'b' -> sb.append('\b')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (p + 4 > s.length) error("bad \\u escape")
                            sb.append(s.substring(p, p + 4).toInt(16).toChar())
                            p += 4
                        }
                        else -> sb.append(e) // quotes, backslash, slash and unknown escapes: the char itself
                    }
                } else {
                    sb.append(c)
                    p++
                }
            }
            error("unterminated string")
        }

        private fun skipWs() {
            while (p < s.length) {
                val c = s[p]
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') p++ else return
            }
        }
    }

    /** Int / Long for plain integers, Double when the text has a fraction or exponent; null if unparseable. */
    private fun parseNumber(tok: String): Any? {
        if (tok.contains('.') || tok.contains('e') || tok.contains('E')) return tok.toDoubleOrNull()
        val v = tok.toLongOrNull() ?: return null
        return if (v >= Int.MIN_VALUE && v <= Int.MAX_VALUE) v.toInt() else v
    }

    /** Value of a literal token (`Terms.literalValue` stand-in): strings without quotes (escapes kept), numbers, booleans, null. */
    private fun literalValue(token: Token): Any? = when (token.type) {
        TokenType.S_STRING, TokenType.D_STRING -> token.text.substring(1, token.text.length - 1)
        TokenType.NUMBER -> parseNumber(token.text) ?: token.text
        TokenType.NULL -> null
        TokenType.TRUE -> true
        TokenType.FALSE -> false
        else -> token.text
    }

    fun ser(node: Node): Any? = when (node.type) {
        NodeType.PAREN_EXPR -> ser(node[1])
        NodeType.OBJECT_ELEM -> if (node.size < 3) ser(node.first()) else listOf(ser(node[0]).toString() + ":", ser(node[2]))
        NodeType.ARRAY_ELEM -> ser(node[0])
        NodeType.PROGRAM, NodeType.ROOT -> {
            // include the key in the serialized output
            val key = node.type.name
            if (node.size == 1) mapOf(key to ser(node[0])) else mapOf(key to (0 until node.size).map { ser(node[it]) })
        }
        NodeType.TOKEN -> when (node.token.type) {
            TokenType.EOF -> "EOF"
            TokenType.IDENT -> "$" + node.token.text
            TokenType.S_STRING, TokenType.D_STRING, TokenType.NUMBER, TokenType.NULL, TokenType.TRUE, TokenType.FALSE ->
                literalValue(node.token)
            else -> node.token.text
        }
        else -> if (node.size == 1) ser(node[0]) else (0 until node.size).map { ser(node[it]) }
    }

    fun assertEquals(text: String, node: Node, expectedJson: String) {
        val expected = toJson(fromJson(expectedJson))
        val actual = toJson(ser(node))
        assertEquals(expected, actual, "text:\n$text\ntree:\n${tree(node)}")
    }

    /**
     * Indented, type-annotated dump for debugging: each inner node prints its [NodeType], each leaf
     * `TOKEN_TYPE 'text'`. Lossless, unlike [ser].
     */
    fun tree(node: Node): String = StringBuilder().also { treeRecurse(it, 0, node) }.toString()

    private fun treeRecurse(sb: StringBuilder, level: Int, node: Node) {
        repeat(level * 2) { sb.append(' ') }
        if (node.isToken) sb.append(node.token.type).append(" '").append(node.text).append('\'') else sb.append(node.type)
        sb.append('\n')
        for (i in 0 until node.size) treeRecurse(sb, level + 1, node[i])
    }
}
