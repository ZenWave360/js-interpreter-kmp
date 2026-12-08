// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

/**
 * A line that starts with `[` or `(` continues the previous line unless that line ended with `;` (the
 * statement becomes an index or a call). That is spec ASI behavior, but the failure names a token far from
 * the omitted `;`, so the message says so. Runs only while an error is being constructed; recall is traded
 * for precision (a hint at the wrong line is worse than none).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/AsiHint.java
 */
internal object AsiHint {

    private const val MAX_LOOKBACK = 256

    /**
     * Walk back from the failing token for the opener that swallowed a statement. A `;` in between means
     * the statements were already separated.
     */
    fun forFailure(tokens: List<Token>, position: Int): String? {
        var i = minOf(position, tokens.size - 1)
        val limit = maxOf(0, i - MAX_LOOKBACK)
        while (i >= limit) {
            val token = tokens[i]
            if (token.type == TokenType.SEMI) return null
            forOpener(token)?.let { return it }
            i--
        }
        return null
    }

    /**
     * Non-null only when [token] is a `[` or `(` that is the first token on its line and follows a token
     * that ends an operand: the exact shape where an omitted `;` changes the parse.
     */
    fun forOpener(token: Token?): String? {
        if (token == null) return null
        val bracket = token.type == TokenType.L_BRACKET
        if (!bracket && token.type != TokenType.L_PAREN) return null
        val prev = prevPrimary(token)
        // a regex is disallowed after exactly those tokens that can end an operand
        if (prev == null || prev.type.regexAllowed != false) return null
        if (!BaseParser.lineTerminatorBetween(prev, token)) return null // same line as its predecessor
        if (prev.type == TokenType.R_PAREN && closesControlHead(prev)) return null // `if (x)` never wanted ';'
        val prevLine = prev.line + 1
        return "hint: line ${token.line + 1} starts with '${if (bracket) '[' else '('}' — without a ';' ending " +
            "line $prevLine it continues that statement (as ${if (bracket) "an index" else "a call"}); " +
            "add ';' to the end of line $prevLine if a new statement was intended"
    }

    /** True if this `)` closes the parenthesized head of a control statement. */
    private fun closesControlHead(rParen: Token): Boolean {
        var depth = 0
        var token: Token? = rParen
        var i = 0
        while (i < MAX_LOOKBACK && token != null) {
            if (token.type == TokenType.R_PAREN) {
                depth++
            } else if (token.type == TokenType.L_PAREN && --depth == 0) {
                val before = prevPrimary(token)
                return before != null && before.type in CONTROL_KEYWORDS
            }
            token = token.prev
            i++
        }
        return false
    }

    private val CONTROL_KEYWORDS = setOf(
        TokenType.IF, TokenType.FOR, TokenType.WHILE, TokenType.SWITCH, TokenType.CATCH,
    )

    private fun prevPrimary(token: Token): Token? {
        var temp = token.prev
        while (temp != null && !temp.type.primary) temp = temp.prev
        return temp
    }
}
