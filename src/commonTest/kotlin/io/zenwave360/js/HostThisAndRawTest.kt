package io.zenwave360.js

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** `callWithThis` / `callHelperWithThis` (explicit `this`) and `callRaw` / `callRawWithThis` (plain host results). */
class HostThisAndRawTest {

    private val ctx = mapOf(
        "name" to "Order",
        "customer" to mapOf("address" to mapOf("city" to "Bilbao")),
        "items" to listOf(mapOf("sku" to "a"), mapOf("sku" to "b")),
    )

    private fun engine(src: String) = JsEngine().apply { eval(src) }

    //=== this ===

    @Test
    fun thisIsTheTemplateContextInAHelper() {
        val e = engine("function title(options) { return this.name + (options.hash.suffix || ''); }")
        assertEquals("Order!", e.callHelperWithThis("title", ctx, mapOf("hash" to mapOf("suffix" to "!"))))
        assertEquals("Order", e.callWithThis("title", ctx, mapOf("hash" to emptyMap<String, Any?>())))
    }

    @Test
    fun thisWithNestedPropertyAccess() {
        val e = engine("function where() { return this.customer.address.city + '/' + this.items[1].sku + '/' + this.items.length; }")
        assertEquals("Bilbao/b/2", e.callHelperWithThis("where", ctx))
        assertEquals("Bilbao/b/2", e.callWithThis("where", ctx))
    }

    @Test
    fun thisIsReadOnly() {
        val e = engine("function rename() { 'use strict'; this.name = 'x'; }")
        assertEquals("TypeError", assertFailsWith<JsException> { e.callWithThis("rename", ctx) }.jsErrorName)
        assertEquals("Order", ctx["name"])
    }

    @Test
    fun functionVersusArrowFunction() {
        val e = engine(
            """
            var self = this;
            function fn() { return this === self ? 'global' : this.name; }
            var arrow = () => this === self ? 'lexical' : 'bound';
            function strictNull() { 'use strict'; return this === null; }
            """,
        )
        assertEquals("Order", e.callWithThis("fn", ctx))
        assertEquals("lexical", e.callWithThis("arrow", ctx))
        assertEquals(true, e.callWithThis("strictNull", null))
        // primitives as `this`
        assertEquals("abab", engine("function twice() { 'use strict'; return this + this; }").callWithThis("twice", "ab"))
        assertEquals(42, engine("function id() { 'use strict'; return this; }").callWithThis("id", 42))
    }

    @Test
    fun budgetsApplyToCallsWithThis() {
        val e = engine("function spin() { while (true) {} } function rec(n) { return rec(n + 1); }")
        e.maxSteps = 1_000
        assertFailsWith<JsBudgetExceededException> { e.callHelperWithThis("spin", ctx) }
        assertFailsWith<JsBudgetExceededException> { e.callRawWithThis("spin", ctx) }
        e.maxSteps = 0
        e.maxCallDepth = 20
        assertEquals("RangeError", assertFailsWith<JsException> { e.callWithThis("rec", ctx, 0) }.jsErrorName)
        assertEquals("RangeError", assertFailsWith<JsException> { e.callRaw("rec", 0) }.jsErrorName)
    }

    //=== raw results ===

    @Test
    fun rawArrayOfObjects() {
        val e = engine("function rows() { return [{ id: 1, tags: ['x'] }, { id: 2.5, ok: true, none: null }]; }")
        val r = assertIs<ArrayList<*>>(e.callRaw("rows"))
        assertIs<LinkedHashMap<*, *>>(r[0])
        val expected: List<Map<String, Any?>> = listOf(mapOf("id" to 1, "tags" to listOf("x")), mapOf("id" to 2.5, "ok" to true, "none" to null))
        assertEquals<Any?>(expected, r)
    }

    @Test
    fun rawNestedMap() {
        val e = engine("function nested() { return { a: { b: { c: [1, { d: 'e' }] } }, get g() { return 'getter'; } }; }")
        val expected = mapOf("a" to mapOf("b" to mapOf("c" to listOf(1, mapOf("d" to "e")))), "g" to "getter")
        assertEquals(expected, e.callRaw("nested"))
    }

    @Test
    fun rawUndefinedAndPrimitives() {
        val e = engine("function u() {} function n() { return null; } function s() { return 's'; } function big() { return 2 ** 40; }")
        assertNull(e.callRaw("u"))
        assertNull(e.callRaw("n"))
        assertEquals("s", e.callRaw("s"))
        assertEquals(1L shl 40, e.callRaw("big"))
    }

    @Test
    fun rawHostObjectsComeBackAsTheSameInstance() {
        val e = engine("function pass(x) { return x; } function wrap(x) { return { wrapped: x, list: [x.items] }; } function self() { return this; }")
        assertSame(ctx, e.callRaw("pass", ctx))
        val wrapped = e.callRaw("wrap", ctx) as Map<*, *>
        assertSame(ctx, wrapped["wrapped"])
        assertSame(ctx["items"], (wrapped["list"] as List<*>)[0])
        assertSame(ctx, e.callRawWithThis("self", ctx))
    }

    @Test
    fun rawMapsAndSets() {
        val e = engine("function ms() { return { m: new Map([['k', [1]], [2, 'two']]), s: new Set(['a', 'b']) }; }")
        assertEquals(mapOf("m" to mapOf("k" to listOf(1), 2 to "two"), "s" to listOf("a", "b")), e.callRaw("ms"))
    }

    @Test
    fun rawSharedReferencesAreFineCyclesAndFunctionsAreErrors() {
        val e = engine(
            """
            function shared() { var x = { v: 1 }; return [x, x]; }
            function cyclic() { var x = {}; x.self = x; return x; }
            function fn() { return { f: function () {} }; }
            function badKey() { return new Map([[{}, 1]]); }
            """,
        )
        assertEquals(listOf(mapOf("v" to 1), mapOf("v" to 1)), e.callRaw("shared"))
        assertEquals("TypeError", assertFailsWith<JsException> { e.callRaw("cyclic") }.jsErrorName)
        assertEquals("TypeError", assertFailsWith<JsException> { e.callRaw("fn") }.jsErrorName)
        assertEquals("TypeError", assertFailsWith<JsException> { e.callRaw("badKey") }.jsErrorName)
        // the engine stays usable
        assertEquals(listOf(mapOf("v" to 1), mapOf("v" to 1)), e.callRaw("shared"))
    }

    @Test
    fun rawResultsAreMutableCopies() {
        val e = engine("var keep = [1, 2]; function get() { return keep; }")
        @Suppress("UNCHECKED_CAST")
        val r = e.callRaw("get") as MutableList<Any?>
        r.add(3)
        assertEquals(2, e.eval("keep.length"))
    }

    //=== unchanged APIs ===

    @Test
    fun existingCallHelperAndCallUnchanged() {
        val e = engine("function arr() { return [1, { a: 2 }]; } function obj() { return { a: 1 }; } function who() { 'use strict'; return typeof this; }")
        assertEquals("1,[object Object]", e.callHelper("arr"))
        assertEquals("[object Object]", e.callHelper("obj"))
        assertEquals("undefined", e.callHelper("who"))
        val view = e.call("obj") as Map<*, *>
        assertTrue(view !is LinkedHashMap<*, *>) // still a live read-only view
        assertEquals(1, view["a"])
        assertEquals("undefined", e.call("who"))
    }
}
