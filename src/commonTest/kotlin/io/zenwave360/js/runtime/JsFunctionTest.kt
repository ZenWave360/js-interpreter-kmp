// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsFunctionTest.java. Deferred (need built-ins):
 * `Array.prototype.map/reduce/join/filter`, `JSON.stringify` (rest row: JsonMathRowsTest, J.013) in the rest, callback and
 * escaped-quotes cases; `Function.prototype.toString/call/apply/bind`, `fn.constructor`, `Function`
 * constructor (J.010: `testFunctionPrototypeToString`, `testCallAndApply` beyond the plain call,
 * `testBindThisAndArgs`, `testBoundFunctionLength`, `testFunctionGlobal*`); `Date` (J.015:
 * `testBuiltinMethodLengthAndName`, the `Date.now` half of `testNewOnNonConstructorThrows`; `Math` row in JsonMathRowsTest). Dropped:
 * `Reflect` (D38: `testReflectConstructAndApply`, `testHolesInArgumentsListAreUndefined`). Function
 * source is read through the host-side `toString` (the JS-side `toString` is J.010).
 */
internal class JsFunctionTest : EvalSupport() {

    @Test
    fun functionNested() {
        assertEquals(true, eval("var a = {}; a.b = function(){ return true }; a.b()"))
        assertEquals(true, eval("var a = {}; a.b = function(){ return true }; a['b']()"))
        assertEquals(2, eval("var a = function(){}; a.b = [1, 2, 3]; a['b'][1]"))
    }

    @Test
    fun arrowFunction() {
        assertEquals(true, eval("var a = () => true; a()"))
        assertEquals(true, eval("var a = x => true; a()"))
        assertEquals(2, eval("var a = x => x; a(2)"))
        assertEquals(2, eval("var a = (x) => x; a(2)"))
        assertEquals(5, eval("var fn = (x, y) => x + y; fn(2, 3)"))
    }

    @Test
    fun arrowFunctionUndefinedArg() {
        assertEquals(true, eval("var a = x => x === undefined; a(undefined)"))
        assertEquals(true, eval("var a = (x) => x === undefined; a(undefined)"))
        assertEquals(true, eval("var a = (x, y) => x === undefined; a(undefined, 1)"))
        assertEquals(true, eval("var a = function(x) { return x === undefined }; a(undefined)"))
        assertEquals(true, eval("var a = x => x === undefined; a()"))
        assertEquals(true, eval("var a = (x) => x === undefined; a()"))
    }

    @Test
    fun arrowFunctionPassThroughUndefined() {
        assertEquals(true, eval("var identity = x => x; identity(undefined) === undefined"))
        assertEquals(true, eval("var identity = (x) => x; identity(undefined) === undefined"))
    }

    @Test
    fun functionBlocksAndReturn() {
        assertNull(eval("var a = function(){ }; a()"))
        assertEquals(true, eval("var a = function(){ return true; 'foo' }; a()"))
        assertEquals("foo", eval("var a = function(){ if (true) return 'foo'; return 'bar' }; a()"))
        assertEquals("foo", eval("var a = function(){ for (var i = 0; i < 2; i++) { return 'foo' }; return 'bar' }; a()"))
        assertNull(eval("var a = () => {}; a()"))
        assertNull(eval("var a = () => { true }; a()"))
        assertEquals(true, eval("var a = () => { return true }; a()"))
        assertEquals(true, eval("var a = () => { return true; 'foo' }; a()"))
    }

    @Test
    fun functionCompletionValueIsUndefinedNotNull() {
        assertEquals("undefined", eval("typeof (function(){ return; })()"))
        assertEquals("undefined", eval("typeof (function(){})()"))
        assertEquals(true, eval("(function(){ return; })() === undefined"))
        assertEquals(true, eval("(function(){})() === undefined"))
        assertEquals(false, eval("(function(){ return; })() === null"))
        assertEquals(false, eval("(function(){})() === null"))
        assertEquals("undefined", eval("typeof (() => { return; })()"))
        assertEquals(true, eval("(() => {})() === undefined"))
        assertEquals(true, eval("(function(){ if (true) { return; } })() === undefined"))
        assertEquals(true, eval("(function(){ for (;;) { return; } })() === undefined"))
        assertEquals("object", eval("typeof (function(){ return null; })()"))
        assertEquals(true, eval("(function(){ return null; })() === null"))
        assertEquals(false, eval("(function(){ return null; })() === undefined"))
        assertEquals("undefined", eval("var o = { f: function(){ return; } }; typeof o.f()"))
        assertEquals("undefined", eval("function f(){ return; }; typeof f()"))
        assertEquals(true, eval("(function(){ try { return; } finally { } })() === undefined"))
    }

    @Test
    fun functionCompletionValueUnwrapsToNullAtHostBoundary() {
        assertNull(eval("(function(){ return; })()"))
        assertNull(eval("(function(){})()"))
        assertNull(eval("var a = function(){ }; a()"))
        eval("var f = function(){ return; }")
        assertNull(callFromHost(get("f")))
    }

    @Test
    fun functionArgsMissing() {
        assertEquals(true, eval("var a = function(b){ return b }; a() === undefined"))
    }

    @Test
    fun functionNew() {
        assertEquals("foo", eval("var a = function(x){ this.b = x }; c = new a('foo'); c.b"))
    }

    @Test
    fun functionNewNoBrackets() {
        assertEquals("foo", eval("var a = function(){ this.b = 'foo' }; c = new a; c.b"))
    }

    @Test
    fun functionArguments() {
        assertEquals(listOf(1, 2), list(eval("var a = function(){ return arguments }; [...a(1, 2)]")))
    }

    @Test
    fun functionCallSpread() {
        assertEquals(listOf(1, 2), list(eval("var a = function(){ return arguments }; var b = [1, 2]; [...a(...b)]")))
    }

    @Test
    fun arrowReadsEnclosingFunctionArguments() {
        assertEquals(listOf(1, 2), list(eval("function f(){ var g = () => arguments; return [...g('x')] }\nf(1, 2)")))
    }

    @Test
    fun nestedArrowReadsEnclosingFunctionArguments() {
        assertEquals(listOf(7), list(eval("function f(){ var g = () => () => arguments; return [...g('x')('y')] }\nf(7)")))
    }

    @Test
    fun arrowArgumentsSharesIdentityWithEnclosing() {
        assertEquals(true, eval("function f(){ var g = () => arguments; return g() === arguments }\nf(1)"))
    }

    @Test
    fun arrowParameterNamedArgumentsShadowsImplicitObject() {
        assertEquals(42, eval("function f(x){ return ((arguments) => () => arguments)(42) }\nf(1)()"))
    }

    @Test
    fun arrowArgumentsCalledAfterEnclosingReturns() {
        assertEquals(listOf(3, 4), list(eval("function f(){ return () => arguments }\n[...f(3, 4)()]")))
    }

    @Test
    fun functionSourceReflection() {
        eval("var add = function(a, b){ return a + b }; function multiply(x, y){ return x * y }; var double = x => x * 2; var add2 = (a, b) => { return a + b }")
        assertEquals("function(a, b){ return a + b }", get("add").toString())
        assertEquals("function multiply(x, y){ return x * y }", get("multiply").toString())
        assertEquals("x => x * 2", get("double").toString())
        assertEquals("(a, b) => { return a + b }", get("add2").toString())
    }

    @Test
    fun functionSerializationForDriverExpressions() {
        fun src(s: String): String {
            eval("var fn = $s")
            return get("fn").toString()
        }
        for (s in listOf(
            "_ => _.value", "_ => _.textContent", "_ => !_.disabled", "_ => _.getAttribute('data-id')",
            "_ => _.querySelector('.child')", "_ => _.map(e => e.textContent)", "els => els.filter(e => e.disabled)",
            "_ => _.style.display === 'none'", "_ => { var v = _.value; return v.trim() }",
            "() => locateAll('.border-bottom').length == 0", "x => x + 1",
        )) assertEquals(s, src(s))
    }

    @Test
    fun functionCanBePassedAndSerialized() {
        eval("var fn = _ => _.value")
        val fn = get("fn")
        assertTrue(fn is JsFunction)
        assertEquals("_ => _.value", (fn as JsFunction).source)
    }

    @Test
    fun functionWrapperToStringNotObjectDefault() {
        eval("function find(title){ return title }")
        val fn = get("find")
        assertTrue(fn is JsFunctionWrapper)
        assertFalse(fn.toString().contains("@"))
        assertEquals("function find(title){ return title }", fn.toString())
        assertEquals("result: function find(title){ return title }", "result: $fn")
    }

    @Test
    fun functionDeclarationRest() {
        assertEquals(listOf(1, 2, 3), list(eval("function sum(...args) { return args }; sum(1, 2, 3)")))
        assertEquals(listOf(2, 3), list(eval("function f(first, ...rest) { return rest }; f(1, 2, 3)")))
        assertEquals(0, eval("var f = (...r) => r.length; f()"))
    }

    @Test
    fun functionDeclarationDefault() {
        assertEquals(3, eval("function foo(a, b = 2) { return a + b }; foo(1)"))
        assertEquals(2, eval("function foo(a, b = 2) { return a + b }; foo(1, 1)"))
        assertEquals(1, eval("function foo(a, b = 2) { return a + b }; foo(1, null)"))
        assertEquals(3, eval("function foo(a, b = 2) { return a + b }; foo(1, undefined)"))
        assertEquals(2, eval("function foo(a, b = a + 1) { return b }; foo(1)"))
    }

    @Test
    fun functionDeclarationDestructuring() {
        assertEquals(5, eval("function foo([a, b]) { return a + b }; foo([2, 3])"))
        assertEquals(5, eval("function foo({ a, b }) { return a + b }; foo({ a: 2, b: 3 })"))
    }

    @Test
    fun currying() {
        assertEquals(28, eval("function multiply(a) { return function(b) { return a * b } }; multiply(4)(7)"))
    }

    @Test
    fun nestedFunctionReturnValue() {
        assertEquals("outer", eval("function outer() { function inner() { return 'inner'; } var x = inner(); return 'outer'; } outer();"))
        assertEquals(12, eval("function outer(n) { function double(x) { return x * 2; } function half(x) { return x / 2; } var a = double(n); var b = half(a); return a + b; } outer(4);"))
    }

    @Test
    fun iife() {
        assertEquals("hello", eval("(function(){ return 'hello' })()"))
    }

    @Test
    fun iifeConstShadowing() {
        val engine = Engine()
        engine.eval("const testVar = 1;")
        assertEquals(1, engine.eval("testVar"))
        assertEquals(3, engine.eval("(function(){ const testVar = 3; return testVar; })()"))
        assertEquals(1, engine.eval("testVar"))
    }

    @Test
    fun plainCall() {
        assertEquals(6, eval("function sum(a, b, c){ return a + b + c }; sum(1, 2, 3)"))
    }

    @Test
    fun getReferenceAndInvoke() {
        eval("var a = function(name){ return 'hello ' + name }")
        assertEquals("hello world", callFromHost(get("a"), "world"))
    }

    @Test
    fun escapedQuotesInStringLiterals() {
        eval("var code = \"arr.filter(function(x) { return x.includes(\\\"foo\\\"); })\"")
        assertEquals("arr.filter(function(x) { return x.includes(\"foo\"); })", get("code"))
        eval("var s2 = \"return x.includes(\\\"foo\\\"); })\"")
        assertEquals("return x.includes(\"foo\"); })", get("s2"))
        val jsonPayload = "agent.eval(\"arr.filter(function(x) { return x.includes(\\\"foo\\\"); })\")"
        eval("var payload = \"" + jsonPayload.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
        assertEquals(jsonPayload, get("payload"))
    }

    //=== lexical scoping ==============================================================================================

    @Test
    fun calleeClosureNotShadowedByCallerParam() {
        assertEquals("jdbc:fake", eval(
            "var dbConfig = { url: 'jdbc:fake' };\n" +
                "var factory = function(config) { return { read: function() { return config.url; } }; };\n" +
                "var db = factory(dbConfig);\n" +
                "var caller = function(config) { return config.db.read(); };\n" +
                "caller({ db: db });",
        ))
    }

    @Test
    fun calleeClosureNotShadowedByCallerVarOrLet() {
        assertEquals(1, eval("var x = 1; var inner = function() { return x; }; var outer = function() { var x = 99; return inner(); }; outer();"))
        assertEquals(1, eval("var x = 1; var inner = function() { return x; }; var outer = function() { let x = 99; return inner(); }; outer();"))
    }

    @Test
    fun nestedFunctionUsesLexicalNotDynamicScope() {
        assertEquals("from-outer", eval(
            "var inner;\nfunction outer() { var secret = 'from-outer'; inner = function() { return secret; }; }\nouter();\n" +
                "function middleman() { var secret = 'from-middleman'; return inner(); }\nmiddleman();",
        ))
    }

    @Test
    fun arrowFunctionClosureLexical() {
        assertEquals("captured", eval("var captured = 'captured'; var arrow = () => captured; var caller = function(captured) { return arrow(); }; caller('caller-local');"))
    }

    @Test
    fun callerCannotReadCalleesLocals() {
        assertEquals("undefined", eval("function inner() { var hidden = 42; }\nfunction outer() { inner(); return typeof hidden; }\nouter();"))
    }

    @Test
    fun assignmentToOuterVarFollowsLexicalScope() {
        val src = "var x = 'lexical-original';\nfunction mutator() { x = 'lexical-was-mutated'; return null; }\n" +
            "function caller() { var x = 'caller-local'; mutator(); return x; }\n"
        assertEquals("lexical-was-mutated", eval(src + "caller(); x;"))
        assertEquals("caller-local", eval(src + "caller();"))
    }

    @Test
    fun functionStoredInObjectInvokedFromAnotherFunction() {
        assertEquals(7, eval("function makeAdder(x) { return { add: function(y) { return x + y; } }; }\nvar a = makeAdder(3);\nfunction callIt(x) { return x.adder.add(4); }\ncallIt({ adder: a });"))
    }

    @Test
    fun twoDeepClosuresUseTheirOwnLexicalScopes() {
        assertEquals(listOf("a-val", "b-val"), list(eval(
            "function makeA() { var v = 'a-val'; return function(){ return v; }; }\n" +
                "function makeB() { var v = 'b-val'; return function(){ return v; }; }\nvar fa = makeA();\nvar fb = makeB();\n[fa(), fb()];",
        )))
    }

    @Test
    fun functionDeclarationHoisting() {
        assertEquals(42, eval("foo();\nfunction foo() { return 42; }"))
        assertEquals("tagged", eval("foo.tag = 'tagged';\nfunction foo() {}\nfoo.tag"))
    }

    @Test
    fun hostValueCapturedSurvivesAcrossCallBoundary() {
        val engine = Engine()
        engine.bindings.putMember("host", mapOf("ping" to "pong"))
        assertEquals("pong", engine.eval(
            "var captured = host;\nvar factory = function() { return function() { return captured.ping; }; };\n" +
                "var f = factory();\nvar caller = function(host) { return f(); };\ncaller({ ping: 'wrong' });",
        ))
    }

    @Test
    fun newOnNonConstructorThrows() {
        assertEquals("TypeError", eval("var f = () => 1; try { new f() } catch (e) { e.name }"))
        assertEquals(1, eval("function F(){ this.x = 1 }; new F().x"))
    }

    @Test
    fun functionLengthStopsAtDefaultOrRest() {
        assertEquals(2, eval("function f(a, b){}; f.length"))
        assertEquals(1, eval("function f(a, b = 1){}; f.length"))
        assertEquals(1, eval("function f(a, ...r){}; f.length"))
        assertEquals(0, eval("function f(a = 1, b){}; f.length"))
        assertEquals(0, eval("function f(...r){}; f.length"))
        assertEquals(2, eval("((a, [b], c = 1) => 0).length"))
        assertEquals(1, eval("var o = { m(a, b = 2){} }; o.m.length"))
    }
}
