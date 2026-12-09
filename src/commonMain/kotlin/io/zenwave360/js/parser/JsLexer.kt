// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

import io.zenwave360.js.parser.TokenType.AMP
import io.zenwave360.js.parser.TokenType.AMP_AMP
import io.zenwave360.js.parser.TokenType.AMP_AMP_EQ
import io.zenwave360.js.parser.TokenType.AMP_EQ
import io.zenwave360.js.parser.TokenType.BACKTICK
import io.zenwave360.js.parser.TokenType.BIGINT
import io.zenwave360.js.parser.TokenType.B_COMMENT
import io.zenwave360.js.parser.TokenType.CARET
import io.zenwave360.js.parser.TokenType.CARET_EQ
import io.zenwave360.js.parser.TokenType.COLON
import io.zenwave360.js.parser.TokenType.COMMA
import io.zenwave360.js.parser.TokenType.DOLLAR_L_CURLY
import io.zenwave360.js.parser.TokenType.DOT
import io.zenwave360.js.parser.TokenType.DOT_DOT_DOT
import io.zenwave360.js.parser.TokenType.D_STRING
import io.zenwave360.js.parser.TokenType.EOF
import io.zenwave360.js.parser.TokenType.EQ
import io.zenwave360.js.parser.TokenType.EQ_EQ
import io.zenwave360.js.parser.TokenType.EQ_EQ_EQ
import io.zenwave360.js.parser.TokenType.EQ_GT
import io.zenwave360.js.parser.TokenType.GT
import io.zenwave360.js.parser.TokenType.GT_EQ
import io.zenwave360.js.parser.TokenType.GT_GT
import io.zenwave360.js.parser.TokenType.GT_GT_EQ
import io.zenwave360.js.parser.TokenType.GT_GT_GT
import io.zenwave360.js.parser.TokenType.GT_GT_GT_EQ
import io.zenwave360.js.parser.TokenType.IDENT
import io.zenwave360.js.parser.TokenType.L_BRACKET
import io.zenwave360.js.parser.TokenType.L_COMMENT
import io.zenwave360.js.parser.TokenType.L_CURLY
import io.zenwave360.js.parser.TokenType.L_PAREN
import io.zenwave360.js.parser.TokenType.LT
import io.zenwave360.js.parser.TokenType.LT_EQ
import io.zenwave360.js.parser.TokenType.LT_LT
import io.zenwave360.js.parser.TokenType.LT_LT_EQ
import io.zenwave360.js.parser.TokenType.MINUS
import io.zenwave360.js.parser.TokenType.MINUS_EQ
import io.zenwave360.js.parser.TokenType.MINUS_MINUS
import io.zenwave360.js.parser.TokenType.NOT
import io.zenwave360.js.parser.TokenType.NOT_EQ
import io.zenwave360.js.parser.TokenType.NOT_EQ_EQ
import io.zenwave360.js.parser.TokenType.NUMBER
import io.zenwave360.js.parser.TokenType.PERCENT
import io.zenwave360.js.parser.TokenType.PERCENT_EQ
import io.zenwave360.js.parser.TokenType.PIPE
import io.zenwave360.js.parser.TokenType.PIPE_EQ
import io.zenwave360.js.parser.TokenType.PIPE_PIPE
import io.zenwave360.js.parser.TokenType.PIPE_PIPE_EQ
import io.zenwave360.js.parser.TokenType.PLUS
import io.zenwave360.js.parser.TokenType.PLUS_EQ
import io.zenwave360.js.parser.TokenType.PLUS_PLUS
import io.zenwave360.js.parser.TokenType.PRIVATE_NAME
import io.zenwave360.js.parser.TokenType.QUES
import io.zenwave360.js.parser.TokenType.QUES_DOT
import io.zenwave360.js.parser.TokenType.QUES_QUES
import io.zenwave360.js.parser.TokenType.QUES_QUES_EQ
import io.zenwave360.js.parser.TokenType.REGEX
import io.zenwave360.js.parser.TokenType.R_BRACKET
import io.zenwave360.js.parser.TokenType.R_CURLY
import io.zenwave360.js.parser.TokenType.R_PAREN
import io.zenwave360.js.parser.TokenType.SEMI
import io.zenwave360.js.parser.TokenType.SLASH
import io.zenwave360.js.parser.TokenType.SLASH_EQ
import io.zenwave360.js.parser.TokenType.STAR
import io.zenwave360.js.parser.TokenType.STAR_EQ
import io.zenwave360.js.parser.TokenType.STAR_STAR
import io.zenwave360.js.parser.TokenType.STAR_STAR_EQ
import io.zenwave360.js.parser.TokenType.S_STRING
import io.zenwave360.js.parser.TokenType.TILDE
import io.zenwave360.js.parser.TokenType.T_STRING
import io.zenwave360.js.parser.TokenType.WS
import io.zenwave360.js.parser.TokenType.WS_LF

/**
 * Hand-written ECMAScript lexer. [nextToken] returns every token (whitespace and comments included);
 * [tokenize] returns the primary tokens with preceding comments attached. Lexical early errors throw
 * [ParserException].
 *
 * Regex-vs-division is decided from the previous token ([TokenType.regexAllowed]) plus a syntactic context
 * stack for tokens whose role depends on the goal symbol ([updateContext]): a `}` closing a block or a
 * function / class declaration allows a regex, one closing an object literal, a function / class expression
 * or a template placeholder does not; a `)` closing an `if` / `while` / `for` head allows one; a keyword
 * after `.` is a property name. Template literals use a state stack (template text / placeholder, nested
 * `{}` inside placeholders).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/JsLexer.java + BaseLexer.java (merged: BaseLexer only
 * served the dropped Gherkin lexer). Deviations to match ECMAScript: QUIRK Q200–Q203 (fixed).
 */
internal class JsLexer(val source: Source) {

    /** Shared by all tokens of this run. */
    val buffer: TokenBuffer = TokenBuffer(source)

    private val text = source.text
    private val length = text.length

    private var pos = 0
    private var line = 0
    private var col = 0
    private var tokenStart = 0
    private var tokenLine = 0
    private var tokenCol = 0

    private var regexAllowed = true
    private var closedTemplate = false

    /** Syntactic role of an open `{` / `(` / `${`, or of a pending `function` / `class` (see [updateContext]). */
    private enum class Kind { BLOCK, OBJECT, PLACEHOLDER, PAREN_STAT, PAREN_EXPR, FN_STAT, FN_EXPR, CLASS_STAT, CLASS_EXPR }

    private class Ctx(val kind: Kind) {
        /** Pending `?` of conditional expressions at this level (a `:` matching one is no label / property colon). */
        var ternaries = 0
    }

    /** Context stack; the bottom [Kind.BLOCK] is the script body and is never popped. */
    private val contexts = ArrayList<Ctx>().apply { add(Ctx(Kind.BLOCK)) }

    /** Previous primary token kind (a keyword after `.` / `?.` as [IDENT]); `null` at the start. */
    private var prevType: TokenType? = null

    /** The previous primary token was a `:` closing a conditional expression's `?`. */
    private var prevTernaryColon = false

    /** Line on which the previous primary token ended. */
    private var prevEndLine = 0

    private enum class State { INITIAL, TEMPLATE, PLACEHOLDER }

    private val states = ArrayList<State>().apply { add(State.INITIAL) }

    constructor(text: String) : this(Source(text))

    /** Next token; [TokenType.EOF] at the end (repeatedly). */
    fun nextToken(): Token {
        tokenStart = pos
        tokenLine = line
        tokenCol = col
        closedTemplate = false
        val type = scanToken()
        if (type.primary) updateContext(type)
        return Token(buffer, type, tokenStart, tokenLine, tokenCol, pos - tokenStart)
    }

    // ---------- regex-vs-division context ----------

    private val top: Ctx get() = contexts.last()

    private fun push(kind: Kind) {
        contexts.add(Ctx(kind))
    }

    private fun pop(): Ctx = if (contexts.size > 1) contexts.removeAt(contexts.size - 1) else top

    /**
     * Updates [regexAllowed] and the context stack after the primary token [scanned].
     *
     * QUIRK Q524 (fixed): upstream decided from the previous token alone, so a `/` after `}` or `)` was
     * always division (a regex statement after a block, a function declaration or `if (x)` failed to
     * parse); a context-free `}` rule mis-lexes either that or `x = {} / 2`.
     */
    private fun updateContext(scanned: TokenType) {
        val prev = prevType
        // a keyword after `.` / `?.` is a property name: an operand, never a statement keyword
        val type = if (scanned.keyword && (prev == TokenType.DOT || prev == TokenType.QUES_DOT)) IDENT else scanned
        val newline = tokenLine > prevEndLine
        var ternaryColon = false
        // QUIRK Q201 (fixed): a closed template is an operand, so a following `/` divides
        var allowed: Boolean? = if (closedTemplate) false else type.regexAllowed
        when (type) {
            L_CURLY -> {
                val k = top.kind
                push(if (k == Kind.CLASS_STAT || k == Kind.CLASS_EXPR || braceIsBlock(prev, newline)) Kind.BLOCK else Kind.OBJECT)
            }
            DOLLAR_L_CURLY -> push(Kind.PLACEHOLDER)
            R_CURLY -> allowed = when (pop().kind) {
                Kind.BLOCK -> when (top.kind) {
                    Kind.FN_EXPR, Kind.CLASS_EXPR -> {
                        pop()
                        false
                    }
                    Kind.FN_STAT, Kind.CLASS_STAT -> {
                        pop()
                        true
                    }
                    else -> true
                }
                else -> false
            }
            L_PAREN -> push(
                if (prev == TokenType.IF || prev == TokenType.WHILE || prev == TokenType.FOR) Kind.PAREN_STAT else Kind.PAREN_EXPR,
            )
            R_PAREN -> {
                val k = top.kind
                if (k == Kind.PAREN_STAT || k == Kind.PAREN_EXPR) pop()
                allowed = k == Kind.PAREN_STAT
            }
            TokenType.FUNCTION -> push(if (startsExpression(prev, newline)) Kind.FN_EXPR else Kind.FN_STAT)
            TokenType.CLASS -> push(if (startsExpression(prev, newline)) Kind.CLASS_EXPR else Kind.CLASS_STAT)
            QUES -> top.ternaries++
            COLON -> if (top.ternaries > 0) {
                top.ternaries--
                ternaryColon = true
            }
            else -> {}
        }
        regexAllowed = allowed ?: regexAllowed
        prevType = type
        prevTernaryColon = ternaryColon
        prevEndLine = line
    }

    /** A `{` after [prev] opens a block / function body (true) or an object literal / pattern (false). */
    private fun braceIsBlock(prev: TokenType?, newline: Boolean): Boolean = when (prev) {
        null, SEMI, R_CURLY, R_PAREN, TokenType.ELSE, TokenType.DO, TokenType.TRY, TokenType.CATCH,
        TokenType.FINALLY, EQ_GT,
        -> true
        COLON -> !prevTernaryColon && top.kind == Kind.BLOCK // label / case vs property value / `? :`
        L_CURLY -> top.kind == Kind.BLOCK
        TokenType.RETURN -> newline // ASI: `return` then a block
        TokenType.VAR, TokenType.LET, TokenType.CONST -> false // destructuring pattern
        else -> !regexAllowed // after an operand: ASI then a block; in expression position: an object literal
    }

    /** A `function` / `class` keyword after [prev] starts an expression (true) or a declaration (false). */
    private fun startsExpression(prev: TokenType?, newline: Boolean): Boolean {
        if (!regexAllowed) return false
        return when (prev) {
            null, SEMI, R_CURLY, R_PAREN, TokenType.ELSE, TokenType.DO -> false
            TokenType.RETURN -> !newline
            COLON -> prevTernaryColon || top.kind != Kind.BLOCK
            L_CURLY -> top.kind != Kind.BLOCK
            else -> true
        }
    }

    // ---------- state ----------

    private val state: State get() = states.last()

    private fun pushState(s: State) {
        states.add(s)
    }

    private fun popState() {
        if (states.size > 1) states.removeAt(states.size - 1)
    }

    // ---------- chars ----------

    private fun peek(offset: Int = 0): Char {
        val i = pos + offset
        return if (i in 0 until length) text[i] else '\u0000'
    }

    private fun isAtEnd(): Boolean = pos >= length

    /** Consumes one char, tracking line/col (CRLF = one line break, Q202). */
    private fun advance(): Char {
        val c = text[pos++]
        if (c == '\n' || c == '\u2028' || c == '\u2029' || (c == '\r' && peek() != '\n')) {
            line++
            col = 0
        } else {
            col++
        }
        return c
    }

    private fun match(expected: Char): Boolean {
        if (pos >= length || text[pos] != expected) return false
        advance()
        return true
    }

    private fun error(message: String, atLine: Int = line, atCol: Int = col): Nothing =
        throw ParserException("$message at ${atLine + 1}:${atCol + 1}", line = atLine + 1, column = atCol + 1)

    private fun tokenError(message: String): Nothing = error(message, tokenLine, tokenCol)

    // ---------- scanner ----------

    private fun scanToken(): TokenType {
        if (state == State.TEMPLATE) return scanTemplateContent()
        if (isAtEnd()) return EOF
        val c = text[pos]
        return when {
            isWhitespace(c) || isLineTerminator(c) -> scanWhitespace()
            c == '/' -> scanSlash()
            c == '"' || c == '\'' -> scanString(c)
            c == '`' -> {
                advance()
                pushState(State.TEMPLATE)
                BACKTICK
            }
            isAsciiIdentStart(c) -> scanIdentifier()
            isDigit(c) || (c == '.' && isDigit(peek(1))) -> scanNumber()
            // ES2023 HashbangComment: only the first two chars of the source
            c == '#' -> if (pos == 0 && peek(1) == '!') scanLineComment() else scanPrivateName()
            c == '\\' && peek(1) == 'u' -> scanIdentifier()
            c.code > 127 && UnicodeId.isIdStart(codePointAt(pos)) -> scanIdentifier()
            else -> scanOperator()
        }
    }

    private fun codePointAt(i: Int): Int {
        val c = text[i]
        if (c.isHighSurrogate() && i + 1 < length && text[i + 1].isLowSurrogate()) {
            return 0x10000 + ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
        }
        return c.code
    }

    private fun scanWhitespace(): TokenType {
        var newline = false
        while (!isAtEnd()) {
            val c = text[pos]
            when {
                isLineTerminator(c) -> newline = true
                !isWhitespace(c) -> break
            }
            advance()
        }
        return if (newline) WS_LF else WS
    }

    // ---------- comments, slash, regex ----------

    private fun scanSlash(): TokenType {
        advance()
        if (match('/')) return scanLineComment()
        if (match('*')) return scanBlockComment()
        if (regexAllowed) return scanRegex()
        return if (match('=')) SLASH_EQ else SLASH
    }

    /** QUIRK Q202 (fixed): ends at any line terminator, not only LF/CR. */
    private fun scanLineComment(): TokenType {
        while (!isAtEnd() && !isLineTerminator(text[pos])) advance()
        return L_COMMENT
    }

    private fun scanBlockComment(): TokenType {
        while (!isAtEnd()) {
            if (text[pos] == '*' && peek(1) == '/') {
                advance()
                advance()
                return B_COMMENT
            }
            advance()
        }
        tokenError("unterminated comment") // QUIRK Q203 (fixed)
    }

    private fun scanRegex(): TokenType {
        var inClass = false
        while (true) {
            if (isAtEnd() || isLineTerminator(text[pos])) tokenError("unterminated regular expression") // Q203
            val c = advance()
            when {
                c == '\\' -> {
                    if (isAtEnd() || isLineTerminator(text[pos])) tokenError("unterminated regular expression")
                    advance()
                }
                c == '[' -> inClass = true
                c == ']' -> inClass = false
                c == '/' && !inClass -> break
            }
        }
        // flags: IdentifierPartChar*; validated by RegExp
        while (!isAtEnd()) {
            val c = text[pos]
            if (c == '\\') tokenError("invalid regular expression flags")
            if (!isIdentifierPart(codePointAt(pos))) break
            advanceCodePoint()
        }
        return REGEX
    }

    private fun advanceCodePoint() {
        val c = advance()
        if (c.isHighSurrogate() && !isAtEnd() && text[pos].isLowSurrogate()) advance()
    }

    // ---------- strings ----------

    /** QUIRK Q203 (fixed): LF/CR and EOF end the literal with an error; `\x`/`\u` escapes are validated. */
    private fun scanString(quote: Char): TokenType {
        advance()
        while (true) {
            if (isAtEnd()) tokenError("unterminated string literal")
            val c = text[pos]
            when {
                c == quote -> {
                    advance()
                    return if (quote == '"') D_STRING else S_STRING
                }
                c == '\n' || c == '\r' -> tokenError("unterminated string literal")
                c == '\\' -> scanEscape()
                else -> advance()
            }
        }
    }

    /** At `\` in a string literal: validates and consumes the escape sequence. */
    private fun scanEscape() {
        val escLine = line
        val escCol = col
        advance()
        if (isAtEnd()) return
        when (text[pos]) {
            'x' -> {
                if (!isHexDigit(peek(1)) || !isHexDigit(peek(2))) error("invalid hexadecimal escape sequence", escLine, escCol)
                repeat(3) { advance() }
            }
            'u' -> {
                val n = unicodeEscapeLength(text, pos - 1)
                if (n < 0) error("invalid Unicode escape sequence", escLine, escCol)
                repeat(n - 1) { advance() }
            }
            '\r' -> {
                advance()
                if (peek() == '\n') advance()
            }
            else -> advance()
        }
    }

    // ---------- templates ----------

    /**
     * Template text up to the next `` ` `` or `${`. Escapes are not validated here (tagged templates allow
     * invalid ones): see [cookTemplate].
     */
    private fun scanTemplateContent(): TokenType {
        if (isAtEnd()) tokenError("unterminated template literal") // Q203
        val c = text[pos]
        if (c == '`') {
            advance()
            popState()
            closedTemplate = true
            return BACKTICK
        }
        if (c == '$' && peek(1) == '{') {
            advance()
            advance()
            pushState(State.PLACEHOLDER)
            return DOLLAR_L_CURLY
        }
        while (!isAtEnd()) {
            val ch = text[pos]
            if (ch == '`' || (ch == '$' && peek(1) == '{')) break
            advance()
            if (ch == '\\' && !isAtEnd()) advance()
        }
        return T_STRING
    }

    // ---------- numbers ----------

    /**
     * NumericLiteral (§12.9.3) incl. separators, BigInt suffix, legacy octal (`017`) and non-octal decimal
     * (`089`) integers. QUIRK Q203 (fixed): no digits after a radix prefix, `_` after a leading `0`, and an
     * IdentifierStart or digit right after the literal (`3in`, `0b12`) are errors.
     */
    private fun scanNumber(): TokenType {
        val c = text[pos]
        var type = NUMBER
        if (c == '0' && (peek(1) == 'x' || peek(1) == 'X')) {
            type = scanRadix(::isHexDigit, "hexadecimal")
        } else if (c == '0' && (peek(1) == 'b' || peek(1) == 'B')) {
            type = scanRadix({ it == '0' || it == '1' }, "binary")
        } else if (c == '0' && (peek(1) == 'o' || peek(1) == 'O')) {
            type = scanRadix({ it in '0'..'7' }, "octal")
        } else if (c == '0' && isDigit(peek(1))) {
            advance()
            var octal = true
            while (!isAtEnd() && isDigit(text[pos])) {
                if (text[pos] > '7') octal = false
                advance()
            }
            if (peek() == '_') error("numeric separator not allowed here")
            if (!octal) scanDecimalTail(integer = true) // NonOctalDecimalIntegerLiteral: no `n`, caught below
        } else if (c == '0' && peek(1) == '_') {
            advance()
            error("numeric separator not allowed here")
        } else {
            var integer = true
            if (c == '.') {
                advance()
                scanDigits(::isDigit)
                integer = false
            } else {
                scanDigits(::isDigit)
            }
            if (scanDecimalTail(integer) && peek() == 'n') {
                advance()
                type = BIGINT
            }
        }
        val next = if (isAtEnd()) -1 else codePointAt(pos)
        if (next >= 0 && (isDigit(text[pos]) || text[pos] == '\\' || isIdentifierStart(next))) {
            error("identifier starts immediately after numeric literal")
        }
        return type
    }

    /** Optional `.digits` (only when [integer]) and exponent; returns true if still an integer literal. */
    private fun scanDecimalTail(integer: Boolean): Boolean {
        var isInteger = integer
        if (isInteger && peek() == '.') {
            advance()
            isInteger = false
            // `1.` and `1.e3` are DecimalLiterals; `1._5` is not (the `_` then fails as IdentifierStart)
            if (isDigit(peek())) scanDigits(::isDigit)
        }
        if (peek() == 'e' || peek() == 'E') {
            isInteger = false
            advance()
            if (peek() == '+' || peek() == '-') advance()
            if (!isDigit(peek())) error("missing exponent digits")
            scanDigits(::isDigit)
        }
        return isInteger
    }

    private fun scanRadix(isRadixDigit: (Char) -> Boolean, kind: String): TokenType {
        advance()
        advance()
        if (!isRadixDigit(peek())) error("invalid $kind literal")
        scanDigits(isRadixDigit)
        if (peek() == 'n') {
            advance()
            return BIGINT
        }
        return NUMBER
    }

    /** Digits with `_` separators, starting at a digit; `_` must sit between two digits. */
    private fun scanDigits(isDigitChar: (Char) -> Boolean) {
        while (!isAtEnd()) {
            val c = text[pos]
            if (isDigitChar(c)) {
                advance()
            } else if (c == '_') {
                advance()
                if (isAtEnd() || !isDigitChar(text[pos])) error("invalid numeric separator")
            } else {
                break
            }
        }
    }

    // ---------- identifiers ----------

    private fun scanIdentifier(identStart: Int = tokenStart): TokenType {
        var escaped = false
        while (!isAtEnd()) {
            val c = text[pos]
            val start = pos == identStart
            when {
                isAsciiIdentStart(c) || (!start && isDigit(c)) -> advance()
                c == '\\' -> {
                    scanIdentifierEscape(start)
                    escaped = true
                }
                c.code > 127 -> {
                    val cp = codePointAt(pos)
                    if (!(if (start) isIdentifierStart(cp) else isIdentifierPart(cp))) break
                    advanceCodePoint()
                }
                else -> break
            }
        }
        // an escaped keyword is still an IdentifierName; the parser rejects it where a keyword is required
        return if (escaped) IDENT else keywordOrIdent(text.substring(identStart, pos))
    }

    /** `\uHHHH` or `\u{H...}` in an IdentifierName; the code point must itself be identifier material. */
    private fun scanIdentifierEscape(start: Boolean) {
        val n = if (peek(1) == 'u') unicodeEscapeLength(text, pos) else -1
        val cp = if (n < 0) -1 else decodeUnicodeEscape(text, pos)
        if (cp < 0 || !(if (start) isIdentifierStart(cp) else isIdentifierPart(cp))) {
            tokenError("invalid escape sequence in identifier")
        }
        repeat(n) { advance() }
    }

    /** `#` + IdentifierName, one token. */
    private fun scanPrivateName(): TokenType {
        advance()
        if (!isAtEnd()) {
            val c = text[pos]
            if (isAsciiIdentStart(c) || c == '\\' || (c.code > 127 && isIdentifierStart(codePointAt(pos)))) {
                scanIdentifier(identStart = pos)
                return PRIVATE_NAME
            }
        }
        tokenError("unexpected character '#'")
    }

    private fun keywordOrIdent(word: String): TokenType = KEYWORDS[word] ?: IDENT

    // ---------- operators ----------

    private fun scanOperator(): TokenType {
        val c = advance()
        return when (c) {
            '{' -> {
                // nested `{` inside `${...}` must not end the placeholder at its `}`
                if (state == State.PLACEHOLDER) pushState(State.PLACEHOLDER)
                L_CURLY
            }
            '}' -> {
                if (state == State.PLACEHOLDER) popState()
                R_CURLY
            }
            '[' -> L_BRACKET
            ']' -> R_BRACKET
            '(' -> L_PAREN
            ')' -> R_PAREN
            ',' -> COMMA
            ':' -> COLON
            ';' -> SEMI
            '~' -> TILDE
            '.' -> if (peek() == '.' && peek(1) == '.') {
                advance()
                advance()
                DOT_DOT_DOT
            } else {
                DOT
            }
            // `?.` [lookahead ∉ DecimalDigit]: `a?.5:0` is a conditional
            '?' -> when {
                peek() == '.' && !isDigit(peek(1)) -> {
                    advance()
                    QUES_DOT
                }
                match('?') -> if (match('=')) QUES_QUES_EQ else QUES_QUES
                else -> QUES
            }
            '=' -> when {
                match('=') -> if (match('=')) EQ_EQ_EQ else EQ_EQ
                match('>') -> EQ_GT
                else -> EQ
            }
            '<' -> when {
                match('<') -> if (match('=')) LT_LT_EQ else LT_LT
                match('=') -> LT_EQ
                else -> LT
            }
            '>' -> when {
                match('>') -> when {
                    match('>') -> if (match('=')) GT_GT_GT_EQ else GT_GT_GT
                    match('=') -> GT_GT_EQ
                    else -> GT_GT
                }
                match('=') -> GT_EQ
                else -> GT
            }
            '!' -> if (match('=')) (if (match('=')) NOT_EQ_EQ else NOT_EQ) else NOT
            '|' -> when {
                match('|') -> if (match('=')) PIPE_PIPE_EQ else PIPE_PIPE
                match('=') -> PIPE_EQ
                else -> PIPE
            }
            '&' -> when {
                match('&') -> if (match('=')) AMP_AMP_EQ else AMP_AMP
                match('=') -> AMP_EQ
                else -> AMP
            }
            '^' -> if (match('=')) CARET_EQ else CARET
            '+' -> when {
                match('+') -> PLUS_PLUS
                match('=') -> PLUS_EQ
                else -> PLUS
            }
            '-' -> when {
                match('-') -> MINUS_MINUS
                match('=') -> MINUS_EQ
                else -> MINUS
            }
            '*' -> when {
                match('*') -> if (match('=')) STAR_STAR_EQ else STAR_STAR
                match('=') -> STAR_EQ
                else -> STAR
            }
            '%' -> if (match('=')) PERCENT_EQ else PERCENT
            // QUIRK Q200 (fixed): any other char is a SyntaxError (upstream: lenient IDENT fallback)
            else -> tokenError("unexpected character '${describe(c)}'")
        }
    }

    private fun describe(c: Char): String =
        if (c.code in 0x21..0x7E) c.toString() else "\\u" + c.code.toString(16).uppercase().padStart(4, '0')

    companion object {
        /** All tokens of [source] that are not whitespace/comments, ending with EOF; comments attached. */
        fun tokenize(source: Source): List<Token> {
            val lexer = JsLexer(source)
            val list = ArrayList<Token>()
            var comments: MutableList<Token>? = null
            do {
                val token = lexer.nextToken()
                if (token.type.primary) {
                    list.add(token)
                    if (comments != null) {
                        token.comments = comments
                        comments = null
                    }
                } else if (token.type == L_COMMENT || token.type == B_COMMENT) {
                    (comments ?: ArrayList<Token>().also { comments = it }).add(token)
                }
            } while (token.type != EOF)
            return list
        }

        fun tokenize(text: String): List<Token> = tokenize(Source(text))

        /** ReservedWord minus the literals handled as keywords anyway; for escaped-identifier checks. */
        val RESERVED_WORDS: Set<String> = setOf(
            "break", "case", "catch", "class", "const", "continue", "debugger", "default", "delete", "do",
            "else", "enum", "export", "extends", "false", "finally", "for", "function", "if", "import", "in",
            "instanceof", "new", "null", "return", "super", "switch", "this", "throw", "true", "try", "typeof",
            "var", "void", "while", "with",
        )

        private val KEYWORDS: Map<String, TokenType> = mapOf(
            "null" to TokenType.NULL, "true" to TokenType.TRUE, "false" to TokenType.FALSE,
            "function" to TokenType.FUNCTION, "return" to TokenType.RETURN, "try" to TokenType.TRY,
            "catch" to TokenType.CATCH, "finally" to TokenType.FINALLY, "throw" to TokenType.THROW,
            "new" to TokenType.NEW, "var" to TokenType.VAR, "let" to TokenType.LET, "const" to TokenType.CONST,
            "if" to TokenType.IF, "else" to TokenType.ELSE, "typeof" to TokenType.TYPEOF,
            "instanceof" to TokenType.INSTANCEOF, "delete" to TokenType.DELETE, "for" to TokenType.FOR,
            "in" to TokenType.IN, "of" to TokenType.OF, "do" to TokenType.DO, "while" to TokenType.WHILE,
            "switch" to TokenType.SWITCH, "case" to TokenType.CASE, "default" to TokenType.DEFAULT,
            "break" to TokenType.BREAK, "continue" to TokenType.CONTINUE, "void" to TokenType.VOID,
            "class" to TokenType.CLASS, "extends" to TokenType.EXTENDS, "super" to TokenType.SUPER,
        )

        /** ECMAScript LineTerminator (§12.3): LF, CR, LS, PS. */
        fun isLineTerminator(c: Char): Boolean = c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029'

        /** ECMAScript WhiteSpace (§12.2): TAB, VT, FF, ZWNBSP and every Zs code point. */
        fun isWhitespace(c: Char): Boolean = when (c) {
            ' ', '\t', '\u000B', '\u000C', '\u00A0', '\uFEFF', '\u1680', '\u202F', '\u205F', '\u3000' -> true
            else -> c in '\u2000'..'\u200A'
        }

        /** IdentifierStartChar: ID_Start, `$`, `_` (QUIRK Q200 (fixed): Unicode ID_Start, not Java rules). */
        fun isIdentifierStart(cp: Int): Boolean =
            if (cp < 128) isAsciiIdentStart(cp.toChar()) else UnicodeId.isIdStart(cp)

        /** IdentifierPartChar: ID_Continue, `$`, ZWNJ, ZWJ. */
        fun isIdentifierPart(cp: Int): Boolean =
            if (cp < 128) isAsciiIdentStart(cp.toChar()) || isDigit(cp.toChar())
            else cp == 0x200C || cp == 0x200D || UnicodeId.isIdContinue(cp)

        private fun isAsciiIdentStart(c: Char): Boolean =
            c in 'a'..'z' || c in 'A'..'Z' || c == '_' || c == '$'

        private fun isDigit(c: Char): Boolean = c in '0'..'9'

        private fun isHexDigit(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

        /**
         * Length of a well-formed `\uHHHH` / `\u{H...}` (≤ 10FFFF) escape starting at the backslash [at],
         * or -1.
         */
        private fun unicodeEscapeLength(s: String, at: Int): Int {
            fun ch(i: Int) = if (i < s.length) s[i] else '\u0000'
            if (ch(at + 2) == '{') {
                var j = at + 3
                var value = 0
                while (isHexDigit(ch(j))) {
                    value = value * 16 + ch(j).digitToInt(16)
                    if (value > 0x10FFFF) return -1
                    j++
                }
                return if (j > at + 3 && ch(j) == '}') j + 1 - at else -1
            }
            for (k in 2..5) if (!isHexDigit(ch(at + k))) return -1
            return 6
        }

        /** Code point of a well-formed `\u` escape at [at] (see [unicodeEscapeLength]). */
        private fun decodeUnicodeEscape(s: String, at: Int): Int =
            if (s[at + 2] == '{') s.substring(at + 3, s.indexOf('}', at)).toInt(16)
            else s.substring(at + 2, at + 6).toInt(16)

        private fun StringBuilder.appendCodePoint(cp: Int) {
            if (cp < 0x10000) {
                append(cp.toChar())
            } else {
                val v = cp - 0x10000
                append((0xD800 + (v shr 10)).toChar())
                append((0xDC00 + (v and 0x3FF)).toChar())
            }
        }

        /** StringValue of an IdentifierName: its `\u` escapes decoded. */
        fun identifierName(raw: String): String {
            if (raw.indexOf('\\') < 0) return raw
            val sb = StringBuilder(raw.length)
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                if (c == '\\') {
                    val n = unicodeEscapeLength(raw, i)
                    sb.appendCodePoint(decodeUnicodeEscape(raw, i))
                    i += n
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }

        /**
         * StringValue of a string-literal body (quotes stripped), as validated by the lexer: all escapes
         * decoded incl. `\u{...}`, line continuations, legacy octal (`\101`) and `\8`/`\9`.
         * QUIRK Q203 (fixed): upstream kept the backslash of unknown escapes (`'\a'` → `\a`) and lacked
         * `\u{...}`, line continuations and octal escapes.
         */
        fun unescapeStringLiteral(s: String): String = decode(s, template = false)!!

        /**
         * Template value (TV, cooked) of a template-text body; null if it contains an escape that is invalid
         * in templates (legacy octal, `\8`, `\9`, malformed `\x`/`\u`): `undefined` cooked value in tagged
         * templates, SyntaxError in untagged ones (parser). CR and CRLF become LF.
         */
        fun cookTemplate(raw: String): String? = decode(raw, template = true)

        /** Template raw value (TRV): CR and CRLF normalized to LF. */
        fun rawTemplate(raw: String): String =
            if (raw.indexOf('\r') < 0) raw else raw.replace("\r\n", "\n").replace('\r', '\n')

        private fun decode(s: String, template: Boolean): String? {
            if (s.indexOf('\\') < 0 && !(template && s.indexOf('\r') >= 0)) return s
            val sb = StringBuilder(s.length)
            var i = 0
            val n = s.length
            while (i < n) {
                val c = s[i]
                if (c == '\r') { // only reachable in templates: strings cannot contain a raw CR
                    sb.append('\n')
                    i += if (i + 1 < n && s[i + 1] == '\n') 2 else 1
                    continue
                }
                if (c != '\\' || i + 1 >= n) {
                    sb.append(c)
                    i++
                    continue
                }
                val e = s[i + 1]
                i += 2
                when (e) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'v' -> sb.append('\u000B')
                    '\r' -> if (i < n && s[i] == '\n') i++ // line continuation
                    '\n', '\u2028', '\u2029' -> {} // line continuation
                    'x' -> {
                        if (i + 1 >= n || !isHexDigit(s[i]) || !isHexDigit(s[i + 1])) {
                            if (template) return null
                            sb.append('x')
                        } else {
                            sb.append(s.substring(i, i + 2).toInt(16).toChar())
                            i += 2
                        }
                    }
                    'u' -> {
                        val len = unicodeEscapeLength(s, i - 2)
                        if (len < 0) {
                            if (template) return null
                            sb.append('u')
                        } else {
                            sb.appendCodePoint(decodeUnicodeEscape(s, i - 2))
                            i += len - 2
                        }
                    }
                    in '0'..'7' -> {
                        if (e == '0' && (i >= n || !isDigit(s[i]))) {
                            sb.append('\u0000')
                        } else {
                            if (template) return null
                            // LegacyOctalEscapeSequence: greedy, up to 3 digits from 0-3, 2 from 4-7
                            var value = e - '0'
                            val max = if (e <= '3') 2 else 1
                            var k = 0
                            while (k < max && i < n && s[i] in '0'..'7') {
                                value = value * 8 + (s[i] - '0')
                                i++
                                k++
                            }
                            sb.append(value.toChar())
                        }
                    }
                    '8', '9' -> {
                        if (template) return null
                        sb.append(e)
                    }
                    else -> sb.append(e)
                }
            }
            return sb.toString()
        }
    }
}
