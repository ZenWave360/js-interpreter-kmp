// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

/**
 * Script text plus a display name for messages. Line numbers are 0-based; line terminators are
 * LF, CR, CRLF, U+2028 and U+2029 (ECMAScript §12.3), same as [JsLexer] counts them.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/common/Resource.java (text + line access only; files,
 * URLs, classpath and the embedded-code line offset dropped).
 */
internal class Source(val text: String, val name: String = "<eval>") {

    /** Start offset of each line. */
    private val lineStarts: IntArray by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val starts = ArrayList<Int>()
        starts.add(0)
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            if (c == '\r' && i < text.length && text[i] == '\n') i++
            if (JsLexer.isLineTerminator(c)) starts.add(i)
        }
        starts.toIntArray()
    }

    val lineCount: Int get() = lineStarts.size

    /** Text of line [index] without its terminator; "" when out of range. */
    fun line(index: Int): String {
        val starts = lineStarts
        if (index < 0 || index >= starts.size) return ""
        var end = if (index + 1 < starts.size) starts[index + 1] else text.length
        while (end > starts[index] && JsLexer.isLineTerminator(text[end - 1])) end--
        return text.substring(starts[index], end)
    }
}
