// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Rows of other upstream test classes that were deferred until `Math` / `JSON` existed (J.013):
 * SpecPinTest (`mathPI_attributes_allFalse`, `mathConstantIdentity_stableForSameEngine`,
 * `perEngine_intrinsicsAlwaysAvailable`, `functionLength_attributes_configurableOnly`,
 * `jsonStringify_*`, `objectSpread_sourceShapes`, `protoLiteral_*`), JsArrayTest
 * (`testArrayKeyEnumerationUnaffectedByToMapView`, MaxSafeInteger rows), JsObjectTest
 * (`testObjectKeys*` symbol-looking keys), JsFunctionTest (`testArrowFunctionRest`,
 * `testNewOnNonConstructorThrows` Math row), EvalTest (`typeofCallable` Math / JSON rows,
 * optional-chain `JSON.stringify` row).
 */
internal class JsonMathRowsTest : EvalSupport() {

    // ---- SpecPinTest

    @Test
    fun mathPI_attributes_allFalse() {
        assertEquals(false, eval("var d = Object.getOwnPropertyDescriptor(Math, 'PI'); d.writable"))
        assertEquals(false, eval("var d = Object.getOwnPropertyDescriptor(Math, 'PI'); d.enumerable"))
        assertEquals(false, eval("var d = Object.getOwnPropertyDescriptor(Math, 'PI'); d.configurable"))
    }

    @Test
    fun mathConstantIdentity_stableForSameEngine() {
        assertEquals(true, eval("Math.PI === Math.PI"))
        assertEquals(true, eval("Math.abs === Math.abs"))
    }

    @Test
    fun perEngine_intrinsicsAlwaysAvailable() {
        assertEquals(true, Engine().eval("typeof Array.prototype.push === 'function'"))
        assertEquals(true, Engine().eval("typeof Math.PI === 'number'"))
        assertEquals(true, Engine().eval("typeof Object.keys === 'function'"))
    }

    @Test
    fun functionLength_attributes_configurableOnly() {
        assertEquals(
            true,
            eval(
                "var d = Object.getOwnPropertyDescriptor(Math.cos, 'length');" +
                    " d.writable === false && d.enumerable === false && d.configurable === true",
            ),
        )
    }

    @Test
    fun jsonStringify_arrayHoleReadsThroughGet() {
        assertEquals(
            "[7]",
            eval(
                "var a = new Array(1); Object.defineProperty(a, '0', { get: function(){ return 7 }, enumerable: true });" +
                    " JSON.stringify(a)",
            ),
        )
    }

    @Test
    fun jsonStringify_readsThroughGetAndReturnsUndefinedForUnrepresentableRoot() {
        assertEquals("{\"x\":1}", eval("JSON.stringify({get x(){ return 1 }})"))
        assertEquals("{\"x\":7}", eval("var p = { get x(){ return 7 } }; JSON.stringify(Object.create(p), ['x'])"))
        assertEquals("undefined", eval("typeof JSON.stringify(undefined)"))
        assertEquals("undefined", eval("typeof JSON.stringify(function(){})"))
    }

    @Test
    fun objectSpread_sourceShapes() {
        assertEquals("{}", eval("JSON.stringify({...null})"))
        assertEquals("{}", eval("JSON.stringify({...undefined})"))
        assertEquals("{}", eval("JSON.stringify({...5})"))
        assertEquals("{\"0\":\"a\",\"1\":\"b\"}", eval("JSON.stringify({...'ab'})"))
        assertEquals("{\"0\":1,\"2\":3}", eval("JSON.stringify({...[1,,3]})"))
        assertEquals("{\"a\":1,\"b\":2,\"c\":2}", eval("JSON.stringify({...{a:1,b:1}, ...{b:2,c:2}})"))
        assertEquals("{\"a\":9}", eval("JSON.stringify({get a() { return 1 }, ...{a: 9}})"))
    }

    @Test
    fun protoLiteral_setsPrototype() {
        assertNull(eval("Object.getPrototypeOf({__proto__: null})"))
        assertEquals("undefined", eval("typeof ({__proto__: null}).hasOwnProperty"))
        assertEquals("hi", eval("var p = {greet() { return 'hi' }}; ({__proto__: p}).greet()"))
        assertEquals("hi", eval("var p = {greet() { return 'hi' }}; ({\"__proto__\": p}).greet()"))
        assertEquals("[]", eval("var p = {x: 1}; JSON.stringify(Object.keys({__proto__: p}))"))
        assertEquals(1, eval("var p = {x: 1}; ({__proto__: p, a: 1}).x"))
    }

    @Test
    fun protoLiteral_nonObjectValueIgnoredButStillEvaluated() {
        assertEquals("[]", eval("JSON.stringify(Object.keys({__proto__: 5}))"))
        assertEquals(true, eval("Object.getPrototypeOf({__proto__: 5}) === Object.prototype"))
        assertEquals(true, eval("Object.getPrototypeOf({__proto__: undefined}) === Object.prototype"))
        assertEquals(1, eval("var n = 0; ({__proto__: (n++, 5)}); n"))
    }

    @Test
    fun protoLiteral_onlyThePlainColonFormTriggers() {
        assertEquals("[\"__proto__\"]", eval("var __proto__ = 1; JSON.stringify(Object.keys({__proto__}))"))
        assertEquals("[\"__proto__\"]", eval("var p = {x: 1}; JSON.stringify(Object.keys({['__proto__']: p}))"))
        assertEquals("[\"__proto__\"]", eval("JSON.stringify(Object.keys({__proto__() {}}))"))
        assertEquals("[]", eval("var p = {x: 1}; JSON.stringify(Object.keys({...{__proto__: p}}))"))
        // JSON.parse has no B.3.1 rule
        assertEquals("{\"__proto__\":1}", eval("JSON.stringify(JSON.parse('{\"__proto__\":1}'))"))
    }

    // ---- JsArrayTest

    @Test
    fun arrayKeyEnumerationUnaffectedByToMapView() {
        assertEquals("[\"0\",\"1\",\"2\"]", eval("JSON.stringify(Object.keys([1, 2, 3]))"))
        assertEquals("[\"0\",\"2\"]", eval("JSON.stringify(Object.keys([1, , 3]))"))
        assertEquals("[\"0\",\"2\",\"length\"]", eval("JSON.stringify(Object.getOwnPropertyNames([1, , 3]))"))
        assertEquals("[1,2,3]", eval("JSON.stringify([1, 2, 3])"))
        assertEquals("[1,null,3]", eval("JSON.stringify([1, , 3])"))
        assertEquals("0,2,", eval("var s = ''; for (var k in [1, , 3]) s += k + ','; s"))
        assertEquals("{\"0\":1,\"2\":3}", eval("JSON.stringify({ ...[1, , 3] })"))
        assertEquals("{\"0\":1,\"2\":3}", eval("JSON.stringify(Object.assign({}, [1, , 3]))"))
    }

    @Test
    fun unshiftAndSpliceBeyondMaxSafeIntegerAreTypeErrors() {
        assertEquals(
            "TypeError",
            eval("var o = { length: Math.pow(2, 53) };\ntry { Array.prototype.unshift.call(o, null) } catch (e) { e.name }"),
        )
        assertEquals(
            "TypeError",
            eval("var o = { length: Math.pow(2, 53) + 2 };\ntry { Array.prototype.splice.call(o, 0, 0, null) } catch (e) { e.name }"),
        )
    }

    // ---- JsObjectTest

    @Test
    fun objectKeysKeepsUserKeysThatLookLikeSymbols() {
        assertEquals("[\"@@type\"]", eval("JSON.stringify(Object.keys(JSON.parse('{\"@@type\":1}')))"))
        assertEquals("[\"@@id\"]", eval("JSON.stringify(Object.keys({'@@id': 7}))"))
        assertEquals("[7]", eval("JSON.stringify(Object.values({'@@id': 7}))"))
        assertEquals("[[\"@@id\",7]]", eval("JSON.stringify(Object.entries({'@@id': 7}))"))
        assertEquals("[\"@@iterator\"]", eval("JSON.stringify(Object.keys({'@@iterator': 1}))"))
        assertEquals("[\"@@sym:1:x\"]", eval("JSON.stringify(Object.keys({'@@sym:1:x': 7}))"))
    }

    @Test
    fun objectKeysSkipsSymbolKeyedProperties() {
        assertEquals("[]", eval("var o = {}; o[Symbol('k')] = 1; JSON.stringify(Object.keys(o))"))
        assertEquals("[\"a\"]", eval("var o = {a: 1}; o[Symbol('k')] = 2; JSON.stringify(Object.keys(o))"))
        assertEquals("[1]", eval("var o = {}; o[Symbol.iterator] = 1; JSON.stringify(Object.values(o))"))
        assertEquals("[]", eval("var o = {}; o[Symbol('k')] = 1; JSON.stringify(Object.entries(o))"))
        assertEquals(1, eval("var s = Symbol('k'); var o = {}; o[s] = 1; o[s]"))
    }

    // ---- JsFunctionTest / EvalTest

    @Test
    fun arrowFunctionRest() {
        assertEquals("[1,2,3]", eval("var sum = (...args) => args; JSON.stringify(sum(1,2,3))"))
        assertEquals(6, eval("var sum = (...numbers) => numbers.reduce((a, b) => a + b, 0); sum(1,2,3)"))
    }

    @Test
    fun newOnBuiltinNonConstructorThrows() {
        assertEquals("TypeError", eval("try { new Math.abs(1) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { new JSON.parse('1') } catch (e) { e.name }"))
    }

    @Test
    fun typeofNamespaceObjectsAndMethods() {
        assertEquals("object", eval("typeof Math"))
        assertEquals("object", eval("typeof JSON"))
        assertEquals("function", eval("typeof Math.max"))
        assertEquals("function", eval("typeof Math.random"))
        assertEquals("function", eval("typeof JSON.stringify"))
        assertEquals("function", eval("typeof JSON.parse"))
    }

    @Test
    fun optionalChainUndefinedIsOmittedByStringify() {
        assertEquals("{}", eval("var o = {}; JSON.stringify({ v: o.x?.y })"))
    }

    @Test
    fun scalarRoundThroughTheInstalledMethod() {
        assertEquals(3, eval("Math.round(2.5)"))
        assertEquals("1.00", eval("(1).toFixed(2)"))
    }
}
