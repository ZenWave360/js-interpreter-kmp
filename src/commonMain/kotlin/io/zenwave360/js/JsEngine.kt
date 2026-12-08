// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

import io.zenwave360.js.parser.ParserException
import io.zenwave360.js.runtime.Engine
import kotlin.jvm.JvmOverloads

/**
 * A sandboxed JavaScript engine (D38: no I/O, timers or host access unless the host injects it).
 * Each engine is one realm with its own globals; it is single-threaded, separate engines may run in
 * parallel. Every failure surfaces as a [JsException] ([JsBudgetExceededException] when a budget runs
 * out).
 *
 * Host conversion of results (J.017): `undefined` -> `null`, numbers / strings / booleans as is.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/Engine.java (host-facing part).
 */
public class JsEngine {

    private val engine = Engine()

    /** Loop iterations + function calls allowed per [eval]; 0 (default) = unlimited. */
    public var maxSteps: Long
        get() = engine.maxSteps
        set(value) {
            require(value >= 0) { "maxSteps must be >= 0" }
            engine.maxSteps = value
        }

    /** Wall-clock budget per [eval] in milliseconds; 0 (default) = unlimited. */
    public var timeoutMillis: Long
        get() = engine.timeoutMillis
        set(value) {
            require(value >= 0) { "timeoutMillis must be >= 0" }
            engine.timeoutMillis = value
        }

    /**
     * Evaluates [source] as a script in this engine's global scope and returns its completion value.
     * [sourceName] names the script in errors (`JsException.sourceName`, stack frames).
     */
    @JvmOverloads
    public fun eval(source: String, sourceName: String = "<eval>"): Any? {
        try {
            return engine.eval(source, sourceName)
        } catch (e: ParserException) {
            throw JsException(
                e.message ?: "SyntaxError", e, "SyntaxError", e.message?.substringBefore('\n'), sourceName, e.line, e.column,
            )
        }
    }
}
