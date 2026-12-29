// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Once a sub-expression has thrown, nothing after it in the same expression runs (nor the call it feeds).
 * `b` records and throws, `ok` records and returns; the assertion is the trace `s`.
 *
 * Upstream: karate-js/src/test/java/io/karatelabs/js/AbruptCompletionShortCircuitTest.java.
 */
internal class AbruptCompletionShortCircuitTest : EvalSupport() {

    private fun trace(expected: String, expression: String) = assertEquals(
        expected,
        eval("var s = ''; function b(t) { s += t; throw 'x' } function ok(t) { s += t; return 1 } try { $expression } catch (e) { } s"),
        expression,
    )

    @Test
    fun thrownLeftOperandStopsRight() {
        trace("L", "b('L') + ok('R')")
        trace("L", "b('L') * ok('R')")
        trace("L", "b('L') instanceof ok('R')")
    }

    @Test
    fun thrownElementStopsArrayLiteral() = trace("L", "[b('L'), ok('R')]")

    @Test
    fun thrownValueStopsObjectLiteral() = trace("L", "({ a: b('L'), c: ok('R') })")

    @Test
    fun thrownArgumentStopsArgumentsAndCall() = trace("L", "(function f(x, y) { s += 'F' })(b('L'), ok('R'))")

    @Test
    fun thrownArgumentStopsConstructorCall() = trace("L", "new (function C(x) { s += 'C' })(b('L'))")

    @Test
    fun thrownSpreadArgumentStopsCall() = trace("L", "(function f() { s += 'F' })(...[b('L')])")

    @Test
    fun thrownLeftOperandStopsCommaExpression() = trace("L", "(b('L'), ok('R'))")

    @Test
    fun shortCircuitingFormsUnchanged() {
        trace("L", "b('L') ? ok('T') : ok('F')")
        trace("L", "b('L') && ok('R')")
        trace("L", "`\${b('L')}\${ok('R')}`")
        trace("L", "if (b('L')) { s += 'T' } else { s += 'F' }")
        trace("L", "while (b('L')) { s += 'B' }")
        trace("L", "for (var i = b('L'); i < 2; i++) { s += 'B' }")
        trace("L", "switch (b('L')) { case 1: s += 'C' }")
        trace("L", "b('L').foo")
        trace("L", "({})[b('L')]")
    }

    @Test
    fun cleanExpressionEvaluatesEverything() {
        trace("LR", "ok('L') + ok('R')")
        trace("LR", "[ok('L'), ok('R')]")
        trace("LRF", "(function f(x, y) { s += 'F' })(ok('L'), ok('R'))")
    }

    /** The error of the base (or index) of a member access is the one that propagates, not a TypeError on its null result. */
    @Test
    fun thrownBaseOrIndexKeepsItsError() {
        for (expression in listOf(
            "bad().x", "bad()[0]", "bad()['x']", "bad()[ok('R')]", "bad().x.y", "bad().x()", "bad()['x']()", "(bad().x)()",
            "bad()?.x", "bad()?.[ok('R')]", "bad()?.()", "bad().x`t`", "typeof bad().x", "null[bad()]", "({})[bad()]",
            "({})?.[bad()]", "({})[bad()]()", "bad().x = ok('R')", "bad().x += ok('R')", "bad().x++", "delete bad().x",
        )) {
            assertEquals(
                "the real message|",
                eval(
                    "var s = ''; function bad() { throw new Error('the real message') } function ok(t) { s += t; return 1 } " +
                        "var m = 'none'; try { $expression } catch (e) { m = e.message } m + '|' + s",
                ),
                expression,
            )
        }
    }
}
