// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

/**
 * Lexical or syntax error (an ECMAScript early `SyntaxError`).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/ParserException.java
 */
internal class ParserException(
    message: String,
    cause: Throwable? = null,
    /** 1-based position of the offending token, 0 when unknown. */
    val line: Int = 0,
    val column: Int = 0,
) : RuntimeException(message, cause)
