// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.JsParser
import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.NodeType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/main/java/io/karatelabs/js/CoreContext.java has no unit test of its own
 * (covered by script tests, J.008+). Bindings, TDZ, var/let/const, scope levels, call frames, slot
 * frame routing and completions are tested directly on contexts here.
 */
class CoreContextTest {

    private val root = ContextRoot(Engine())
    private val script = CoreContext(root)

    private fun fnContext(parent: CoreContext = script, args: Array<Any?> = arrayOf(), outer: CoreContext? = parent) =
        CoreContext(parent, null, args, outer, null)

    private class Fn : JsFunction() {
        override fun call(context: Context, args: Array<Any?>): Any? = null
    }

    @Test
    fun scriptContextSharesTheRootStore() {
        script.put("x", 1)
        assertEquals(1, root.bindings.getMember("x"))
        assertEquals(1, script.get("x"))
        assertSame(root, script.parentContext)
        assertNull(root.parentContext)
        assertSame(root.thisObject, script.thisObject) // globalThis (J.009)
        assertSame(root.engine, script.engine)
    }

    @Test
    fun unboundNames() {
        assertSame(CoreContext.NOT_FOUND, script.getOrNotFound("nope"))
        assertSame(JsUndefined, script.get("nope"))
        assertFalse(script.hasKey("nope"))
        assertTrue(script.hasKey("this"))
    }

    @Test
    fun implicitGlobalSloppyReferenceErrorStrict() {
        val fn = fnContext()
        fn.update("g", 1)
        assertEquals(1, root.bindings.getMember("g"))
        val strictFn = fnContext()
        strictFn.strict = true
        val e = assertFailsWith<JsErrorException> { strictFn.update("h", 1) }
        assertEquals("ReferenceError", e.errorName)
        assertFalse(root.bindings.hasMember("h"))
    }

    @Test
    fun constAndTdz() {
        script.declare("c", 1, BindScope.CONST, true)
        val e = assertFailsWith<JsErrorException> { script.update("c", 2) }
        assertEquals("TypeError", e.errorName)
        script.enterScope(ContextScope.BLOCK, null)
        script.declareUninitialized("t", BindScope.LET)
        assertEquals("ReferenceError", assertFailsWith<JsErrorException> { script.get("t") }.errorName)
        assertEquals("ReferenceError", assertFailsWith<JsErrorException> { script.update("t", 1) }.errorName)
        assertTrue(script.hasKey("t"), "a TDZ binding exists")
        script.declare("t", 5, BindScope.LET, true)
        assertEquals(5, script.get("t"))
        script.exitScope()
        assertFalse(script.hasKey("t"))
    }

    @Test
    fun tdzCellIsInitializedInPlace() {
        script.enterScope(ContextScope.BLOCK, null)
        script.declareUninitialized("x", BindScope.CONST)
        val cell = script.bindings!!.getSlot("x")!!
        script.declare("x", 7, BindScope.CONST, true)
        assertSame(cell, script.bindings!!.getSlot("x"), "closures that captured the cell see the value")
        assertEquals(7, cell.value)
        script.exitScope()
    }

    @Test
    fun tdzShadowsTheOuterBinding() {
        script.put("s", "outer")
        script.enterScope(ContextScope.BLOCK, null)
        script.declareUninitialized("s", BindScope.LET)
        assertFailsWith<JsErrorException> { script.get("s") }
        script.exitScope()
        assertEquals("outer", script.get("s"))
    }

    @Test
    fun blockLetIsPoppedWithItsScope() {
        val fn = fnContext()
        fn.put("v", 1)
        fn.enterScope(ContextScope.BLOCK, null)
        fn.declare("v", 2, BindScope.LET, true)
        assertEquals(2, fn.get("v"))
        fn.put("w", 3) // var inside a block hoists to the function level
        fn.exitScope()
        assertEquals(1, fn.get("v"))
        assertEquals(3, fn.get("w"))
    }

    @Test
    fun varHoistsToTheEnclosingFunctionScopeLevel() {
        script.enterScope(ContextScope.FUNCTION, null)
        script.enterScope(ContextScope.BLOCK, null)
        assertEquals(1, script.findFunctionLevel())
        script.put("v", 1)
        assertEquals(1, script.bindings!!.getSlot("v")!!.level)
        script.exitScope()
        assertEquals(1, script.get("v"))
        script.exitScope()
        assertFalse(script.hasKey("v"))
        assertEquals(0, script.currentLevel)
        script.exitScope() // unbalanced exit is a no-op
        assertEquals(0, script.currentLevel)
    }

    @Test
    fun redeclarationRules() {
        val fn = fnContext()
        fn.enterScope(ContextScope.BLOCK, null)
        fn.declare("x", 1, BindScope.LET, true)
        assertEquals("SyntaxError", assertFailsWith<JsErrorException> { fn.declare("x", 2, BindScope.LET, true) }.errorName)
        fn.exitScope()
        // loop scopes: per-iteration re-declaration shadows
        fn.enterScope(ContextScope.LOOP_BODY, null)
        assertEquals(ContextScope.LOOP_BODY, fn.currentScope)
        fn.declare("i", 0, BindScope.LET, true)
        fn.declare("i", 1, BindScope.LET, true)
        assertEquals(1, fn.get("i"))
        fn.exitScope()
        assertEquals(ContextScope.FUNCTION, fn.currentScope)
    }

    @Test
    fun crossEvalTopLevelReDeclarationIsAllowed() {
        script.declare("x", 1, BindScope.LET, true)
        assertFailsWith<JsErrorException> { script.declare("x", 2, BindScope.LET, true) }
        root.evalId++
        script.declare("x", 2, BindScope.CONST, true) // REPL semantics: a later eval may re-declare
        assertEquals(2, script.get("x"))
        assertEquals(BindScope.CONST, script.bindings!!.getSlot("x")!!.scope)
    }

    @Test
    fun functionContextsResolveLexicallyNotDynamically() {
        val definer = fnContext()
        definer.put("a", "lexical")
        val caller = fnContext()
        caller.put("a", "dynamic")
        val callee = CoreContext(caller, null, arrayOf(), definer, null)
        assertEquals("lexical", callee.get("a"))
        assertSame(caller, callee.parentContext)
        assertEquals(2, callee.depth)
        // a block context (no outer) walks its parent
        val builtin = CoreContext(caller, null, null)
        assertEquals("dynamic", builtin.get("a"))
    }

    @Test
    fun capturedBindingsShareCells() {
        val definer = fnContext()
        definer.put("n", 0)
        val snapshot = BindingsStore.captured(linkedMapOf("n" to definer.bindings!!.getSlot("n")!!))
        val closure = CoreContext(script, null, arrayOf(), null, snapshot)
        closure.update("n", 1)
        assertEquals(1, definer.get("n"))
    }

    @Test
    fun thisAndStrictInheritance() {
        script.thisObject = "T"
        script.strict = true
        val child = CoreContext(root, script, 1, null, ContextScope.BLOCK, null)
        assertEquals("T", child.get("this"))
        assertTrue(child.strict)
        val call = fnContext()
        assertEquals("T", call.thisObject)
        assertFalse(call.strict, "call frames take strictness from the callee")
    }

    @Test
    fun argumentsObject() {
        val fn = fnContext(args = arrayOf(1, 2))
        val a = fn.get("arguments")
        assertTrue(a is JsArguments) // an ordinary object, not an array (Q540)
        assertSame(a, fn.get("arguments"), "one object per frame")
        assertEquals(listOf<Any?>(1, 2, 2), listOf(a.getMember("0"), a.getMember("1"), a.getMember("length")))
        assertTrue(fn.hasKey("arguments"))
        // an arrow frame sees the enclosing function's object
        val arrow = CoreContext(fn, null, arrayOf(9), fn, null)
        arrow.arrowFrame = true
        assertSame(a, arrow.get("arguments"))
        // an own binding named `arguments` shadows it
        arrow.put("arguments", "mine")
        assertEquals("mine", arrow.get("arguments"))
        // an arrow without an enclosing function: ordinary resolution
        val topArrow = CoreContext(script, null, arrayOf(), script, null)
        topArrow.arrowFrame = true
        assertSame(CoreContext.NOT_FOUND, topArrow.getOrNotFound("arguments"))
    }

    @Test
    fun lazyValuesAreResolvedOnRead() {
        var calls = 0
        script.put("lazy", JsLazy { calls++; "v" })
        assertEquals("v", script.get("lazy"))
        assertEquals(1, calls)
    }

    @Test
    fun noNameInferenceOnBindingWrites() {
        // QUIRK Q240 (fixed): NamedEvaluation is syntactic (the interpreter), binding writes never name a value
        val f = Fn()
        script.put("g", f)
        assertNull(f.name)
        val f2 = Fn()
        script.put("a", null)
        script.update("a", f2)
        assertNull(f2.name)
    }

    @Test
    fun completions() {
        val c = fnContext()
        assertFalse(c.isStopped())
        assertNull(c.stopAndBreak("outer"))
        assertTrue(c.isBreaking())
        assertEquals("outer", c.exitLabel)
        c.stopAndContinue()
        assertTrue(c.isContinuing())
        assertNull(c.exitLabel)
        assertEquals(5, c.stopAndReturn(5))
        assertEquals(ExitType.RETURN, c.exitType)
        assertEquals(5, c.returnValue)
        c.stopAndThrowAuthored("boom", 3)
        assertTrue(c.isError())
        assertEquals("boom", c.errorThrown)
        assertNull(c.returnValue)
        assertTrue(c.errorAuthored)
        assertEquals(3, c.errorAuthoredLine)
        val parent = fnContext()
        parent.updateFrom(c)
        assertTrue(parent.isError())
        assertTrue(parent.errorAuthored)
        assertEquals(3, parent.errorAuthoredLine)
        c.stopAndThrow("engine")
        assertFalse(c.errorAuthored)
        c.reset()
        assertFalse(c.isStopped())
        assertNull(c.errorThrown)
        c.restoreCompletion(ExitType.RETURN, null, null, null, false, 0)
        assertEquals(ExitType.RETURN, c.exitType, "`return null` stays a RETURN")
    }

    @Test
    fun pathAndScopeStack() {
        val program = JsParser("1").parse()
        val top = CoreContext(root, null, 0, program, ContextScope.GLOBAL, root.bindings)
        val call = CoreContext(top, program, arrayOf())
        call.iteration = 2
        assertEquals("PROGRAM.PROGRAM[2]", call.path)
        assertEquals("PROGRAM", top.toString())
        top.enterScope(ContextScope.CATCH, null)
        assertEquals("CATCH@L1", top.scopeStack!!.single().toString())
    }

    //=== slot frames ==================================================================================================

    private fun fnNode(src: String, name: String): Node {
        val program = JsParser(src).parse()
        return program.findAll(NodeType.FN_EXPR).first { it.size > 1 && it[1].text == name }
    }

    private fun argNodes(fn: Node): List<Node> =
        fn.findFirstChild(NodeType.FN_DECL_ARGS)?.findImmediateChildren(NodeType.FN_DECL_ARG) ?: emptyList()

    /** A call frame of [name] in [src] with its slot frame attached. */
    private fun framed(src: String, name: String): CoreContext {
        val fn = fnNode(src, name)
        val table = assertNotNull(SlotTable.forNodeForced(fn, argNodes(fn), fn.last()))
        val ctx = fnContext()
        ctx.frameTable = table
        ctx.frame = table.newFrame()
        return ctx
    }

    @Test
    fun frameRoutingForFunctionScopedNames() {
        val ctx = framed("function f(a) { var v = 1; const c = 2; for (;;) {} }", "f")
        val table = ctx.frameTable!!
        script.put("v", "global")
        // undeclared slot: the chain decides (var before its statement)
        assertEquals("global", ctx.get("v"))
        assertTrue(ctx.hasKey("v"))
        ctx.put("v", 10)
        assertEquals(10, ctx.frame!![table.indexOf("v")])
        assertEquals(10, ctx.get("v"))
        assertNull(ctx.bindings, "frame locals never enter the store")
        ctx.update("v", 11)
        assertEquals(11, ctx.get("v"))
        assertEquals("global", script.get("v"))
        // a body-level const: TDZ until declared, then immutable
        ctx.declare("c", null, BindScope.CONST, false)
        assertEquals("ReferenceError", assertFailsWith<JsErrorException> { ctx.get("c") }.errorName)
        assertEquals("ReferenceError", assertFailsWith<JsErrorException> { ctx.update("c", 1) }.errorName)
        ctx.declare("c", 2, BindScope.CONST, true)
        assertEquals(2, ctx.get("c"))
        assertEquals("TypeError", assertFailsWith<JsErrorException> { ctx.update("c", 3) }.errorName)
        val f = Fn()
        ctx.updateSlot(table.indexOf("v"), f)
        assertNull(f.name, "no inference on slot writes (Q240)")
    }

    @Test
    fun lexicalScopeArmsFrameSlotsAndStoreCells() {
        val src = "function f() { var acc; for (var i = 0; i < 3; i++) { let x = 'L'; let y = function () { return y; }; } }"
        val ctx = framed(src, "f")
        val block = fnNode(src, "f").findAll(NodeType.BLOCK).first { "x" in LexicalScope.compute(it).names }
        val scope = LexicalScope.of(block)
        assertSame(scope, LexicalScope.of(block), "cached on the node")
        assertEquals(listOf("x", "y"), scope.names.toList())
        val table = ctx.frameTable!!
        val slots = assertNotNull(scope.frameSlots(table))
        assertTrue(slots[0] >= 0, "x is framed (scope-confined)")
        assertEquals(-1, slots[1], "y is captured by a nested function: store")
        assertEquals(-1, table.indexOf("x"), "scope-confined: not name-routed")
        ctx.enterScope(ContextScope.BLOCK, block)
        scope.instantiate(ctx)
        assertSame(SlotTable.TDZ, ctx.frame!![slots[0]])
        val y = ctx.bindings!!.getSlot("y")!!
        assertFalse(y.initialized)
        assertEquals(1, y.level)
        ctx.exitScope()
        assertNull(ctx.bindings!!.getSlot("y"))
    }
}
