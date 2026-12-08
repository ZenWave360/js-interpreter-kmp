// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsScalarsTest.java. Changed expectation (Q513):
 * `toFixed(1.005, 2)` is `"1.00"` (the exact binary value is below 1.005). `theInstalledMethodsDelegate`
 * is split: the `Math.round` row is in JsonMathRowsTest (J.013).
 */
internal class JsScalarsTest {

    @Test
    fun roundIsTheSpecCasesNotFloorOfXPlusHalf() {
        assertEquals(0.0, JsScalars.round(0.0))
        assertEquals(3.0, JsScalars.round(3.0))
        // the ulp is already 1 here, so x + 0.5 would advance the value
        assertEquals(4503599627370497.0, JsScalars.round(4503599627370497.0))
        assertEquals(0.0, JsScalars.round(0.49999999999999994))
        assertEquals(0.0, JsScalars.round(0.1))
        assertEquals(1.0, JsScalars.round(0.5))
        assertEquals(-0.0, JsScalars.round(-0.5))
        assertEquals(Double.NEGATIVE_INFINITY, 1 / JsScalars.round(-0.5), "-0.5 rounds to -0")
        assertEquals(-0.0, JsScalars.round(-0.1))
        assertEquals(3.0, JsScalars.round(2.5))
        assertEquals(-1.0, JsScalars.round(-1.5), "round half toward +Infinity")
        assertEquals(-2.0, JsScalars.round(-2.5))
        assertTrue(JsScalars.round(Double.NaN).isNaN())
        assertEquals(Double.POSITIVE_INFINITY, JsScalars.round(Double.POSITIVE_INFINITY))
    }

    @Test
    fun toFixedFormatsAndRangeChecks() {
        assertEquals("1", JsScalars.toFixed(1.0, 0))
        assertEquals("1.00", JsScalars.toFixed(1.0, 2))
        assertEquals("1.00", JsScalars.toFixed(1.005, 2))
        assertEquals("1.01", JsScalars.toFixed(1.0051, 2))
        assertEquals("1e+21", JsScalars.toFixed(1e21, 2))
        val e = assertFailsWith<JsErrorException> { JsScalars.toFixed(1.0, 101) }
        assertTrue(e.jsMessage!!.contains("toFixed() digits argument must be between 0 and 100"), e.jsMessage)
        assertFailsWith<JsErrorException> { JsScalars.toFixed(1.0, -1) }
    }

    @Test
    fun theInstalledMethodsDelegate() {
        assertEquals("1.00", Engine().eval("(1).toFixed(2)"))
    }
}
