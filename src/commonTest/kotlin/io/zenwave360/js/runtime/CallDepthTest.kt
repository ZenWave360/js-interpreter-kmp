package io.zenwave360.js.runtime

import io.zenwave360.js.JsEngine
import io.zenwave360.js.JsException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Deterministic call-depth limit (OQ112) and the runtime warm-up. */
class CallDepthTest {

    private val rec = "function r(n) { return n == 0 ? 0 : 1 + r(n - 1); }"

    @Test
    fun defaultLimitIsADeterministicRangeError() {
        val e = JsEngine()
        assertEquals(100, e.maxCallDepth)
        e.eval(rec)
        assertEquals(99, e.call("r", 99))
        val ex = assertFailsWith<JsException> { e.call("r", 100) }
        assertEquals("RangeError", ex.jsErrorName)
        assertEquals("Maximum call stack size exceeded", ex.jsMessage)
        // the engine stays usable; depth starts from 0 on the next host entry
        assertEquals(99, e.call("r", 99))
    }

    @Test
    fun scriptsCanCatchIt() {
        val e = JsEngine()
        assertEquals(true, e.eval("$rec try { r(1000); false } catch (x) { x instanceof RangeError && r(50) === 50 }"))
    }

    @Test
    fun callbacksFromBuiltinsCount() {
        val e = JsEngine()
        e.maxCallDepth = 10
        // each level is two JS calls: r and the map callback
        e.eval("function m(n) { return n == 0 ? 0 : [n].map(function (x) { return 1 + m(x - 1); })[0]; }")
        assertEquals(4, e.call("m", 4))
        assertEquals("RangeError", assertFailsWith<JsException> { e.call("m", 5) }.jsErrorName)
    }

    @Test
    fun configurable() {
        val e = JsEngine()
        e.eval(rec)
        e.maxCallDepth = 5
        assertEquals(4, e.call("r", 4))
        assertFailsWith<JsException> { e.call("r", 5) }
        e.maxCallDepth = 150
        assertEquals(140, e.call("r", 140))
        assertFailsWith<IllegalArgumentException> { e.maxCallDepth = -1 }
    }

    @Test
    fun warmupScriptRuns() {
        RuntimeWarmup.run()
    }
}
