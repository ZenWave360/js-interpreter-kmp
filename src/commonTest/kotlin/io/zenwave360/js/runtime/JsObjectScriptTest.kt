// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Script tests of `Object`, `Object.prototype` and `Symbol` (J.010); the other half of
 * [JsObjectTest] (object model). Upstream: karate-js/src/test/java/io/karatelabs/js/JsObjectTest.java
 * (`testObjectConstructor*`, `testObjectApi`, `testHasOwn*`, `testGetOwnProperty*`, `testDefineProp*`,
 * extensibility, attribute rows, `testFromEntries*`, `testObjectKeys*`) plus new rows for Q247-Q249.
 * Still deferred: `JSON.stringify` / `.join` / `.indexOf` forms (rewritten with `matchEval` where
 * possible; J.011; the symbol-looking-key JSON rows are in JsonMathRowsTest, J.013), `Map` / `Set` rows of `testFromEntriesTakesAnyIterable` (J.016), Date / Array /
 * String / Number / Boolean / RegExp constructor rows (J.011-J.015). Dropped: `testDev` (empty).
 */
internal class JsObjectScriptTest : EvalSupport() {

    private fun typeErrorOf(src: String) = eval("try { $src; 'no throw' } catch (e) { e.name }")

    @Test
    fun objectConstructorWithAndWithoutNew() {
        assertEquals("object", eval("typeof new Object()"))
        matchEval("new Object()", "{}")
        assertEquals("object", eval("typeof Object()"))
        matchEval("Object()", "{}")
        assertEquals("object", eval("typeof Object(42)"))
        assertEquals("object", eval("typeof Object('hello')"))
        assertEquals("object", eval("typeof Object(true)"))
        assertEquals(true, eval("var o = {}; Object(o) === o"))
        assertEquals(true, eval("Object.prototype.constructor === Object"))
        assertEquals(1, eval("Object.length"))
        assertEquals("Object", eval("Object.name"))
        assertEquals("function", eval("typeof Object"))
    }

    @Test
    fun objectPrototypeConstructor() {
        assertEquals(true, eval("({}).constructor === Object"))
        assertEquals(true, eval("Object.getPrototypeOf({}).constructor === Object"))
        assertEquals("function", eval("typeof ({}).constructor"))
        assertEquals(false, eval("({}).hasOwnProperty('constructor')"))
        assertEquals(true, eval("Object.prototype.hasOwnProperty('constructor')"))
    }

    @Test
    fun objectApi() {
        matchEval("Object.keys({ a: 1, b: 2 })", "['a', 'b']")
        matchEval("Object.values({ a: 1, b: 2 })", "[1, 2]")
        matchEval("Object.entries({ a: 1, b: 2 })", "[['a', 1], ['b', 2]]")
        matchEval("Object.assign({}, { a: 1 }, { b: 2 })", "{ a: 1, b: 2 }")
        matchEval("Object.assign({ a: 0 }, { a: 1, b: 2 })", "{ a: 1, b: 2 }")
        matchEval("Object.fromEntries([['a', 1], ['b', 2]])", "{ a: 1, b: 2 }")
        matchEval("Object.fromEntries(Object.entries({ a: 1, b: 2 }))", "{ a: 1, b: 2 }")
        assertEquals(true, eval("Object.is(42, 42)"))
        assertEquals(true, eval("Object.is('foo', 'foo')"))
        assertEquals(false, eval("Object.is('foo', 'bar')"))
        assertEquals(false, eval("Object.is(null, undefined)"))
        assertEquals(true, eval("Object.is(null, null)"))
        assertEquals(true, eval("Object.is(NaN, NaN)"))
        assertEquals(false, eval("Object.is(0, -0)"))
        assertEquals(true, eval("Object.is()")) // Q247
        matchEval("({}).valueOf()", "{}")
        matchEval("var obj = { a: 1, b: 2 }; obj.valueOf()", "{ a: 1, b: 2 }")
    }

    @Test
    fun assignInvokesSettersAndKeepsIdentity() {
        assertEquals(true, eval("var t = {}; Object.assign(t, { a: 1 }) === t"))
        assertEquals(6, eval("var seen; var t = { set a(v) { seen = v * 2 } }; Object.assign(t, { a: 3 }); seen"))
        assertEquals("TypeError", typeErrorOf("Object.assign(Object.freeze({ a: 1 }), { a: 2 })"))
        assertEquals("TypeError", typeErrorOf("Object.assign(null, {})"))
        assertEquals(2, eval("var t = Object.assign({}, null, undefined, { a: 2 }); t.a"))
        assertEquals(1, eval("var s = Symbol('k'); var src = {}; src[s] = 1; var t = Object.assign({}, src); t[s]"))
    }

    @Test
    fun keysValuesEntriesRejectNullish() {
        assertEquals("TypeError", typeErrorOf("Object.keys(null)"))
        assertEquals("TypeError", typeErrorOf("Object.values(undefined)"))
        assertEquals("TypeError", typeErrorOf("Object.entries()"))
        matchEval("Object.keys('ab')", "['0', '1']")
        matchEval("Object.keys(5)", "[]")
    }

    @Test
    fun keysOrderIntegerKeysFirst() {
        matchEval("Object.keys({ b: 1, 2: 1, a: 1, 1: 1 })", "['1', '2', 'b', 'a']")
    }

    @Test
    fun createAndPrototypes() {
        assertEquals(true, eval("var p = {}; Object.getPrototypeOf(Object.create(p)) === p"))
        assertEquals(true, eval("Object.getPrototypeOf(Object.create(null)) === null"))
        assertEquals(true, eval("Object.create(null).hasOwnProperty === undefined"))
        assertEquals(5, eval("Object.create({}, { x: { value: 5 } }).x"))
        assertEquals("TypeError", typeErrorOf("Object.create(1)"))
        assertEquals("TypeError", typeErrorOf("Object.create()"))
        assertEquals(true, eval("var p = {}; var o = {}; Object.setPrototypeOf(o, p) === o && Object.getPrototypeOf(o) === p"))
        assertEquals("TypeError", typeErrorOf("Object.setPrototypeOf({}, 1)"))
        assertEquals("TypeError", typeErrorOf("Object.setPrototypeOf(null, {})"))
        assertEquals("TypeError", typeErrorOf("var a = {}; var b = Object.create(a); Object.setPrototypeOf(a, b)"))
        assertEquals("TypeError", typeErrorOf("Object.setPrototypeOf(Object.preventExtensions({}), {})"))
        assertEquals(1, eval("Object.setPrototypeOf(1, null)"))
        assertEquals("TypeError", typeErrorOf("Object.getPrototypeOf(undefined)"))
        assertEquals(true, eval("Object.getPrototypeOf(function(){}) === Function.prototype"))
        assertEquals(true, eval("Object.getPrototypeOf(Object.prototype) === null"))
        assertEquals(true, eval("Object.getPrototypeOf(Function.prototype) === Object.prototype"))
    }

    @Test
    fun hasOwn() {
        assertEquals(true, eval("Object.hasOwn({a: 1}, 'a')"))
        assertEquals(false, eval("Object.hasOwn({a: 1}, 'b')"))
        assertEquals(false, eval("Object.hasOwn(Object.create({x: 1}), 'x')"))
        assertEquals(true, eval("Object.hasOwn('abc', 'length')"))
        assertEquals(true, eval("Object.hasOwn('abc', 1)"))
        assertEquals("TypeError", typeErrorOf("Object.hasOwn(null, 'x')"))
        assertEquals("TypeError", typeErrorOf("Object.hasOwn(undefined, 'x')"))
        assertEquals(true, eval("var s = Symbol('k'); var o = {}; o[s] = 1; Object.hasOwn(o, s)"))
    }

    @Test
    fun getOwnPropertyNamesIncludesIntrinsics() {
        matchEval("Object.getOwnPropertyNames({a: 1, b: 2})", "['a', 'b']")
        assertTrue(list(eval("Object.getOwnPropertyNames(function f(a){})")).containsAll(listOf("length", "name")))
        assertTrue(list(eval("Object.getOwnPropertyNames(Object.prototype)")).containsAll(listOf("hasOwnProperty", "constructor", "toString")))
        assertTrue(list(eval("Object.getOwnPropertyNames(Object)")).containsAll(listOf("keys", "prototype", "length", "name")))
        assertEquals(true, eval("var o = {a: 1}; Object.defineProperty(o, 'b', {value: 2}); Object.getOwnPropertyNames(o).length === 2"))
        matchEval("Object.getOwnPropertyNames('ab')", "['0', '1', 'length']")
        assertEquals("TypeError", typeErrorOf("Object.getOwnPropertyNames(null)"))
    }

    @Test
    fun getOwnPropertyDescriptor() {
        assertEquals(1, eval("Object.getOwnPropertyDescriptor({a: 1}, 'a').value"))
        assertEquals(true, eval("Object.getOwnPropertyDescriptor({a: 1}, 'a').writable"))
        assertEquals(true, eval("Object.getOwnPropertyDescriptor({a: 1}, 'a').enumerable"))
        assertEquals(true, eval("Object.getOwnPropertyDescriptor({a: 1}, 'a').configurable"))
        assertEquals("undefined", eval("typeof Object.getOwnPropertyDescriptor({a: 1}, 'missing')"))
        assertEquals(true, eval("Object.getOwnPropertyDescriptor({a: 1}, 'missing') === undefined"))
        assertEquals(true, eval("var d = Object.getOwnPropertyDescriptor({a: 1}, 'a'); 'value' in d && 'writable' in d && !('get' in d) && !('set' in d)"))
        assertEquals(true, eval("var d = Object.getOwnPropertyDescriptor({a: 1}, 'a'); d.hasOwnProperty('value') && !d.hasOwnProperty('get')"))
        assertEquals(1, eval("var d = Object.getOwnPropertyDescriptor({a: 1}, 'a'); var copy = {...d}; copy.value"))
        matchEval("Object.keys(Object.getOwnPropertyDescriptor({a: 1}, 'a'))", "['value', 'writable', 'enumerable', 'configurable']")
        assertEquals(true, eval("var d = Object.getOwnPropertyDescriptor({x: 1}, 'x'); var dd = Object.getOwnPropertyDescriptor(d, 'value'); dd.writable && dd.enumerable && dd.configurable"))
        // intrinsics report spec attributes
        assertEquals(false, eval("Object.getOwnPropertyDescriptor(function(){}, 'length').writable"))
        assertEquals(true, eval("Object.getOwnPropertyDescriptor(function(){}, 'length').configurable"))
        assertEquals(false, eval("Object.getOwnPropertyDescriptor(Object, 'prototype').writable"))
        assertEquals(false, eval("Object.getOwnPropertyDescriptor(Object, 'keys').enumerable"))
    }

    @Test
    fun getOwnPropertyDescriptorAccessorShape() {
        val o = "var o = { get foo() { return 1; } }; var d = Object.getOwnPropertyDescriptor(o, 'foo'); "
        assertEquals(true, eval(o + "'get' in d && 'set' in d && !('value' in d) && !('writable' in d)"))
        assertEquals(true, eval(o + "d.hasOwnProperty('get') && !d.hasOwnProperty('value')"))
        assertEquals("function", eval(o + "var copy = {...d}; typeof copy.get"))
        matchEval(o + "Object.keys(d)", "['get', 'set', 'enumerable', 'configurable']")
        assertEquals(true, eval(o + "d.set === undefined"))
    }

    @Test
    fun getOwnPropertyDescriptors() {
        assertEquals(1, eval("Object.getOwnPropertyDescriptors({a: 1, b: 2}).a.value"))
        assertEquals(2, eval("Object.getOwnPropertyDescriptors({a: 1, b: 2}).b.value"))
        assertEquals(true, eval("var all = Object.getOwnPropertyDescriptors({a: 1}); 'a' in all && 'value' in all.a && all.a.hasOwnProperty('writable')"))
        assertEquals(true, eval("var s = Symbol('k'); var o = {}; o[s] = 1; Object.getOwnPropertyDescriptors(o)[s].value === 1"))
    }

    @Test
    fun getOwnPropertyDescriptorSymbolKey() {
        assertEquals(true, eval("var s = Symbol('k'); var o = {}; o[s] = 1; var d = Object.getOwnPropertyDescriptor(o, s); 'value' in d && !('get' in d)"))
        assertEquals(true, eval("var s = Symbol('k'); var o = {}; o[s] = 1; Object.getOwnPropertySymbols(o)[0] === s"))
    }

    @Test
    fun defineProperty() {
        assertEquals(42, eval("var o = {}; Object.defineProperty(o, 'x', {value: 42}); o.x"))
        assertEquals(true, eval("var o = {}; Object.defineProperty(o, 'x', {value: 1}) === o"))
        assertEquals(1, eval("var s = Symbol('k'); var o = {}; Object.defineProperty(o, s, {value: 1}); o[s]"))
    }

    @Test
    fun definePropertyAccessor() {
        assertEquals(42, eval("var o = {}; Object.defineProperty(o, 'x', {get: function() { return 42; }}); o.x"))
        assertEquals(99, eval("var captured; var o = {}; Object.defineProperty(o, 'x', {set: function(v) { captured = v; }}); o.x = 99; captured"))
        assertEquals(20, eval("var o = {_n: 0}; Object.defineProperty(o, 'n', { get: function() { return this._n; }, set: function(v) { this._n = v * 2; } }); o.n = 10; o.n"))
        assertEquals(8, eval(
            "var captured; var o = {}; Object.defineProperty(o, 'x', {get: function() { return 7; }, configurable: true});" +
                " Object.defineProperty(o, 'x', {set: function(v) { captured = v; }}); o.x = 1; captured + o.x",
        ))
        assertEquals(true, eval(
            "var o = {}; Object.defineProperty(o, 'x', {get: function(){return 1;}});" +
                " var d = Object.getOwnPropertyDescriptor(o, 'x'); typeof d.get === 'function' && d.value === undefined && d.writable === undefined",
        ))
        assertEquals("function", eval("var o = { get foo() { return 1; } }; typeof Object.getOwnPropertyDescriptor(o, 'foo').get"))
    }

    @Test
    fun definePropertyRejectsInvalidInputs() {
        assertEquals("TypeError", typeErrorOf("Object.defineProperty(null, 'x', {value: 1})"))
        assertEquals("TypeError", typeErrorOf("Object.defineProperty(1, 'x', {value: 1})"))
        assertEquals("TypeError", typeErrorOf("Object.defineProperty({}, 'x', null)"))
        assertEquals("TypeError", typeErrorOf("Object.defineProperty({}, 'x', undefined)"))
        assertEquals("TypeError", typeErrorOf("Object.defineProperty({}, 'x', {value: 1, get: function(){return 1;}})"))
        assertEquals("TypeError", typeErrorOf("Object.defineProperty({}, 'x', {get: 'not a function'})"))
        assertEquals("TypeError", typeErrorOf("Object.defineProperty({}, 'x', {set: 42})"))
        assertEquals("TypeError", typeErrorOf("Object.defineProperty({}, 'x', {get: null})"))
        assertEquals("TypeError", typeErrorOf("Object.defineProperty(Object.preventExtensions({}), 'x', {value: 1})"))
    }

    @Test
    fun definePropertyReadsDescriptorThroughPrototypeAndGetters() {
        assertEquals(7, eval("var d = Object.create({ value: 7 }); var o = {}; Object.defineProperty(o, 'x', d); o.x"))
        assertEquals(3, eval("var o = {}; Object.defineProperty(o, 'x', { get value() { return 3 } }); o.x"))
        assertEquals("boom", eval("try { Object.defineProperty({}, 'x', { get value() { throw new Error('boom') } }) } catch (e) { e.message }"))
    }

    @Test
    fun defineProperties() {
        assertEquals(true, eval("var o = {}; Object.defineProperties(o, {a: {value: 1}, b: {value: 2}}); o.a === 1 && o.b === 2"))
        assertEquals("TypeError", typeErrorOf("Object.defineProperties({}, null)"))
        assertEquals("TypeError", typeErrorOf("Object.defineProperties({}, { a: 1 })"))
    }

    @Test
    fun extensibilityPredicates() {
        assertEquals(true, eval("Object.isExtensible({})"))
        assertEquals(false, eval("Object.isExtensible(1)"))
        assertEquals(false, eval("Object.isExtensible('s')"))
        assertEquals(false, eval("Object.isSealed({})"))
        assertEquals(false, eval("Object.isFrozen({})"))
        assertEquals(true, eval("Object.isSealed(1)"))
        assertEquals(true, eval("Object.isFrozen(1)"))
    }

    @Test
    fun preventExtensionsSealFreeze() {
        assertEquals(true, eval("var o = {a: 1}; Object.preventExtensions(o); !Object.isExtensible(o)"))
        assertEquals(2, eval("var o = {a: 1}; Object.preventExtensions(o); o.a = 2; o.a"))
        assertEquals(true, eval("var o = {}; Object.preventExtensions(o); o.x = 1; o.x === undefined"))
        assertEquals(true, eval("var o = {a: 1}; Object.freeze(o); Object.isFrozen(o)"))
        assertEquals(false, eval("var o = {}; Object.freeze(o); Object.isExtensible(o)"))
        assertEquals(true, eval("var o = {}; Object.freeze(o); Object.isSealed(o)"))
        assertEquals(1, eval("var o = {a: 1}; Object.freeze(o); o.a = 99; o.a"))
        assertEquals(true, eval("var o = {a: 1}; Object.seal(o); Object.isSealed(o)"))
        assertEquals(99, eval("var o = {a: 1}; Object.seal(o); o.a = 99; o.a"))
        assertEquals(true, eval("var o = {}; Object.seal(o); o.x = 1; o.x === undefined"))
        assertEquals(1, eval("Object.freeze(1)"))
    }

    @Test
    fun attributeReadbackAndEnforcement() {
        assertEquals(true, eval("var o = {a: 1}; var d = Object.getOwnPropertyDescriptor(o, 'a'); d.writable === true && d.enumerable === true && d.configurable === true"))
        assertEquals(true, eval("var o = {}; Object.defineProperty(o, 'x', {value: 1}); var d = Object.getOwnPropertyDescriptor(o, 'x'); d.writable === false && d.enumerable === false && d.configurable === false"))
        assertEquals(1, eval("var o = {}; Object.defineProperty(o, 'x', {value: 1, configurable: true}); o.x = 99; o.x"))
        assertEquals(true, eval("var o = {}; Object.defineProperty(o, 'x', {value: 1}); delete o.x; o.x === 1"))
        assertEquals("TypeError", typeErrorOf("var o = {}; Object.defineProperty(o, 'x', {value: 1, writable: false}); Object.defineProperty(o, 'x', {writable: true})"))
        assertEquals("TypeError", typeErrorOf("var o = {}; Object.defineProperty(o, 'x', {value: 1}); Object.defineProperty(o, 'x', {get: function(){return 2;}})"))
        assertEquals("TypeError", typeErrorOf("var o = {}; Object.defineProperty(o, 'x', {value: 1}); Object.defineProperty(o, 'x', {value: 2})"))
        // same-value redefinition and writable true -> false are legal
        assertEquals(1, eval("var o = {}; Object.defineProperty(o, 'x', {value: 1, writable: true}); Object.defineProperty(o, 'x', {value: 1}); Object.defineProperty(o, 'x', {writable: false}); o.x"))
        // a generic descriptor keeps an accessor
        assertEquals(5, eval("var o = {}; Object.defineProperty(o, 'x', {get: function(){return 5}, configurable: true}); Object.defineProperty(o, 'x', {enumerable: true}); o.x"))
        // accessor -> data conversion on a configurable property
        assertEquals(2, eval("var o = {}; Object.defineProperty(o, 'x', {get: function(){return 1}, configurable: true}); Object.defineProperty(o, 'x', {value: 2}); o.x"))
        assertEquals(false, eval("var o = {}; Object.defineProperty(o, 'x', {get: function(){return 1}, configurable: true}); Object.defineProperty(o, 'x', {value: 2}); Object.getOwnPropertyDescriptor(o, 'x').writable"))
    }

    @Test
    fun enumerableFiltersIteration() {
        assertEquals(1, eval("var o = {a: 1}; Object.defineProperty(o, 'b', {value: 2}); Object.keys(o).length"))
        assertEquals("a", eval("var o = {a: 1}; Object.defineProperty(o, 'b', {value: 2}); var seen = ''; for (var k in o) seen += k; seen"))
        assertEquals(2, eval("var o = {a: 1}; Object.defineProperty(o, 'b', {value: 2}); Object.getOwnPropertyNames(o).length"))
        assertEquals(false, eval("var o = {}; Object.defineProperty(o, 'x', {value: 1}); o.propertyIsEnumerable('x')"))
        assertEquals(true, eval("var o = {a: 1}; o.propertyIsEnumerable('a')"))
        assertEquals(false, eval("({}).propertyIsEnumerable('toString')"))
    }

    @Test
    fun sealFreezeReportAttrs() {
        assertEquals(false, eval("var o = {a: 1}; Object.seal(o); Object.getOwnPropertyDescriptor(o, 'a').configurable"))
        assertEquals(false, eval("var o = {a: 1}; Object.freeze(o); Object.getOwnPropertyDescriptor(o, 'a').writable"))
    }

    @Test
    fun fromEntries() {
        assertEquals(1, eval("Object.fromEntries([['k', 1]]).k"))
        assertEquals(2, eval("Object.fromEntries(Object.entries({x: 2})).x"))
        assertEquals("v", eval("Object.fromEntries([[1, 'v']])['1']"))
        assertEquals("TypeError", typeErrorOf("Object.fromEntries(1)"))
        assertEquals("TypeError", typeErrorOf("Object.fromEntries([1])"))
        assertEquals(1, eval("var s = Symbol('k'); var o = Object.fromEntries([[s, 1]]); o[s]"))
        assertEquals(true, eval("Object.getPrototypeOf(Object.fromEntries([['__proto__', 1]])) === Object.prototype"))
    }

    @Test
    fun keysKeepUserKeysThatLookLikeSymbols() {
        matchEval("Object.keys({'@@id': 7})", "['@@id']")
        matchEval("Object.values({'@@id': 7})", "[7]")
        matchEval("Object.keys({'@@iterator': 1})", "['@@iterator']")
    }

    @Test
    fun keysSkipSymbolKeyedProperties() {
        matchEval("var o = {}; o[Symbol('k')] = 1; Object.keys(o)", "[]")
        matchEval("var o = {a: 1}; o[Symbol('k')] = 2; Object.keys(o)", "['a']")
        // a well-known symbol is an engine-internal string key and stays visible
        matchEval("var o = {}; o[Symbol.iterator] = 1; Object.values(o)", "[1]")
        matchEval("var o = {}; o[Symbol('k')] = 1; Object.entries(o)", "[]")
        assertEquals(1, eval("var s = Symbol('k'); var o = {}; o[s] = 1; o[s]"))
    }

    // ---- Object.prototype

    @Test
    fun objectPrototypeToString() {
        assertEquals("[object Object]", eval("({}).toString()"))
        assertEquals("[object Null]", eval("Object.prototype.toString.call(null)"))
        assertEquals("[object Undefined]", eval("Object.prototype.toString.call(undefined)"))
        assertEquals("[object Function]", eval("Object.prototype.toString.call(function(){})"))
        assertEquals("[object Function]", eval("Object.prototype.toString.call(Object.keys)"))
        assertEquals("[object Array]", eval("Object.prototype.toString.call([])"))
        assertEquals("[object Error]", eval("Object.prototype.toString.call(new Error('x'))"))
        assertEquals("[object String]", eval("Object.prototype.toString.call('s')"))
        assertEquals("[object Number]", eval("Object.prototype.toString.call(1)"))
        assertEquals("[object Boolean]", eval("Object.prototype.toString.call(true)"))
        assertEquals("[object Symbol]", eval("Object.prototype.toString.call(Symbol())"))
        assertEquals("[object Custom]", eval("var o = {}; o[Symbol.toStringTag] = 'Custom'; Object.prototype.toString.call(o)"))
        assertEquals("[object Object]", eval("var o = {}; o[Symbol.toStringTag] = 1; Object.prototype.toString.call(o)"))
        assertEquals(0, eval("Object.prototype.toString.length"))
        assertEquals("toString", eval("Object.prototype.toString.name"))
    }

    @Test
    fun objectPrototypeValueOfAndLocale() {
        assertEquals(true, eval("var o = {}; o.valueOf() === o"))
        assertEquals("object", eval("typeof Object.prototype.valueOf.call(1)")) // Q248
        assertEquals("TypeError", typeErrorOf("Object.prototype.valueOf.call(null)"))
        assertEquals("[object Object]", eval("({}).toLocaleString()"))
        assertEquals("custom", eval("({ toString() { return 'custom' } }).toLocaleString()"))
        assertEquals("TypeError", typeErrorOf("Object.prototype.toLocaleString.call(undefined)"))
    }

    @Test
    fun hasOwnPropertyIsPrototypeOfPropertyIsEnumerable() {
        assertEquals(true, eval("({a: 1}).hasOwnProperty('a')"))
        assertEquals(false, eval("Object.create({a: 1}).hasOwnProperty('a')"))
        assertEquals("TypeError", typeErrorOf("Object.prototype.hasOwnProperty.call(null, 'a')"))
        assertEquals(true, eval("Object.prototype.isPrototypeOf({})"))
        assertEquals(false, eval("Object.prototype.isPrototypeOf(1)"))
        assertEquals(true, eval("var p = {}; p.isPrototypeOf(Object.create(Object.create(p)))"))
        assertEquals(false, eval("({}).isPrototypeOf({})"))
        assertEquals("TypeError", typeErrorOf("Object.prototype.propertyIsEnumerable.call(null, 'a')"))
    }

    @Test
    fun legacyAccessorMethods() {
        assertEquals(5, eval("var o = {}; o.__defineGetter__('x', function(){ return 5 }); o.x"))
        assertEquals(3, eval("var c; var o = {}; o.__defineSetter__('x', function(v){ c = v }); o.x = 3; c"))
        assertEquals(true, eval("var o = { get x() { return 1 } }; typeof o.__lookupGetter__('x') === 'function'"))
        assertEquals(true, eval("({}).__lookupGetter__('x') === undefined"))
        assertEquals(true, eval("var o = { get x() { return 1 } }; Object.create(o).__lookupGetter__('x') === Object.getOwnPropertyDescriptor(o, 'x').get"))
        assertEquals("TypeError", typeErrorOf("({}).__defineGetter__('x', 1)"))
    }

    @Test
    fun objectPrototypeMethodShape() {
        assertEquals(false, eval("Object.getOwnPropertyDescriptor(Object.prototype, 'hasOwnProperty').enumerable"))
        assertEquals(true, eval("Object.getOwnPropertyDescriptor(Object.prototype, 'hasOwnProperty').writable"))
        assertEquals(1, eval("Object.prototype.hasOwnProperty.length"))
        assertEquals(2, eval("Object.prototype.__defineGetter__.length"))
    }

    // ---- Symbol

    @Test
    fun symbolGlobal() {
        assertEquals("function", eval("typeof Symbol"))
        assertEquals("symbol", eval("typeof Symbol()"))
        assertEquals("symbol", eval("typeof Symbol.iterator"))
        assertEquals(false, eval("Symbol('a') === Symbol('a')"))
        assertEquals(true, eval("var s = Symbol('a'); s === s"))
        assertEquals(true, eval("Symbol.iterator === Symbol.iterator"))
        assertEquals("TypeError", typeErrorOf("new Symbol()"))
        assertEquals("TypeError", typeErrorOf("Symbol('a') + ''"))
        for (n in JsSymbol.WELL_KNOWN) assertEquals("symbol", eval("typeof Symbol.$n"), n)
    }

    @Test
    fun wellKnownSymbolStandInsAreStringKeys() {
        assertEquals("@@iterator", JsSymbol.wellKnown("iterator").toString())
        assertNull(JsSymbol.keyedBy(JsSymbol.wellKnown("iterator")))
        val minted = JsSymbol.mint("x")
        assertSame(minted, JsSymbol.keyedBy(minted))
        assertEquals("Symbol(x)", minted.toString())
        assertEquals(1, eval("var o = {}; o[Symbol.iterator] = 1; o['@@iterator']"))
        assertEquals(true, eval("var o = {}; o[Symbol.iterator] = 1; Object.hasOwn(o, '@@iterator')"))
        assertEquals(3, eval("var it = { [Symbol.iterator]() { var i = 0; return { next() { return { value: i, done: i++ >= 3 } } } } }; var n = 0; for (var x of it) n++; n"))
    }
}
