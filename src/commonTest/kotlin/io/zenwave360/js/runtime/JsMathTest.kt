// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsMathTest.java. Changed expectations (Q520):
 * `Math.acosh(0.5)` stays NaN; `Math.log2(3)` etc. keep their values. New rows: spec edge cases
 * (`pow(1, Infinity)`, `log2` of powers of two, `-0` results, ToInt32 in `imul` / `clz32`, argument
 * coercion order, `Math.abs()`).
 */
internal class JsMathTest : EvalSupport() {

    private val negativeZero = -0.0

    @Test
    fun arithmetic() {
        assertEquals(8, eval("(1 + 3) * 2"))
        assertEquals(8, eval("2 * (1 + 3)"))
        assertEquals(8, eval("2 ** 3"))
    }

    @Test
    fun special() {
        assertEquals(Double.POSITIVE_INFINITY, eval("5 / 0"))
        assertEquals(0, eval("5 / Infinity"))
        assertEquals(3, eval("true + 2"))
        assertEquals(5, eval("null + 5"))
        assertEquals(Double.NaN, eval("undefined + 5"))
    }

    @Test
    fun divisionSpecial() {
        for (src in listOf(
            "isNaN(0 / 0)", "isNaN(-0 / 0)", "isNaN(0 / -0)", "isNaN(-0 / -0)",
            "isNaN(Infinity / Infinity)", "isNaN(-Infinity / Infinity)", "isNaN(Infinity / -Infinity)",
            "isNaN(NaN / 0)", "isNaN(NaN / 1)", "isNaN(NaN / Infinity)", "isNaN(1 / NaN)",
            "1 / 0 === Infinity", "-1 / 0 === -Infinity", "1 / -0 === -Infinity", "-1 / -0 === Infinity",
            "Object.is(0 / Infinity, 0)", "Object.is(1 / Infinity, 0)", "Object.is(-1 / Infinity, -0)",
            "Object.is(0 / -Infinity, -0)", "Object.is(1 / -Infinity, -0)", "Object.is(-1 / -Infinity, 0)",
            "Infinity / 0 === Infinity", "Infinity / -0 === -Infinity", "Infinity / 2 === Infinity",
            "-Infinity / 2 === -Infinity",
        )) {
            assertEquals(true, eval(src), src)
        }
    }

    @Test
    fun mathApi() {
        assertEquals(kotlin.math.E, eval("Math.E"))
        assertEquals(2.302585092994046, eval("Math.LN10"))
        assertEquals(0.6931471805599453, eval("Math.LN2"))
        assertEquals(1.4426950408889634, eval("Math.LOG2E"))
        assertEquals(0.4342944819032518, eval("Math.LOG10E"))
        assertEquals(kotlin.math.PI, eval("Math.PI"))
        assertEquals(0.7071067811865476, eval("Math.SQRT1_2"))
        assertEquals(1.4142135623730951, eval("Math.SQRT2"))
        assertEquals(5, eval("Math.abs(-5)"))
        assertEquals(kotlin.math.PI, eval("Math.acos(-1)"))
        assertEquals(Double.NaN, eval("Math.acosh(0.5)"))
        assertEquals(1.5667992369724109, eval("Math.acosh(2.5)") as Double, 0.01)
        assertEquals(1.5707963267948966, eval("Math.asin(1)"))
        assertEquals(0.8813735870195429, eval("Math.asinh(1)") as Double, 1e-15)
        assertEquals(0.7853981633974483, eval("Math.atan(1)"))
        assertEquals(1.4056476493802699, eval("Math.atan2(90, 15)"))
        assertEquals(0.5493061443340548, eval("Math.atanh(0.5)") as Double, 0.01)
        assertEquals(4, eval("Math.cbrt(64)"))
        assertEquals(1, eval("Math.ceil(0.95)"))
        assertEquals(22, eval("Math.clz32(1000)"))
        assertEquals(0.5403023058681398, eval("Math.cos(1)"))
        assertEquals(1.543080634815244, eval("Math.cosh(1)") as Double, 1e-15)
        assertEquals(7.38905609893065, eval("Math.exp(2)") as Double, 1e-15)
        assertEquals(1.718281828459045, eval("Math.expm1(1)") as Double, 1e-15)
        assertEquals(5, eval("Math.floor(5.05)"))
        assertEquals(1.3370000123977661, eval("Math.fround(1.337)"))
        assertEquals(13, eval("Math.hypot(5, 12)"))
        assertEquals(-5, eval("Math.imul(0xffffffff, 5)"))
        assertEquals(2.302585092994046, eval("Math.log(10)"))
        assertEquals(5, eval("Math.log10(100000)"))
        assertEquals(0.6931471805599453, eval("Math.log1p(1)"))
        assertEquals(1.584962500721156, eval("Math.log2(3)") as Double, 0.01)
        assertEquals(6, eval("Math.max(3, 6)"))
        assertEquals(3, eval("Math.min(3, 6)"))
        assertEquals(343, eval("Math.pow(7, 3)"))
        assertTrue(eval("Math.random()") is Number)
        assertEquals(1, eval("Math.round(0.9)"))
        assertEquals(negativeZero, eval("Math.sign(-0)"))
        assertEquals(0, eval("Math.sign(0)"))
        assertEquals(1, eval("Math.sign(100)"))
        assertEquals(-1, eval("Math.sign(-20)"))
        assertEquals(0.8414709848078965, eval("Math.sin(1)"))
        assertEquals(1.1752011936438014, eval("Math.sinh(1)") as Double, 1e-15)
        assertEquals(1.4142135623730951, eval("Math.sqrt(2)"))
        assertEquals(1.5574077246549023, eval("Math.tan(1)") as Double, 1e-15)
        assertEquals(0.7615941559557649, eval("Math.tanh(1)") as Double, 1e-15)
        assertEquals(1, eval("Math.trunc(1.9)"))
        assertEquals(-1, eval("Math.trunc(-1.9)"))
        assertEquals(negativeZero, eval("Math.trunc(-0.9)"))
    }

    @Test
    fun rounding() {
        assertEquals(19, eval("Math.round(18.865)"))
        assertEquals(19, eval("Math.round(18.5)"))
        assertEquals(18, eval("Math.round(18.4)"))
        assertEquals(19, eval("Math.round(18.6)"))
        // spec: round half toward +Infinity, not away from zero
        assertEquals(-18, eval("Math.round(-18.5)"))
        assertEquals(-18, eval("Math.round(-18.4)"))
        assertEquals(-19, eval("Math.round(-18.6)"))
        assertEquals(3, eval("Math.round(2.5)"))
        assertEquals(4, eval("Math.round(3.5)"))
        assertEquals(-2, eval("Math.round(-2.5)"))
        assertEquals(-3, eval("Math.round(-3.5)"))
        assertEquals(18, eval("Math.floor(18.865)"))
        assertEquals(18, eval("Math.floor(18.5)"))
        assertEquals(-19, eval("Math.floor(-18.1)"))
        assertEquals(-19, eval("Math.floor(-18.5)"))
        assertEquals(19, eval("Math.ceil(18.1)"))
        assertEquals(19, eval("Math.ceil(18.865)"))
        assertEquals(-18, eval("Math.ceil(-18.1)"))
        assertEquals(-18, eval("Math.ceil(-18.5)"))
        assertEquals(0, eval("Math.round(0.4999999999999999)"))
        assertEquals(0, eval("Math.round(0.49999999999999994)"))
        assertEquals(1, eval("Math.round(0.5)"))
        assertEquals(1, eval("Math.round(0.50000000000000001)"))
        assertEquals(0, eval("Math.round(Number.EPSILON)"))
        assertEquals(negativeZero, eval("Math.round(-Number.EPSILON)"))
    }

    @Test
    fun roundingSpecial() {
        // 18.865 * 100 = 1886.4999999999998 (floating point)
        assertEquals(1886, eval("Math.floor(18.865 * 100 + 0.5)"))
        assertEquals(18.86, eval("Math.floor(18.865 * 100 + 0.5) / 100"))
        assertEquals(1886, eval("Math.round(18.865 * 100)"))
        assertEquals(18.86, eval("Math.round(18.865 * 100) / 100"))
        assertEquals(1887, eval("Math.round(18.865 * 100 + 0.00001)"))
        assertEquals(18.87, eval("Math.round(18.865 * 100 + 0.00001) / 100"))
        assertEquals(1886, eval("Math.floor(18.864 * 100 + 0.5)"))
        assertEquals(18.86, eval("Math.floor(18.864 * 100 + 0.5) / 100"))
        assertEquals(1886, eval("Math.floor(18.8650 * 100 + 0.5)"))
        assertEquals(18.86, eval("Math.floor(18.8650 * 100 + 0.5) / 100"))
        assertEquals(1001, eval("Math.floor(10.005 * 100 + 0.5)"))
        assertEquals(10.01, eval("Math.floor(10.005 * 100 + 0.5) / 100"))
    }

    @Test
    fun numberEpsilon() {
        assertEquals(2.220446049250313e-16, eval("Number.EPSILON"))
        assertEquals(1.0000000000000002, eval("1 + Number.EPSILON"))
        assertEquals(1, eval("1 + Number.EPSILON / 2"))
    }

    @Test
    fun halfRoundUp() {
        val e = Engine()
        e.eval(
            """
            function roundHalfUp(value, places) {
                if (typeof places !== 'number') {
                    places = 0;
                }
                const multiplier = Math.pow(10, places);
                const epsilon = Math.pow(10, - (places + 5));
                return Math.floor((value + epsilon) * multiplier + 0.5) / multiplier;
            }
            """.trimIndent(),
        )
        assertEquals(1886.4999999999998, e.eval("18.865 * 100"))
        assertEquals(2.220446049250313e-16, e.eval("Number.EPSILON"))
        assertEquals(18.865, e.eval("18.865 + Number.EPSILON"))
        val cases = listOf(
            "roundHalfUp(1.5)" to 2, "roundHalfUp(2.5)" to 3, "roundHalfUp(2.4)" to 2, "roundHalfUp(2.6)" to 3,
            "roundHalfUp(-1.5)" to -1, "roundHalfUp(-2.5)" to -2, "roundHalfUp(-2.4)" to -2, "roundHalfUp(-2.6)" to -3,
            "roundHalfUp(18.865, 2)" to 18.87, "roundHalfUp(18.8650, 2)" to 18.87, "roundHalfUp(18.864, 2)" to 18.86,
            "roundHalfUp(18.866, 2)" to 18.87, "roundHalfUp(10.005, 2)" to 10.01, "roundHalfUp(1.005, 2)" to 1.01,
            "roundHalfUp(0.005, 2)" to 0.01, "roundHalfUp(1.25, 1)" to 1.3, "roundHalfUp(1.35, 1)" to 1.4,
            "roundHalfUp(1.45, 1)" to 1.5, "roundHalfUp(1.2355, 3)" to 1.236, "roundHalfUp(1.2345, 3)" to 1.235,
            "roundHalfUp(1.2349, 3)" to 1.235, "roundHalfUp(18.5, 0)" to 19, "roundHalfUp(18.865, 0)" to 19,
            "roundHalfUp(18.4, 0)" to 18, "roundHalfUp(0.004, 2)" to 0, "roundHalfUp(0.006, 2)" to 0.01,
            "roundHalfUp(1234567.885, 2)" to 1234567.89, "roundHalfUp(1234567.884, 2)" to 1234567.88,
        )
        for ((src, expected) in cases) assertEquals(expected, e.eval(src), src)
    }

    // ---- built-in property descriptors

    @Test
    fun methodsHaveOwnLengthAndName() {
        assertEquals(true, eval("Math.abs.length === 1"))
        assertEquals(true, eval("Math.abs.name === 'abs'"))
        assertEquals(true, eval("Math.abs.hasOwnProperty('length')"))
        assertEquals(true, eval("Math.abs.hasOwnProperty('name')"))
        assertEquals(true, eval("Math.abs === Math.abs"))
        assertEquals(true, eval("Math.max.length === 2 && Math.hypot.length === 2 && Math.random.length === 0"))
    }

    @Test
    fun methodDescriptors() {
        assertEquals(
            true,
            eval(
                "var d = Object.getOwnPropertyDescriptor(Math, 'cos');" +
                    " typeof d.value === 'function' && d.writable === true && d.enumerable === false && d.configurable === true",
            ),
        )
        assertEquals(
            true,
            eval(
                "var d = Object.getOwnPropertyDescriptor(Math.cos, 'length');" +
                    " d.value === 1 && d.writable === false && d.enumerable === false && d.configurable === true",
            ),
        )
    }

    @Test
    fun constantsAreNonWritable() {
        assertEquals(
            true,
            eval(
                "var d = Object.getOwnPropertyDescriptor(Math, 'PI');" +
                    " d.writable === false && d.enumerable === false && d.configurable === false",
            ),
        )
        assertEquals(true, eval("Math.PI = 99; Math.PI > 3.14 && Math.PI < 3.15"))
    }

    @Test
    fun deleteIntrinsicTombstone() {
        assertEquals(true, eval("delete Math.abs; Math.abs === undefined && !Math.hasOwnProperty('abs')"))
        assertEquals(true, eval("delete Math.PI; Math.PI > 3.14 && Math.hasOwnProperty('PI')"))
    }

    @Test
    fun reassignAfterDeleteClearsTombstone() {
        assertEquals(42, eval("delete Math.abs; Math.abs = 42; Math.abs"))
        assertEquals(true, eval("delete Math.cos; Math.cos = 'x'; Math.hasOwnProperty('cos')"))
    }

    // ---- spec edge cases (Q520)

    @Test
    fun powEdgeCases() {
        assertEquals(Double.NaN, eval("Math.pow(1, Infinity)"))
        assertEquals(Double.NaN, eval("Math.pow(-1, -Infinity)"))
        assertEquals(Double.NaN, eval("Math.pow(1, NaN)"))
        assertEquals(Double.NaN, eval("1 ** Infinity"))
        assertEquals(1, eval("Math.pow(NaN, 0)"))
        assertEquals(1, eval("Math.pow(0, -0)"))
        assertEquals(Double.POSITIVE_INFINITY, eval("Math.pow(0, -1)"))
        assertEquals(Double.NEGATIVE_INFINITY, eval("Math.pow(-0, -1)"))
        assertEquals(Double.POSITIVE_INFINITY, eval("Math.pow(2, Infinity)"))
        assertEquals(0, eval("Math.pow(2, -Infinity)"))
        assertEquals(1024, eval("Math.pow(2, 10)"))
    }

    @Test
    fun log2IsExactForPowersOfTwo() {
        assertEquals(3, eval("Math.log2(8)"))
        assertEquals(-3, eval("Math.log2(0.125)"))
        assertEquals(10, eval("Math.log2(1024)"))
        assertEquals(true, eval("Math.log2(Number.MAX_VALUE) > 1023"))
        assertEquals(Double.NEGATIVE_INFINITY, eval("Math.log2(0)"))
        assertEquals(Double.NaN, eval("Math.log2(-1)"))
        assertEquals(Double.POSITIVE_INFINITY, eval("Math.log2(Infinity)"))
    }

    @Test
    fun signedZerosAndSpecials() {
        assertEquals(true, eval("Object.is(Math.round(-0), -0)"))
        assertEquals(true, eval("Object.is(Math.ceil(-0.5), -0)"))
        assertEquals(true, eval("Object.is(Math.floor(-0), -0)"))
        assertEquals(true, eval("Object.is(Math.max(-0, 0), 0) && Object.is(Math.min(0, -0), -0)"))
        assertEquals(true, eval("Object.is(Math.abs(-0), 0)"))
        assertEquals(true, eval("Object.is(Math.asinh(-0), -0) && Object.is(Math.atanh(-0), -0) && Object.is(Math.sqrt(-0), -0)"))
        assertEquals(Double.NEGATIVE_INFINITY, eval("Math.asinh(-Infinity)"))
        assertEquals(Double.POSITIVE_INFINITY, eval("Math.atanh(1)"))
        assertEquals(Double.NaN, eval("Math.atanh(1.5)"))
        assertEquals(Double.NaN, eval("Math.max(1, NaN, 3)"))
        assertEquals(Double.NEGATIVE_INFINITY, eval("Math.max()"))
        assertEquals(Double.POSITIVE_INFINITY, eval("Math.min()"))
        assertEquals(Double.NaN, eval("Math.abs()"))
        assertEquals(Double.NaN, eval("Math.abs('x')"))
        assertEquals(5, eval("Math.abs('-5')"))
        assertEquals(Double.POSITIVE_INFINITY, eval("Math.hypot(NaN, Infinity)"))
        assertEquals(Double.NaN, eval("Math.hypot(NaN, 1)"))
        assertEquals(0, eval("Math.hypot()"))
        assertEquals(5, eval("Math.hypot(-5)"))
        assertEquals(7, eval("Math.hypot(2, 3, 6)"))
    }

    @Test
    fun int32Conversions() {
        assertEquals(32, eval("Math.clz32(0)"))
        assertEquals(32, eval("Math.clz32(NaN)"))
        assertEquals(0, eval("Math.clz32(-1)"))
        assertEquals(31, eval("Math.clz32(1)"))
        assertEquals(0, eval("Math.clz32(4294967296 + 2147483648)"))
        assertEquals(32, eval("Math.clz32(4294967296)"))
        assertEquals(1, eval("Math.imul(1, 1)"))
        assertEquals(-2147483648, eval("Math.imul(65536, 32768)"))
        assertEquals(0, eval("Math.imul(4294967296, 5)"))
        assertEquals(-5, eval("Math.imul(-1, 5)"))
        assertEquals(0, eval("Math.imul()"))
    }

    @Test
    fun frounds() {
        assertEquals(5.5, eval("Math.fround(5.5)"))
        assertEquals(5.050000190734863, eval("Math.fround(5.05)"))
        assertEquals(Double.POSITIVE_INFINITY, eval("Math.fround(1e40)"))
        assertEquals(Double.NaN, eval("Math.fround()"))
        assertEquals(true, eval("Object.is(Math.fround(-0), -0)"))
    }

    @Test
    fun argumentsAreCoercedLeftToRightAndThrowsPropagate() {
        assertEquals(
            "a,b",
            eval("var log = []; Math.max({valueOf(){log.push('a'); return NaN}}, {valueOf(){log.push('b'); return 1}}); log.join()"),
        )
        assertEquals(
            "boom",
            eval("var r; try { Math.abs({valueOf(){ throw new Error('boom') }}) } catch (e) { r = e.message } r"),
        )
        assertEquals(
            "TypeError",
            eval("var r; try { Math.abs(Symbol()) } catch (e) { r = e.name } r"),
        )
    }

    @Test
    fun randomIsInUnitInterval() {
        assertEquals(true, eval("var ok = true; for (var i = 0; i < 100; i++) { var r = Math.random(); if (!(r >= 0 && r < 1)) ok = false } ok"))
    }

    @Test
    fun toStringTagAndTypeof() {
        assertEquals("[object Math]", eval("Object.prototype.toString.call(Math)"))
        assertEquals("object", eval("typeof Math"))
        assertEquals(true, eval("Object.getPrototypeOf(Math) === Object.prototype"))
        assertEquals("function", eval("typeof Math.abs"))
        assertEquals("TypeError", eval("var r; try { new Math.abs() } catch (e) { r = e.name } r"))
    }

    @Test
    fun enginesDoNotShareMath() {
        eval("Math.abs = 1")
        assertEquals("function", Engine().eval("typeof Math.abs"))
    }
}
