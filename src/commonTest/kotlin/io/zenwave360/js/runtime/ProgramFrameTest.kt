// Copyright (c) 2026 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.JsParser
import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Evaluates [src] in a fresh engine with [SlotTable.enabled] = [enabled]. */
internal fun evalFlag(src: String, enabled: Boolean): Any? = withSlots(enabled) { Engine().eval(src) }

internal fun <T> withSlots(enabled: Boolean, block: () -> T): T {
    val prev = SlotTable.enabled
    SlotTable.enabled = enabled
    try {
        return block()
    } finally {
        SlotTable.enabled = prev
    }
}

/** Flag on and off give the same result; returns the flag-on one. */
internal fun evalBoth(src: String): Any? {
    val on = evalFlag(src, true)
    val off = evalFlag(src, false)
    assertEquals(off, on, "flag-on result differs from flag-off for:\n$src")
    return on
}

/**
 * Program-scope slot frames: only let/const confined to nested blocks / C-style for-inits get slots;
 * flag parity on results and host-visible bindings.
 *
 * Upstream: karate-js/src/test/java/io/karatelabs/js/ProgramFrameTest.java. `fns.push(...)` written as an
 * index write on an object. `indirectEvalConfinedNameVisibility` and `evalWithIsolationUnchanged` ported in J.009.
 * Dropped: `asyncCallbackCapturesForceStoreAndSurviveTheLoop` (setTimeout, D38),
 * `sharedAstConcurrentFirstAnalysis` (JVM threads), `bindEventSequencesIdentical` (bind events, D38).
 */
internal class ProgramFrameTest {

    private fun parse(src: String): Node = JsParser(Source(src)).parse()

    private fun tableOf(src: String): SlotTable? = SlotTable.forProgram(parse(src))

    private fun countAnnotated(node: Node): Int = (if (node.slot >= 0) 1 else 0) + (0 until node.size).sumOf { countAnnotated(node[it]) }

    private fun Engine.hasBinding(name: String) = bindings.getSlot(name) != null

    @Test
    fun engagesOnLoopyTopLevelAndSlotsOnlyConfinedNames() {
        val t = tableOf("let total = 0; for (let i = 0; i < 10; i++) { let d = i * 2; total += d; } total;")
        assertNotNull(t)
        assertEquals(2, t.size)
        assertEquals(-1, t.indexOf("i"))
        assertEquals(-1, t.indexOf("d"))
        assertEquals(-1, t.indexOf("total"))
    }

    @Test
    fun annotationsAreActuallyApplied() {
        val program = parse("let s = ''; for (let i = 0; i < 50; i++) { s += 'item' + i + ','; } s.split(',').length;")
        assertNotNull(SlotTable.forProgram(program))
        assertTrue(countAnnotated(program) >= 3)
    }

    @Test
    fun declinesLoopFreeAndUnconfinedShapes() {
        assertNull(tableOf("let a = 1; let b = a + 2; b;"))
        assertNull(tableOf("(function() { for (var i = 0; i < 3; i++) { } })();"))
        assertNull(tableOf("var t = 0; for (t = 0; t < 5; t++) { } t;"))
    }

    @Test
    fun capturedAndShadowedConfinedNamesStayInStore() {
        assertNull(tableOf("var fns = []; for (let i = 0; i < 3; i++) { fns.push(function () { return i; }); } fns.length;"))
        val shadowed = tableOf("var x = 1; var r = 0; for (let q = 0; q < 3; q++) { let x = 2; r += x; } r;")
        assertNotNull(shadowed)
        assertEquals(1, shadowed.size)
    }

    @Test
    fun benchmarkRowShapesComputeCorrectly() {
        assertTrue(evalBoth("let result = 0; for (let i = 0; i < 100; i++) { result += i * 2 + i / 2 - i % 7; result = result * 1.01; } result;") is Number)
        assertEquals(51, evalBoth("let s = ''; for (let i = 0; i < 50; i++) { s += 'item' + i + ','; } s.split(',').length;"))
        assertEquals(10, evalBoth("let t = 0; for (let i = 0; i < 5; i++) { t += i; } t;"))
        assertEquals(3, evalBoth("for (let i = 0; i < 99; i++) { if (i >= 3) break; } 3;"))
    }

    @Test
    fun closuresOverLoopVarCapturePerIteration() =
        assertEquals(3, evalBoth("var fns = {}; for (let i = 0; i < 3; i++) { fns[i] = function () { return i; }; } fns[0]() + fns[1]() + fns[2]();"))

    @Test
    fun blockLetRearmsPerIteration() {
        assertEquals("TLTLTL", evalBoth("var acc = ''; for (var i = 0; i < 3; i++) { try { acc += typeof x; } catch (e) { acc += 'T'; } let x = 'L'; acc += x; } acc;"))
        assertEquals("TTT", evalBoth("var x = 'g'; var acc = ''; for (var i = 0; i < 3; i++) { try { acc += x; } catch (e) { acc += 'T'; } let x = 'L'; } acc;"))
    }

    @Test
    fun tdzAndConstSemantics() {
        assertEquals("caught", evalBoth("var r; { try { r = x + 1; } catch (e) { r = 'caught'; } let x; } r;"))
        assertEquals(true, evalBoth("var r; { let x; r = x === undefined; } r;"))
        assertEquals(5, evalBoth("var r; { let x; x = 5; r = x; } r;"))
        assertEquals("caught", evalBoth("var r = 'no'; { const c = 1; try { c = 2; } catch (e) { r = 'caught'; } } r;"))
        assertEquals("caught", evalBoth("var r = 'no'; try { for (const i = 0; i < 3; i++) { } } catch (e) { r = 'caught'; } r;"))
    }

    @Test
    fun labelledBreakAndContinue() {
        assertEquals(6, evalBoth("var t = 0; outer: for (let i = 0; i < 3; i++) { for (let j = 0; j < 3; j++) { if (j > i) continue outer; t += 1; } } t;"))
        assertEquals(4, evalBoth("var t = 0; outer: for (let i = 0; i < 9; i++) { for (let j = 0; j < 9; j++) { t += 1; if (t >= 4) break outer; } } t;"))
    }

    @Test
    fun confinedNamesInvisibleAfterTheirBlock() {
        assertEquals("undefined", evalBoth("for (let i = 0; i < 3; i++) { } typeof i;"))
        assertEquals("undefined", evalBoth("{ let q = 1; while (q < 2) { q++; } } typeof q;"))
    }

    @Test
    fun engineBindingsNeverSeeConfinedNames() = withSlots(true) {
        val engine = Engine()
        engine.eval("let top = 7; for (let i = 0; i < 3; i++) { let inner = i; top += inner; }")
        assertTrue(engine.hasBinding("top"))
        assertFalse(engine.hasBinding("i"))
        assertFalse(engine.hasBinding("inner"))
        assertEquals("undefined", engine.eval("typeof i"))
        assertEquals(3, engine.eval("var n = 0; for (let i = 0; i < 3; i++) { n++; } n;"))
    }

    @Test
    fun sharedAstAcrossEnginesGetsFreshFrames() = withSlots(true) {
        val program = parse("let t = 0; for (let i = 0; i < 5; i++) { t += i; } t;")
        assertEquals(10, Engine().eval(program))
        assertEquals(10, Engine().eval(program))
    }

    @Test
    fun switchCaseLetsStayConservative() =
        assertEquals(7, evalBoth("var out = 0; for (var i = 0; i < 2; i++) { switch (i) { case 0: let x = 3; out += x; break; default: let y = 4; out += y; } } out;"))

    @Test
    fun tryCatchFinallyBlockBoundaries() {
        assertEquals("0!1!", evalBoth("var out = ''; for (var i = 0; i < 2; i++) { try { let x = i; out += x; } catch (e) { let y = e; out += y; } finally { let z = '!'; out += z; } } out;"))
        assertEquals("c0!c1!", evalBoth("var out = ''; for (var i = 0; i < 2; i++) { try { throw i; } catch (e) { let y = e; out += 'c' + y; } finally { let z = '!'; out += z; } } out;"))
    }

    @Test
    fun forOfBindingsStayStoreBacked() =
        assertEquals("127", evalBoth("var out = ''; for (let x of [1, 2]) { out += x; } for (let [a, b] of [[3, 4]]) { out += a + b; } out;"))

    @Test
    fun nestedBlockShadowInsideLoop() =
        assertEquals("T0T1", evalBoth("var x = 'g'; var out = ''; for (var i = 0; i < 2; i++) { { try { out += x; } catch (e) { out += 'T'; } let x = i; out += x; } } out;"))

    @Test
    fun implicitGlobalFromFramedLoopBody() {
        assertEquals(1, evalBoth("var out; for (let i = 0; i < 1; i++) { let local = i; implicitProgramFrameGlobal = local + 1; } out = implicitProgramFrameGlobal; out;"))
        assertEquals("caught", evalBoth("'use strict'; var r = 'no'; try { for (let i = 0; i < 1; i++) { let local = i; strictImplicitGlobal = local; } } catch (e) { r = 'caught'; } r;"))
    }

    @Test
    fun computedAccessorSubtreeStaysConservative() =
        assertEquals(3, evalBoth("var out = 0; for (var i = 0; i < 1; i++) { let key = 'x'; let obj = { get [key]() { return 3; } }; out = obj.x; } out;"))

    @Test
    fun repeatedEvalOfOneAstInOneEngine() = withSlots(true) {
        val engine = Engine()
        val program = parse("var n = 0; for (let i = 0; i < 4; i++) { let d = i; n += d; } n;")
        assertEquals(6, engine.eval(program))
        assertEquals(6, engine.eval(program))
        val decl = parse("let top = 1; for (let i = 0; i < 2; i++) { top += i; } top;")
        assertEquals(2, engine.eval(decl))
        assertEquals(2, engine.eval(decl))
    }

    @Test
    fun evalWithIsolationUnchanged() {
        withSlots(true) {
            val engine = Engine()
            assertEquals(6, engine.evalWith("let sum = 0; for (let i = 0; i < 4; i++) { sum += i; } sum;", HashMap()))
            assertFalse(engine.bindingsView.containsKey("sum"), "evalWith keeps declarations out of engine bindings")
            assertFalse(engine.bindingsView.containsKey("i"))
        }
    }

    @Test
    fun indirectEvalConfinedNameVisibility() {
        val loopy = "var out = ''; for (var i = 0; i < 2; i++) { let x = i; out += eval('typeof x'); } out;"
        assertEquals("undefinedundefined", evalFlag(loopy, true), "framed: spec-correct global-only eval scope")
        assertEquals("numbernumber", evalFlag(loopy, false), "legacy shared-store leak-through, kill-switch behavior")
        assertEquals("number", evalBoth("var out = ''; { let x = 1; out += eval('typeof x'); } out;"))
        assertEquals("undefined", evalBoth("function f() { let out = ''; { let x = 1; out += eval('typeof x'); } return out; } f();"))
    }
}
