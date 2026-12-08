// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsonParserTest.java. Changed expectations:
 * integers beyond `Long` are `Double` (no `BigInteger` in common code), `-0` is `-0.0` (Q519).
 * Dropped: `concurrentParses_doNotInterfere` (threads; the parser holds no shared state, per-call cursor).
 */
internal class JsonParserTest {

    @Test
    fun literals() {
        assertNull(JsonParser.parse("null"))
        assertEquals(true, JsonParser.parse("true"))
        assertEquals(false, JsonParser.parse("false"))
    }

    @Test
    fun strings() {
        assertEquals("", JsonParser.parse("\"\""))
        assertEquals("hello", JsonParser.parse("\"hello\""))
        assertEquals("\"\\/\b\u000C\n\r\t", JsonParser.parse("\"\\\"\\\\\\/\\b\\f\\n\\r\\t\""))
        assertEquals("\u00E9", JsonParser.parse("\"\\u00E9\""))
        assertEquals("A", JsonParser.parse("\"\\u0041\""))
        assertEquals("\uD83D\uDE00", JsonParser.parse("\"\\uD83D\\uDE00\""))
        // built at run time: a lone-surrogate string literal can compile to '?' on Kotlin/JS
        assertEquals(Char(0xD83D).toString(), JsonParser.parse("\"\\uD83D\""))
    }

    @Test
    fun integersNarrowToIntThenLong() {
        assertEquals(0, JsonParser.parse("0"))
        assertEquals(127, JsonParser.parse("127"))
        assertEquals(-127, JsonParser.parse("-127"))
        assertEquals(Int.MAX_VALUE, JsonParser.parse("2147483647"))
        assertEquals(Int.MIN_VALUE, JsonParser.parse("-2147483648"))
        assertEquals(2147483648L, JsonParser.parse("2147483648"))
        assertTrue(JsonParser.parse("2147483648") is Long)
        assertEquals(-2147483649L, JsonParser.parse("-2147483649"))
        assertEquals(Long.MAX_VALUE, JsonParser.parse("9223372036854775807"))
        assertEquals(Long.MIN_VALUE, JsonParser.parse("-9223372036854775808"))
    }

    @Test
    fun integerBeyondLongIsDouble() {
        assertEquals(1e20, JsonParser.parse("100000000000000000000"))
        assertEquals(-1e20, JsonParser.parse("-100000000000000000000"))
        assertEquals(1e20, JsonParser.parse("99999999999999999999"))
    }

    @Test
    fun fractionAndExponentForceDouble() {
        assertEquals(1.5, JsonParser.parse("1.5"))
        assertEquals(-1.5, JsonParser.parse("-1.5"))
        assertTrue(JsonParser.parse("1.0") is Double)
        assertEquals(1.0, JsonParser.parse("1.0"))
        assertTrue(JsonParser.parse("0.0") is Double)
        for ((text, expected) in listOf("1e2" to 100.0, "1E2" to 100.0, "1.5e2" to 150.0, "1e-2" to 0.01, "1e+2" to 100.0)) {
            assertTrue(JsonParser.parse(text) is Double, text)
            assertEquals(expected, JsonParser.parse(text), text)
        }
    }

    @Test
    fun negativeZero() {
        // Q519 (fixed): the integer form keeps the sign too
        assertEquals(-0.0, JsonParser.parse("-0"))
        assertEquals(-0.0, JsonParser.parse("-0.0"))
        assertEquals(0, JsonParser.parse("0"))
        assertEquals(1.0 / Double.NEGATIVE_INFINITY, (JsonParser.parse("-0") as Double))
    }

    @Test
    fun arrays() {
        assertEquals(emptyList<Any?>(), JsonParser.parse("[]"))
        assertEquals(emptyList<Any?>(), JsonParser.parse("[ ]"))
        assertEquals(listOf(1, 2, 3), JsonParser.parse("[1,2,3]"))
        assertEquals(listOf(1, 2, 3), JsonParser.parse("[ 1 , 2 , 3 ]"))
        val list = JsonParser.parse("[1,\"x\",true,null,[2]]") as List<*>
        assertEquals(listOf(1, "x", true, null, listOf(2)), list)
    }

    @Test
    fun objects() {
        assertEquals(LinkedHashMap<String, Any?>(), JsonParser.parse("{}"))
        assertEquals(LinkedHashMap<String, Any?>(), JsonParser.parse("{ }"))
        val m = JsonParser.parse("{\"b\":1,\"a\":2,\"c\":3}") as Map<*, *>
        assertEquals(listOf("b", "a", "c"), m.keys.toList())
        assertEquals(mapOf("b" to listOf(1, 2)), (JsonParser.parse("{\"a\":{\"b\":[1,2]}}") as Map<*, *>)["a"])
    }

    @Test
    fun duplicateKeysLastWins() {
        val m = JsonParser.parse("{\"a\":1,\"a\":2}") as Map<*, *>
        assertEquals(1, m.size)
        assertEquals(2, m["a"])
    }

    @Test
    fun whitespace() {
        assertEquals(42, JsonParser.parse("   42   "))
        assertEquals(42, JsonParser.parse("\t\n\r 42 \r\n\t"))
    }

    @Test
    fun rejectsNonStandardWhitespace() {
        for (c in listOf('\u000B', '\u000C', '\u00A0', '\u2000', '\u2028', '\u2029', '\uFEFF')) {
            assertSyntaxError("${c}42")
        }
    }

    @Test
    fun rejectsMalformedInput() {
        val bad = listOf(
            "", "   ", "123 garbage", "{} garbage", "[1,2,3]extra", "{a:1}", "{\"a\":1,}", "[1,2,]", "'hello'", "{'a':1}",
            "NaN", "Infinity", "-Infinity", "// line\n42", "/* block */ 42", "{\"a\":1/*c*/}", "True", "FALSE", "Null", "nil",
            "+1", "01", "00", "-01", ".5", "1.", "-.5", "1e", "1e+", "1e-", "-", "\"abc", "\"a\nb\"", "\"a\u0001b\"", "\"a\tb\"",
            "\"\\x41\"", "\"\\v\"", "\"\\\"", "\"\\u00\"", "\"\\uXXXX\"", "\"\\u\"", "{", "{\"a\"", "{\"a\":", "{\"a\":1",
            "{\"a\":1,", "[", "[1", "[1,", "{1:2}", "{true:1}", "{null:1}", "[1 2]", "{\"a\":1 \"b\":2}", "tru", "fals", "nul",
        )
        for (t in bad) assertSyntaxError(t)
    }

    @Test
    fun errorMessagesCarryThePosition() {
        assertEquals("Unexpected end of JSON input at position 0", assertFailsWith<JsErrorException> { JsonParser.parse("") }.jsMessage)
        assertEquals("Unexpected token 'x' in JSON at position 0", assertFailsWith<JsErrorException> { JsonParser.parse("x") }.jsMessage)
        assertEquals("Unexpected token after JSON value at position 2", assertFailsWith<JsErrorException> { JsonParser.parse("1 2") }.jsMessage)
    }

    @Test
    fun deeplyNestedArray500Levels() {
        val result = JsonParser.parse("[".repeat(500) + "1" + "]".repeat(500))
        var cur = result
        repeat(500) { cur = (cur as List<*>)[0] }
        assertEquals(1, cur)
    }

    @Test
    fun deeplyNestedObject500Levels() {
        val result = JsonParser.parse("{\"a\":".repeat(500) + "1" + "}".repeat(500))
        var cur = result
        repeat(500) { cur = (cur as Map<*, *>)["a"] }
        assertEquals(1, cur)
    }

    @Test
    fun nullInputThrowsSyntaxError() {
        assertSame(JsErrorPrototype.SYNTAX_ERROR, assertFailsWith<JsErrorException> { JsonParser.parse(null) }.payload.prototype)
    }

    private fun assertSyntaxError(input: String) {
        val e = assertFailsWith<JsErrorException>("expected SyntaxError for ${input.map { it.code }}") { JsonParser.parse(input) }
        assertSame(JsErrorPrototype.SYNTAX_ERROR, e.payload.prototype)
    }
}
