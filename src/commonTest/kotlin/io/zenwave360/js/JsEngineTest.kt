// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Public engine API: eval, error positions, budgets.
 *
 * Budget cases ported from karate-js/src/test/java/io/karatelabs/js/InterruptTest.java (thread interrupt
 * replaced by step / time budgets, D38).
 */
class JsEngineTest {

    @Test
    fun evalReturnsTheCompletionValue() {
        val engine = JsEngine()
        assertEquals(3, engine.eval("1 + 2"))
        assertEquals("ab", engine.eval("var a = 'a'; a + 'b'"))
        assertNull(engine.eval("undefined"))
        // globals persist across evals of one engine
        assertEquals("a", engine.eval("a"))
    }

    @Test
    fun runtimeErrorCarriesNameMessageAndPosition() {
        val e = assertFailsWith<JsException> { JsEngine().eval("var a = 1;\n  a.b.c;", "helpers/x.js") }
        assertEquals("TypeError", e.jsErrorName)
        assertEquals("helpers/x.js", e.sourceName)
        assertEquals(2, e.line)
        assertEquals(3, e.column)
        assertTrue(e.jsMessage!!.contains("reading 'c'"), e.jsMessage)
    }

    @Test
    fun errorInsideAFunctionPointsAtTheFailingStatement() {
        val e = assertFailsWith<JsException> { JsEngine().eval("function f() {\n  return x;\n}\nf();", "f.js") }
        assertEquals("ReferenceError", e.jsErrorName)
        assertEquals(2, e.line)
        assertEquals(3, e.column)
    }

    @Test
    fun authoredThrowPointsAtTheThrow() {
        val e = assertFailsWith<JsException> { JsEngine().eval("var a = 1;\nfunction f() {\n  throw new RangeError('r');\n}\nf();") }
        assertEquals("RangeError", e.jsErrorName)
        assertEquals("r", e.jsMessage)
        assertEquals("<eval>", e.sourceName)
        assertEquals(3, e.line)
    }

    @Test
    fun userThrownNonErrorValue() {
        val e = assertFailsWith<JsException> { JsEngine().eval("throw 'plain'") }
        assertNull(e.jsErrorName)
        assertEquals("plain", e.jsMessage)
        assertEquals(1, e.line)
    }

    @Test
    fun syntaxErrorIsAJsException() {
        val e = assertFailsWith<JsException> { JsEngine().eval("var a = 1;\nvar = 2;", "s.js") }
        assertEquals("SyntaxError", e.jsErrorName)
        assertEquals("s.js", e.sourceName)
        assertEquals(2, e.line)
        assertEquals(5, e.column)
    }

    @Test
    fun noIoOrTimerGlobals() {
        val engine = JsEngine()
        for (name in listOf("console", "setTimeout", "clearTimeout", "performance", "structuredClone", "Java", "Promise", "require", "process")) {
            assertEquals("undefined", engine.eval("typeof $name"), name)
        }
    }

    @Test
    fun stepBudgetStopsAnInfiniteLoop() {
        val engine = JsEngine().apply { maxSteps = 10_000 }
        val e = assertFailsWith<JsBudgetExceededException> { engine.eval("while (true) {}") }
        assertNull(e.jsErrorName)
        assertIs<JsException>(e)
        // a fresh eval gets a fresh budget
        assertEquals(45, engine.eval("var s = 0; for (var i = 0; i < 10; i++) s += i; s"))
    }

    @Test
    fun stepBudgetStopsNestedAndForOfLoops() {
        val engine = JsEngine().apply { maxSteps = 10_000 }
        assertFailsWith<JsBudgetExceededException> { engine.eval("while (true) { while (true) {} }") }
        assertFailsWith<JsBudgetExceededException> { engine.eval("var a = [1, 2, 3]; while (true) { for (var x of a) {} }") }
        assertFailsWith<JsBudgetExceededException> { engine.eval("do {} while (true)") }
        assertFailsWith<JsBudgetExceededException> { engine.eval("var o = {a: 1}; for (;;) { for (var k in o) {} }") }
    }

    @Test
    fun budgetBypassesJsTryCatchFinally() {
        val engine = JsEngine().apply { maxSteps = 10_000 }
        assertFailsWith<JsBudgetExceededException> { engine.eval("try { while (true) {} } catch (e) { /* swallow */ }") }
        assertFailsWith<JsBudgetExceededException> { engine.eval("for (;;) { try { while (true) {} } catch (e) {} finally { continue } }") }
        assertFailsWith<JsBudgetExceededException> { engine.eval("function f() { try { while (true) {} } finally { return 1 } } f()") }
    }

    @Test
    fun stepBudgetCountsFunctionCalls() {
        // loop-free, shallow (depth 30) but 2^31 calls: function entry is a safe point
        val engine = JsEngine().apply { maxSteps = 10_000 }
        assertFailsWith<JsBudgetExceededException> {
            engine.eval("function f(n) { if (n > 30) return; try { f(n + 1) } catch (e) {} f(n + 1) } f(0)")
        }
    }

    @Test
    fun timeBudgetStopsAnInfiniteLoop() {
        val engine = JsEngine().apply { timeoutMillis = 200 }
        val e = assertFailsWith<JsBudgetExceededException> { engine.eval("while (true) {}") }
        assertTrue(e.message!!.contains("time budget"), e.message)
    }

    @Test
    fun budgetedLoopCompletesNormallyWithinTheBudget() {
        val engine = JsEngine().apply {
            maxSteps = 1_000_000
            timeoutMillis = 60_000
        }
        assertEquals(49995000, engine.eval("var s = 0; for (var i = 0; i < 10000; i++) s += i; s"))
    }

    @Test
    fun negativeBudgetsAreRejected() {
        assertFailsWith<IllegalArgumentException> { JsEngine().maxSteps = -1 }
        assertFailsWith<IllegalArgumentException> { JsEngine().timeoutMillis = -1 }
    }
}
