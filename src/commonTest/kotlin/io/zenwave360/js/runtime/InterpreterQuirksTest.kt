// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Upstream bugs fixed in J.008 (Q240, Q241, Q500–Q506) and the recursion guard. */
internal class InterpreterQuirksTest : EvalSupport() {

    @Test
    fun q240NamedEvaluationOnlyAtSyntacticSites() {
        assertEquals("", eval("var g = (0, function(){}); g.name"))
        assertEquals("g", eval("var g = (function(){}); g.name"))
        assertEquals("h", eval("var h = () => 1; h.name"))
        assertEquals("f", eval("var o = { f: function(){} }; o.f.name"))
        assertEquals("m", eval("var o = { m() {} }; o.m.name"))
        assertEquals("x", eval("var x; x = function(){}; x.name"))
        assertEquals("d", eval("function f(d = function(){}) { return d.name } f()"))
        assertEquals("orig", eval("var a = function orig(){}; var b = a; b.name"))
    }

    @Test
    fun q241VarHoisting() {
        assertEquals("undefined", eval("typeof v; var v = 1; typeof w; var w; typeof w"))
        assertNull(eval("var r = v; var v = 1; r"))
        assertEquals(true, eval("function f() { var r = x === undefined; var x = 1; return r } f()"))
        assertEquals(true, eval("function f() { if (false) { var x = 1 } return x === undefined } f()"))
        assertEquals(1, eval("var p = 1; var p; p"))
    }

    @Test
    fun q500NamedFunctionExpressionNameIsLocal() {
        assertEquals("undefined", eval("var f = function g() { return 1 }; typeof g"))
        assertEquals(6, eval("var fact = function g(n) { return n <= 1 ? 1 : n * g(n - 1) }; fact(3)"))
        assertEquals(true, eval("var f = function g() { g = 1; return typeof g === 'function' }; f()"))
        assertEquals("TypeError", eval("var f = function g() { 'use strict'; try { g = 1 } catch (e) { return e.name } }; f()"))
    }

    @Test
    fun q501TypeofPropagatesNonReferenceErrors() {
        assertEquals("undefined", eval("typeof notDefinedAnywhere"))
        assertEquals("undefined", eval("typeof (notDefinedAnywhere)"))
        assertEquals("TypeError", eval("var a; try { typeof a.b.c } catch (e) { e.name }"))
        assertEquals("ReferenceError", eval("try { typeof x; let x; } catch (e) { e.name }"))
    }

    @Test
    fun q502NewMemberWithoutArguments() =
        assertEquals(7, eval("var ns = { C: function() { this.v = 7 } }; new ns.C().v"))

    @Test
    fun q503NumericLiteralKeysAreCanonical() {
        assertEquals(1, eval("var o = { 0x10: 1 }; o[16]"))
        assertEquals(2, eval("var o = { 1.0: 2 }; o['1']"))
    }

    @Test
    fun q504CatchParameterIsBlockScoped() {
        assertEquals("undefined", eval("try { throw 1 } catch (e) { } typeof e"))
        assertEquals("outer", eval("var e = 'outer'; try { throw 1 } catch (e) { } e"))
        assertEquals(3, eval("try { throw { a: 1, b: 2 } } catch ({ a, b }) { a + b }"))
    }

    @Test
    fun q505ForInOfBareIdentifierIsAssignment() {
        assertEquals("TypeError", eval("const c = 0; try { for (c of [1]) {} } catch (e) { e.name }"))
        assertEquals(2, eval("var x; for (x of [1, 2]) {} x"))
        assertEquals("ReferenceError", eval("'use strict'; try { for (undeclared in { a: 1 }) {} } catch (e) { e.name }"))
        assertEquals(2, eval("var o = {}; for (o.p of [1, 2]) {} o.p"))
    }

    @Test
    fun q506ShorthandPropertyOfUnresolvableName() =
        assertEquals("ReferenceError", eval("try { ({ nope }) } catch (e) { e.name }"))

    @Test
    fun recursionGuardThrowsRangeError() {
        assertEquals("RangeError", eval("function f() { return f() } try { f() } catch (e) { e.name }"))
        assertFailsWith<EngineException> { eval("function f() { return f() } f()") }
    }

    @Test
    fun q524RegexOrDivisionAfterClosingBrace() {
        assertEquals(Double.NaN, eval("var x = {} / 2; x"))
        assertEquals(Double.NaN, eval("var a = function(){} / 2; a"))
        assertEquals(true, eval("var s = 'abc', r = false; if (s) {} /b/.test(s)"))
        assertEquals(true, eval("var s = 'abc'; function f(){}\n/b/.test(s)"))
        assertEquals(true, eval("var s = 'abc'; if (s) /b/.test(s)"))
        assertEquals("x/b/", eval("var a = 'x'; `${'$'}{a}/b/`"))
        assertEquals(2, eval("var o = {return: 4}; o.return / 2"))
    }
}
