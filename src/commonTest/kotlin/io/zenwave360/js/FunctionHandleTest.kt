package io.zenwave360.js

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/** `getFunction` / `evalFunctions` (per-script scopes) and the `call*` methods of [JsFunctionHandle]. */
class FunctionHandleTest {

    private val ctx = mapOf("name" to "Order", "items" to listOf(mapOf("sku" to "a")))

    @Test
    fun getFunctionByName() {
        val e = JsEngine()
        e.eval("function title(options) { return this.name + options.hash.s; } var notFn = 1;")
        val fn = assertNotNull(e.getFunction("title"))
        assertEquals("title", fn.name)
        assertEquals("Order!", fn.callHelperWithThis(ctx, mapOf("hash" to mapOf("s" to "!"))))
        assertNull(e.getFunction("notFn"))
        assertNull(e.getFunction("missing"))
        // the handle keeps its function after the global is redefined
        e.eval("function title() { return 'new'; }")
        assertEquals("Order?", fn.callWithThis(ctx, mapOf("hash" to mapOf("s" to "?"))))
        assertEquals("new", e.getFunction("title")!!.callHelper())
    }

    @Test
    fun scriptsWithTheSameNamesDoNotCollide() {
        val e = JsEngine()
        val a = e.evalFunctions(
            "const PREFIX = 'A:'; function _fmt(s) { return PREFIX + s; } function label() { return _fmt(this.name); }",
            "a.hbs",
        )
        val b = e.evalFunctions(
            "const PREFIX = 'B:'; function _fmt(s) { return PREFIX + s.toUpperCase(); } function label() { return _fmt(this.name); }",
            "b.hbs",
        )
        assertEquals(listOf("_fmt", "label"), a.keys.toList())
        assertEquals("A:Order", a.getValue("label").callHelperWithThis(ctx))
        assertEquals("B:ORDER", b.getValue("label").callHelperWithThis(ctx))
        // nothing leaked to the globals
        assertEquals(emptyList(), e.functionNames())
        assertNull(e.getFunction("label"))
        assertEquals("undefinedundefined", e.eval("typeof PREFIX + typeof label"))
    }

    @Test
    fun scopedScriptsSeeGlobalsBuiltinsAndHostValues() {
        val e = JsEngine()
        e.put("model", ctx)
        e.eval("function shared(s) { return '[' + s + ']'; }")
        val fns = e.evalFunctions("function f() { return shared(model.items.map(i => i.sku).join()) + Math.max(1, 2); }")
        assertEquals("[a]2", fns.getValue("f").callHelper())
    }

    @Test
    fun handleCallVariants() {
        val e = JsEngine()
        val f = e.evalFunctions("function rows(n) { 'use strict'; return [{ n: n, self: this === undefined ? null : this }]; } function arrow() { return (() => this)(); }")
        val rows = f.getValue("rows")
        assertEquals(listOf(mapOf("n" to 1, "self" to null)), rows.callRaw(1))
        val withThis = rows.callRawWithThis(ctx, 2) as List<*>
        assertSame(ctx, (withThis[0] as Map<*, *>)["self"])
        assertEquals("[object Object]", rows.callHelper(1))
        assertEquals(1, ((rows.call(listOf(1)) as List<*>)[0] as Map<*, *>)["n"])
        assertSame(ctx, f.getValue("arrow").callRawWithThis(ctx))
    }

    @Test
    fun budgetsAndErrors() {
        val e = JsEngine()
        e.maxSteps = 1_000
        val f = e.evalFunctions("function spin() { while (true) {} } function boom() { null.x; }", "t.hbs")
        assertFailsWith<JsBudgetExceededException> { f.getValue("spin").callHelperWithThis(ctx) }
        val ex = assertFailsWith<JsException> { f.getValue("boom").callHelper() }
        assertEquals("TypeError", ex.jsErrorName)
        assertEquals("t.hbs", ex.sourceName)
        assertEquals("SyntaxError", assertFailsWith<JsException> { e.evalFunctions("function (", "bad.hbs") }.jsErrorName)
        assertFailsWith<JsBudgetExceededException> { e.evalFunctions("while (true) {}") }
    }
}
