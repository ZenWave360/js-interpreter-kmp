// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

/**
 * A script failure seen by the host: an uncaught JS throw, an engine-raised JS error (`TypeError`,
 * `ReferenceError`, ...), or an early `SyntaxError` while parsing.
 *
 * [message] is the host-facing text (framed for logs); [jsMessage] is what `e.message` reads inside a
 * JS `catch` (for a thrown non-error value: its string form). [sourceName] / [line] / [column] locate
 * the failure (1-based; 0 when unknown): the authored `throw`, else the innermost statement that
 * failed, else the parse error position.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/EngineException.java (public part; the authored-
 * throw details stay internal).
 */
public open class JsException internal constructor(
    message: String,
    cause: Throwable?,
    /** JS error name (`TypeError`, `SyntaxError`, a user `name`, the thrower's `constructor.name`), `null` for non-JS origin. */
    public val jsErrorName: String?,
    /** Unframed JS-side message, `null` when there is none. */
    public val jsMessage: String?,
    /** Source name given to `eval` (default `<eval>`). */
    public val sourceName: String?,
    /** 1-based line, 0 when unknown. */
    public val line: Int,
    /** 1-based column, 0 when unknown. */
    public val column: Int,
) : RuntimeException(message, cause)

/**
 * The step or time budget of a [JsEngine] ran out. JS `try`/`catch`/`finally` cannot intercept it.
 * Located (`sourceName` / `line` / `column`) at the innermost statement running when it ran out.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/EngineInterruptedException.java (thread-interrupt
 * cancellation replaced by budgets, D38; `EngineTimeoutException` = async drain cap, dropped).
 */
public class JsBudgetExceededException internal constructor(
    message: String,
    sourceName: String? = null,
    line: Int = 0,
    column: Int = 0,
) : JsException(message, null, null, message, sourceName, line, column)
