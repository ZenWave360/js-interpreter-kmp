// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

/**
 * Engine entry point (stub until J.009). The test262 runner (J.001) is written against this contract.
 *
 * Upstream: karate-v2 `karate-js/src/main/java/io/karatelabs/js/Engine.java`
 */
internal class JsEngine {
    /** Evaluates [source] as a script in this engine's global scope; returns the completion value. */
    fun eval(source: String): Any? = TODO("J.009: engine")

    companion object {
        /**
         * Name of the JS error ([error] thrown by [eval]), e.g. `SyntaxError`, `TypeError`, `Test262Error`
         * (the thrown value's `constructor.name`); null if [error] is not a JS throw (engine bug).
         */
        fun errorName(@Suppress("UNUSED_PARAMETER") error: Throwable): String? = null
    }
}
