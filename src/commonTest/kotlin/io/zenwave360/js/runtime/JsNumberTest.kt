// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsNumberTest.java, plus rows for the spec number
 * formatting (Q513, Q514: exact `toFixed` / `toPrecision` / `toExponential` / `toString(radix)`, identical
 * on JVM and JS). `toLocaleString` is locale-independent en-US style (sandbox, no host locale).
 * Changed expectations: integral constants are doubles (`MAX_SAFE_INTEGER`).
 */
internal class JsNumberTest : EvalSupport() {

    @Test
    fun constructor() {
        assertEquals(0, eval("var a = Number()"))
        match(get("a"), "0")
        assertEquals(100, eval("var a = Number(100)"))
        assertEquals(100, eval("var a = Number('100')"))
        assertEquals("object", eval("typeof new Number(1)"))
        assertEquals(5, eval("new Number(5).valueOf()"))
        assertEquals(42, eval("Number({valueOf: function () { return 42 }})"))
        assertEquals(true, eval("Number.prototype.constructor === Number"))
    }

    @Test
    fun api() {
        assertEquals("0.100", eval("var a = 0.1; a.toFixed(3)"))
        assertEquals(2.220446049250313E-16, eval("Number.EPSILON"))
    }

    @Test
    fun constants() {
        assertEquals(Double.MAX_VALUE, eval("Number.MAX_VALUE"))
        assertEquals(Double.MIN_VALUE, eval("Number.MIN_VALUE"))
        assertEquals(9007199254740991.0, eval("Number.MAX_SAFE_INTEGER"))
        assertEquals(-9007199254740991.0, eval("Number.MIN_SAFE_INTEGER"))
        assertEquals(Double.POSITIVE_INFINITY, eval("Number.POSITIVE_INFINITY"))
        assertEquals(Double.NEGATIVE_INFINITY, eval("Number.NEGATIVE_INFINITY"))
        assertEquals(true, eval("Number.isNaN(Number.NaN)"))
        assertEquals(false, eval("Object.getOwnPropertyDescriptor(Number, 'MAX_VALUE').writable"))
    }

    @Test
    fun isFinite() {
        assertEquals(true, eval("Number.isFinite(123)"))
        assertEquals(false, eval("Number.isFinite(Infinity)"))
        assertEquals(false, eval("Number.isFinite(NaN)"))
        assertEquals(false, eval("Number.isFinite('123')"))
    }

    @Test
    fun isInteger() {
        assertEquals(true, eval("Number.isInteger(42)"))
        assertEquals(false, eval("Number.isInteger(42.1)"))
        assertEquals(false, eval("Number.isInteger(NaN)"))
        assertEquals(false, eval("Number.isInteger(Infinity)"))
    }

    @Test
    fun isNaN() {
        assertEquals(true, eval("Number.isNaN(NaN)"))
        assertEquals(false, eval("Number.isNaN('NaN')"))
        assertEquals(false, eval("Number.isNaN(123)"))
    }

    @Test
    fun nanInequality() {
        assertEquals(true, eval("NaN != 5"))
        assertEquals(true, eval("NaN !== 5"))
        assertEquals(true, eval("5 != NaN"))
        assertEquals(true, eval("5 !== NaN"))
        assertEquals(true, eval("NaN != NaN"))
        assertEquals(true, eval("NaN !== NaN"))
    }

    @Test
    fun isSafeInteger() {
        assertEquals(true, eval("Number.isSafeInteger(9007199254740991)"))
        assertEquals(false, eval("Number.isSafeInteger(9007199254740992)"))
        assertEquals(false, eval("Number.isSafeInteger(1.5)"))
        assertEquals(false, eval("Number.isSafeInteger(Infinity)"))
    }

    @Test
    fun toPrecision() {
        assertEquals("123", eval("(123.456).toPrecision(3)"))
        assertEquals("123.5", eval("(123.456).toPrecision(4)"))
        assertEquals("123.46", eval("(123.456).toPrecision(5)"))
        assertEquals("1e+3", eval("(1234.5).toPrecision(1)"))
        assertEquals("1.2e+3", eval("(1234.5).toPrecision(2)"))
        assertEquals("0.00012", eval("(0.0001234).toPrecision(2)"))
        assertEquals("0.00012340", eval("(0.0001234).toPrecision(5)"))
        assertEquals("0", eval("(0).toPrecision(1)"))
        assertEquals("0.00", eval("(0).toPrecision(3)"))
        assertEquals("-123", eval("(-123.456).toPrecision(3)"))
        assertEquals("-123.5", eval("(-123.456).toPrecision(4)"))
        assertEquals("-0.00012", eval("(-0.0001234).toPrecision(2)"))
        assertEquals("1.0e-7", eval("(1e-7).toPrecision(2)"))
        assertEquals("1.23e+25", eval("(1.2345e25).toPrecision(3)"))
        assertEquals("RangeError", eval("try { (123.456).toPrecision(0) } catch (e) { e.name }"))
        assertEquals("RangeError", eval("try { (123.456).toPrecision(101) } catch (e) { e.name }"))
        assertEquals("123.456", eval("(123.456).toPrecision()"))
        assertEquals("NaN", eval("NaN.toPrecision(0)"))
    }

    @Test
    fun toFixedSpec() {
        assertEquals("1.00", eval("(1.005).toFixed(2)"))
        assertEquals("1.01", eval("(1.0051).toFixed(2)"))
        assertEquals("0.5", eval("(0.5).toFixed(1)"))
        assertEquals("1", eval("(0.5).toFixed(0)"))
        assertEquals("3", eval("(2.5).toFixed(0)"))
        assertEquals("-2", eval("(-1.5).toFixed(0)"))
        assertEquals("-0.00", eval("(-0.0001).toFixed(2)"))
        assertEquals("0.00", eval("(-0).toFixed(2)"))
        assertEquals("1e+21", eval("(1e21).toFixed(2)"))
        assertEquals("NaN", eval("NaN.toFixed(2)"))
        assertEquals("Infinity", eval("Infinity.toFixed(2)"))
        assertEquals("0.1000000000000000055511151231257827", eval("(0.1).toFixed(34)"))
        assertEquals("123456789012345683968", eval("(123456789012345680000).toFixed(0)"))
        assertEquals("RangeError", eval("try { (1).toFixed(101) } catch (e) { e.name }"))
        assertEquals("RangeError", eval("try { (1).toFixed(-1) } catch (e) { e.name }"))
        assertEquals("1", eval("(1).toFixed(undefined)"))
    }

    @Test
    fun toExponential() {
        assertEquals("1.2345e+3", eval("(1234.5).toExponential()"))
        assertEquals("1.23e+3", eval("(1234.5).toExponential(2)"))
        assertEquals("1e+0", eval("(1).toExponential()"))
        assertEquals("1.0e-7", eval("(1e-7).toExponential(1)"))
        assertEquals("-1.5e+1", eval("(-15).toExponential()"))
        assertEquals("0e+0", eval("(0).toExponential()"))
        assertEquals("0.00e+0", eval("(0).toExponential(2)"))
        assertEquals("1.7976931348623157e+308", eval("Number.MAX_VALUE.toExponential()"))
        assertEquals("5e-324", eval("Number.MIN_VALUE.toExponential()"))
        assertEquals("NaN", eval("NaN.toExponential(1000)"))
        assertEquals("RangeError", eval("try { (1).toExponential(101) } catch (e) { e.name }"))
    }

    @Test
    fun toStringRadix() {
        assertEquals("ff", eval("(255).toString(16)"))
        assertEquals("-ff", eval("(-255).toString(16)"))
        assertEquals("11111111", eval("(255).toString(2)"))
        assertEquals("0.1", eval("(0.5).toString(2)"))
        assertEquals("0.8", eval("(0.5).toString(16)"))
        assertEquals("3.243f6a8885a3", eval("(3.141592653589793).toString(16)"))
        assertEquals("zz", eval("(1295).toString(36)"))
        assertEquals("NaN", eval("NaN.toString(2)"))
        assertEquals("-Infinity", eval("(-Infinity).toString(2)"))
        assertEquals("0", eval("(0).toString(2)"))
        assertEquals("255", eval("(255).toString()"))
        assertEquals("255", eval("(255).toString(undefined)"))
        assertEquals("RangeError", eval("try { (1).toString(1) } catch (e) { e.name }"))
        assertEquals("RangeError", eval("try { (1).toString(37) } catch (e) { e.name }"))
        assertEquals("RangeError", eval("try { (1).toString(null) } catch (e) { e.name }"))
        assertEquals("1e+21", eval("(1e21).toString(10)"))
        assertEquals("100000000000000000000", eval("(1e20).toString(10)"))
    }

    @Test
    fun toLocaleString() {
        assertEquals("1,234.567", eval("(1234.567).toLocaleString()"))
        assertEquals("1,234.500", eval("(1234.5).toLocaleString('en-US', {minimumFractionDigits: 3})"))
        assertEquals("1,234.57", eval("(1234.56789).toLocaleString('en-US', {maximumFractionDigits: 2})"))
        assertEquals("1,234.50", eval("(1234.5).toLocaleString('en-US', {minimumFractionDigits: 2, maximumFractionDigits: 4})"))
        assertEquals("0", eval("(0).toLocaleString()"))
        assertEquals("-1,234.5", eval("(-1234.5).toLocaleString()"))
        assertEquals("1,234,567.89", eval("(1234567.89).toLocaleString()"))
        assertEquals("1", eval("(0.9999).toLocaleString()"))
        assertEquals("NaN", eval("NaN.toLocaleString()"))
    }

    @Test
    fun receiverCheck() {
        assertEquals("TypeError", eval("try { Number.prototype.toFixed.call('1') } catch (e) { e.name }"))
        assertEquals(0, eval("Number.prototype.valueOf()"))
        assertEquals(5, eval("Number.prototype.valueOf.call(new Number(5))"))
    }

    @Test
    fun numberToStringSpecForm() {
        assertEquals("123", eval("String(123)"))
        assertEquals("1.5", eval("String(1.5)"))
        assertEquals("0", eval("String(-0)"))
        assertEquals("0.30000000000000004", eval("(0.1 + 0.2) + ''"))
        assertEquals("NaN", eval("String(NaN)"))
        assertEquals("Infinity", eval("String(Infinity)"))
        assertEquals("-Infinity", eval("String(-Infinity)"))
        assertEquals("0.000001", eval("String(1e-6)"))
        assertEquals("1e-7", eval("(1e-7) + ''"))
        assertEquals("1e+21", eval("String(1e21)"))
        assertEquals("1e+21", eval("(1e21).toString()"))
        assertEquals("1e+21", eval("`\${1e21}`"))
        assertEquals("-1e+21", eval("String(-1e21)"))
        assertEquals("1e+21", eval("String(new Number(1e21))"))
    }

    @Test
    fun parseFloatExponent() {
        assertEquals(1e21, eval("parseFloat('1e21')"))
        assertEquals(0.0015, eval("parseFloat('1.5e-3')"))
        assertEquals(1500, eval("parseFloat('1.5E3')"))
        assertEquals(2.5, eval("parseFloat('2.5abc')"))
        assertEquals(1, eval("parseFloat('1e')"))
        assertEquals(1e21, eval("parseFloat(1e21)"))
    }

    @Test
    fun parseFloatInfinityAndRadixPrefix() {
        assertEquals(Double.POSITIVE_INFINITY, eval("parseFloat('Infinity')"))
        assertEquals(Double.NEGATIVE_INFINITY, eval("parseFloat('-Infinity')"))
        assertEquals(Double.POSITIVE_INFINITY, eval("parseFloat('Infinity123')"))
        assertEquals(0, eval("parseFloat('0x10')"))
        assertEquals(16, eval("parseInt('0x10')"))
    }

    @Test
    fun parseIntStripsHexPrefixForRadix16() {
        assertEquals(31, eval("parseInt('0x1f', 16)"))
        assertEquals(31, eval("parseInt('0X1F', 16)"))
        assertEquals(31, eval("parseInt('0x1f')"))
        assertEquals(-31, eval("parseInt('-0x1f', 16)"))
        assertEquals(31, eval("parseInt('  0x1f  ', 16)"))
        assertEquals(31, eval("Number.parseInt('0x1f', 16)"))
        assertEquals(0, eval("parseInt('0x1f', 10)"))
        assertEquals(0, eval("parseInt('0x1f', 8)"))
        assertEquals(Double.NaN, eval("parseInt('0x', 16)"))
        assertEquals(Double.NaN, eval("parseInt('0x')"))
        assertEquals(true, eval("Number.parseInt === parseInt && Number.parseFloat === parseFloat"))
    }
}
