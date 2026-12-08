// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

/**
 * One lexed token: kind plus source span. `line`/`col` are 0-based ([positionDisplay] is 1-based).
 * Tokens of one lexer run share a [TokenBuffer] that gives prev/next navigation.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/Token.java (Int positions instead of `short`, so
 * lines past 32767 do not wrap; the literal-value cache is left to the interpreter).
 */
internal class Token internal constructor(
    internal val buffer: TokenBuffer,
    val type: TokenType,
    /** Offset of the first char in [source]. */
    val pos: Int,
    val line: Int,
    val col: Int,
    /** Length in UTF-16 units. */
    val length: Int,
) {
    /** Index in [buffer] (all tokens, including whitespace and comments). */
    val index: Int = buffer.add(this)

    /** Comments directly preceding this primary token (set by [JsLexer.tokenize]). */
    var comments: List<Token> = emptyList()
        internal set

    private var cachedText: String? = null

    /** Memoized literal value (`Terms.literalValue`, J.006); `null` until computed and for `null` literals. */
    internal var cachedLiteral: Any? = null

    val source: Source get() = buffer.source

    /** Source text of the token, as written. */
    val rawText: String get() = source.text.substring(pos, pos + length)

    /**
     * Token text; for [TokenType.IDENT] / [TokenType.PRIVATE_NAME] the IdentifierName StringValue
     * (`\u` escapes decoded, see [hasEscape]). Memoized (benign race: same value).
     */
    val text: String
        get() = cachedText ?: computeText().also { cachedText = it }

    /** True if an identifier-like token is spelled with `\u` escapes (escaped keywords are not keywords). */
    val hasEscape: Boolean
        get() {
            if (type != TokenType.IDENT && type != TokenType.PRIVATE_NAME) return false
            val text = source.text
            for (i in pos until pos + length) if (text[i] == '\\') return true
            return false
        }

    val prev: Token? get() = buffer[index - 1]

    val next: Token? get() = buffer[index + 1]

    /** Next token that is not whitespace or a comment; null only after [TokenType.EOF]. */
    val nextPrimary: Token?
        get() {
            var t = next
            while (t != null && !t.type.primary) t = t.next
            return t
        }

    val lineText: String get() = source.line(line)

    /** `line:col`, 1-based. */
    val positionDisplay: String get() = "${line + 1}:${col + 1}"

    private fun computeText(): String {
        val raw = rawText
        return if (hasEscape) JsLexer.identifierName(raw) else raw
    }

    override fun toString(): String = when (type) {
        TokenType.WS -> "_"
        TokenType.WS_LF -> "_\\n_"
        TokenType.EOF -> "_EOF_"
        else -> text
    }

    companion object {
        /** Placeholder token (past the end of input); its own empty buffer. */
        val EMPTY: Token = Token(TokenBuffer(Source("")), TokenType.EOF, 0, 0, 0, 0)
    }
}

/**
 * All tokens of one lexer run, in order, for prev/next navigation.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/TokenBuffer.java (parallel arrays for comments, text
 * and literal caches replaced by fields on [Token]).
 */
internal class TokenBuffer(val source: Source) {
    private val tokens = ArrayList<Token>(maxOf(64, source.text.length / 4))

    val size: Int get() = tokens.size

    internal fun add(token: Token): Int {
        tokens.add(token)
        return tokens.size - 1
    }

    operator fun get(index: Int): Token? = tokens.getOrNull(index)
}
