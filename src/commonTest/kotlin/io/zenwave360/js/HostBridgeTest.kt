// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Host bridge (J.017, `docs/host-contract.md`): host values as live read-only views, JS results as host
 * values, host functions, host calls into JS, `functionNames`, logger.
 *
 * Host-neutral rows ported from karate-js/src/test/java/io/karatelabs/js/{ExternalBridgeTest,
 * HostCallThrowTest}.java (`JavaCallable.call` -> [JsFunctionHandle.call]), the J.009-deferred
 * EngineTest host-`Map` rows (writes into host maps rewritten as JS objects: views are read-only), the
 * J.007-deferred BindingsTest unwrap / wrapper rows and EvalTest `numbers` / `bitwise` (host number
 * conversion). Dropped: ExternalBridgeTest Java reflection rows (D38), `testBimodalCallableNamespace`
 * (a host object both callable and a namespace needs Java interop), `JsFunctionWrapper` source / member rows (the handle exposes no members).
 */
class HostBridgeTest {

    //=== numbers (EvalTest numbers / bitwise) =========================================================================

    @Test
    fun numbersComeBackIntLongOrDouble() {
        val e = JsEngine()
        assertEquals(1, e.eval("1"))
        assertEquals(1, e.eval("1.0"))
        assertEquals(0.5, e.eval(".5"))
        assertEquals(65280, e.eval("0x00FF00"))
        assertEquals(2000001813346120L, e.eval("2.00000181334612E15"))
        assertEquals(3, e.eval("1 | 2"))
        assertEquals(7, e.eval("3 | 2 | 4"))
        assertEquals(20, e.eval("5 << 2"))
        assertEquals(4294967295L, e.eval("var a = -1; a >>>= 0"))
        assertEquals(1, e.eval("a = 5; a >>= 2"))
        assertEquals(1073741822, e.eval("a = -5; a >>>= 2"))
        assertEquals(-0.0, e.eval("-0"))
        assertTrue((e.eval("NaN") as Double).isNaN())
        assertEquals(Double.POSITIVE_INFINITY, e.eval("Infinity"))
        assertEquals(1e300, e.eval("1e300"))
    }

    @Test
    fun datesComeBackAsEpochMillis() {
        // BindingsTest Date rows (J.015, OQ104): a JS Date is a `Long` of epoch ms, an Invalid Date `null`
        val e = JsEngine()
        e.eval("var d = new Date(86400000); function getDate() { return new Date(0); } function getObj() { return { date: new Date(0) }; }")
        assertEquals(86400000L, e.get("d"))
        assertEquals(0L, e.eval("getDate()"))
        assertEquals(0L, (e.eval("getObj()") as Map<*, *>)["date"])
        assertEquals(1000L, (e.eval("[new Date(1000)]") as List<*>)[0])
        assertNull(e.eval("new Date(NaN)"))
    }

    @Test
    fun hostNumbersBecomeJsNumbers() {
        val e = JsEngine()
        e.put("i", 2)
        e.put("l", 3L)
        e.put("d", 1.5)
        e.put("f", 0.5f)
        e.put("s", 4.toShort())
        e.put("c", 'x')
        assertEquals("number number number number number string", e.eval("[typeof i, typeof l, typeof d, typeof f, typeof s, typeof c].join(' ')"))
        assertEquals(11, e.eval("i + l + d + f + s"))
        assertEquals(true, e.eval("l === 3"))
    }

    //=== JS -> host ===================================================================================================

    @Test
    fun undefinedAndBoxedPrimitivesUnwrap() {
        val e = JsEngine()
        e.eval("var u = undefined; var s = new String('a'); var n = new Number(2); var b = new Boolean(true)")
        assertNull(e.get("u"))
        assertEquals("a", e.get("s"))
        assertEquals(2, e.get("n"))
        assertEquals(true, e.get("b"))
        assertNull(e.get("nope"))
        assertNull(e.eval("function returnsUndefined() { return undefined; } returnsUndefined()"))
    }

    @Test
    fun objectsAndArraysComeBackAsMapsAndLists() {
        val e = JsEngine()
        val r = e.eval("({ a: 1, b: 'x', c: [1, 2.5, null, undefined], d: { e: true }, get g() { return 1 } })")
        assertIs<Map<*, *>>(r)
        assertEquals(listOf("a", "b", "c", "d", "g"), r.keys.toList())
        assertEquals(1, r["a"])
        assertEquals(listOf(1, 2.5, null, null), r["c"].plain())
        assertEquals(mapOf("e" to true), r["d"].plain())
        assertNull(r["g"]) // accessors read null
        assertNull(r["missing"])
        assertEquals(mapOf("data" to "{\"myKey\":\"myValue\"}"), e.eval("var data = {\"data\": \"{\\\"myKey\\\":\\\"myValue\\\"}\"}; data").plain())
        val arr = e.eval("var arr = [1, , 3]; arr") as List<*>
        assertEquals(listOf(1, null, 3), arr.plain())
    }

    @Test
    fun returnedViewsAreLive() {
        val e = JsEngine()
        val m = e.eval("var o = { a: 1 }; o") as Map<*, *>
        e.eval("o.b = 2; delete o.a")
        assertEquals(mapOf("b" to 2), m.plain())
        val l = e.eval("var xs = [1]; xs") as List<*>
        e.eval("xs.push(2)")
        assertEquals(listOf(1, 2), l.plain())
    }

    @Test
    fun cyclicJsObjectIsSafe() {
        val e = JsEngine()
        val m = e.eval("var o = { name: 'o' }; o.self = o; o.list = [o]; o") as Map<*, *>
        val self = m["self"] as Map<*, *>
        assertEquals("o", (self["self"] as Map<*, *>)["name"])
        assertEquals(1, (m["list"] as List<*>).size)
        assertTrue(m.toString().contains("[Circular]"), m.toString())
        // back into JS: the same object
        e.put("back", m)
        assertEquals(true, e.eval("back === o"))
    }

    @Test
    fun functionsComeBackAsHandles() {
        val e = JsEngine()
        e.eval("function add(a, b) { return a + b } var arrow = (x) => x * 2")
        val add = e.get("add")
        assertIs<JsFunctionHandle>(add)
        assertEquals("add", add.name)
        assertEquals(5, add.call(listOf(2, 3)))
        assertEquals(8, (e.get("arrow") as JsFunctionHandle).call(listOf(4)))
        // object-literal function properties (ExternalBridgeTest host-neutral rows)
        assertEquals("baz", e.eval("var foo = { bar: function(){ return 'baz' } }; foo.bar()"))
        assertEquals("deep", e.eval("var foo2 = { bar: { baz: function(){ return 'deep' } } }; foo2.bar.baz()"))
        assertIs<JsFunctionHandle>(e.eval("foo.bar"))
        assertIs<JsFunctionHandle>((e.eval("foo") as Map<*, *>)["bar"])
    }

    @Test
    fun functionRoundTripDoesNotNestWrappers() {
        val e = JsEngine()
        e.eval("function inc(x) { return x + 1 }")
        val first = e.get("inc")
        e.put("inc", first)
        assertEquals(true, e.eval("typeof inc === 'function' && inc.name === 'inc'"))
        repeat(10_000) { e.put("inc", e.get("inc")) }
        assertEquals(2, e.eval("inc(1)"))
        e.eval("var same = inc")
        e.put("other", e.get("inc"))
        assertEquals(true, e.eval("same === other"))
    }

    //=== host -> JS views =============================================================================================

    @Test
    fun hostMapIsAReadableObject() {
        val e = JsEngine()
        e.put("ctx", mapOf("name" to "order", "n" to 2, "nested" to mapOf("x" to listOf(1, 2, 3)), "nil" to null))
        assertEquals("order", e.eval("ctx.name"))
        assertEquals("object", e.eval("typeof ctx"))
        assertEquals(6, e.eval("ctx.nested.x.reduce((a, b) => a + b, 0)"))
        assertEquals(true, e.eval("ctx.nil === null"))
        assertEquals(true, e.eval("ctx.missing === undefined"))
        assertEquals("name,n,nested,nil", e.eval("Object.keys(ctx).join()"))
        assertEquals(true, e.eval("ctx.hasOwnProperty('n') && 'n' in ctx && !('zz' in ctx)"))
        assertEquals("name=order;n=2;nested=[object Object];nil=null;", e.eval("var s = ''; for (var k in ctx) s += k + '=' + ctx[k] + ';'; s"))
        assertEquals("""{"name":"order","n":2,"nested":{"x":[1,2,3]},"nil":null}""", e.eval("JSON.stringify(ctx)"))
        assertEquals(2, e.eval("var { n } = ctx; n"))
        assertEquals(3, e.eval("var copy = { ...ctx, extra: 1 }; copy.n + copy.extra"))
        assertEquals("[object Object]", e.eval("String(ctx)"))
        assertEquals(true, e.eval("Object.isFrozen(ctx)"))
        assertEquals("orderX", e.eval("ctx.name + 'X'"))
        assertEquals(true, e.eval("ctx.name.toUpperCase() === 'ORDER'"))
    }

    @Test
    fun hostListIsAReadableArray() {
        val e = JsEngine()
        e.put("xs", listOf("a", "b", "c"))
        assertEquals(3, e.eval("xs.length"))
        assertEquals("b", e.eval("xs[1]"))
        assertEquals(true, e.eval("xs[5] === undefined"))
        assertEquals(true, e.eval("Array.isArray(xs)"))
        assertEquals("A-B-C", e.eval("xs.map(s => s.toUpperCase()).join('-')"))
        assertEquals("abc", e.eval("var r = ''; for (const x of xs) r += x; r"))
        assertEquals(4, e.eval("[...xs, 'd'].length"))
        assertEquals(true, e.eval("xs.includes('c') && xs.indexOf('c') === 2"))
        assertEquals("[\"a\",\"b\",\"c\"]", e.eval("JSON.stringify(xs)"))
        assertEquals("a,b,c", e.eval("String(xs)"))
        assertEquals("0,1,2", e.eval("Object.keys(xs).join()"))
        assertEquals("c", e.eval("xs.slice(-1)[0]"))
        assertEquals("b", e.eval("var [, second] = xs; second"))
        assertEquals(listOf("a", "b"), e.eval("xs.filter(x => x !== 'c')").plain())
    }

    @Test
    fun viewsAreReadOnly() {
        val e = JsEngine()
        e.put("ctx", mutableMapOf<String, Any?>("a" to 1))
        e.put("xs", mutableListOf<Any?>(1, 2))
        for (src in listOf(
            "ctx.a = 2", "ctx.b = 2", "delete ctx.a", "xs[0] = 5", "xs.push(3)", "xs.length = 0", "xs.sort()",
            "'use strict'; ctx.a = 2", "Object.assign(ctx, { z: 1 })",
        )) {
            val ex = assertFailsWith<JsException>(src) { e.eval(src) }
            assertEquals("TypeError", ex.jsErrorName, src)
        }
        assertEquals("TypeError", e.eval("try { ctx.a = 3 } catch (err) { err.name }"))
        assertEquals(mapOf("a" to 1), e.get("ctx").plain())
        assertEquals(listOf(1, 2), e.get("xs").plain())
    }

    @Test
    fun viewsAreLive() {
        val e = JsEngine()
        val m = mutableMapOf<String, Any?>("a" to 1)
        val l = mutableListOf<Any?>(1)
        e.put("m", m)
        e.put("l", l)
        m["a"] = 2
        m["b"] = 3
        l.add(9)
        assertEquals("2,3,2", e.eval("[m.a, m.b, l.length].join()"))
    }

    @Test
    fun hostViewsRoundTripToTheOriginalObject() {
        val e = JsEngine()
        val m = mapOf("k" to listOf(1))
        e.put("m", m)
        assertSame(m, e.get("m"))
        assertSame(m["k"], e.eval("m.k"))
        assertSame(m, e.eval("[m][0]"))
    }

    @Test
    fun cyclicAndSharedHostGraphsAreSafe() {
        val e = JsEngine()
        val root = mutableMapOf<String, Any?>("name" to "root")
        val shared = mapOf("v" to 1)
        val list = mutableListOf<Any?>()
        root["self"] = root
        root["a"] = shared
        root["b"] = shared
        root["list"] = list
        list.add(list)
        list.add(root)
        e.put("root", root)
        assertEquals(true, e.eval("root.self === root && root.self.self.self === root"))
        assertEquals(true, e.eval("root.a === root.b"))
        assertEquals(true, e.eval("root.list[0] === root.list && root.list[1] === root"))
        assertEquals("root", e.eval("root.self.list[1].self.name"))
        assertEquals("TypeError", e.eval("try { JSON.stringify(root) } catch (err) { err.name }"))
        assertEquals("name,self,a,b,list", e.eval("Object.keys(root).join()"))
        // a cyclic host value returned from JS is the host object itself
        assertSame(root, e.eval("root.self"))
    }

    @Test
    fun opaqueHostValuesRoundTrip() {
        class Token
        val e = JsEngine()
        val t = Token()
        e.put("t", t)
        assertEquals("object", e.eval("typeof t"))
        assertEquals(true, e.eval("t.anything === undefined"))
        assertSame(t, e.eval("[t][0]"))
    }

    //=== host functions ===============================================================================================

    @Test
    fun hostFunctionIsCallable() {
        val e = JsEngine()
        val seen = ArrayList<Any?>()
        e.put("upper", JsHostFunction { args -> seen.addAll(args); (args[0] as String).uppercase() })
        assertEquals("function", e.eval("typeof upper"))
        assertEquals("upper", e.eval("upper.name"))
        assertEquals("ABC", e.eval("upper('abc', 1, 2.5, undefined, null, [1], {a: 1}, true)"))
        assertEquals(listOf("abc", 1, 2.5, null, null, listOf(1), mapOf("a" to 1), true), seen.plain())
        // results: views, functions
        e.put("make", JsHostFunction { mapOf("items" to listOf(1, 2), "fn" to JsHostFunction { a -> (a[0] as Int) * 10 }) })
        assertEquals(20, e.eval("make().fn(make().items[1])"))
        val shared = mapOf("k" to 1)
        e.put("same", JsHostFunction { shared })
        assertEquals(true, e.eval("same() === same()")) // same host object, one host entry
    }

    @Test
    fun hostFunctionReceivesJsCallbacks() {
        val e = JsEngine()
        e.put("each", JsHostFunction { args ->
            val list = args[0] as List<*>
            val fn = args[1] as JsFunctionHandle
            list.map { fn.call(listOf(it)) }
        })
        assertEquals("2,4,6", e.eval("each([1, 2, 3], x => x * 2).join()"))
        // the callback's throw is catchable in JS, with the original value
        assertEquals("caught:boom", e.eval("try { each([1], () => { throw 'boom' }) } catch (err) { 'caught:' + err }"))
    }

    @Test
    fun hostExceptionIsCatchableInJsAndAJsExceptionOutside() {
        val e = JsEngine()
        e.put("fail", JsHostFunction { throw IllegalStateException("host broke") })
        assertEquals("Error:host broke", e.eval("try { fail() } catch (err) { err.name + ':' + err.message }"))
        assertEquals(true, e.eval("try { fail() } catch (err) { err instanceof Error }"))
        val ex = assertFailsWith<JsException> { e.eval("1;\nfail()", "h.js") }
        assertEquals("Error", ex.jsErrorName)
        assertEquals("host broke", ex.jsMessage)
        assertEquals("h.js", ex.sourceName)
        assertEquals(2, ex.line)
        var c: Throwable? = ex
        while (c != null && c !is IllegalStateException) c = c.cause
        assertIs<IllegalStateException>(c)
    }

    //=== host calls (call by name, handles; HostCallThrowTest) ========================================================

    @Test
    fun callByName() {
        val e = JsEngine()
        e.eval("function greet(name, options) { return 'Hello ' + name + (options.hash.suffix || '!') }")
        assertEquals("Hello Bob?", e.call("greet", "Bob", mapOf("hash" to mapOf("suffix" to "?"))))
        assertEquals("Hello Bob!", e.call("greet", "Bob", mapOf("hash" to emptyMap<String, Any?>())))
        assertEquals("1,2", e.call("String", listOf(1, 2)))
        val notFn = assertFailsWith<JsException> { e.call("nope") }
        assertEquals("TypeError", notFn.jsErrorName)
        e.eval("var notAFunction = 1")
        assertEquals("TypeError", assertFailsWith<JsException> { e.call("notAFunction") }.jsErrorName)
    }

    @Test
    fun jsThrowsSurfaceFromHostCalls() {
        val e = JsEngine()
        e.eval(
            """
            function f1() { throw 'boom' }
            function f2() { throw new TypeError('nope') }
            function f3(x) { if (x === 'silver') { throw 'restricted' } return 'ok' }
            function inner() { throw 'nested' }
            function f4() { return inner() }
            function f5() { return (function() { throw 'iife' })() }
            function f6() { throw inner() }
            function inner7() { return 7 }
            function f7() { return inner7() + 1 }
            """.trimIndent(),
            "t.js",
        )
        assertEquals("boom", assertFailsWith<JsException> { e.call("f1") }.jsMessage)
        val e2 = assertFailsWith<JsException> { e.call("f2") }
        assertEquals("TypeError", e2.jsErrorName)
        assertEquals("nope", e2.jsMessage)
        assertEquals("t.js", e2.sourceName)
        assertEquals(2, e2.line)
        assertEquals("ok", e.call("f3", "gold"))
        assertEquals("restricted", assertFailsWith<JsException> { e.call("f3", "silver") }.jsMessage)
        // a throwing host call does not poison the next one
        assertEquals("ok", e.call("f3", "gold"))
        assertEquals("nested", assertFailsWith<JsException> { e.call("f4") }.jsMessage)
        assertEquals("iife", assertFailsWith<JsException> { e.call("f5") }.jsMessage)
        assertEquals("nested", assertFailsWith<JsException> { e.call("f6") }.jsMessage)
        assertEquals(8, e.call("f7"))
        assertEquals(7, (e.get("inner7") as JsFunctionHandle).call(emptyList()))
        assertEquals("caught:x", e.eval("function a() { throw 'x' } function b() { return a() } var r = 'none'; try { b() } catch (e) { r = 'caught:' + e } r"))
    }

    @Test
    fun budgetAppliesToHostCalls() {
        val e = JsEngine()
        e.eval("function spin() { while (true) {} } function ok(n) { var s = 0; for (var i = 0; i < n; i++) s += i; return s }")
        e.maxSteps = 10_000
        assertFailsWith<JsBudgetExceededException> { e.call("spin") }
        assertFailsWith<JsBudgetExceededException> { (e.get("spin") as JsFunctionHandle).call(emptyList()) }
        // fresh budget per call
        repeat(5) { assertEquals(4950, e.call("ok", 100)) }
        // a budget exhaustion is not catchable in JS, also across a host function
        e.put("cb", JsHostFunction { args -> (args[0] as JsFunctionHandle).call(emptyList()) })
        assertFailsWith<JsBudgetExceededException> { e.eval("try { cb(spin) } catch (err) { 'caught' }") }
    }

    //=== functionNames ================================================================================================

    @Test
    fun functionNamesListsTopLevelDeclarations() {
        val e = JsEngine()
        e.eval(
            """
            function _cap(s) { return s.charAt(0).toUpperCase() + s.slice(1); }
            function testDoubleName(name, options) { return _cap(name) + (options.hash.suffix || "Service") + "TestDouble"; }
            var notListed = function () {};
            const alsoNot = () => 1;
            { function inBlock() {} }
            function isReactive(options) { function nested() {} return options.data.root.style === "reactive"; }
            """.trimIndent(),
            "inline.hbs",
        )
        assertEquals(listOf("_cap", "testDoubleName", "isReactive"), e.functionNames())
        assertEquals("OrderConsumerTestDouble", e.call("testDoubleName", "order", mapOf("hash" to mapOf("suffix" to "Consumer"))))
        assertEquals(true, e.call("isReactive", mapOf("data" to mapOf("root" to mapOf("style" to "reactive")))))
        e.eval("function later() {} function _cap(s) { return s }")
        assertEquals(listOf("_cap", "testDoubleName", "isReactive", "later"), e.functionNames())
        e.eval("isReactive = 1")
        assertEquals(listOf("_cap", "testDoubleName", "later"), e.functionNames())
    }

    //=== globals ======================================================================================================

    @Test
    fun globalsPutGetRemove() {
        val e = JsEngine()
        e.put("id", "ABC-123")
        e.put("obj", hashMapOf<String, Any?>("nullNode" to null))
        // a property read on null never falls back to a same-named scope variable (EngineTest)
        assertFailsWith<JsException> { e.eval("obj.nullNode.id") }
        assertFailsWith<JsException> { e.eval("null.id") }
        assertFailsWith<JsException> { e.eval("undefined.id") }
        assertNull(e.eval("obj.nullNode?.id"))
        assertNull(e.eval("null?.id"))
        e.remove("id")
        assertEquals("ReferenceError", assertFailsWith<JsException> { e.eval("id") }.jsErrorName)
        e.put("x", null)
        assertEquals(true, e.eval("x === null"))
    }

    @Test
    fun iifeIsolationWithSharedObject() {
        // EngineTest.testIifeConstLetIsolation, `shared` as a JS object (host views are read-only)
        val e = JsEngine()
        e.eval("var shared = {}")
        e.eval("(function(){ const json = {a: 1}; shared.first = json.a; })()")
        e.eval("(function(){ const json = {b: 2}; shared.second = json.b; })()")
        e.eval("(function(){ let json = {c: 3}; shared.third = json.c; })()")
        e.eval("(function(){ var local = 'inside'; shared.local = local; })()")
        assertNull(e.get("local"))
        e.eval("(function(){ implicitGlobal = 42; })()")
        assertEquals(42, e.get("implicitGlobal"))
        e.eval("(function(){ shared.fromImplicit = implicitGlobal; })()")
        assertEquals(mapOf("first" to 1, "second" to 2, "third" to 3, "local" to "inside", "fromImplicit" to 42), e.get("shared").plain())
    }

    //=== logger =======================================================================================================

    @Test
    fun consoleOnlyWithALogger() {
        val e = JsEngine()
        assertEquals("undefined", e.eval("typeof console"))
        val lines = ArrayList<String>()
        e.logger = JsLogger { lines.add(it) }
        e.put("ctx", mapOf("a" to 1))
        e.eval("console.log('a', 1, true, null, undefined, [1, 2], { x: 1 }); console.error('e'); console.warn(ctx.a)")
        assertEquals(listOf("a 1 true null undefined 1,2 [object Object]", "e", "1"), lines)
        e.logger = null
        assertEquals("ReferenceError", assertFailsWith<JsException> { e.eval("console.log('x')") }.jsErrorName)
    }
}
