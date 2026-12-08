// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsonEdgeCaseTest.java, over [StringUtils.formatJson]
 * (the host-facing JSON of engine values). Dropped: Java array rows (D38), lenient / sorted modes (no
 * consumer here), `JsDate` row (J.015 `Date`). A top-level function is `"null"` here.
 */
internal class JsonEdgeCaseTest : EvalSupport() {

    private fun raw(src: String): Any? {
        engine = Engine()
        return engine.evalRaw(src)
    }

    @Test
    fun circularReferenceInHostMap() {
        val map = LinkedHashMap<String, Any?>()
        map["name"] = "test"
        map["self"] = map
        val json = StringUtils.formatJson(map)
        assertTrue(json.contains("\"[Circular]\""), json)
        assertTrue(json.contains("\"name\":\"test\""), json)
    }

    @Test
    fun circularReferenceInJsObject() {
        val json = StringUtils.formatJson(raw("var obj = { name: 'test' }; obj.self = obj; obj"))
        assertTrue(json.contains("\"[Circular]\""), json)
    }

    @Test
    fun nestedCircularReference() {
        val json = StringUtils.formatJson(raw("var a = { name: 'a' }; var b = { name: 'b', ref: a }; a.ref = b; a"))
        assertTrue(json.contains("\"[Circular]\""), json)
    }

    @Test
    fun functionOmittedFromJson() {
        val json = StringUtils.formatJson(raw("({ name: 'test', fn: function() { return 1; } })"))
        assertFalse(json.contains("fn"), json)
        assertTrue(json.contains("\"name\":\"test\""), json)
        assertFalse(StringUtils.formatJson(raw("({ name: 'test', fn: () => 1 })")).contains("fn"))
    }

    @Test
    fun functionAsTopLevelValue() {
        assertEquals("null", StringUtils.formatJson(raw("(function() { return 1; })")))
    }

    @Test
    fun undefinedInJson() {
        val json = StringUtils.formatJson(raw("({ a: 1, b: undefined, c: 3 })"))
        assertFalse(json.contains("\"b\""), json)
        assertTrue(json.contains("\"a\":1"))
        assertTrue(json.contains("\"c\":3"))
    }

    @Test
    fun boxedPrimitivesInJson() {
        assertEquals(
            "{\"n\":42,\"s\":\"hello\",\"b\":true}",
            StringUtils.formatJson(raw("({ n: new Number(42), s: new String('hello'), b: new Boolean(true) })")),
        )
    }

    @Test
    fun nullAndNestedValuesInJson() {
        assertEquals("{\"a\":null,\"b\":[1,{\"c\":null}]}", StringUtils.formatJson(raw("({ a: null, b: [1, {c: null}] })")))
    }

    @Test
    fun deepNestedStructurePretty() {
        assertEquals(
            "{\n  \"a\": {\n    \"b\": \"deep\"\n  }\n}",
            StringUtils.formatJson(raw("({ a: { b: 'deep' } })"), pretty = true),
        )
    }

    @Test
    fun arrayWithCircularReference() {
        assertTrue(StringUtils.formatJson(raw("var arr = [1, 2, 3]; arr.push(arr); arr")).contains("\"[Circular]\""))
    }

    @Test
    fun mixedArrayWithFunctions() {
        assertEquals("[1,null,\"hello\",null,2]", StringUtils.formatJson(raw("[1, function() {}, 'hello', () => 1, 2]")))
    }

    @Test
    fun hostValues() {
        assertEquals(
            "{\"a\":[1,\"x\",null],\"b\":2.5}",
            StringUtils.formatJson(mapOf("a" to listOf(1, "x", null), "b" to 2.5)),
        )
        assertEquals("\"a\\\"b\"", StringUtils.formatJson("a\"b"))
    }

    @Test
    fun simpleObjectToStringUsesIt() {
        val so = object : SimpleObject {
            override fun jsKeys() = listOf("k")
            override fun jsGet(name: String): Any? = if (name == "k") "v" else null
        }
        assertEquals("{\"k\":\"v\"}", StringUtils.formatJson(so.toMap()))
    }
}
