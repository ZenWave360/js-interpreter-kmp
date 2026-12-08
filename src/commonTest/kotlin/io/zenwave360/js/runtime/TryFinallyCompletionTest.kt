// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A `finally` block runs against a clean completion; an abrupt finally replaces the try/catch completion,
 * a normal one restores it.
 *
 * Upstream: karate-js/src/test/java/io/karatelabs/js/TryFinallyCompletionTest.java (`String(x)` written
 * `'' + x` until J.010).
 */
internal class TryFinallyCompletionTest : EvalSupport() {

    @Test
    fun finallyRunsWholeAfterCleanReturn() =
        assertEquals("ab", eval("var s = ''; function f() { try { return 7 } finally { s += 'a'; s += 'b' } } f(); s"))

    @Test
    fun finallyRunsWholeAfterThrow() =
        assertEquals("ab", eval("var s = ''; function f() { try { throw 'x' } finally { s += 'a'; s += 'b' } } try { f() } catch (e) { } s"))

    @Test
    fun finallyRunsWholeAfterBreak() =
        assertEquals("ab", eval("var s = ''; for (var i = 0; i < 3; i++) { try { break } finally { s += 'a'; s += 'b' } } s"))

    @Test
    fun finallyRunsWholeAfterContinue() =
        assertEquals("abab", eval("var s = ''; for (var i = 0; i < 2; i++) { try { continue } finally { s += 'a'; s += 'b' } } s"))

    @Test
    fun finallyRunsWholeOnNormalCompletion() =
        assertEquals("tab", eval("var s = ''; function f() { try { s += 't' } finally { s += 'a'; s += 'b' } } f(); s"))

    @Test
    fun returnValueSurvivesFinally() = assertEquals(7, eval("function f() { try { return 7 } finally { 'ignored' } } f()"))

    @Test
    fun returnedNullSurvivesFinallyAsNull() =
        assertEquals("null", eval("function f() { try { return null } finally { 'ignored' } } '' + f()"))

    @Test
    fun pendingThrowSurvivesFinally() =
        assertEquals("caught:x", eval("function f() { try { throw 'x' } finally { 'ignored' } } var r; try { f() } catch (e) { r = 'caught:' + e } r"))

    @Test
    fun breakSurvivesFinally() =
        assertEquals("0:0", eval("var n = 0; for (var i = 0; i < 5; i++) { try { break } finally { 'ignored' } n++ } i + ':' + n"))

    @Test
    fun continueSurvivesFinally() =
        assertEquals(0, eval("var n = 0; for (var i = 0; i < 3; i++) { try { continue } finally { 'ignored' } n++ } n"))

    @Test
    fun returnInFinallyOverridesThrow() = assertEquals(42, eval("function f() { try { throw 'x' } finally { return 42 } } f()"))

    @Test
    fun returnInFinallyOverridesThrowFromReturnExpression() =
        assertEquals(42, eval("function inner() { throw 'x' } function f() { try { return inner() } finally { return 42 } } f()"))

    @Test
    fun returnInFinallyOverridesReturn() = assertEquals(42, eval("function f() { try { return 7 } finally { return 42 } } f()"))

    @Test
    fun throwInFinallyReplacesPendingThrow() =
        assertEquals("caught:fin", eval("function f() { try { throw 'first' } finally { throw 'fin' } } var r; try { f() } catch (e) { r = 'caught:' + e } r"))

    @Test
    fun throwInFinallyAfterCleanTry() =
        assertEquals("caught:fin", eval("function f() { try { 'ok' } finally { throw 'fin' } } var r; try { f() } catch (e) { r = 'caught:' + e } r"))

    @Test
    fun breakInFinallyOverridesThrow() =
        assertEquals("done", eval("var s = 'none'; for (var i = 0; i < 3; i++) { try { throw 'x' } finally { break } } s = 'done'; s"))

    @Test
    fun finallyAfterCatchRunsWhole() =
        assertEquals("ab", eval("var s = ''; function f() { try { throw 'x' } catch (e) { return 'r' } finally { s += 'a'; s += 'b' } } f(); s"))

    @Test
    fun returnFromCatchSurvivesFinally() =
        assertEquals("r", eval("function f() { try { throw 'x' } catch (e) { return 'r' } finally { 'ignored' } } f()"))

    @Test
    fun throwFromCatchSurvivesFinally() = assertEquals(
        "caught:rethrown",
        eval("function f() { try { throw 'x' } catch (e) { throw 'rethrown' } finally { 'ignored' } } var r; try { f() } catch (e) { r = 'caught:' + e } r"),
    )

    @Test
    fun finallyRunsWhenCatchRaisesEngineError() = assertEquals(
        "F:TypeError",
        eval("var s = ''; function f() { try { throw 'x' } catch (e) { null.foo } finally { s += 'F' } } try { f() } catch (e) { s += ':' + e.name } s"),
    )

    @Test
    fun finallyRunsWhenCatchCallsThrowingHostFunction() {
        val engine = Engine()
        engine.bindings.putMember("hostFail", JsCallable { _, _ -> throw RuntimeException("host failure") })
        assertEquals(
            "F:host failure",
            engine.eval("var s = ''; function f() { try { throw 'x' } catch (e) { hostFail() } finally { s += 'F' } } try { f() } catch (e) { s += ':' + e.message } s"),
        )
    }
}
