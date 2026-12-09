// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/**
 * Every engine owns its built-in objects (Q532): mutating prototypes, built-in function objects,
 * accessors, Math / JSON, iterator prototypes in one engine is invisible to another engine and to a
 * later one.
 */
class EngineIsolationTest {

    /** Each pair: a mutating script for engine A, then a probe that must be `true` in any other engine. */
    private val cases: List<Pair<String, String>> = listOf(
        // built-in function objects (own props of methods, accessors, constructors' statics)
        "delete RegExp.prototype.exec.length" to "RegExp.prototype.exec.hasOwnProperty('length') && RegExp.prototype.exec.length === 1",
        "RegExp.prototype.exec.foo = 1" to "RegExp.prototype.exec.foo === undefined",
        "Array.prototype.push.tag = 'x'" to "Array.prototype.push.tag === undefined",
        "delete Array.prototype.values.name" to "Array.prototype.values.name === 'values'",
        "Array.prototype[Symbol.iterator].x = 1" to "[][Symbol.iterator].x === undefined",
        "String.prototype.trimStart.x = 1" to "String.prototype.trimLeft.x === undefined",
        "Object.getOwnPropertyDescriptor(Map.prototype, 'size').get.x = 1" to
            "Object.getOwnPropertyDescriptor(Map.prototype, 'size').get.x === undefined",
        "Object.getOwnPropertyDescriptor(RegExp.prototype, 'flags').get.x = 1" to
            "Object.getOwnPropertyDescriptor(RegExp.prototype, 'flags').get.x === undefined",
        "Array.prototype[Symbol.unscopables].push = true" to "Array.prototype[Symbol.unscopables].push === undefined",
        "Object.keys.x = 1; delete Object.keys.length" to "Object.keys.x === undefined && Object.keys.length === 1",
        "parseInt.x = 1" to "parseInt.x === undefined && Number.parseInt === parseInt",
        // prototypes
        "Array.prototype.foo = 1; delete Array.prototype.map" to "[].foo === undefined && typeof [].map === 'function'",
        "String.prototype.shout = function () { return 1 }; delete String.prototype.trim" to
            "''.shout === undefined && 'a '.trim() === 'a'",
        "Object.prototype.polluted = true" to "({}).polluted === undefined",
        "delete Object.prototype.toString" to "String({}) === '[object Object]'",
        "RegExp.prototype.exec = function () { return null }" to "/a/.test('a')",
        "Date.prototype.getTime = function () { return 0 }" to "new Date(5).getTime() === 5",
        "Map.prototype.get = function () { return 'x' }" to "new Map([[1, 2]]).get(1) === 2",
        "Set.prototype.has = function () { return true }" to "!new Set().has(1)",
        "Function.prototype.call = null" to "typeof Function.prototype.call === 'function'",
        "Error.prototype.name = 'X'; TypeError.prototype.message = 'm'" to
            "new TypeError().name === 'TypeError' && new TypeError().message === ''",
        // iterator prototypes
        "Object.getPrototypeOf(Object.getPrototypeOf(new Map().keys())).x = 1" to
            "Object.getPrototypeOf(Object.getPrototypeOf(new Set().values())).x === undefined",
        "Object.getPrototypeOf(new Map().keys()).next = null" to "new Map([[1, 2]]).keys().next().value === 1",
        // Math / JSON / globals
        "Math.max = null; Math.abs.x = 1; delete Math.PI" to "typeof Math.max === 'function' && Math.abs.x === undefined && Math.PI > 3",
        "JSON.stringify = null; JSON.parse.x = 1" to "JSON.stringify([1]) === '[1]' && JSON.parse.x === undefined",
        "Array.from = null; Array.isArray.x = 1" to "Array.from('ab').length === 2 && Array.isArray.x === undefined",
        "Map.groupBy.x = 1; delete Date.now" to "Map.groupBy.x === undefined && typeof Date.now === 'function'",
    )

    @Test
    fun `mutations stay in their engine`() {
        for ((mutate, probe) in cases) {
            val a = JsEngine()
            val b = JsEngine()
            // touch the built-ins in B first, so a shared lazily created object would already exist
            assertEquals(true, b.eval(probe), "pristine B before: $probe")
            a.eval(mutate)
            assertEquals(true, b.eval(probe), "B after A ran `$mutate`")
            assertEquals(true, JsEngine().eval(probe), "new engine after A ran `$mutate`")
        }
    }

    @Test
    fun `mutations are visible within their engine`() {
        val a = JsEngine()
        a.eval("delete RegExp.prototype.exec.length; Array.prototype.push.tag = 'x'; Math.abs.x = 1")
        assertEquals(false, a.eval("RegExp.prototype.exec.hasOwnProperty('length')"))
        assertEquals("x", a.eval("[].push.tag"))
        assertEquals(1, a.eval("Math.abs.x"))
    }

    @Test
    fun `method identity holds per engine`() {
        val a = JsEngine()
        assertEquals(true, a.eval("[].push === Array.prototype.push && [].values === [][Symbol.iterator]"))
        assertEquals(true, a.eval("''.trimLeft === ''.trimStart && Map.prototype[Symbol.iterator] === Map.prototype.entries"))
        assertEquals(
            true,
            a.eval("var d = Object.getOwnPropertyDescriptor; d(Set.prototype, 'size').get === d(Set.prototype, 'size').get"),
        )
        assertEquals(true, a.eval("Array.prototype[Symbol.unscopables] === Array.prototype[Symbol.unscopables]"))
    }

    @Test
    fun `engine A's function objects are not engine B's`() {
        val a = Engine()
        val b = Engine()
        val fa = a.evalRaw("Array.prototype.push")
        val fb = b.evalRaw("Array.prototype.push")
        assertNotSame(fa, fb)
        assertSame(fa, a.evalRaw("[].push"))
    }
}
