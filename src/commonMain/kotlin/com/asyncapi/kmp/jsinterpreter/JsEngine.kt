package com.asyncapi.kmp.jsinterpreter

/**
 * Engine entry point (stub until J.004). The test262 runner (J.001) is written against this contract.
 *
 * Upstream: karate-v2 `karate-js/src/main/java/io/karatelabs/js/Engine.java`
 */
internal class JsEngine {
    /** Evaluates [source] as a script in this engine's global scope; returns the completion value. */
    fun eval(source: String): Any? = TODO("J.004: interpreter core")

    companion object {
        /**
         * Name of the JS error ([error] thrown by [eval]), e.g. `SyntaxError`, `TypeError`, `Test262Error`
         * (the thrown value's `constructor.name`); null if [error] is not a JS throw (engine bug).
         */
        fun errorName(@Suppress("UNUSED_PARAMETER") error: Throwable): String? = null
    }
}
