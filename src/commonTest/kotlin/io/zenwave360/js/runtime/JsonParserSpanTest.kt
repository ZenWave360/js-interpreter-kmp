// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsonParserSpanTest.java. Changed: `-0` is `-0.0`
 * (Q519), integers beyond `Long` are `Double`.
 */
internal class JsonParserSpanTest {

    @Test
    fun minified() {
        val t = "{\"a\":1,\"b\":[true,false,null],\"c\":{\"d\":\"x\"}}"
        val root = roundTrip(t).root
        assertEquals(0, root.start)
        assertEquals(t.length, root.end)
    }

    @Test
    fun tabsCrlfAndNoFinalNewline() {
        val t = "{\r\n\t\"a\": 1,\r\n\t\"b\": [\r\n\t\t2\r\n\t]\r\n}"
        val a = roundTrip(t).root.members[0]
        assertEquals(4, a.keyStart) // CRLF is two units
        assertEquals(7, a.keyEnd)
        assertEquals("1", a.value.text(t))
    }

    @Test
    fun surroundingWhitespaceIsOutsideTheRoot() {
        val t = " \n\t[1, 2] \r\n"
        assertEquals("[1, 2]", roundTrip(t).root.text(t))
    }

    @Test
    fun emptyContainers() {
        val t = "{\"o\":{},\"a\":[ ],\"s\":\"\"}"
        val root = roundTrip(t).root
        assertEquals("{}", root.members[0].value.text(t))
        assertEquals("[ ]", root.members[1].value.text(t))
        assertEquals("\"\"", root.members[2].value.text(t))
        assertTrue(root.members[0].value.members.isEmpty())
        assertTrue(root.members[1].value.elements.isEmpty())
    }

    @Test
    fun nested() {
        val t = "[ {\"a\": [ [1], {\"b\": {\"c\": [null]}} ]}, [] ]"
        val root = roundTrip(t).root
        assertEquals(JsonSpan.Kind.ARRAY, root.kind)
        val inner = root.elements[0].members[0].value
        assertEquals("[ [1], {\"b\": {\"c\": [null]}} ]", inner.text(t))
        val c = inner.elements[1].members[0].value.members[0].value
        assertEquals("[null]", c.text(t))
        assertEquals(JsonSpan.Kind.NULL, c.elements[0].kind)
        assertNull(root.elements[0].value)
    }

    @Test
    fun deeplyNested500Levels() {
        val t = "{\"a\":[".repeat(500) + "1" + "]}".repeat(500)
        assertEquals(JsonParser.parse(t), JsonParser.parseSpans(t).root.toValue())
    }

    @Test
    fun numberRawText() {
        val t = "[1.0, 1e2, -0, 1E+2, -0.0, 99999999999999999999, 2147483648]"
        val els = roundTrip(t).root.elements
        assertEquals("1.0", els[0].text(t))
        assertEquals(1.0, els[0].value)
        assertEquals("1e2", els[1].text(t))
        assertEquals(100.0, els[1].value)
        assertEquals("-0", els[2].text(t))
        assertEquals(-0.0, els[2].value)
        assertEquals("1E+2", els[3].text(t))
        assertEquals("-0.0", els[4].text(t))
        assertEquals(-0.0, els[4].value)
        assertEquals("99999999999999999999", els[5].text(t))
        assertTrue(els[6].value is Long)
        for (e in els) assertEquals(JsonSpan.Kind.NUMBER, e.kind)
    }

    @Test
    fun literalKinds() {
        val t = "[true,false,null,\"s\",1]"
        val els = roundTrip(t).root.elements
        assertEquals(JsonSpan.Kind.TRUE, els[0].kind)
        assertEquals(true, els[0].value)
        assertEquals(JsonSpan.Kind.FALSE, els[1].kind)
        assertEquals(JsonSpan.Kind.NULL, els[2].kind)
        assertEquals(JsonSpan.Kind.STRING, els[3].kind)
        assertEquals(JsonSpan.Kind.NUMBER, els[4].kind)
    }

    @Test
    fun scalarRoot() {
        val t = "  \"x\"  "
        val root = roundTrip(t).root
        assertEquals(2, root.start)
        assertEquals(5, root.end)
        assertEquals("x", root.value)
    }

    @Test
    fun escapesStayInTheRawText() {
        val t = "{\"a\\\"b\": \"x\\ny\\\\z\\/\\t\\u00e9\"}"
        val m = roundTrip(t).root.members[0]
        assertEquals("a\"b", m.key)
        assertEquals("\"a\\\"b\"", t.substring(m.keyStart, m.keyEnd))
        assertEquals("\"x\\ny\\\\z\\/\\t\\u00e9\"", m.value.text(t))
        assertEquals("x\ny\\z/\t\u00e9", m.value.value)
    }

    @Test
    fun unicodeEscapeAndSupplementaryOffsets() {
        // the raw U+1F600 is two UTF-16 units, its escaped form twelve
        val t = "{\"\uD83D\uDE00\":\"\\uD83D\\uDE00\",\"\u00e9\":[\"\uD83D\uDE00\",1]}"
        val root = roundTrip(t).root
        val first = root.members[0]
        assertEquals("\uD83D\uDE00", first.key)
        assertEquals(1, first.keyStart)
        assertEquals(5, first.keyEnd)
        assertEquals(6, first.value.start)
        assertEquals(20, first.value.end)
        assertEquals("\uD83D\uDE00", first.value.value)
        val second = root.members[1]
        assertEquals("\u00e9", second.key)
        assertEquals(21, second.keyStart)
        assertEquals(24, second.keyEnd)
        val arr = second.value
        assertEquals(25, arr.start)
        assertEquals(26, arr.elements[0].start)
        assertEquals(30, arr.elements[0].end)
        assertEquals(31, arr.elements[1].start)
        assertEquals(t.length - 1, arr.end)
    }

    @Test
    fun duplicateKeysAllKeptLastWinsInValue() {
        val t = "{\"a\":1,\"b\":2,\"a\":3,\"\\u0061\":4}"
        val root = roundTrip(t).root
        val ms = root.members
        assertEquals(4, ms.size)
        assertEquals(listOf("a", "b", "a", "a"), ms.map { it.key })
        assertEquals("\"\\u0061\"", t.substring(ms[3].keyStart, ms[3].keyEnd))
        val m = root.toValue() as Map<*, *>
        assertEquals(listOf("a", "b"), m.keys.toList())
        assertEquals(4, m["a"])
    }

    @Test
    fun bomAccepted() {
        val t = "\uFEFF{\"a\":1}\n"
        val doc = roundTrip(t)
        assertTrue(doc.bom)
        assertEquals(1, doc.root.start)
        assertEquals("{\"a\":1}", doc.root.text(t))
        assertEquals(JsonParser.parse(t.substring(1)), doc.root.toValue())
        assertFalse(JsonParser.parseSpans("{}").bom)
        // parse() itself still rejects a BOM
        assertFailsWith<JsErrorException> { JsonParser.parse(t) }
    }

    @Test
    fun bomOnlyAtTheStart() {
        assertSameError("[1,\uFEFF2]")
        assertSameError(" \uFEFF1")
        val e = assertFailsWith<JsErrorException> { JsonParser.parseSpans("\uFEFF") }
        assertEquals("Unexpected end of JSON input at position 1", e.jsMessage)
    }

    @Test
    fun errorsMatchParse() {
        val bad = listOf(
            "", "   ", "123 garbage", "{} garbage", "[1,2,3]extra", "{a:1}", "{\"a\":1,}", "[1,2,]", "'hello'", "{'a':1}",
            "NaN", "Infinity", "-Infinity", "// line\n42", "{\"a\":1/*c*/}", "True", "FALSE", "Null", "nil", "+1", "01", "-01",
            ".5", "1.", "-.5", "1e", "1e+", "-", "\"abc", "\"a\nb\"", "\"\\x41\"", "\"\\v\"", "\"\\\"", "\"\\u00\"",
            "\"\\uXXXX\"", "\"\\u\"", "{", "{\"a\"", "{\"a\":", "{\"a\":1", "{\"a\":1,", "[", "[1", "[1,", "{1:2}", "{true:1}",
            "{null:1}", "[1 2]", "{\"a\":1 \"b\":2}", "\u000B42", "\u00A042",
        )
        for (t in bad) assertSameError(t)
        assertFailsWith<JsErrorException> { JsonParser.parseSpans(null) }
    }

    private fun roundTrip(t: String): JsonSpan.Doc {
        val doc = JsonParser.parseSpans(t)
        val root = doc.root
        val lead = if (doc.bom) 1 else 0
        assertTrue(t.substring(lead, root.start).isBlank(), "only BOM and whitespace before the root")
        assertTrue(t.substring(root.end).isBlank(), "only whitespace after the root")
        assertEquals(JsonParser.parse(t.substring(lead)), root.toValue())
        checkNode(t, root)
        return doc
    }

    private fun checkNode(t: String, n: JsonSpan) {
        assertEquals(JsonParser.parse(n.text(t)), n.toValue(), "span text " + n.text(t))
        for (m in n.members) {
            assertEquals(m.key, JsonParser.parse(t.substring(m.keyStart, m.keyEnd)))
            assertTrue(m.keyEnd <= m.value.start)
            checkNode(t, m.value)
        }
        for (e in n.elements) checkNode(t, e)
    }

    private fun assertSameError(t: String) {
        val expected = try {
            fail("parse accepted $t: ${JsonParser.parse(t)}")
        } catch (e: JsErrorException) {
            e.message
        }
        val e = assertFailsWith<JsErrorException>(t) { JsonParser.parseSpans(t) }
        assertSame(JsErrorPrototype.SYNTAX_ERROR, e.payload.prototype)
        assertEquals(expected, e.message, t)
    }
}
