// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/TermsTest.java (`testTruthy`, `testHex`), plus
 * direct tests of the conversions and operators that upstream covers through scripts (EvalTest,
 * JsNumberTest, ...; those need the interpreter and are ported with J.008/J.012).
 */
class TermsTest {

    private val nan = Double.NaN

    private fun d(o: Any?): Double = (o as Number).toDouble()

    private fun assertNum(expected: Double, actual: Any?, message: String? = null) {
        val a = d(actual)
        if (expected.isNaN()) assertTrue(a.isNaN(), message ?: "expected NaN got $a")
        else assertEquals(expected.toRawBits(), a.toRawBits(), message ?: "expected $expected got $a")
    }

    private fun method(name: String, f: () -> Any?) = JsBuiltinMethod(name, 0) { _, _ -> f() }

    /** A JS object whose `valueOf`/`toString` are the given host lambdas. */
    private fun objWith(valueOf: (() -> Any?)? = null, toString: (() -> Any?)? = null): JsObject {
        val o = JsObject()
        if (valueOf != null) o.put("valueOf", method("valueOf", valueOf))
        if (toString != null) o.put("toString", method("toString", toString))
        return o
    }

    /** A JS object whose `valueOf`/`toString` throw (set the context's pending error). */
    private fun throwing(name: String): JsObject {
        val o = JsObject()
        o.put(name, JsBuiltinMethod(name, 0) { c, _ ->
            (c as CoreContext).stopAndThrow("boom")
            null
        })
        return o
    }

    @Test
    fun testTruthy() {
        assertTrue(Terms.isTruthy(true))
        assertFalse(Terms.isTruthy(false))
        assertFalse(Terms.isTruthy(null))
        assertFalse(Terms.isTruthy(Terms.UNDEFINED))
        assertFalse(Terms.isTruthy(""))
        assertFalse(Terms.isTruthy(0))
        assertFalse(Terms.isTruthy(-0))
        assertFalse(Terms.isTruthy(0.0))
        assertFalse(Terms.isTruthy(-0.0))
        assertFalse(Terms.isTruthy(Double.NaN))
        assertTrue(Terms.isTruthy(1))
        assertTrue(Terms.isTruthy(100))
        assertTrue(Terms.isTruthy(" "))
        assertTrue(Terms.isTruthy("foo"))
        assertTrue(Terms.isTruthy(emptyMap<String, Any?>()))
        assertTrue(Terms.isTruthy(emptyList<Any?>()))
        assertTrue(Terms.isTruthy(JsString("")), "boxed primitives are objects")
    }

    @Test
    fun testHex() {
        val num = Terms.toNumber("0xffffffff")
        assertEquals(4294967295L, num.toLong())
    }

    // ---- StringToNumber ---------------------------------------------------------------------

    @Test
    fun `string to number grammar`() {
        assertNum(0.0, Terms.stringToNumber(""))
        assertNum(0.0, Terms.stringToNumber("   \t\n"))
        assertNum(12.0, Terms.stringToNumber("  12  "))
        assertNum(-1.5, Terms.stringToNumber("-1.5"))
        assertNum(0.5, Terms.stringToNumber(".5"))
        assertNum(5.0, Terms.stringToNumber("5."))
        assertNum(1000.0, Terms.stringToNumber("1e3"))
        assertNum(1000.0, Terms.stringToNumber("1.E3"))
        assertNum(-0.0, Terms.stringToNumber("-0"))
        assertNum(Double.POSITIVE_INFINITY, Terms.stringToNumber("Infinity"))
        assertNum(Double.POSITIVE_INFINITY, Terms.stringToNumber("+Infinity"))
        assertNum(Double.NEGATIVE_INFINITY, Terms.stringToNumber("-Infinity"))
        assertNum(Double.POSITIVE_INFINITY, Terms.stringToNumber("1e999"))
        for (bad in listOf("abc", "1 2", "infinity", "Infinityx", "NaN", "1e", "1e+", ".", "+", "-", "1.2.3", "--1", "e5", "1,5")) {
            assertNum(nan, Terms.stringToNumber(bad), "'$bad'")
        }
    }

    @Test
    fun `string to number radix prefixes`() {
        assertNum(255.0, Terms.stringToNumber("0xff"))
        assertNum(255.0, Terms.stringToNumber("0XFF"))
        assertNum(8.0, Terms.stringToNumber("0o10"))
        assertNum(5.0, Terms.stringToNumber("0b101"))
        assertNum(nan, Terms.stringToNumber("0x"))
        assertNum(nan, Terms.stringToNumber("0b2"))
        assertNum(nan, Terms.stringToNumber("0o8"))
        assertNum(nan, Terms.stringToNumber("-0x10"), "signed radix literal is NaN")
        assertNum(nan, Terms.stringToNumber("0x1.8"))
        // Q230: no signs after the prefix, no 64-bit overflow
        assertNum(nan, Terms.stringToNumber("0x-1"))
        assertNum(nan, Terms.stringToNumber("0x+1"))
        assertNum(1.8446744073709552E19, Terms.stringToNumber("0xffffffffffffffff"))
        assertNum(1.2089258196146292E24, Terms.stringToNumber("0x100000000000000000000"))
    }

    @Test
    fun `string to number rejects host number syntax (Q229)`() {
        for (bad in listOf("1d", "1D", "1f", "1F", "0x1p3", "0x1.8p1", "1_0", "1__0", "0x1_0", "١٢")) {
            assertNum(nan, Terms.stringToNumber(bad), "'$bad'")
        }
    }

    @Test
    fun `string to number whitespace (Q228)`() {
        val spaces = "\u0009\u000B\u000C  ﻿       　\u000A\u000D  "
        assertNum(7.0, Terms.stringToNumber(spaces + "7" + spaces))
        assertNum(0.0, Terms.stringToNumber(spaces))
        for (notSpace in listOf('\u001C', '\u001F', '\u0085', '᠎', '​')) {
            assertNum(nan, Terms.stringToNumber("${notSpace}7"), "U+${notSpace.code.toString(16)}")
        }
    }

    @Test
    fun `number literal values`() {
        assertNum(1000.0, Terms.literalToNumber("1_000"))
        assertNum(255.0, Terms.literalToNumber("0xF_F"))
        assertNum(15.0, Terms.literalToNumber("017"), "legacy octal (Q231)")
        assertNum(89.0, Terms.literalToNumber("089"), "non-octal decimal")
        assertNum(0.0, Terms.literalToNumber("0"))
        assertNum(0.5, Terms.literalToNumber("0.5"))
        assertNum(1e21, Terms.literalToNumber("1e21"))
        assertNum(4294967295.0, Terms.literalToNumber("0xffffffff"))
    }

    // ---- parseInt / parseFloat --------------------------------------------------------------

    @Test
    fun `parseInt`() {
        assertNum(42.0, Terms.parseInt("  42abc", 0))
        assertNum(-42.0, Terms.parseInt("-42", 10))
        assertNum(255.0, Terms.parseInt("0xff", 0))
        assertNum(255.0, Terms.parseInt("0xff", 16))
        assertNum(0.0, Terms.parseInt("0xff", 10))
        assertNum(255.0, Terms.parseInt("ff", 16))
        assertNum(5.0, Terms.parseInt("101", 2))
        assertNum(35.0, Terms.parseInt("z", 36))
        assertNum(nan, Terms.parseInt("", 0))
        assertNum(nan, Terms.parseInt("abc", 10))
        assertNum(nan, Terms.parseInt("1", 1))
        assertNum(nan, Terms.parseInt("1", 37))
        assertNum(nan, Terms.parseInt("0x", 16))
        assertNum(nan, Terms.parseInt(null, 10))
        assertNum(-0.0, Terms.parseInt("-0", 10))
        assertNum(7.0, Terms.parseInt(" 7", 10), "NBSP is whitespace (Q228)")
        assertNum(1e21, Terms.parseInt("1000000000000000000000", 10))
        assertNum(1.2345678901234567e19, Terms.parseInt("12345678901234567890", 10), "no long overflow (Q233)")
        assertNum(9223372036854775808.0, Terms.parseInt("9223372036854775808", 10))
        // powers of two round to nearest even
        assertNum(9007199254740992.0, Terms.parseInt("20000000000001", 16)) // 2^53 + 1 -> 2^53
        assertNum(9007199254740996.0, Terms.parseInt("20000000000003", 16)) // 2^53 + 3 -> 2^53 + 4
        assertNum(Double.POSITIVE_INFINITY, Terms.parseInt("1" + "0".repeat(300), 16))
    }

    @Test
    fun `parseFloat`() {
        assertNum(3.14, Terms.parseFloat("3.14abc"))
        assertNum(-0.5, Terms.parseFloat(" -.5x"))
        assertNum(1.0, Terms.parseFloat("1e"))
        assertNum(1.0, Terms.parseFloat("1e+"))
        assertNum(100.0, Terms.parseFloat("1e2"))
        assertNum(1.2, Terms.parseFloat("1.2.3"))
        assertNum(0.0, Terms.parseFloat("0x10"))
        assertNum(Double.NEGATIVE_INFINITY, Terms.parseFloat("-Infinityx"))
        assertNum(nan, Terms.parseFloat(""))
        assertNum(nan, Terms.parseFloat("."))
        assertNum(nan, Terms.parseFloat("e5"))
        assertNum(nan, Terms.parseFloat(null))
        assertNum(5.0, Terms.parseFloat(" 5"))
    }

    // ---- integer conversions ----------------------------------------------------------------

    @Test
    fun `ToInt32 and ToUint32`() {
        assertEquals(0, Terms.toInt32(nan))
        assertEquals(0, Terms.toInt32(Double.POSITIVE_INFINITY))
        assertEquals(0, Terms.toInt32(Double.NEGATIVE_INFINITY))
        assertEquals(-1, Terms.toInt32(4294967295.0))
        assertEquals(-1, Terms.toInt32(4294967295.5), "Q226")
        assertEquals(Int.MIN_VALUE, Terms.toInt32(2147483648.0))
        assertEquals(-2147483647, Terms.toInt32(2147483649.0))
        assertEquals(1, Terms.toInt32(4294967297.0))
        assertEquals(-559939584, Terms.toInt32(1e21))
        assertEquals(-1, Terms.toInt32(-1.9))
        assertEquals(-5, Terms.toInt32("-5"))
        assertEquals(1, Terms.toInt32(true))
        assertEquals(0, Terms.toInt32(null))
        assertEquals(0, Terms.toInt32(Terms.UNDEFINED))
        assertEquals(4294967295L, Terms.toUint32(-1))
        assertEquals(4294967295L, Terms.toUint32(-1.5))
        assertEquals(0L, Terms.toUint32(nan))
        assertEquals(2147483648L, Terms.toUint32(2147483648.0))
        assertEquals(1L, Terms.toUint32(4294967297.0))
    }

    // ---- equality ---------------------------------------------------------------------------

    @Test
    fun `strict equality`() {
        assertTrue(Terms.strictEq(1, 1.0))
        assertTrue(Terms.strictEq(0, -0.0))
        assertFalse(Terms.strictEq(nan, nan))
        assertFalse(Terms.strictEq("1", 1))
        assertTrue(Terms.strictEq("a", "a"))
        assertFalse(Terms.strictEq(true, 1))
        assertTrue(Terms.strictEq(null, null))
        assertFalse(Terms.strictEq(null, Terms.UNDEFINED))
        assertTrue(Terms.strictEq(Terms.UNDEFINED, Terms.UNDEFINED))
        val o = JsObject()
        assertTrue(Terms.strictEq(o, o))
        assertFalse(Terms.strictEq(JsObject(), JsObject()))
        assertFalse(Terms.strictEq(JsString("a"), JsString("a")), "boxed strings are distinct objects")
        val l = mutableListOf<Any?>()
        assertTrue(Terms.strictEq(l, l))
        assertFalse(Terms.strictEq(mutableListOf<Any?>(), mutableListOf<Any?>()))
        assertFalse(Terms.strictEq(mutableMapOf<String, Any?>(), mutableMapOf<String, Any?>()))
    }

    @Test
    fun `SameValue and SameValueZero`() {
        assertTrue(Terms.sameValue(nan, nan))
        assertFalse(Terms.sameValue(0, -0.0))
        assertFalse(Terms.sameValue(0.0, -0.0))
        assertTrue(Terms.sameValue(-0.0, -0.0))
        assertTrue(Terms.sameValue(1, 1.0))
        assertFalse(Terms.sameValue("1", 1))
        assertTrue(Terms.sameValue(null, null))
        assertFalse(Terms.sameValue(null, Terms.UNDEFINED))
        // SameValueZero = eq(strict = true)
        assertTrue(Terms.eq(nan, nan, true))
        assertTrue(Terms.eq(0, -0.0, true))
    }

    @Test
    fun `loose equality`() {
        assertTrue(Terms.looseEq(null, Terms.UNDEFINED, null))
        assertTrue(Terms.looseEq(Terms.UNDEFINED, null, null))
        assertFalse(Terms.looseEq(null, 0, null))
        assertFalse(Terms.looseEq(Terms.UNDEFINED, "", null))
        assertFalse(Terms.looseEq(null, false, null))
        assertTrue(Terms.looseEq("1", 1, null))
        assertTrue(Terms.looseEq(1, "1.0", null))
        assertTrue(Terms.looseEq("", 0, null))
        assertTrue(Terms.looseEq(" \n", 0, null))
        assertTrue(Terms.looseEq("", false, null))
        assertTrue(Terms.looseEq("0", false, null))
        assertTrue(Terms.looseEq(true, 1, null))
        assertTrue(Terms.looseEq(true, "1", null))
        assertFalse(Terms.looseEq(true, "true", null))
        assertFalse(Terms.looseEq(nan, nan, null))
        assertFalse(Terms.looseEq("NaN", nan, null))
        assertTrue(Terms.looseEq("Infinity", Double.POSITIVE_INFINITY, null))
        assertTrue(Terms.looseEq(0, -0.0, null))
        assertTrue(Terms.looseEq("a", "a", null))
        assertFalse(Terms.looseEq("a", "b", null))
        val sym = JsSymbol("s")
        assertTrue(Terms.looseEq(sym, sym, null))
        assertFalse(Terms.looseEq(sym, "s", null))
        assertFalse(Terms.looseEq(sym, JsSymbol("s"), null))
        val o = JsObject()
        assertTrue(Terms.looseEq(o, o, null))
        assertFalse(Terms.looseEq(o, JsObject(), null))
        assertFalse(Terms.looseEq(o, null, null))
        assertFalse(Terms.looseEq(Terms.UNDEFINED, o, null))
    }

    @Test
    fun `loose equality converts objects through ToPrimitive`() {
        val ctx = CoreContext()
        assertTrue(Terms.looseEq(objWith(valueOf = { 3 }), 3, ctx))
        assertTrue(Terms.looseEq("3", objWith(valueOf = { 3 }), ctx))
        assertTrue(Terms.looseEq(objWith(toString = { "x" }, valueOf = { JsObject() }), "x", ctx))
        assertFailsWith<JsErrorException> {
            Terms.looseEq(objWith(valueOf = { JsObject() }, toString = { JsObject() }), 1, ctx)
        }
    }

    // ---- relational -------------------------------------------------------------------------

    @Test
    fun `relational comparison`() {
        fun lt(a: Any?, b: Any?) = Terms.isLessThan(a, b, true, null)
        assertEquals(1, lt(1, 2))
        assertEquals(0, lt(2, 1))
        assertEquals(0, lt(1, 1))
        assertEquals(Terms.LESS_UNDEFINED, lt(nan, 1))
        assertEquals(Terms.LESS_UNDEFINED, lt(1, nan))
        assertEquals(1, lt("a", "b"))
        assertEquals(0, lt("b", "a"))
        assertEquals(1, lt("10", "9"), "strings compare lexically")
        assertEquals(0, lt("10", 9), "string vs number compares numerically")
        assertEquals(1, lt("a", "aa"))
        assertEquals(1, lt("\uD800", "＀"), "UTF-16 code unit order, not code point order")
        assertEquals(1, lt(null, 1))
        assertEquals(Terms.LESS_UNDEFINED, lt(Terms.UNDEFINED, 1))
        assertEquals(1, lt(false, true))
        assertEquals(1, lt(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY))
        assertEquals(Terms.LESS_UNDEFINED, lt("abc", 1))
    }

    @Test
    fun `relational ToPrimitive order follows LeftFirst`() {
        val log = ArrayList<String>()
        val ctx = CoreContext()
        val a = objWith(valueOf = { log.add("a"); 1 })
        val b = objWith(valueOf = { log.add("b"); 2 })
        assertEquals(1, Terms.isLessThan(a, b, true, ctx))
        assertEquals(listOf("a", "b"), log)
        log.clear()
        assertEquals(1, Terms.isLessThan(a, b, false, ctx))
        assertEquals(listOf("b", "a"), log)
    }

    // ---- arithmetic -------------------------------------------------------------------------

    @Test
    fun `arithmetic`() {
        val c = CoreContext()
        assertNum(3.0, Terms.add(1, 2, c))
        assertNum(0.30000000000000004, Terms.add(0.1, 0.2, c))
        assertEquals("12", Terms.add(1, "2", c))
        assertEquals("a1", Terms.add("a", 1, c))
        assertEquals("1.5x", Terms.add(1.5, "x", c))
        assertEquals("nullx", Terms.add(null, "x", c))
        assertEquals("undefined1", Terms.add(Terms.UNDEFINED, "1", c))
        assertEquals("truex", Terms.add(true, "x", c))
        assertNum(nan, Terms.add(Terms.UNDEFINED, 5, c))
        assertNum(5.0, Terms.add(null, 5, c))
        assertNum(2.0, Terms.add(true, true, c))
        assertNum(2.0, Terms.min(5, 3, c))
        assertNum(-0.0, Terms.min(-0.0, 0, c))
        assertNum(6.0, Terms.mul("2", "3", c))
        assertNum(-0.0, Terms.mul(-1, 0, c))
        assertNum(Double.POSITIVE_INFINITY, Terms.div(1, 0, c))
        assertNum(Double.NEGATIVE_INFINITY, Terms.div(1, -0.0, c))
        assertNum(nan, Terms.div(0, 0, c))
        assertNum(1.0, Terms.mod(7, 3, c))
        assertNum(-1.0, Terms.mod(-7, 3, c))
        assertNum(-0.0, Terms.mod(-4, 2, c))
        assertNum(nan, Terms.mod(1, 0, c))
        assertNum(8.0, Terms.exp(2, 3, c))
        assertNum(nan, Terms.exp(1, Double.POSITIVE_INFINITY, c))
        assertNum(1.0, Terms.exp(nan, 0, c))
        assertNum(0.25, Terms.exp(2, -2, c))
        assertNum(9007199254740992.0, Terms.add(9007199254740991.0, 1, c))
        assertNum(2147483648.0, Terms.add(2147483647, 1, c))
    }

    @Test
    fun `narrow keeps ints and negative zero`() {
        assertNum(3.0, Terms.narrow(3.0))
        assertNum(-0.0, Terms.narrow(-0.0))
        assertNum(0.0, Terms.narrow(0.0))
        assertNum(1.5, Terms.narrow(1.5))
        assertNum(nan, Terms.narrow(nan))
        assertNum(2147483648.0, Terms.narrow(2147483648.0))
        assertNum(-2147483648.0, Terms.narrow(-2147483648.0))
    }

    @Test
    fun `binary plus runs ToPrimitive with default hint`() {
        val ctx = CoreContext()
        assertEquals("v1", Terms.add(objWith(valueOf = { "v" }), 1, ctx))
        assertNum(5.0, Terms.add(objWith(valueOf = { 2 }), 3, ctx))
        assertEquals("x1", Terms.add(objWith(toString = { "x" }, valueOf = { JsObject() }), 1, ctx))
        assertFailsWith<JsErrorException> { Terms.add(JsSymbol("s"), "", ctx) }
        assertFailsWith<JsErrorException> { Terms.add(1, JsSymbol("s"), ctx) }
    }

    @Test
    fun `host map and list operands are objects (Q235)`() {
        val ctx = CoreContext()
        // Object.prototype.toString (J.010) makes a host map / list a plain "[object Object]" operand
        assertEquals("[object Object]", Terms.add(mutableMapOf<String, Any?>("a" to 1), "", ctx))
        assertEquals(0, Terms.mul(mutableListOf<Any?>(), 2, ctx)) // [] -> "" -> 0
        assertEquals("[object Object]", Terms.toStringCoerce(mutableMapOf<String, Any?>("a" to 1), null))
        assertEquals("[object Object]", Terms.toStringCoerce(mutableListOf<Any?>(1), null))
        val cyclic = HashMap<String, Any?>()
        cyclic["self"] = cyclic
        assertEquals("[object Object]", Terms.toPropertyKey(cyclic))
    }

    @Test
    fun `user errors propagate through the context`() {
        val ctx = CoreContext()
        assertSame(Terms.UNDEFINED, Terms.mul(throwing("valueOf"), 2, ctx))
        assertTrue(ctx.isError())
        val ctx2 = CoreContext()
        assertSame(Terms.UNDEFINED, Terms.add(1, throwing("valueOf"), ctx2))
        assertTrue(ctx2.isError())
        val ctx3 = CoreContext()
        assertEquals("", Terms.toStringCoerce(throwing("toString"), ctx3))
        assertTrue(ctx3.isError())
    }

    // ---- bitwise ----------------------------------------------------------------------------

    @Test
    fun `bitwise operators`() {
        val c = CoreContext()
        assertEquals(1, Terms.bitAnd(3, 5, c))
        assertEquals(7, Terms.bitOr(3, 5, c))
        assertEquals(6, Terms.bitXor(3, 5, c))
        assertEquals(-1, Terms.bitNot(0, c))
        assertEquals(-4, Terms.bitNot(3, c))
        assertEquals(-1, Terms.bitOr(4294967295.0, 0, c))
        assertEquals(-1, Terms.bitOr(4294967295.5, 0, c), "Q226")
        assertEquals(0, Terms.bitOr(Double.POSITIVE_INFINITY, 0, c))
        assertEquals(0, Terms.bitOr(nan, 0, c))
        assertEquals(-559939584, Terms.bitOr(1e21, 0, c))
        assertEquals(1, Terms.bitOr("1", 0, c))
        assertEquals(8, Terms.bitShiftLeft(1, 3, c))
        assertEquals(1, Terms.bitShiftLeft(1, 32, c))
        assertEquals(Int.MIN_VALUE, Terms.bitShiftLeft(1, 31, c))
        assertEquals(-2, Terms.bitShiftRight(-8, 2, c))
        assertEquals(-1, Terms.bitShiftRight(-1, 31, c))
        assertEquals(-8, Terms.bitShiftRight(-8, 32, c))
        assertNum(1073741823.0, Terms.bitShiftRightUnsigned(-1, 2, c))
        assertNum(4294967295.0, Terms.bitShiftRightUnsigned(-1, 0, c))
        assertNum(1.0, Terms.bitShiftRightUnsigned(1, 32, c), "Q227: shift count masked by 31")
        assertNum(2147483648.0, Terms.bitShiftRightUnsigned(Int.MIN_VALUE, 0, c))
        assertNum(1.0, Terms.bitShiftRightUnsigned(-1, 31, c))
        assertNum(4294967295.0, Terms.bitShiftRightUnsigned(-1, 32, c))
    }

    // ---- ToPrimitive / ToString / ToPropertyKey ---------------------------------------------

    @Test
    fun `toPrimitive of primitives and boxed values`() {
        assertNull(Terms.toPrimitive(null, "number", null))
        assertSame(Terms.UNDEFINED, Terms.toPrimitive(Terms.UNDEFINED, "default", null))
        assertEquals(1, Terms.toPrimitive(1, "number", null))
        assertEquals("a", Terms.toPrimitive(JsString("a"), "string", null))
        assertEquals(5, Terms.toPrimitive(JsNumber(5), "number", null))
        assertEquals(true, Terms.toPrimitive(JsBoolean(true), "number", null))
        val o = JsObject()
        assertSame(o, Terms.toPrimitive(o, "number", null), "no context: no dispatch")
        assertFailsWith<JsErrorException> { Terms.toPrimitive(JsSymbol("x"), "default", CoreContext()) }
    }

    @Test
    fun `toPrimitive hint order`() {
        val ctx = CoreContext()
        val o = objWith(valueOf = { 1 }, toString = { "s" })
        assertEquals(1, Terms.toPrimitive(o, "number", ctx))
        assertEquals(1, Terms.toPrimitive(o, "default", ctx))
        assertEquals("s", Terms.toPrimitive(o, "string", ctx))
        // object results fall through to the other method; both objects: TypeError
        assertEquals("s", Terms.toPrimitive(objWith(valueOf = { JsObject() }, toString = { "s" }), "number", ctx))
        assertFailsWith<JsErrorException> { Terms.toPrimitive(objWith(valueOf = { JsObject() }, toString = { JsObject() }), "number", ctx) }
        assertEquals("[object Object]", Terms.toPrimitive(JsObject(), "number", ctx)) // Object.prototype (J.010)
    }

    @Test
    fun `toPrimitive honors @@toPrimitive`() {
        val ctx = CoreContext()
        val seenHints = ArrayList<Any?>()
        val o = objWith(valueOf = { 99 })
        o.put("@@toPrimitive", JsBuiltinMethod("[Symbol.toPrimitive]", 1) { _, args ->
            seenHints.add(args[0])
            42
        })
        assertEquals(42, Terms.toPrimitive(o, "number", ctx))
        assertEquals(42, Terms.toPrimitive(o, "string", ctx))
        assertEquals(42, Terms.toPrimitive(o, null, ctx))
        assertEquals(listOf<Any?>("number", "string", "default"), seenHints)
        val bad = JsObject()
        bad.put("@@toPrimitive", JsBuiltinMethod("x", 1) { _, _ -> JsObject() })
        assertFailsWith<JsErrorException> { Terms.toPrimitive(bad, "number", ctx) }
        val notCallable = JsObject()
        notCallable.put("@@toPrimitive", 5)
        assertFailsWith<JsErrorException> { Terms.toPrimitive(notCallable, "number", ctx) }
    }

    @Test
    fun `toNumberCoerce`() {
        val ctx = CoreContext()
        assertNum(7.0, Terms.toNumberCoerce(objWith(valueOf = { "7" }), ctx))
        assertNum(7.0, Terms.toNumberCoerce("7", ctx))
        assertNum(0.0, Terms.toNumberCoerce(null, ctx))
        assertNum(nan, Terms.toNumberCoerce(Terms.UNDEFINED, ctx))
        assertNum(1.0, Terms.toNumberCoerce(true, ctx))
    }

    @Test
    fun `objectToNumber`() {
        assertNum(0.0, Terms.objectToNumber(null))
        assertNum(nan, Terms.objectToNumber(Terms.UNDEFINED))
        assertNum(1.0, Terms.objectToNumber(true))
        assertNum(0.0, Terms.objectToNumber(false))
        assertNum(5.0, Terms.objectToNumber(JsNumber(5)))
        assertNum(12.0, Terms.objectToNumber(JsString(" 12 ")))
        assertNum(nan, Terms.objectToNumber(JsObject()))
        assertNum(nan, Terms.objectToNumber(emptyList<Any?>()))
    }

    @Test
    fun `toStringCoerce`() {
        val ctx = CoreContext()
        assertEquals("1", Terms.toStringCoerce(1, ctx))
        assertEquals("1.5", Terms.toStringCoerce(1.5, ctx))
        assertEquals("1e+21", Terms.toStringCoerce(1e21, ctx))
        assertEquals("0", Terms.toStringCoerce(-0.0, ctx))
        assertEquals("null", Terms.toStringCoerce(null, ctx))
        assertEquals("undefined", Terms.toStringCoerce(Terms.UNDEFINED, ctx))
        assertEquals("true", Terms.toStringCoerce(true, ctx))
        assertEquals("abc", Terms.toStringCoerce(JsString("abc"), ctx))
        assertEquals("custom", Terms.toStringCoerce(objWith(toString = { "custom" }), ctx))
        assertEquals("7", Terms.toStringCoerce(objWith(toString = { 7 }), ctx))
        // Q518: ToPrimitive(hint string) with no primitive result is a TypeError (upstream: "[object Object]")
        assertFailsWith<JsErrorException> { Terms.toStringCoerce(objWith(toString = { JsObject() }), ctx) }
        assertEquals("[object Object]", Terms.toStringCoerce(JsObject(), null))
        assertFailsWith<JsErrorException> { Terms.toStringCoerce(JsSymbol("s"), ctx) }
    }

    @Test
    fun `toPropertyKey`() {
        assertEquals("a", Terms.toPropertyKey("a"))
        assertEquals("1", Terms.toPropertyKey(1))
        assertEquals("1", Terms.toPropertyKey(1.0))
        assertEquals("0", Terms.toPropertyKey(-0.0))
        assertEquals("1.5", Terms.toPropertyKey(1.5))
        assertEquals("NaN", Terms.toPropertyKey(Double.NaN))
        assertEquals("Infinity", Terms.toPropertyKey(Double.POSITIVE_INFINITY))
        assertEquals("1e+21", Terms.toPropertyKey(1e21))
        assertEquals("true", Terms.toPropertyKey(true))
        assertEquals("null", Terms.toPropertyKey(null))
        assertEquals("undefined", Terms.toPropertyKey(Terms.UNDEFINED))
        assertEquals("5", Terms.toPropertyKey(JsNumber(5)))
        assertEquals("k", Terms.toPropertyKey(JsString("k")))
        assertEquals("1", Terms.toPropertyKey(objWith(toString = { 1 }), CoreContext()), "ToPrimitive(string) then ToString")
        assertEquals("Symbol(d)", Terms.toPropertyKey(JsSymbol("d")))
        val ctx = CoreContext()
        assertEquals("", Terms.toPropertyKey(throwing("toString"), ctx))
        assertTrue(ctx.isError())
    }

    @Test
    fun `requireObjectCoercible`() {
        assertFailsWith<JsErrorException> { Terms.requireObjectCoercible(null, "String.prototype.trim") }
        assertFailsWith<JsErrorException> { Terms.requireObjectCoercible(Terms.UNDEFINED, "x") }
        Terms.requireObjectCoercible(0, "x")
        Terms.requireObjectCoercible("", "x")
    }

    // ---- misc -------------------------------------------------------------------------------

    @Test
    fun `typeOf`() {
        assertEquals("string", Terms.typeOf("a"))
        assertEquals("number", Terms.typeOf(1))
        assertEquals("number", Terms.typeOf(1.5))
        assertEquals("boolean", Terms.typeOf(true))
        assertEquals("undefined", Terms.typeOf(Terms.UNDEFINED))
        assertEquals("object", Terms.typeOf(null))
        assertEquals("object", Terms.typeOf(JsObject()))
        assertEquals("object", Terms.typeOf(JsString("a")))
        assertEquals("object", Terms.typeOf(emptyMap<String, Any?>()))
        assertEquals("symbol", Terms.typeOf(JsSymbol("s")))
        assertEquals("function", Terms.typeOf(JsBuiltinMethod("f", 0) { _, _ -> null }))
        assertEquals("function", Terms.typeOf(JsInvokable { _ -> null }))
        assertEquals("function", Terms.typeOf(JsCallable { _, _ -> null }))
    }

    @Test
    fun `instanceOf walks the prototype chain`() {
        val proto = JsObject()
        val ctor = JsObject()
        ctor.put("prototype", proto)
        val inst = JsObject(proto = proto)
        assertTrue(Terms.instanceOf(inst, ctor))
        assertFalse(Terms.instanceOf(JsObject(), ctor))
        assertFalse(Terms.instanceOf(inst, JsObject().also { it.put("prototype", JsObject()) }))
        assertFalse(Terms.instanceOf(1, ctor))
        assertFalse(Terms.instanceOf(null, ctor))
    }

    @Test
    fun `in operator`() {
        val proto = JsObject(linkedMapOf("inherited" to 1))
        val o = JsObject(linkedMapOf("own" to 2), proto)
        assertTrue(Terms.inOperator("own", o))
        assertTrue(Terms.inOperator("inherited", o))
        assertFalse(Terms.inOperator("nope", o))
        assertTrue(Terms.inOperator(1, JsObject(linkedMapOf("1" to 0))))
        assertTrue(Terms.inOperator("a", mapOf("a" to 1)))
        val sym = JsSymbol("s")
        val withSym = JsObject()
        withSym.defineOwnSymbol(sym, 1, Attrs.DEFAULT)
        assertTrue(Terms.inOperator(sym, withSym))
        assertFalse(Terms.inOperator(sym, JsObject()))
        assertFailsWith<JsErrorException> { Terms.inOperator("a", "string") }
        assertFailsWith<JsErrorException> { Terms.inOperator("a", null) }
        assertFailsWith<JsErrorException> { Terms.inOperator("a", 5) }
    }

    @Test
    fun `toIterable and copyDataProperties`() {
        val o = JsObject(linkedMapOf("b" to 1, "a" to 2, "1" to 3))
        assertEquals(listOf("1", "b", "a"), Terms.toIterable(o).map { it.key })
        assertEquals(listOf("0" to "a", "1" to "b"), Terms.toIterable("ab").map { it.key to it.value })
        assertEquals(listOf("x" to 1), Terms.toIterable(mapOf("x" to 1)).map { it.key to it.value })
        assertEquals(listOf("0" to 7), Terms.toIterable(listOf(7)).map { it.key to it.value })
        assertEquals(emptyList(), Terms.toIterable(5).toList())
        assertEquals(emptyList(), Terms.toIterable(null).toList())
        val target = JsObject(linkedMapOf("keep" to 0))
        Terms.copyDataProperties(target, o, setOf("a"), null)
        assertEquals(listOf("1", "keep", "b"), target.ownKeys())
        val m = LinkedHashMap<String, Any?>()
        Terms.copyDataProperties(m, listOf(1, 2), null, null)
        Terms.copyDataProperties(m, null, null, null)
        Terms.copyDataProperties(m, Terms.UNDEFINED, null, null)
        Terms.copyDataProperties(m, "x", null, null)
        assertEquals(mapOf<String, Any?>("0" to "x", "1" to 2), m)
        val sym = JsSymbol("s")
        val withSym = JsObject()
        withSym.defineOwnSymbol(sym, 9, Attrs.DEFAULT)
        val to = JsObject()
        Terms.copyDataProperties(to, withSym, null, null)
        assertEquals(9, to.getSymbol(sym, null))
    }

    @Test
    fun `for-in enumeration`() {
        val grand = JsObject(linkedMapOf("g" to 1, "shared" to 1))
        val parent = JsObject(linkedMapOf("p" to 1, "shared" to 2), grand)
        val child = JsObject(linkedMapOf("c" to 1), parent)
        assertEquals(listOf("c", "p", "shared", "g"), Terms.forInIterable(child, null).map { it.key })
        assertEquals(listOf("c" to 1), Terms.forInIterable(child, null).filter { it.value != null }.map { it.key to it.value })
        assertEquals(emptyList(), Terms.forInIterable(null, null).toList())
        assertEquals(emptyList(), Terms.forInIterable(Terms.UNDEFINED, null).toList())
        assertEquals(listOf("0", "1"), Terms.forInIterable("ab", null).map { it.key })
        // Q236: a non-enumerable own key shadows an enumerable inherited one
        val shadowed = JsObject(proto = JsObject(linkedMapOf("x" to 1, "y" to 2)))
        shadowed.defineOwn("x", 0, Attrs.WRITABLE or Attrs.CONFIGURABLE)
        assertEquals(listOf("y"), Terms.forInIterable(shadowed, null).map { it.key })
        // a closer-level non-enumerable key shadows a farther one
        val mid = JsObject(proto = JsObject(linkedMapOf("z" to 1)))
        mid.defineOwn("z", 0, Attrs.CONFIGURABLE)
        assertEquals(emptyList(), Terms.forInIterable(JsObject(proto = mid), null).map { it.key })
    }

    @Test
    fun `toObjectLike views`() {
        val list = mutableListOf<Any?>(1, 2)
        val view = Terms.toObjectLike(list) as JsArray
        view.list.add(3)
        assertEquals(3, list.size, "live view")
        assertTrue(Terms.toObjectLike(mapOf("a" to 1)) is JsObject)
        assertTrue(Terms.toObjectLike("s") is JsString)
        assertTrue(Terms.toObjectLike(1) is JsNumber)
        assertNull(Terms.toObjectLike(null))
        assertNull(Terms.toObjectLike(Terms.UNDEFINED))
        val o = JsObject()
        assertSame(o, Terms.toObjectLike(o))
    }
}
