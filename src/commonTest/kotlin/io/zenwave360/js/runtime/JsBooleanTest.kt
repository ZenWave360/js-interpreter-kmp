// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsBooleanTest.java, plus rows for the boxed
 * object and the spec receiver checks (Q515).
 */
internal class JsBooleanTest : EvalSupport() {

    @Test
    fun constructor() {
        assertEquals(false, eval("Boolean()"))
        assertEquals(true, eval("Boolean(true)"))
        assertEquals(false, eval("Boolean('')"))
        assertEquals(true, eval("Boolean([])"))
        assertEquals(false, eval("Boolean(0) || Boolean(NaN) || Boolean(null) || Boolean(undefined)"))
    }

    @Test
    fun prototype() {
        assertEquals(1, eval("[ true, false, undefined ].filter(Boolean).length"))
    }

    @Test
    fun boxedObject() {
        assertEquals("object", eval("typeof new Boolean(false)"))
        assertEquals(true, eval("new Boolean(false) ? true : false"))
        assertEquals(false, eval("new Boolean(false).valueOf()"))
        assertEquals("true", eval("new Boolean(1).toString()"))
        assertEquals(true, eval("new Boolean(false) instanceof Boolean"))
        assertEquals("[object Boolean]", eval("Object.prototype.toString.call(true)"))
        assertEquals("true", eval("true.toString()"))
    }

    @Test
    fun receiverCheck() {
        assertEquals("TypeError", eval("try { Boolean.prototype.valueOf.call(1) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { Boolean.prototype.toString.call({}) } catch (e) { e.name }"))
        assertEquals("false", eval("Boolean.prototype.toString()"))
    }

    @Test
    fun constructorLink() {
        assertEquals(true, eval("Boolean.prototype.constructor === Boolean"))
        assertEquals(1, eval("Boolean.length"))
        assertEquals("Boolean", eval("Boolean.name"))
    }
}
