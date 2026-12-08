// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * `encodeURI` / `encodeURIComponent` / `decodeURI` / `decodeURIComponent` per §19.2.6 (UTF-8,
 * `URIError` on lone surrogates and malformed escapes).
 *
 * QUIRK Q242 (fixed): upstream (`ContextRoot.initGlobal`) used `java.net.URLEncoder`/`URLDecoder`
 * (form encoding): `decodeURIComponent('a+b')` was `"a b"`, `decodeURI` also decoded reserved
 * characters (`%23` -> `#`), malformed escapes and lone surrogates did not throw `URIError`.
 */
internal object UriCodec {

    private const val RESERVED = ";/?:@&=+$,"
    private const val MARKS = "-_.!~*'()"
    private const val HEX = "0123456789ABCDEF"

    private fun isUnescaped(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || MARKS.indexOf(c) >= 0

    /** `encodeURI`: keeps reserved characters and `#`. */
    fun encodeUri(s: String): String = encode(s) { isUnescaped(it) || RESERVED.indexOf(it) >= 0 || it == '#' }

    fun encodeUriComponent(s: String): String = encode(s, ::isUnescaped)

    /** `decodeURI`: escapes of reserved characters and `#` stay escaped. */
    fun decodeUri(s: String): String = decode(s, "$RESERVED#")

    fun decodeUriComponent(s: String): String = decode(s, "")

    private inline fun encode(s: String, keep: (Char) -> Boolean): String {
        val sb = StringBuilder(s.length)
        var k = 0
        while (k < s.length) {
            val c = s[k]
            if (keep(c)) {
                sb.append(c)
                k++
                continue
            }
            val cp: Int
            if (c.isLowSurrogate()) throw JsErrorException.uriError("URI malformed")
            if (c.isHighSurrogate()) {
                if (k + 1 >= s.length || !s[k + 1].isLowSurrogate()) throw JsErrorException.uriError("URI malformed")
                cp = 0x10000 + ((c.code - 0xD800) shl 10) + (s[k + 1].code - 0xDC00)
                k += 2
            } else {
                cp = c.code
                k++
            }
            when {
                cp < 0x80 -> appendByte(sb, cp)
                cp < 0x800 -> {
                    appendByte(sb, 0xC0 or (cp shr 6))
                    appendByte(sb, 0x80 or (cp and 0x3F))
                }
                cp < 0x10000 -> {
                    appendByte(sb, 0xE0 or (cp shr 12))
                    appendByte(sb, 0x80 or ((cp shr 6) and 0x3F))
                    appendByte(sb, 0x80 or (cp and 0x3F))
                }
                else -> {
                    appendByte(sb, 0xF0 or (cp shr 18))
                    appendByte(sb, 0x80 or ((cp shr 12) and 0x3F))
                    appendByte(sb, 0x80 or ((cp shr 6) and 0x3F))
                    appendByte(sb, 0x80 or (cp and 0x3F))
                }
            }
        }
        return sb.toString()
    }

    private fun appendByte(sb: StringBuilder, b: Int) {
        sb.append('%').append(HEX[(b shr 4) and 0xF]).append(HEX[b and 0xF])
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    /** The byte of the `%XX` escape at [k], or throws `URIError`. */
    private fun escapedByte(s: String, k: Int): Int {
        if (k + 2 >= s.length || s[k] != '%') throw JsErrorException.uriError("URI malformed")
        val h = hexDigit(s[k + 1])
        val l = hexDigit(s[k + 2])
        if (h < 0 || l < 0) throw JsErrorException.uriError("URI malformed")
        return (h shl 4) or l
    }

    private fun decode(s: String, reserved: String): String {
        val sb = StringBuilder(s.length)
        var k = 0
        while (k < s.length) {
            val c = s[k]
            if (c != '%') {
                sb.append(c)
                k++
                continue
            }
            val start = k
            val b = escapedByte(s, k)
            k += 3
            if (b and 0x80 == 0) {
                val ch = b.toChar()
                if (reserved.indexOf(ch) >= 0) sb.append(s, start, k) else sb.append(ch)
                continue
            }
            val n = when {
                b and 0xE0 == 0xC0 -> 2
                b and 0xF0 == 0xE0 -> 3
                b and 0xF8 == 0xF0 -> 4
                else -> throw JsErrorException.uriError("URI malformed")
            }
            var cp = b and (0xFF shr (n + 1))
            for (j in 1 until n) {
                val cb = escapedByte(s, k)
                if (cb and 0xC0 != 0x80) throw JsErrorException.uriError("URI malformed")
                cp = (cp shl 6) or (cb and 0x3F)
                k += 3
            }
            val min = when (n) {
                2 -> 0x80
                3 -> 0x800
                else -> 0x10000
            }
            if (cp < min || cp > 0x10FFFF || cp in 0xD800..0xDFFF) throw JsErrorException.uriError("URI malformed")
            if (cp >= 0x10000) {
                val v = cp - 0x10000
                sb.append((0xD800 + (v shr 10)).toChar()).append((0xDC00 + (v and 0x3FF)).toChar())
            } else {
                sb.append(cp.toChar())
            }
        }
        return sb.toString()
    }
}
