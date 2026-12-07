package com.asyncapi.kmp.jsinterpreter.parser

/**
 * Recoverable syntax error collected during error-tolerant parsing (editor-style, incomplete source).
 * [ParserException] is the fatal counterpart. [line] and [column] are 1-based.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/SyntaxError.java
 */
internal class SyntaxError(val token: Token, val message: String, val expected: NodeType? = null) {

    val line: Int get() = token.line + 1

    val column: Int get() = token.col + 1

    val offset: Int get() = token.pos

    override fun toString(): String = "[$line:$column] $message"
}
