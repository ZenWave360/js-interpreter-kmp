package com.asyncapi.kmp.jsinterpreter.parser

/**
 * Lexical or syntax error (an ECMAScript early `SyntaxError`).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/ParserException.java
 */
internal class ParserException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
