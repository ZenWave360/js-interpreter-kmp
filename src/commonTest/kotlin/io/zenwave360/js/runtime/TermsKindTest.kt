// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/TermsKindTest.java. The upstream cases evaluate
 * scripts (`({ a: 1 })`, `new F()`, `Object.create`, `Symbol('x')`, `Math.max`, `new Map()`, ...):
 * ported here with the engine values constructed directly. Deferred to J.008-J.016 (`new Map()/Set()` rows: JsMapSetTest, J.016) (need the
 * interpreter / builtins): `function F` + `new F()`, `Object.create({a:1})` via script,
 * `Symbol.iterator`, `(function f(){})`, `(() => 1)`, `Math.max`, `Date`, `/x/`,
 * `new Error('e')`. Dropped: `class C` / `class M extends Map` (class syntax out) and
 * `testTypedArrayIsNotAPlainArray` (Uint8Array excluded).
 */
class TermsKindTest {

    private fun assertKinds(v: Any?, plainObject: Boolean, plainArray: Boolean, symbol: Boolean) {
        assertEquals(plainObject, Terms.isPlainObject(v), "isPlainObject")
        assertEquals(plainArray, Terms.isPlainArray(v), "isPlainArray")
        assertEquals(symbol, Terms.isSymbol(v), "isSymbol")
    }

    @Test
    fun testPlainObject() = assertKinds(JsObject(linkedMapOf("a" to 1)), plainObject = true, plainArray = false, symbol = false)

    @Test
    fun testPlainObjectWithPrototype() {
        // an instance created with a prototype (`new F()`, `Object.create({a:1})`) is still plain
        assertKinds(JsObject(proto = JsObject(linkedMapOf("a" to 1))), plainObject = true, plainArray = false, symbol = false)
    }

    @Test
    fun testPlainArray() {
        assertKinds(JsArray(mutableListOf(1, 2)), plainObject = false, plainArray = true, symbol = false)
        assertKinds(JsArray(), plainObject = false, plainArray = true, symbol = false)
    }

    @Test
    fun testSymbol() = assertKinds(JsSymbol("x"), plainObject = false, plainArray = false, symbol = true)

    @Test
    fun testFunctionsAreNeither() {
        assertKinds(JsBuiltinMethod("f", 0) { _, _ -> null }, plainObject = false, plainArray = false, symbol = false)
        assertKinds(JsCallable { _, _ -> null }, plainObject = false, plainArray = false, symbol = false)
    }

    @Test
    fun testBuiltinObjectSubtypesAreNotPlain() {
        // boxed primitives extend JsObject and are not "plain" either
        for (v in listOf(JsString("s"), JsNumber(1), JsBoolean(true))) {
            assertFalse(Terms.isPlainObject(v))
            assertFalse(Terms.isPlainArray(v))
            assertFalse(Terms.isSymbol(v))
        }
    }

    @Test
    fun testHostValuesAreNeither() {
        for (v in listOf(null, HashMap<String, Any?>(), ArrayList<Any?>(), "foo", 42, true, Terms.UNDEFINED, Any())) {
            assertKinds(v, plainObject = false, plainArray = false, symbol = false)
        }
    }
}
