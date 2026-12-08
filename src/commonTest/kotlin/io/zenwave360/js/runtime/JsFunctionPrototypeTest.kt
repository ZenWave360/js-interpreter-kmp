// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `Function.prototype` and the `Function` constructor (J.010). Upstream: the J.010-deferred rows of
 * karate-js/src/test/java/io/karatelabs/js/JsFunctionTest.java (`testFunctionPrototypeToString`,
 * `testFunctionToStringReflection`, `testCallAndApply`, `testBindThisAndArgs`, `testBoundFunctionLength`,
 * `testFunctionGlobal*`) plus new rows for the fixed quirks (Q249). Still deferred: `testBuiltinMethodLengthAndName` (Date, J.015),
 * `testNewOnNonConstructorThrows` built-in rows (`Date.now`: J.015; `Math.abs` row in JsonMathRowsTest).
 */
internal class JsFunctionPrototypeTest : EvalSupport() {

    @Test
    fun functionPrototypeToString() {
        assertEquals("function(){ }", eval("var a = function(){ }; a.toString()"))
        assertEquals("function a(){ }", eval("function a(){ }; a.toString()"))
        assertEquals("Function", eval("var a = function(){ }; a.constructor.name"))
        assertEquals("Function", eval("function a(){ }; a.constructor.name"))
        assertEquals("function(){ }", eval("var a = function(){ }; a.prototype.toString = function(){ return 'foo' }; a.toString()"))
        assertEquals("function(a, b){ return a + b }", eval("var add = function(a, b){ return a + b }; add.toString()"))
        assertEquals("x => x * 2", eval("var double = x => x * 2; double.toString()"))
        assertEquals("function keys() { [native code] }", eval("Object.keys.toString()"))
        assertEquals("TypeError", eval("try { Function.prototype.toString.call({}) } catch (e) { e.name }"))
    }

    @Test
    fun callAndApply() {
        assertEquals(6, eval("function sum(a, b, c){ return a + b + c }; sum(1, 2, 3)"))
        assertEquals(6, eval("function sum(a, b, c){ return a + b + c }; sum.call(null, 1, 2, 3)"))
        assertEquals(6, eval("function sum(a, b, c){ return a + b + c }; sum.apply(null, [1, 2, 3])"))
        assertEquals("hi john", eval("function greet(pre){ return pre + this.name }; var p = { name: 'john' }; greet.call(p, 'hi ')"))
        // Q249: array-likes, no list, non-objects
        assertEquals(3, eval("(function(a, b){ return a + b }).apply(null, { length: 2, 0: 1, 1: 2 })"))
        assertEquals(true, eval("(function(a){ return a === undefined }).apply(null)"))
        assertEquals("TypeError", eval("try { (function(){}).apply(null, 1) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { Function.prototype.call.call(1) } catch (e) { e.name }"))
        assertEquals("undefined", eval("(function(x){ return typeof x }).apply(null, [,])"))
        // sloppy this substitution vs strict / built-ins see the raw thisArg
        assertEquals(true, eval("(function(){ return this === globalThis }).call(null)"))
        assertEquals(true, eval("(function(){ 'use strict'; return this === null }).call(null)"))
        assertEquals("[object Null]", eval("Object.prototype.toString.call(null)"))
    }

    @Test
    fun bindThisAndArgs() {
        assertEquals(13, eval("function f(x, y) { return this.n + x + y; }\nvar bound = f.bind({ n: 10 }, 1);\nbound(2)"))
        assertEquals(7, eval("function add(x, y) { return x + y; }\nadd.bind()(3, 4)"))
        // Q249: bound constructors construct the target; the bound `this` is ignored under `new`
        assertEquals(5, eval("function P(a, b){ this.s = a + b }; var B = P.bind({ ignored: 1 }, 2); new B(3).s"))
        assertEquals(true, eval("function P(){}; var B = P.bind(null); new B() instanceof P"))
        assertEquals("TypeError", eval("var B = (() => 1).bind(null); try { new B() } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { Function.prototype.bind.call({}) } catch (e) { e.name }"))
        // bind gives a built-in a fixed receiver: the test262 `[].flat.bind(a)()` pattern
        matchEval("var a = [[1, 2], [3, 4]]; var fn = [].flat.bind(a); fn()", "[1, 2, 3, 4]")
    }

    @Test
    fun boundFunctionLength() {
        assertEquals(3, eval("function h(a, b, c){}; h.bind(null).length"))
        assertEquals(2, eval("function h(a, b, c){}; h.bind(null, 1).length"))
        assertEquals(0, eval("function h(a, b, c){}; h.bind(null, 1, 2, 3, 4).length"))
        assertEquals(1, eval("function h(a, b = 1){}; h.bind(null).length"))
        assertEquals("bound h", eval("function h(a){}; h.bind(null).name"))
    }

    @Test
    fun functionGlobalConstructsFromSource() {
        assertEquals(5, eval("var f = new Function('a', 'b', 'return a + b'); f(2, 3)"))
        assertEquals(7, eval("var f = Function('a', 'b', 'return a + b'); f(3, 4)"))
        assertEquals(5, eval("var f = Function('a, b', 'return a + b'); f(2, 3)"))
        assertEquals(42, eval("var f = new Function('return 42'); f()"))
        assertEquals("function", eval("typeof Function"))
        assertEquals(true, eval("var f = new Function('return 1'); Object.getPrototypeOf(f) === Function.prototype"))
        assertEquals(true, eval("(function(){}).constructor === Function"))
        assertEquals("anonymous", eval("new Function().name"))
        // global scope only: no access to the caller's locals
        assertEquals("undefined", eval("(function(){ var local = 1; return new Function('return typeof local')() })()"))
    }

    @Test
    fun functionGlobalUnparsableBodyIsSyntaxError() {
        assertEquals(true, eval("try { new Function('var #x = 1;'); false } catch (e) { e instanceof SyntaxError }"))
        assertEquals(true, eval("try { Function('var 1x = 1;'); false } catch (e) { e instanceof SyntaxError }"))
    }

    @Test
    fun functionPrototypeShape() {
        assertEquals(true, eval("Object.getPrototypeOf(Function.prototype) === Object.prototype"))
        assertEquals(true, eval("Function.prototype.constructor === Function"))
        assertEquals(0, eval("Function.prototype.length"))
        assertEquals("", eval("Function.prototype.name"))
        assertEquals(1, eval("Function.prototype.call.length"))
        assertEquals(2, eval("Function.prototype.apply.length"))
        assertEquals(1, eval("Function.prototype.bind.length"))
        assertEquals(false, eval("Object.getOwnPropertyDescriptor(Function.prototype, 'call').enumerable"))
    }

    @Test
    fun indirectEvalSeesGlobalsOnly() {
        assertEquals("undefined", eval("(function(){ var local = 1; return (0, eval)('typeof local') })()"))
    }
}
