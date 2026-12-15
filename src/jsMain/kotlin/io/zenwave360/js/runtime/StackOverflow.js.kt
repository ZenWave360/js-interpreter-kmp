// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/** A native `RangeError` (V8: "Maximum call stack size exceeded"; SpiderMonkey: "too much recursion"). */
internal actual fun isStackOverflow(t: Throwable): Boolean {
    if (t is Exception) return false // Kotlin exceptions (incl. JsErrorException) are never the overflow
    val native: dynamic = t
    val name = native.name as? String
    val message = t.message ?: ""
    return (name == "RangeError" || name == "InternalError") &&
        (message.contains("call stack") || message.contains("too much recursion"))
}

/** Kotlin/JS: no class initialization that an overflow could poison. */
internal actual val classInitCanFailOnOverflow: Boolean = false

/** Kotlin/JS: a real overflow is a catchable `RangeError`. */
internal actual val platformMaxCallDepth: Int = 0
