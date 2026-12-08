// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/SimpleObjectTest.java, the host-neutral part
 * (property access, `jsKeys`, `toMap`). Tests that run scripts through `Engine`, convert
 * arguments at the Java boundary (`JavaCallable`, `Date`) or use `DemoSimpleObject` are deferred
 * (J.008 evaluation, J.009 engine, J.017 host bridge).
 */
class SimpleObjectTest {

    @Test
    fun `property access`() {
        val person = SimpleObject { name ->
            when (name) {
                "name" -> "John"
                "age" -> 30
                else -> null
            }
        }
        assertEquals("John", person.getMember("name"))
        assertEquals(30, person.getMember("age"))
        assertNull(person.getMember("other"))
    }

    @Test
    fun `members can be callables`() {
        val utils = SimpleObject { name ->
            when (name) {
                "greet" -> JsCallable { _, args -> "Hello, ${args[0]}" }
                else -> null
            }
        }
        val greet = utils.getMember("greet") as JsCallable
        assertEquals("Hello, World", greet.call(CoreContext(), arrayOf("World")))
    }

    @Test
    fun `jsKeys drive toMap`() {
        val config = object : SimpleObject {
            override fun jsKeys() = listOf("host", "port", "debug")
            override fun jsGet(name: String): Any? = when (name) {
                "host" -> "localhost"
                "port" -> 8080
                "debug" -> true
                else -> null
            }
        }
        assertEquals("localhost", config.getMember("host"))
        assertEquals(8080, config.getMember("port"))
        val map = config.toMap()
        assertEquals(listOf("host", "port", "debug"), map.keys.toList())
        assertEquals("localhost", map["host"])
        assertEquals(8080, map["port"])
        assertEquals(true, map["debug"])
        assertTrue(config.isOwnProperty("port"))
    }

    @Test
    fun `without jsKeys serializes to empty`() {
        val minimal = SimpleObject { name -> if (name == "secret") "value" else null }
        assertEquals("value", minimal.getMember("secret"))
        assertTrue(minimal.toMap().isEmpty())
    }

    @Test
    fun `nested simple object`() {
        val inner = SimpleObject { name -> if (name == "value") 42 else null }
        val outer = SimpleObject { name -> if (name == "inner") inner else null }
        assertSame(inner, outer.getMember("inner"))
        assertEquals(42, (outer.getMember("inner") as ObjectLike).getMember("value"))
    }

    @Test
    fun `property access is inherently lazy`() {
        var counter = 0
        val lazy = SimpleObject { name -> if (name == "count") ++counter else null }
        assertEquals(1, lazy.getMember("count"))
        assertEquals(2, lazy.getMember("count"))
        assertEquals(3, lazy.getMember("count"))
    }

    @Test
    fun `writes are ignored`() {
        val so = SimpleObject { name -> if (name == "a") 1 else null }
        so.putMember("a", 2)
        so.removeMember("a")
        assertEquals(1, so.getMember("a"))
    }

    @Test
    fun `toString member prefers a host callable`() {
        val callable = JsCallable { _, _ -> "custom" }
        val so = SimpleObject { name -> if (name == "toString") callable else null }
        assertSame(callable, so.getMember("toString"))
        assertSame(callable, so.jsToString())
    }
}
