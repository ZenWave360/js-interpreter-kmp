// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsEngine
import io.zenwave360.js.JsException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Kotlin/Native: [NATIVE_MAX_CALL_DEPTH] caps recursion even with `maxCallDepth = 0` (an overflow would kill the process). */
class NativeCallDepthTest {
    @Test
    fun hardCapIsARangeError() {
        val e = JsEngine()
        e.maxCallDepth = 0
        e.eval("function r(n) { return n == 0 ? 0 : 1 + r(n - 1); }")
        assertEquals(NATIVE_MAX_CALL_DEPTH - 1, e.call("r", NATIVE_MAX_CALL_DEPTH - 1))
        val ex = assertFailsWith<JsException> { e.call("r", 100_000) }
        assertEquals("RangeError", ex.jsErrorName)
        e.maxCallDepth = 10_000
        assertEquals("RangeError", assertFailsWith<JsException> { e.call("r", NATIVE_MAX_CALL_DEPTH) }.jsErrorName)
    }
}
