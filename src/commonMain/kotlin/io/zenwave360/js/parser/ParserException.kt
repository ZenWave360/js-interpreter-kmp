// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

/**
 * Lexical or syntax error (an ECMAScript early `SyntaxError`).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/ParserException.java
 */
internal class ParserException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
