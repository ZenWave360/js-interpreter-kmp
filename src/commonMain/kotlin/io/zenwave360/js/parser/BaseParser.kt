// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

import io.zenwave360.js.parser.TokenType.EOF

/**
 * Token cursor and tree builder under [JsParser][NodeType] (J.004): a stack of open nodes with the token
 * position at which each was entered. [enter] opens a node, [exit] closes it and attaches it to its parent
 * on success or rewinds the cursor on failure (backtracking). Also: restricted-production / ASI helpers
 * ([noLineTerminatorBefore], [lineTerminatorBetween]), error construction with [AsiHint]/[StrayQuoteHint]
 * hints, and optional error recovery ([SyntaxError] list instead of throwing).
 *
 * [tokens] are the primary tokens of [source] ending with EOF, as returned by [JsLexer.tokenize].
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/BaseParser.java (`EnumSet`/array overloads folded
 * into [TokenSet]; no stderr echo of file errors).
 */
internal abstract class BaseParser protected constructor(
    protected val source: Source,
    protected val tokens: List<Token>,
    protected val errorRecoveryEnabled: Boolean,
) {

    protected enum class Shift { NONE, LEFT, RIGHT }

    private val size = tokens.size

    protected var position = 0
        private set

    // stack of open nodes (index 0 = ROOT) and the cursor position each was entered at
    private var stackPointer = 1
    private val positionStack = IntArray(MAX_DEPTH)
    private val nodeStack = arrayOfNulls<Node>(MAX_DEPTH)

    private val _errors = ArrayList<SyntaxError>()
    private var lastRecoveryPosition = -1

    private var cachedPeek: Token = Token.EMPTY
    private var cachedPeekPos = -1

    init {
        nodeStack[0] = Node(NodeType.ROOT)
    }

    private fun top(): Node = nodeStack[stackPointer - 1]!!

    /** Innermost open node. */
    protected fun markerNode(): Node = top()

    /** True if the node that opened the current one is of [type]. */
    protected fun isCallerType(type: NodeType): Boolean = stackPointer >= 2 && nodeStack[stackPointer - 2]!!.type == type

    override fun toString(): String = buildString {
        val start = maxOf(0, position - 7)
        val end = minOf(position + 7, size)
        for (i in start until end) {
            if (i == 0) append("| ")
            if (i == position) append(">>")
            append(tokens[i])
            append(' ')
        }
        if (position == size) append(">>")
        append("|")
        append("\ncurrent node: ")
        if (stackPointer >= 3) append(nodeStack[stackPointer - 3]!!.type).append(" >> ")
        if (stackPointer >= 2) append(nodeStack[stackPointer - 2]!!.type).append(" >> ")
        append('[').append(top().type).append(']')
    }

    // ========== Errors ==========

    /** Record (recovery mode) or throw a [ParserException] with position, parser state and hints. */
    protected fun error(message: String) {
        val token = peekToken()
        if (errorRecoveryEnabled) {
            _errors += SyntaxError(token, message)
            return
        }
        val hint = AsiHint.forFailure(tokens, position) ?: StrayQuoteHint.forFailure(tokens, position)
        throw ParserException(
            message + "\n" + token.positionDisplay + " " + token + "\nparser state: " + this +
                (if (hint == null) "" else "\n$hint"),
            line = token.line + 1,
            column = token.col + 1,
        )
    }

    /** Like [error] for a token other than the current one (no hints, no parser state). */
    protected fun errorAt(token: Token, message: String) {
        if (errorRecoveryEnabled) {
            _errors += SyntaxError(token, message)
            return
        }
        throw ParserException(message + "\n" + token.positionDisplay + " " + token, line = token.line + 1, column = token.col + 1)
    }

    protected fun error(vararg expected: NodeType) {
        if (errorRecoveryEnabled) {
            _errors += SyntaxError(peekToken(), "expected: ${expected.toList()}", expected[0])
            return
        }
        error("expected: ${expected.toList()}")
    }

    protected fun error(vararg expected: TokenType) {
        if (errorRecoveryEnabled) {
            _errors += SyntaxError(peekToken(), "expected: ${expected.toList()}")
            return
        }
        error("expected: ${expected.toList()}")
    }

    /** Syntax errors collected so far (recovery mode only). */
    val errors: List<SyntaxError> get() = _errors

    val hasErrors: Boolean get() = _errors.isNotEmpty()

    /**
     * Skip tokens until one of [recoveryTokens] (left unconsumed) or EOF. Called twice from the same position
     * it first consumes one token, so recovery loops always make progress.
     * @return true if a recovery token was found, false if EOF was reached
     */
    protected fun recoverTo(vararg recoveryTokens: TokenType): Boolean {
        if (position == lastRecoveryPosition && peek() != EOF) consumeNext()
        lastRecoveryPosition = position
        val recoverySet = tokenSetOf(*recoveryTokens)
        while (true) {
            val current = peek()
            if (current == EOF || current in recoverySet) return current != EOF
            consumeNext()
        }
    }

    /** Consume [token] if present, else record the error; true if consumed or in recovery mode. */
    protected fun consumeSoft(token: TokenType): Boolean {
        if (consumeIf(token)) return true
        error(token)
        return errorRecoveryEnabled // otherwise error() threw
    }

    /** [exit] that keeps incomplete nodes: the node is attached to its parent even if incomplete. */
    protected fun exitSoft(): Boolean = exit(true, false, Shift.NONE)

    // ========== Enter / exit ==========

    private fun push(type: NodeType) {
        // QUIRK Q205 (fixed): upstream capped nesting at 128 stack entries (~25 nested objects/parens).
        if (stackPointer >= MAX_DEPTH) throw ParserException("too much recursion")
        positionStack[stackPointer] = position
        nodeStack[stackPointer] = Node(type)
        stackPointer++
    }

    protected fun enter(type: NodeType) = push(type)

    /** Open [type] and consume the current token if it is [token]; false (nothing done) otherwise. */
    protected fun enter(type: NodeType, token: TokenType): Boolean {
        if (peek() != token) return false
        push(type)
        consumeNext()
        return true
    }

    protected fun enter(type: NodeType, tokens: TokenSet): Boolean = enterIf(type, tokens)

    /** Like [enter] with a set; a null [tokens] opens the node without consuming anything. */
    protected fun enterIf(type: NodeType, tokens: TokenSet?): Boolean {
        if (tokens != null && peek() !in tokens) return false
        push(type)
        if (tokens != null) consumeNext()
        return true
    }

    protected fun exit(): Boolean = exit(true, false, Shift.NONE)

    protected fun exit(result: Boolean, mandatory: Boolean): Boolean = exit(result, mandatory, Shift.NONE)

    protected fun exit(shift: Shift) {
        exit(true, false, shift)
    }

    private fun exit(result: Boolean, mandatory: Boolean, shift: Shift): Boolean {
        val node = top()
        if (mandatory && !result) error(node.type)
        if (result) {
            val parent = nodeStack[stackPointer - 2]!!
            when (shift) {
                Shift.LEFT -> {
                    node.addFirst(parent.removeFirst()) // previous sibling becomes the first child
                    parent.add(node)
                }
                Shift.NONE -> parent.add(node)
                Shift.RIGHT -> {
                    val prevSibling = parent.removeFirst()
                    if (prevSibling.type == node.type) {
                        // right-associative: (a op (b op c))
                        val newNode = Node(node.type)
                        parent.add(newNode)
                        newNode.add(prevSibling[0]) // prev lhs
                        newNode.add(prevSibling[1]) // operator
                        val newRhs = Node(node.type)
                        newNode.add(newRhs)
                        newRhs.add(prevSibling[2]) // prev rhs becomes current lhs
                        newRhs.add(node[0]) // operator
                        newRhs.add(node[1]) // current rhs
                    } else {
                        node.addFirst(prevSibling)
                        parent.add(node)
                    }
                }
            }
        } else {
            position = positionStack[stackPointer - 1]
        }
        stackPointer--
        nodeStack[stackPointer] = null
        return result
    }

    // ========== Cursor ==========

    protected fun peek(): TokenType = peekToken().type

    protected fun peekToken(): Token {
        if (cachedPeekPos != position) {
            cachedPeekPos = position
            cachedPeek = if (position == size) Token.EMPTY else tokens[position]
        }
        return cachedPeek
    }

    protected fun consume(token: TokenType) {
        if (!consumeIf(token)) error(token)
    }

    protected fun consumeIf(token: TokenType): Boolean {
        if (!peekIf(token)) return false
        consumeNext()
        return true
    }

    /** Consume the current token if it is in [tokens]. */
    protected fun anyOf(tokens: TokenSet): Boolean {
        if (peek() !in tokens) return false
        consumeNext()
        return true
    }

    protected fun peekIf(token: TokenType): Boolean = peek() == token

    protected fun peekAnyOf(tokens: TokenSet): Boolean = peek() in tokens

    /** Type of the last token consumed into the current node. */
    protected fun lastConsumed(): TokenType = top().last().token.type

    protected fun lastConsumedText(): String = top().last().token.text

    /**
     * Is there NO LineTerminator between the token just consumed (the last token of the current node) and the
     * next one? For the ECMAScript restricted productions: `return`/`throw`, `break`/`continue` before a
     * label, postfix `++`/`--`, `=>`, and ASI. For a preceding expression rather than a keyword (postfix),
     * the right token is found because [Node.lastToken] recurses to it.
     */
    protected fun noLineTerminatorBefore(): Boolean {
        val next = peekToken()
        return next === Token.EMPTY || !lineTerminatorBetween(top().lastToken, next)
    }

    protected fun consumeNext() {
        top().add(Node(next()))
    }

    protected fun next(): Token = if (position == size) Token.EMPTY else tokens[position++]

    companion object {
        private const val MAX_DEPTH = 1024

        /**
         * True if a LineTerminator appears in the source between the end of [tok] and the start of the next
         * primary token: forward-looking [noLineTerminatorBefore] for callers holding a token.
         */
        internal fun lineTerminatorFollows(tok: Token): Boolean {
            val next = tok.nextPrimary
            return next != null && lineTerminatorBetween(tok, next)
        }

        /**
         * The single LineTerminator scanner. Reads the SOURCE between the two tokens, not line numbers: a lone
         * CR and U+2028/U+2029 are LineTerminators, a newline inside a block comment terminates a statement
         * per spec, and a comment between the newline and the next token hides a WS_LF from single-token
         * lookback. The gap is normally one character.
         */
        internal fun lineTerminatorBetween(last: Token, next: Token): Boolean {
            val text = last.source.text
            val from = minOf(last.pos + last.length, text.length)
            val to = minOf(next.pos, text.length)
            for (i in from until to) if (JsLexer.isLineTerminator(text[i])) return true
            return false
        }
    }
}
