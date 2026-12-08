// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.NodeType
import io.zenwave360.js.parser.ParserException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/EngineTest.java. Host functions are internal
 * [JsBuiltinMethod]s here (upstream `JavaCallable` / `JavaInvokable`, J.017). Deferred: host `Map` globals
 * (`testPropertyAccessOnNullDoesNotResolveScopeVariable`, `testOptionalChainingOnNullStillReturnsUndefined`,
 * `testEvalWithImplicitGlobalStaysLocal`, `testIifeConstLetIsolation`, `testQuotesWithinStringLiterals`,
 * `testBimodalCallableNamespace`: ported / dropped in `io.zenwave360.js.HostBridgeTest`, J.017); `testFunctionWithinFunction` (`replace`/`split`/`map`/`Math`,
 * J.011–J.014); built-in prototype / constructor isolation rows needing `Array` / `String` / `Number` /
 * `Object` (`testBuiltinPrototypeExtension`, `testBuiltinConstructorStateResetBetweenEngines`,
 * `testBuiltinPrototypeStateResetBetweenEngines`, `testLivePrototypeIsolationBetweenConcurrentEngines`:
 * J.010–J.012, covered here on `Error`); `testLeadingGeneratorAndAsyncFunctionExpression` (generators /
 * async out, D38). Dropped (D38: listener / debugger / console / Java interop): `testOnBind*`,
 * `testOnConsoleLog`, `testErrorLog`, `testProgramContextParentIsNotNull`, `*IterationTracking`,
 * `testContextListener*`, `testStatementEnterScope`, `testErrorMessagesUseJsTypeNames`; comment extraction
 * tests (parser, J.004 owns them).
 */
class EngineTest {

    private fun leading() = Engine().apply { leadingFunctionExpression = true }

    @Test
    fun leadingFunctionExpression() {
        val src = "// add one\nfunction(x){ return x + 1 };\n"
        assertFailsWith<ParserException> { Engine().eval(src) }
        val engine = leading()
        engine.put("fn", engine.eval(src))
        assertEquals(2, engine.eval("fn(1)"))
    }

    private fun assertEvalsToFunction(src: String) {
        val engine = leading()
        engine.put("fn", engine.eval(src))
        assertEquals("function", engine.eval("typeof fn"), src)
    }

    @Test
    fun leadingFunctionExpressionAfterTrivia() {
        assertEvalsToFunction("// line comment\nfunction(){}")
        assertEvalsToFunction("/* block */ function(){}")
        assertEvalsToFunction("  \n\t\n function(){}")
        assertEvalsToFunction("﻿function(){}")
        assertEvalsToFunction("function(){};")
        assertEvalsToFunction("function(){}\n;\n")
    }

    @Test
    fun leadingFunctionExpressionChainsIntoCallOnNextLineParen() {
        assertEquals(1, leading().eval("function(){ return 1 }\n(2)"))
        assertEquals(2, leading().eval("function(x){ return x }\n(2)"))
    }

    @Test
    fun leadingFunctionExpressionOnlyAtTokenPositionZero() {
        val e = assertFailsWith<ParserException> { leading().eval("var x = 1;\nfunction(){}") }
        assertTrue(e.message!!.startsWith("a function declaration requires a name\n2:1 "), e.message)
        assertEquals(2, e.line)
        assertEquals(1, e.column)
    }

    @Test
    fun anonymousFunctionDeclarationErrorPosition() {
        var e = assertFailsWith<ParserException> { Engine().eval("function(){}") }
        assertTrue(e.message!!.startsWith("a function declaration requires a name\n1:1 "), e.message)
        e = assertFailsWith<ParserException> { Engine().eval("var a = 1;\n  function(){}") }
        assertTrue(e.message!!.startsWith("a function declaration requires a name\n2:3 "), e.message)
    }

    @Test
    fun namedFunctionDeclarationHoistsInLeadingMode() {
        assertEquals(7, leading().eval("f();\nfunction f(){ return 7 }"))
        val engine = leading()
        engine.put("fn", engine.eval("function f(){ return 3 } ; f"))
        assertEquals(3, engine.eval("fn()"))
        assertEquals(5, leading().eval("var r = g(); function g(){ return 5 } r"))
    }

    @Test
    fun lazyContextVariables() {
        val engine = Engine()
        engine.put("x", JsLazy { "foo" })
        assertEquals("foo", engine.eval("x"))
    }

    @Test
    fun evalWith() {
        val engine = Engine()
        engine.put("x", 10)
        assertEquals(30, engine.evalWith("x + y", mapOf("y" to 20)))
        assertFalse(engine.bindingsView.containsKey("y"))
    }

    @Test
    fun evalWithConstLetIsolation() {
        val engine = Engine()
        assertEquals(1, engine.evalWith("const a = x; a", mapOf("x" to 1)))
        assertEquals(10, engine.evalWith("const a = x; a", mapOf("x" to 10)))
        assertFalse(engine.bindingsView.containsKey("a"))
        assertFalse(engine.bindingsView.containsKey("x"))
    }

    @Test
    fun with() {
        val engine = Engine()
        engine.put("foo", "parent")
        assertEquals("child", engine.evalWith("foo", mapOf("foo" to "child")))
        assertEquals("parent", engine.eval("foo"))
    }

    @Test
    fun evalResult() {
        val engine = Engine()
        assertEquals("foobar", engine.eval("var foo = 'foo';\nvar bar = foo + 'bar';\n"))
        assertEquals("foo", engine.get("foo"))
    }

    @Test
    fun stringEscapeSequences() {
        val engine = Engine()
        assertEquals("hello\nworld", engine.eval("'hello\\nworld'"))
        assertEquals("hello\nworld", engine.eval("\"hello\\nworld\""))
        assertEquals("hello\tworld", engine.eval("'hello\\tworld'"))
        assertEquals("hello\rworld", engine.eval("'hello\\rworld'"))
        assertEquals("hello\\world", engine.eval("'hello\\\\world'"))
        assertEquals("say \"hello\"", engine.eval("\"say \\\"hello\\\"\""))
        assertEquals("it's", engine.eval("'it\\'s'"))
    }

    @Test
    fun switchMultipleCaseWithReturn() {
        val js = """
            var fun = x => {
                switch (x) {
                    case 'foo':
                    case 'fie':
                        return 'FOO';
                    default:
                        return 'BAR';
                }
            };
            fun('foo');
        """.trimIndent()
        assertEquals("FOO", Engine().eval(js))
    }

    @Test
    fun undefinedArithmetic() {
        assertEquals(Double.NaN, Engine().eval("1 * 'a'"))
    }

    @Test
    fun rootBindings() {
        val engine = Engine()
        engine.putRootBinding("magic", "secret")
        engine.put("normal", "visible")
        assertEquals("secret", engine.eval("magic"))
        assertFalse(engine.bindingsView.containsKey("magic"))
        assertTrue(engine.bindingsView.containsKey("normal"))
    }

    @Test
    fun lazyRootBindings() {
        val engine = Engine()
        var suiteDriver: String? = null
        engine.putRootBinding("driver", JsLazy { suiteDriver })
        assertNull(engine.eval("driver"))
        suiteDriver = "suite-driver"
        assertEquals("suite-driver", engine.eval("driver"))
        assertFalse(engine.bindingsView.containsKey("driver"))
    }

    @Test
    fun constRedeclareAcrossEvals() {
        val engine = Engine()
        engine.eval("const a = 1")
        assertEquals(1, engine.eval("a"))
        engine.eval("const a = 2")
        assertEquals(2, engine.eval("a"))
        engine.eval("let a = 3")
        assertEquals(3, engine.eval("a"))
        assertFailsWith<RuntimeException> { engine.eval("let b = 1; let b = 2") }
    }

    @Test
    fun enginePutCanBeOverwritten() {
        val engine = Engine()
        engine.put("x", 1)
        engine.put("x", 2)
        assertEquals(2, engine.eval("x"))
        engine.eval("x = 3")
        assertEquals(3, engine.eval("x"))
    }

    @Test
    fun userPropertiesOnFunctions() {
        val engine = Engine()
        engine.eval("var obj = {}; obj.foo = 'bar';")
        assertEquals("bar", engine.eval("obj.foo"))
        engine.eval("function myFunc() { return 1; }; myFunc.customProp = 'hello';")
        assertEquals("hello", engine.eval("myFunc.customProp"))
    }

    @Test
    fun nullValueInScopeChain() {
        val engine = Engine()
        engine.put("nullVar", null)
        assertNull(engine.eval("nullVar"))
        assertNull(engine.eval("(function() { return nullVar; })()"))
        engine.eval("(function() { nullVar = 'notNull'; })()")
        assertEquals("notNull", engine.eval("nullVar"))
        engine.eval("(function() { nullVar = null; })()")
        assertNull(engine.eval("nullVar"))
        engine.put("shadowMe", null)
        assertEquals("local", engine.eval("(function() { var shadowMe = 'local'; return shadowMe; })()"))
        assertNull(engine.eval("shadowMe"))
        val vars = mapOf<String, Any?>("localNull" to null)
        assertNull(engine.evalWith("localNull", vars))
        assertEquals("changed", engine.evalWith("localNull = 'changed'; localNull", vars))
    }

    @Test
    fun reEvalWithConstFunction() {
        val engine = Engine()
        engine.put("input", 5)
        val calcJs = """
            const lookup = { multiplier: 10 };
            function execute(calc) {
                return calc.input * lookup.multiplier;
            }
        """.trimIndent()
        engine.eval(calcJs)
        assertIs<JsFunctionWrapper>(engine.get("execute"))
        engine.eval(calcJs)
        assertIs<JsFunctionWrapper>(engine.get("execute"))
        assertEquals(50, engine.eval("execute({ input: input })"))
    }

    @Test
    fun rootContextHasRootScope() {
        assertEquals(ContextScope.ROOT, Engine().root.scope)
    }

    @Test
    fun encodeDecodeURIComponent() {
        val engine = Engine()
        assertEquals("hello%20world", engine.eval("encodeURIComponent('hello world')"))
        assertEquals("hello%26world", engine.eval("encodeURIComponent('hello&world')"))
        assertEquals("hello%3Dworld", engine.eval("encodeURIComponent('hello=world')"))
        assertEquals("hello%2Fworld", engine.eval("encodeURIComponent('hello/world')"))
        assertEquals("-_.!~*'()", engine.eval("encodeURIComponent(\"-_.!~*'()\")"))
        assertEquals("hello world", engine.eval("decodeURIComponent('hello%20world')"))
        assertEquals("hello&world", engine.eval("decodeURIComponent('hello%26world')"))
        assertEquals("a=1&b=2", engine.eval("decodeURIComponent(encodeURIComponent('a=1&b=2'))"))
    }

    @Test
    fun encodeDecodeURI() {
        val engine = Engine()
        assertEquals(
            "https://example.com/path?q=hello%20world&x=1",
            engine.eval("encodeURI('https://example.com/path?q=hello world&x=1')"),
        )
        assertEquals("hello%20world", engine.eval("encodeURI('hello world')"))
        assertEquals(":/?#@!$&'()*+,;=", engine.eval("encodeURI(\":/?#@!$&'()*+,;=\")"))
        assertEquals("hello world", engine.eval("decodeURI('hello%20world')"))
    }

    /** QUIRK Q242 (fixed): spec URI coding, not form encoding. */
    @Test
    fun uriFunctionsFollowTheSpec() {
        val engine = Engine()
        assertEquals("a+b", engine.eval("decodeURIComponent('a+b')"))
        assertEquals("%23%24", engine.eval("decodeURI('%23%24')"))
        assertEquals("#$", engine.eval("decodeURIComponent('%23%24')"))
        assertEquals("%C3%A9%E2%82%AC%F0%9F%98%80", engine.eval("encodeURIComponent('é€😀')"))
        assertEquals("é€😀", engine.eval("decodeURIComponent('%C3%A9%E2%82%AC%F0%9F%98%80')"))
        assertEquals("URIError", engine.eval("try { decodeURIComponent('%E0%A4%A') } catch (e) { e.name }"))
        assertEquals("URIError", engine.eval("try { decodeURIComponent('%C0%80') } catch (e) { e.name }"))
        assertEquals("URIError", engine.eval("try { encodeURIComponent('\\ud800') } catch (e) { e.name }"))
        assertEquals(true, engine.eval("try { decodeURI('%') } catch (e) { e instanceof URIError }"))
        assertEquals("undefined", engine.eval("encodeURI()"))
    }

    @Test
    fun hostCallableExceptionIsJsCatchable() {
        val engine = Engine()
        engine.put("boom", JsBuiltinMethod("boom", 0) { _, _ -> throw RuntimeException("signature verification failed") })
        assertEquals(
            "caught:signature verification failed",
            engine.eval("var msg;\ntry { boom(); msg = 'no-throw'; } catch (e) { msg = 'caught:' + e.message }\nmsg"),
        )
    }

    @Test
    fun hostCallableExceptionExposesNameAndToString() {
        val engine = Engine()
        engine.put("boom", JsBuiltinMethod("boom", 0) { _, _ -> throw IllegalStateException("bad state") })
        assertEquals("Error|bad state|Error: bad state", engine.eval("try { boom(); '' } catch (e) { e.name + '|' + e.message + '|' + ('' + e) }"))
    }

    @Test
    fun hostCallableExceptionUncaughtBubbles() {
        val engine = Engine()
        engine.put("boom", JsBuiltinMethod("boom", 0) { _, _ -> throw RuntimeException("kaboom") })
        val e = assertFailsWith<RuntimeException> { engine.eval("boom()") }
        assertTrue(e.message!!.contains("kaboom"), e.message)
    }

    @Test
    fun hostCallableNullMessageHandled() {
        val engine = Engine()
        engine.put("boom", JsBuiltinMethod("boom", 0) { _, _ -> throw IllegalStateException() })
        assertEquals("IllegalStateException", engine.eval("try { boom() } catch (e) { e.message }"))
    }

    @Test
    fun hostCallableExceptionRethrowAsString() {
        val engine = Engine()
        engine.put("decode", JsBuiltinMethod("decode", 1) { _, _ -> throw RuntimeException("signature verification failed") })
        assertEquals(
            "error:signature verification failed",
            engine.eval("try {\n  try { decode('bad') } catch (e) { throw e.message }\n} catch (msg) { 'error:' + msg }"),
        )
    }

    private class TestFlowSignal(msg: String) : RuntimeException(msg), FlowControlSignal

    @Test
    fun flowControlSignalNotCatchableByJs() {
        val engine = Engine()
        engine.put("redirect", JsBuiltinMethod("redirect", 0) { _, _ -> throw TestFlowSignal("redirect to /home") })
        val e = assertFailsWith<TestFlowSignal> { engine.eval("try { redirect() } catch (e) { /* should NOT catch */ }") }
        assertEquals("redirect to /home", e.message)
    }

    @Test
    fun thrownErrorObjectWorks() {
        assertEquals("Error:boom", Engine().eval("try { throw new Error('boom') } catch (e) { e.name + ':' + e.message }"))
    }

    @Test
    fun thrownTypeErrorPreservesName() {
        assertEquals("TypeError:bad type", Engine().eval("try { throw new TypeError('bad type') } catch (e) { e.name + ':' + e.message }"))
    }

    @Test
    fun errorToStringEs6() {
        val engine = Engine()
        assertEquals("Error: boom", engine.eval("'' + new Error('boom')"))
        assertEquals("TypeError: bad", engine.eval("'' + new TypeError('bad')"))
        assertEquals("Error", engine.eval("'' + new Error()"))
    }

    @Test
    fun errorWithoutNewKeyword() {
        val engine = Engine()
        assertEquals("boom", engine.eval("Error('boom').message"))
        assertEquals("Error", engine.eval("Error('boom').name"))
        assertEquals("TypeError", engine.eval("TypeError('x').name"))
    }

    @Test
    fun errorSubtypeConstructorsAreGlobals() {
        val engine = Engine()
        assertEquals("ReferenceError:r", engine.eval("try { throw new ReferenceError('r') } catch (e) { e.name + ':' + e.message }"))
        assertEquals("RangeError:rg", engine.eval("try { throw new RangeError('rg') } catch (e) { e.name + ':' + e.message }"))
        assertEquals("SyntaxError:s", engine.eval("try { throw new SyntaxError('s') } catch (e) { e.name + ':' + e.message }"))
        assertEquals("URIError:u", engine.eval("try { throw new URIError('u') } catch (e) { e.name + ':' + e.message }"))
        assertEquals("EvalError:ev", engine.eval("try { throw new EvalError('ev') } catch (e) { e.name + ':' + e.message }"))
        assertEquals("RangeError: oops", engine.eval("'' + RangeError('oops')"))
        assertEquals("ReferenceError", engine.eval("'' + new ReferenceError()"))
    }

    @Test
    fun jsThrownErrorPropagatesToHostCaller() {
        val e = assertFailsWith<RuntimeException> { Engine().eval("throw new Error('uncaught')") }
        assertTrue(e.message!!.contains("uncaught"), e.message)
    }

    @Test
    fun builtinConstructorStateIsPerEngine() {
        val e1 = Engine()
        e1.eval("TypeError.foo = 123")
        e1.eval("TypeError.prototype.bar = 'b1'")
        e1.eval("delete Error.prototype.toString")
        assertEquals(123, e1.eval("TypeError.foo"))
        assertEquals("b1", e1.eval("new TypeError('x').bar"))
        val e2 = Engine()
        assertNull(e2.eval("TypeError.foo"))
        assertNull(e2.eval("new TypeError('x').bar"))
        assertEquals("TypeError: x", e2.eval("'' + new TypeError('x')"))
        // e1 keeps its own state, untouched by e2
        assertEquals(123, e1.eval("TypeError.foo"))
        assertEquals("b1", e1.eval("new TypeError('x').bar"))
        assertSame(e1.builtinConstructor("TypeError"), e1.builtinConstructor("TypeError"))
        assertFalse(e1.builtinConstructor("TypeError") === e2.builtinConstructor("TypeError"))
    }

    @Test
    fun parseReturnsAstWithPositions() {
        val src = "const lookup = {\n  base: 172,\n  rate: 'fast'\n};"
        val program = Engine.parse(src)
        val varStmt = program.findFirstChild(NodeType.VAR_STMT)
        assertNotNull(varStmt)
        assertEquals(0, varStmt.firstToken.line)
        assertTrue(varStmt.firstToken.pos >= 0)
        val slice = varStmt.textIncludingWhitespace
        assertTrue(slice.startsWith("const lookup"))
        assertTrue(slice.endsWith("}"))
    }

    @Test
    fun parseSurfacesParserExceptionForBadSource() {
        assertFailsWith<ParserException> { Engine.parse("const x = ;") }
    }
}
