package com.asyncapi.kmp.jsinterpreter.runtime

import com.asyncapi.kmp.jsinterpreter.testing.TestPaths
import com.asyncapi.kmp.jsinterpreter.testing.readTextFile
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * ECMAScript Number::toString must give identical text on JVM and JS (Q232). Expected values:
 * `numbers.json` (generated in Node from IEEE-754 bit patterns, shared with the Modelina jscompat
 * oracle) and the test262 `Number.prototype.toString` / `S9.8.1` cases.
 */
class NumberToStringTest {
    private val entry = Regex("\"bits\": \"([0-9a-f]+)\",\\s*\"string\": \"([^\"]*)\"")

    @Test
    fun `matches node for every recorded bit pattern`() {
        val text = readTextFile("${TestPaths.MODULE_DIR}/src/commonTest/resources/numbers.json")
        val cases = entry.findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertEquals(true, cases.size > 500, "cases parsed: ${cases.size}")
        val failures = cases.mapNotNull { (bits, expected) ->
            val d = Double.fromBits(bits.toULong(16).toLong())
            val got = Terms.numberToString(d)
            if (got == expected) null else "bits=$bits expected $expected got $got"
        }
        assertEquals(emptyList(), failures.take(20), "${failures.size} failures of ${cases.size}")
    }

    @Test
    fun `tricky doubles`() {
        val cases = listOf(
            0.0 to "0", -0.0 to "0", 1.0 to "1", -1.5 to "-1.5", 0.1 to "0.1", 0.1 + 0.2 to "0.30000000000000004",
            1e21 to "1e+21", 1e20 to "100000000000000000000", 123456789012345680000.0 to "123456789012345680000",
            9.999999999999999e20 to "999999999999999900000",
            1e-6 to "0.000001", 1e-7 to "1e-7", 1.5e-7 to "1.5e-7", 123e-20 to "1.23e-18", -1e-7 to "-1e-7",
            4.35 to "4.35", 5e-324 to "5e-324", 2.2250738585072014e-308 to "2.2250738585072014e-308",
            1.7976931348623157e308 to "1.7976931348623157e+308", 9007199254740993.0 to "9007199254740992",
            9007199254740991.0 to "9007199254740991", 4294967295.0 to "4294967295", 2147483648.0 to "2147483648",
            0.000123 to "0.000123", 1e23 to "1e+23", 8.41e21 to "8.41e+21", 5.684341886080802e-14 to "5.684341886080802e-14",
            Double.NaN to "NaN", Double.POSITIVE_INFINITY to "Infinity", Double.NEGATIVE_INFINITY to "-Infinity",
            100.0 to "100", 1.0E7 to "10000000", 0.5 to "0.5", 123456.789 to "123456.789", 25.0 to "25", 1e300 to "1e+300",
        )
        for ((d, s) in cases) assertEquals(s, Terms.numberToString(d), "for $s")
    }

    @Test
    fun `int fast path and other Number subtypes`() {
        assertEquals("42", Terms.numberToString(42))
        assertEquals("-7", Terms.numberToString(-7))
        assertEquals("9007199254740992", Terms.numberToString(9007199254740993L))
        assertEquals("1.5", Terms.numberToString(1.5f))
        assertEquals("0", Terms.numberToString(-0.0))
    }
}
