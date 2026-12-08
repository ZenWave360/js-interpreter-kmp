// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.JsParser
import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.NodeType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/SlotFrameTest.java (analyzer engagement part:
 * tables are built from parsed function nodes instead of via `Engine.eval` + reflection) and the
 * behavior parity part ([evalBoth]: flag on == flag off). Q240/Q241 fixed: `nameInferenceOnSlotWrites`
 * expects `""` for an argument (no syntactic name), `dynamicVarSemanticsPreserved` sees hoisted vars.
 * `bindEventSequencesIdentical` dropped
 * (bind events are debugger hooks, D38). [LexicalScope] computation is tested beyond upstream.
 */
internal class SlotFrameTest {

    private class Fn(val node: Node, val args: List<Node>, val body: Node)

    private fun fnOf(src: String, name: String): Fn {
        val node = JsParser(src).parse().findAll(NodeType.FN_EXPR).first { it.size > 1 && it[1].text == name }
        val args = node.findFirstChild(NodeType.FN_DECL_ARGS)?.findImmediateChildren(NodeType.FN_DECL_ARG) ?: emptyList()
        return Fn(node, args, node.last())
    }

    /** The table after the function's second call (eager for loop bodies, forced otherwise). */
    private fun tableOf(src: String, name: String): SlotTable? {
        val fn = fnOf(src, name)
        return SlotTable.forNodeEager(fn.node, fn.args, fn.body) ?: SlotTable.forNodeForced(fn.node, fn.args, fn.body)
    }

    private fun countAnnotated(node: Node): Int = (if (node.slot >= 0) 1 else 0) + (0 until node.size).sumOf { countAnnotated(node[it]) }

    @Test
    fun annotationsAreActuallyApplied() {
        val loop = fnOf("function run() { var result = 0; for (var i = 0; i < 10; i++) { result += i; } return result; }", "run")
        assertNotNull(SlotTable.forNodeEager(loop.node, loop.args, loop.body))
        assertTrue(countAnnotated(loop.body) >= 5, "got ${countAnnotated(loop.body)}")
        val mixed = fnOf("function p(items) { let r = 0; for (let i = 0; i < items.length; i++) { let item = items[i]; r += item; } return r; }", "p")
        assertNotNull(SlotTable.forNodeEager(mixed.node, mixed.args, mixed.body))
        assertTrue(countAnnotated(mixed.body) >= 7, "incl. scoped lets, got ${countAnnotated(mixed.body)}")
    }

    @Test
    fun eagerOnlyForLoopBodiesAndCachedOnTheNode() {
        val fn = fnOf("function f(a) { var x = a; return x; }", "f")
        assertNull(SlotTable.forNodeEager(fn.node, fn.args, fn.body), "loop-free: deferred")
        assertNull(SlotTable.forNodeEager(fn.node, fn.args, fn.body), "still deferred")
        val t = assertNotNull(SlotTable.forNodeForced(fn.node, fn.args, fn.body))
        assertSame(t, SlotTable.forNodeEager(fn.node, fn.args, fn.body))
        assertSame(t, SlotTable.forNodeForced(fn.node, fn.args, fn.body))
        val declined = fnOf("function g(...r) { for (;;) {} }", "g")
        assertNull(SlotTable.forNodeEager(declined.node, declined.args, declined.body))
        assertNull(SlotTable.forNodeForced(declined.node, declined.args, declined.body), "BAIL is cached")
    }

    @Test
    fun analyzerEngagesOnLoopFunction() {
        val t = assertNotNull(tableOf("function run() { var result = 0; for (var i = 0; i < 10; i++) { result += i; } return result; }", "run"))
        assertTrue(t.indexOf("result") >= 0)
        assertTrue(t.indexOf("i") >= 0)
        assertEquals(SlotTable.KIND_VAR, t.kinds[t.indexOf("i")])
        assertTrue(t.isFunctionScoped(t.indexOf("i")))
    }

    @Test
    fun analyzerEngagesOnRecursion() {
        val t = assertNotNull(tableOf("function fib(n) { if (n <= 1) return n; return fib(n - 1) + fib(n - 2); } fib(10);", "fib"))
        assertTrue(t.indexOf("n") >= 0)
        assertEquals(-1, t.indexOf("fib"), "the function's own name is a free name, not a local")
        assertEquals(t.indexOf("n"), t.paramSlots[0])
        assertEquals(SlotTable.KIND_PARAM, t.kinds[t.indexOf("n")])
    }

    @Test
    fun capturedNamesStayInStore() {
        val t = assertNotNull(tableOf("function outer() { var a = 1; var b = 2; var f = function () { return a; }; return f() + b; }", "outer"))
        assertEquals(-1, t.indexOf("a"), "captured by nested function")
        assertTrue(t.indexOf("b") >= 0, "not captured")
    }

    @Test
    fun arrowCapturesForceStore() {
        val t = assertNotNull(tableOf("function outer() { var a = 5; var unused = 1; return [1].map(x => x + a)[0]; }", "outer"))
        assertEquals(-1, t.indexOf("a"), "captured by arrow")
        assertTrue(t.indexOf("unused") >= 0)
    }

    @Test
    fun analyzerDeclinesUnsupportedShapes() {
        assertNull(tableOf("function f(...rest) { var x = 1; return x; }", "f"), "rest param bails")
        assertNull(tableOf("function f([a, b]) { var x = 1; return x; }", "f"), "destructuring param bails")
        assertNull(tableOf("function f(a, a) { var x = 1; return x; }", "f"), "duplicate param bails")
        assertNull(tableOf("function f() { return g(); }", "f"), "nothing to frame")
    }

    @Test
    fun letConstClassificationAndCatchStaysInStore() {
        val t = assertNotNull(tableOf("function f() { var v = 1; let l = 2; const c = 3; try { v = l; } catch (e) { v = c; } return v; }", "f"))
        assertTrue(t.indexOf("v") >= 0)
        assertTrue(t.indexOf("l") >= 0, "body-top-level let is function-scoped")
        assertTrue(t.indexOf("c") >= 0)
        assertEquals(SlotTable.KIND_CONST, t.kinds[t.indexOf("c")])
        assertEquals(-1, t.indexOf("e"), "catch param stays in the store")
    }

    @Test
    fun scopedLetsAreSlottedButNotNameRouted() {
        val t = assertNotNull(tableOf("function f(a) { let total = 0; for (let i = 0; i < a.length; i++) { let item = a[i]; total += item; } return total; }", "f"))
        assertTrue(t.indexOf("total") >= 0, "body-top let is name-routed")
        assertEquals(-1, t.indexOf("i"), "loop let is scope-confined: no name routing")
        assertEquals(-1, t.indexOf("item"), "block let is scope-confined: no name routing")
        assertEquals(4, t.size, "a, total, i, item all have slots")
        val slots = assertNotNull(t.lexicalSlots(arrayOf("item", "zzz")))
        assertTrue(slots[0] >= 0 && !t.isFunctionScoped(slots[0]))
        assertEquals(-1, slots[1])
        assertNull(t.lexicalSlots(arrayOf("total2")))
    }

    @Test
    fun shadowingForcesStore() {
        val t = tableOf("function f() { var x = 1; { let x = 2; } for (;;) {} return x; }", "f")
        // both declarations of x drop to the store: shadowing stays dynamic
        if (t != null) assertEquals(-1, t.indexOf("x"))
    }

    @Test
    fun switchCaseLetsAreScopedToTheCaseBlockNotTheDiscriminant() {
        val fn = fnOf("function f(k) { switch (k) { case 1: let s = 1; s; break; default: s; } for (;;) {} }", "f")
        val t = assertNotNull(SlotTable.forNodeEager(fn.node, fn.args, fn.body))
        assertEquals(-1, t.indexOf("s"))
        val sw = fn.body.findAll(NodeType.SWITCH_STMT).single()
        assertEquals(listOf("s"), LexicalScope.of(sw).names.toList())
        val refs = sw.findAll(NodeType.REF_EXPR)
        val sSlot = assertNotNull(t.lexicalSlots(arrayOf("s")))[0]
        assertTrue(refs.filter { it.text == "s" }.all { it.slot == sSlot }, "every s in the clauses")
        assertEquals(t.indexOf("k"), refs.first { it.text == "k" }.slot, "the discriminant resolves outward")
    }

    @Test
    fun programScopeFramesOnlyConfinedLets() {
        val program = JsParser("var g = 0; let top = 1; for (let i = 0; i < 3; i++) { let x = i; g += x; }").parse()
        val t = assertNotNull(SlotTable.forProgram(program))
        assertSame(t, SlotTable.forProgram(program))
        assertEquals(-1, t.indexOf("g"))
        assertEquals(-1, t.indexOf("top"))
        assertEquals(-1, t.indexOf("i"))
        assertEquals(2, t.size, "i and x")
        assertNull(SlotTable.forProgram(JsParser("let a = 1; { let b = 2; }").parse()), "loop-free program: never framed")
    }

    @Test
    fun paramDefaultsAreAnnotated() {
        val fn = fnOf("function f(a, b = a + 1) { for (;;) {} return b; }", "f")
        val t = assertNotNull(SlotTable.forNodeEager(fn.node, fn.args, fn.body))
        val defaultRef = fn.args[1].findAll(NodeType.REF_EXPR).single()
        assertEquals(t.indexOf("a"), defaultRef.slot)
        assertEquals(t.indexOf("b"), t.paramSlots[1])
    }

    @Test
    fun newFrameStartsUndeclared() {
        val t = assertNotNull(tableOf("function f(a) { var b; }", "f"))
        assertTrue(t.newFrame().all { it === SlotTable.UNDECLARED })
    }

    @Test
    fun lexicalScopeComputation() {
        fun scopeOf(src: String, type: NodeType) = LexicalScope.compute(JsParser(src).parse().findAll(type).first())
        assertSame(LexicalScope.NONE, scopeOf("{ var a = 1; function f() {} }", NodeType.BLOCK))
        val block = scopeOf("{ let a = 1, [b, c] = [2, 3]; const d = 4; }", NodeType.BLOCK)
        assertEquals(listOf("a", "b", "c", "d"), block.names.toList())
        assertEquals(listOf(BindScope.LET, BindScope.LET, BindScope.LET, BindScope.CONST), block.scopes.toList())
        assertEquals(listOf("i"), scopeOf("for (let i = 0; i < 1; i++) {}", NodeType.FOR_STMT).names.toList())
        assertEquals(listOf(BindScope.CONST), scopeOf("for (const k of []) {}", NodeType.FOR_STMT).scopes.toList())
        assertSame(LexicalScope.NONE, scopeOf("for (var i = 0; i < 1; i++) {}", NodeType.FOR_STMT))
        assertEquals(listOf("p", "q"), LexicalScope.compute(JsParser("let p; const q = 1; var r;").parse()).names.toList())
    }

    @Test
    fun lexicalScopeInstantiateGlobalKeepsEarlierEvalBindings() {
        val ctx = CoreContext()
        ctx.declare("p", 1, BindScope.LET, true)
        val program = JsParser("let p = 2; let q = 3;").parse()
        LexicalScope.compute(program).instantiateGlobal(ctx)
        assertEquals(1, ctx.get("p"), "left as is until the new declaration runs")
        assertTrue(ctx.hasKey("q"))
        assertEquals(false, ctx.bindings!!.getSlot("q")!!.initialized)
    }

    //=== behavior parity (flag on == flag off) ========================================================================

    @Test
    fun shadowingParity() {
        assertEquals(1, evalBoth("function f() { var x = 1; { let x = 2; } return x; } f()"))
        assertEquals(21, evalBoth("function f() { var x = 1; var r; { let x = 2; r = x; } return r * 10 + x; } f()"))
    }

    @Test
    fun mixedWorkloadShape() {
        // the published Mixed row's processData, verbatim shape
        val r = evalBoth(
            """
            function processData(items) {
                let result = { sum: 0, count: 0, values: [] };
                for (let i = 0; i < items.length; i++) {
                    let item = items[i];
                    if (item.active) {
                        result.sum += item.value;
                        result.count++;
                        result.values.push(item.value * 2);
                    }
                }
                result.average = result.count > 0 ? result.sum / result.count : 0;
                return result;
            }
            let data = [];
            for (let i = 0; i < 20; i++) {
                data.push({ id: i, value: i * 10, active: i % 3 !== 0 });
            }
            let output = processData(data);
            output.sum + output.average;
            """.trimIndent(),
        )
        assertTrue(r is Number)
    }

    @Test
    fun tdzAndConstSemantics() {
        assertEquals("caught", evalBoth("function f() { try { return x + 1; } catch (e) { } let x; return 'caught'; } f()"))
        assertEquals(true, evalBoth("function f() { let x; return x === undefined; } f()"))
        assertEquals(5, evalBoth("function f() { let x; x = 5; return x; } f()"))
        assertEquals("caught", evalBoth("function f() { const c = 1; try { c = 2; } catch (e) { return 'caught'; } return 'no'; } f()"))
        assertEquals("caught", evalBoth("function f() { try { for (const i = 0; i < 3; i++) { } } catch (e) { return 'caught'; } return 'no'; } f()"))
    }

    @Test
    fun blockLetRearmsPerIteration() {
        assertEquals("TLTLTL", evalBoth("var x = 'g'; function f() { var acc = ''; for (var i = 0; i < 3; i++) { try { acc += x; } catch (e) { acc += 'T'; } let x = 'L'; acc += x; } return acc; } f()"))
        assertEquals(10, evalBoth("function f(n) { let t = 0; for (let i = 0; i < n; i++) { t += i; } return t; } f(5)"))
        assertEquals(3, evalBoth("function f() { for (let i = 0; i < 99; i++) { if (i >= 3) return i; } } f()"))
    }

    @Test
    fun scopedLetPlainAssignmentWritesTheSlot() {
        assertEquals("zz", evalBoth("function f() { let acc = ''; let n = 0; while (n < 2) { let s = 'a'; s = 'z'; acc += s; n++; } return acc; } f()"))
        assertEquals("zz", evalBoth("function f() { let acc = ''; let n = 0; while (n < 2) { let s = 'a'; if (true) { s = 'z'; } acc += s; n++; } return acc; } f()"))
        assertEquals("z0z1", evalBoth("function f() { let acc = ''; for (let i = 0; i < 2; i++) { let s = 'a'; s = 'z'; acc += s + i; } return acc; } f()"))
        assertEquals("zzz", evalBoth("function f() { if (true) { let s = 'a'; s = 'z'; return s; } } f() + f() + f()"))
        assertEquals("g", evalBoth("var s = 'g'; function f() { let n = 0; while (n < 1) { let s = 'a'; s = 'z'; n++; } return s; } f()"))
        assertEquals("undefined", evalBoth("function f() { let n = 0; while (n < 1) { let s = 'a'; s = 'z'; n++; } return typeof s; } f()"))
    }

    @Test
    fun hotShapesComputeCorrectly() {
        assertEquals(55, evalBoth("function fib(n) { if (n <= 1) return n; return fib(n - 1) + fib(n - 2); } fib(10)"))
        assertTrue(evalBoth("function run() { var result = 0; for (var i = 0; i < 400; i++) { result += i * 2 + i / 2 - i % 7; result = result * 1.01; } return result; } run()") is Number)
    }

    @Test
    fun dynamicVarSemanticsPreserved() {
        // QUIRK Q241 (fixed): vars are hoisted, a read before the var line sees the local `undefined`
        assertNull(evalBoth("var x = 42; function f() { var y = x; var x = 1; return y; } f()"))
        assertEquals(31, evalBoth("var g = 1; function f() { g = 2; var g = 3; return g; } f() * 10 + g"))
    }

    @Test
    fun paramDefaultsAndArguments() {
        assertEquals(6, evalBoth("function f(a, b = a + 1) { return b; } f(5)"))
        assertEquals(2, evalBoth("function f(a) { return arguments[1]; } f(1, 2)"))
        assertEquals(7, evalBoth("function f(a, b) { return a + (b === undefined ? 6 : b); } f(1)"))
    }

    @Test
    fun nameInferenceOnSlotWrites() {
        assertEquals("g", evalBoth("function f() { var g = function () {}; return g.name; } f()"))
        // QUIRK Q240 (fixed): an argument is no NamedEvaluation site
        assertEquals("", evalBoth("function f(p) { return p.name; } f(function () {})"))
        assertEquals("a", evalBoth("function f() { var a; a = function () {}; return a.name; } f()"))
    }

    @Test
    fun closureCellsShared() =
        assertEquals(2, evalBoth("function counter() { var n = 0; return { inc: function () { n++; return n; } }; } var c = counter(); c.inc(); c.inc()"))

    @Test
    fun loopAndCompoundOperators() {
        assertEquals(6, evalBoth("function f(a) { var t = 0; for (var v of a) t += v; return t; } f([1, 2, 3])"))
        assertEquals(3, evalBoth("function f(p) { var q = p; q ||= 3; return q; } f(null)"))
        assertEquals(123, evalBoth("function f() { var i = 1; var a = i++; var b = i; return a * 100 + b * 10 + ++i; } f()"))
    }

    @Test
    fun storeAndSlotInterop() {
        assertEquals(3, evalBoth("function f(p) { var [a, b] = p; return a + b; } f([1, 2])"))
        assertEquals("undefined", evalBoth("function f() { return typeof zzz; } f()"))
        assertEquals(5, evalBoth("function f() { var r = 0; try { throw 5; } catch (e) { r = e; } return r; } f()"))
    }

    @Test
    fun hoistedFunctionDeclarations() =
        assertEquals(9, evalBoth("function f() { var r = g(); function g() { return 9; } return r; } f()"))
}
