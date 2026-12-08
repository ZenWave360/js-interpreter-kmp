// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

/**
 * A string literal followed on the same line by an identifier or another string literal is never valid and
 * is almost always a doubled or stray quote (`''standard_user'`). The parser can backtrack to the start of
 * the expression or statement before failing, so the reported token may sit before the literal; the scan
 * runs forward from just before the failure to the next `;`. Runs only while an error is being constructed.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/StrayQuoteHint.java
 */
internal object StrayQuoteHint {

    private const val MAX_LOOKAHEAD = 64
    private const val MAX_TEXT = 40

    fun forFailure(tokens: List<Token>, position: Int): String? {
        val start = maxOf(0, minOf(position, tokens.size - 1) - 1)
        val end = minOf(tokens.size, start + MAX_LOOKAHEAD)
        for (i in start until end) {
            val token = tokens[i]
            if (token.type == TokenType.SEMI && i > start) return null
            if (!isString(token)) continue
            val next = token.nextPrimary
            if (next == null || !(next.type == TokenType.IDENT || isString(next)) ||
                BaseParser.lineTerminatorBetween(token, next)
            ) {
                continue
            }
            val text = token.text
            val prefix = "hint: line ${token.line + 1} col ${token.col + 1}: "
            return if (text.length == 2) {
                "$prefix$text is an empty string followed directly by ${clip(next.text)} — a doubled or stray quote?"
            } else {
                "$prefix${clip(text)} is a string followed directly by ${clip(next.text)} — a stray quote, " +
                    "or a missing ',' or '+'?"
            }
        }
        return null
    }

    private fun isString(token: Token): Boolean = token.type == TokenType.S_STRING || token.type == TokenType.D_STRING

    private fun clip(text: String): String = if (text.length <= MAX_TEXT) text else text.substring(0, MAX_TEXT) + "..."
}
