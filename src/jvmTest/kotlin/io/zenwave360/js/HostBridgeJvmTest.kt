// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/** Host bridge with `java.util` collections and JVM number types (J.017). */
class HostBridgeJvmTest {

    @Test
    fun javaCollectionsAreLiveReadOnlyViews() {
        val e = JsEngine()
        val root = java.util.HashMap<String, Any?>()
        val items = java.util.ArrayList<Any?>()
        items.add(java.util.LinkedHashMap(mapOf("name" to "a", "price" to BigDecimal("1.50"))))
        items.add(java.util.LinkedHashMap(mapOf("name" to "b", "price" to BigInteger.TEN)))
        root["items"] = items
        root["self"] = root
        e.put("root", root)
        assertEquals("a:1.5,b:10", e.eval("root.items.map(i => i.name + ':' + i.price).join()"))
        assertEquals(11.5, e.eval("root.items.reduce((s, i) => s + i.price, 0)"))
        assertEquals(true, e.eval("root.self.self === root"))
        assertEquals("TypeError", assertFailsWith<JsException> { e.eval("root.items.push(1)") }.jsErrorName)
        items.add(java.util.HashMap(mapOf("name" to "c")))
        assertEquals(3, e.eval("root.items.length"))
        assertSame(items, e.eval("root.items"))
    }

    @Test
    fun resultsAreJavaCollections() {
        val e = JsEngine()
        val r = e.eval("({ list: [1, 2], nested: { x: 'y' } })") as Map<*, *>
        assertEquals<Any?>(java.util.HashMap(mapOf("list" to listOf(1, 2), "nested" to mapOf("x" to "y"))), r)
        assertEquals<Any?>(java.util.ArrayList(listOf(1, 2)), r["list"])
    }

    @Test
    fun checkedExceptionFromHostFunctionIsAJsError() {
        val e = JsEngine()
        e.put("io", JsHostFunction { throw java.io.IOException("disk") })
        assertEquals("disk", e.eval("try { io() } catch (err) { err.message }"))
    }

    @Test
    fun separateEnginesRunInParallel() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..8).map { n ->
                Callable {
                    val e = JsEngine()
                    e.put("ctx", mapOf("n" to n))
                    e.eval("function f(x) { var s = 0; for (var i = 0; i < 1000; i++) s += x; return s }")
                    e.call("f", e.get("ctx").let { (it as Map<*, *>)["n"] })
                }
            }
            assertEquals((1..8).map { it * 1000 }, pool.invokeAll(tasks).map { it.get() })
        } finally {
            pool.shutdown()
        }
    }
}
