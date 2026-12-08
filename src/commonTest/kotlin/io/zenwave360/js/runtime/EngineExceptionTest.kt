// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/EngineExceptionTest.java. Results read through
 * `toMap()` (the `Map` view of JS objects is J.017). Deferred: `(123).toPrecision(0)` (J.012),
 * `Object.hasOwn` / `Object.keys` and `[1,2,3].length` rows (J.010 / J.011), `class X extends Error`
 * rows (class syntax out, D38). Dropped: host `JsInvokable` / immutable `Map.of()` globals (Java
 * interop; the host-throwable wrap is covered with an internal callable).
 */
class EngineExceptionTest {

    private fun throwsEngineException(script: String): EngineException =
        assertFailsWith<EngineException> { Engine().eval(script) }

    private fun evalMap(script: String): Map<String, Any?> = (Engine().eval(script) as ObjectLike).toMap()

    @Test
    fun topLevelThrowTypeError() {
        val ex = throwsEngineException("throw new TypeError('bad arg')")
        assertTrue(ex.message!!.contains("TypeError:"), ex.message)
        assertTrue(ex.message!!.contains("bad arg"), ex.message)
        assertEquals("TypeError", ex.jsErrorName)
    }

    @Test
    fun topLevelThrowError() {
        val ex = throwsEngineException("throw new Error('boom')")
        assertTrue(ex.message!!.contains("Error:"), ex.message)
        assertTrue(ex.message!!.contains("boom"), ex.message)
        assertEquals("Error", ex.jsErrorName)
    }

    @Test
    fun topLevelThrowCustomNamedError() {
        val ex = throwsEngineException("var e = new Error('out of bounds'); e.name = 'RangeError'; throw e;")
        assertTrue(ex.message!!.contains("RangeError:"), ex.message)
        assertTrue(ex.message!!.contains("out of bounds"), ex.message)
        assertEquals("RangeError", ex.jsErrorName)
    }

    @Test
    fun structuredNameDistinguishesErrorFromInnerTypeErrorMention() {
        assertEquals("Error", throwsEngineException("throw new Error('TypeError: look elsewhere')").jsErrorName)
    }

    @Test
    fun referenceToUndefinedVar() {
        val ex = throwsEngineException("noSuchVariable")
        assertTrue(ex.message!!.contains("noSuchVariable"), ex.message)
        assertEquals("ReferenceError", ex.jsErrorName)
    }

    @Test
    fun notAFunctionNamesTheCalleeAndHintsAtAsi() {
        val ex = throwsEngineException("const b = 1\n(function(){})()")
        assertTrue(
            ex.message!!.contains(
                "TypeError: 1 is not a function — hint: line 2 starts with '(' — without a ';' ending line 1 it continues that" +
                    " statement (as a call); add ';' to the end of line 1 if a new statement was intended",
            ),
            ex.message,
        )
        assertEquals("TypeError", ex.jsErrorName)
    }

    @Test
    fun engineProducedTypeErrorPrefix() {
        val ex = throwsEngineException("var x = 1; x()")
        assertTrue(ex.message!!.contains("TypeError:"), ex.message)
        assertEquals("TypeError", ex.jsErrorName)
    }

    @Test
    fun propertyAccessOnUndefinedIsTypeError() {
        val ex = throwsEngineException("var o; o.foo;")
        assertTrue(ex.message!!.contains("TypeError:"), ex.message)
        assertEquals("TypeError", ex.jsErrorName)
    }

    @Test
    fun tryCatchPreservesTypeErrorIdentity() {
        val map = evalMap(
            "var r = {}; try { var o; o.foo; } catch (e) {" +
                " r.name = e.name; r.isType = e instanceof TypeError;" +
                " r.isRef = e instanceof ReferenceError; r.isError = e instanceof Error; } r;",
        )
        assertEquals("TypeError", map["name"])
        assertEquals(true, map["isType"])
        assertEquals(false, map["isRef"])
        assertEquals(true, map["isError"])
    }

    @Test
    fun tryCatchPreservesReferenceErrorIdentity() {
        val map = evalMap("var r = {}; try { noSuchVar; } catch (e) { r.name = e.name; r.isRef = e instanceof ReferenceError; } r;")
        assertEquals("ReferenceError", map["name"])
        assertEquals(true, map["isRef"])
    }

    @Test
    fun engineErrorConstructorIdentity() {
        val map = evalMap(
            "var r = {}; try { noSuchVar; } catch (e) {" +
                " r.ctorName = e.constructor.name; r.ctorIs = (e.constructor === ReferenceError); } r;",
        )
        assertEquals("ReferenceError", map["ctorName"])
        assertEquals(true, map["ctorIs"])
    }

    @Test
    fun evalGlobalIsCallable() {
        val engine = Engine()
        assertEquals("function", engine.eval("typeof eval"))
        assertEquals(3, engine.eval("eval('1 + 2')"))
        assertEquals(3, engine.eval("(0, eval)('1 + 2')"))
    }

    @Test
    fun engineExceptionPreservesCause() {
        // a JS throw at the program boundary carries no host cause; an engine-raised error does
        assertNotNull(throwsEngineException("null.x").cause)
    }

    @Test
    fun jsMessageIsTheUnframedJsSideMessage() {
        val ex = throwsEngineException("throw new TypeError('bad arg')")
        assertEquals("bad arg", ex.jsMessage)
        assertTrue(ex.message!!.contains("TypeError"), ex.message)
    }

    @Test
    fun jsMessageForEngineProducedRuntimeError() {
        val ex = throwsEngineException("var x = 1; x()")
        assertNotNull(ex.jsMessage)
        assertTrue(ex.jsMessage!!.contains("not a function"), ex.jsMessage)
        assertFalse(ex.jsMessage!!.contains("=========="), ex.jsMessage)
        assertFalse(ex.jsMessage!!.contains("js failed"), ex.jsMessage)
    }

    @Test
    fun jsErrorExceptionFactoriesCarryStructuredPayload() {
        val type = JsErrorException.typeError("bad arg")
        assertEquals("TypeError", type.payload.getMember("name"))
        assertEquals("bad arg", type.payload.getMember("message"))
        assertEquals("TypeError: bad arg", type.message)
        assertEquals("ReferenceError", JsErrorException.referenceError("x is not defined").payload.getMember("name"))
        assertEquals("RangeError", JsErrorException.rangeError("out of range").payload.getMember("name"))
        assertEquals("SyntaxError", JsErrorException.syntaxError("bad token").payload.getMember("name"))
        assertEquals("URIError", JsErrorException.uriError("bad uri").payload.getMember("name"))
        assertEquals("Error", JsErrorException.error("oops").payload.getMember("name"))
    }

    @Test
    fun jsErrorToStringConcatenatesPerSpec() {
        val engine = Engine()
        assertEquals("Error: plain message", engine.eval("'' + new Error('plain message')"))
        assertEquals("Error: Error: already prefixed", engine.eval("'' + new Error('Error: already prefixed')"))
        assertEquals("TypeError: TypeError: x", engine.eval("'' + new TypeError('TypeError: x')"))
    }

    @Test
    fun hostExceptionCaughtAsGenericError() {
        val engine = Engine()
        engine.put("boom", JsBuiltinMethod("boom", 0) { _, _ -> throw IllegalStateException("host-side boom") })
        val map = (engine.eval("var r = {}; try { boom(); } catch (e) { r.name = e.name; r.msg = e.message; r.isError = e instanceof Error; } r;") as ObjectLike).toMap()
        assertEquals("Error", map["name"])
        assertTrue((map["msg"] as String).contains("host-side boom"))
        assertEquals(true, map["isError"])
    }

    @Test
    fun nullMessageHostExceptionNamesItsType() {
        val engine = Engine()
        engine.put("boom", JsBuiltinMethod("boom", 0) { _, _ -> throw UnsupportedOperationException() })
        val e = assertFailsWith<EngineException> { engine.eval("boom()") }
        assertFalse(e.message!!.contains("Error: null"), e.message)
        assertTrue(e.message!!.contains("UnsupportedOperationException"), e.message)
    }

    @Test
    fun errorStackIsAPopulatedWritableString() {
        val engine = Engine()
        assertEquals("string", engine.eval("typeof new Error('m').stack"))
        val stack = engine.eval("new Error('m').stack") as String
        assertTrue(stack.startsWith("Error: m"), stack)
        assertTrue(stack.contains("\n    at "), stack)
        assertTrue((engine.eval("new TypeError('bad').stack") as String).startsWith("TypeError: bad"))
        assertTrue((engine.eval("new RangeError('r').stack") as String).startsWith("RangeError: r"))
        assertTrue((engine.eval("try { null.x } catch (e) { e.stack }") as String).startsWith("TypeError"))
        assertEquals("mine", engine.eval("var e = new Error('m'); e.stack = 'mine'; e.stack"))
        assertEquals(false, engine.eval("var e = new Error('m'); var keys = ''; for (var k in e) keys += k; keys.length > 0"))
        assertEquals(true, engine.eval("'stack' in new Error('m')"))
    }

    @Test
    fun deepRecursionIsACatchableRangeError() {
        val engine = Engine()
        assertEquals(true, engine.eval("function f(){ return f() }; try { f() } catch (e) { e instanceof RangeError }"))
        assertEquals(true, engine.eval("function f(){ return f() }; try { f() } catch (e) { e.message === 'Maximum call stack size exceeded' }"))
        assertEquals("RangeError", engine.eval("function a(){ return b() }; function b(){ return a() }; try { a() } catch (e) { e.name }"))
        assertEquals("RangeError", engine.eval("var o = { m: function(){ return o.m() } }; try { o.m() } catch (e) { e.name }"))
        assertEquals(3, engine.eval("function f(){ return f() }; try { f() } catch (e) {}; 1 + 2"))
        assertEquals("RangeError", throwsEngineException("function f(){ return f() }; f()").jsErrorName)
    }

    @Test
    fun authoredThrowCarriesTheValueAndTheThrowLine() {
        val ex = throwsEngineException("var a = 1;\nthrow 'no vehicles';")
        assertTrue(ex.authoredThrow)
        assertEquals("no vehicles", ex.thrownValue)
        assertEquals(2, ex.throwLine)
        assertEquals(2, ex.line)
        assertEquals("no vehicles", ex.jsMessage)
    }

    @Test
    fun authoredThrowInsideAFunctionKeepsItsOwnLine() {
        val ex = throwsEngineException("function f() {\n  throw new Error('boom');\n}\nf();")
        assertTrue(ex.authoredThrow)
        assertEquals(2, ex.throwLine)
        assertIs<ObjectLike>(ex.thrownValue)
        assertEquals("Error", ex.jsErrorName)
    }

    @Test
    fun runtimeErrorIsNotAuthored() {
        val ex = throwsEngineException("var a = 1;\nnull.x;")
        assertEquals("TypeError", ex.jsErrorName)
        assertFalse(ex.authoredThrow)
        assertNull(ex.thrownValue)
        assertEquals(0, ex.throwLine)
        assertEquals(2, ex.line)
        assertEquals(1, ex.column)
    }

    @Test
    fun authoredThrowOfNullKeepsItsProvenance() {
        val ex = throwsEngineException("var a = 1;\nthrow null;")
        assertTrue(ex.authoredThrow)
        assertNull(ex.thrownValue)
        assertEquals(2, ex.throwLine)
        assertEquals("null", ex.jsMessage)
        assertTrue(ex.message!!.contains("null"), ex.message)
    }

    @Test
    fun authoredThrowOfUndefinedKeepsItsProvenance() {
        val ex = throwsEngineException("var a = 1;\nthrow undefined;")
        assertTrue(ex.authoredThrow)
        assertEquals(JsUndefined, ex.thrownValue)
        assertEquals(2, ex.throwLine)
        assertEquals("undefined", ex.jsMessage)
    }

    @Test
    fun failureEvaluatingTheThrowOperandIsNotAuthored() {
        assertFalse(throwsEngineException("throw noSuchFunction();").authoredThrow)
    }

    @Test
    fun jsThrowAcrossIndirectEvalKeepsItsValue() {
        val engine = Engine()
        assertEquals(42, engine.eval("try { eval('throw 42') } catch (e) { e }"))
        assertEquals(true, engine.eval("try { eval('null.x') } catch (e) { e instanceof TypeError }"))
        assertEquals("SyntaxError", engine.eval("try { eval('var = 1') } catch (e) { e.name }"))
        assertNotEquals("undefined", engine.eval("typeof eval"))
    }
}
