// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Upstream: karate-js/.../js/Prototype.java (no upstream unit test; behaviors from its docs). */
class PrototypeTest {

    private class Proto(parent: Prototype? = null) : Prototype(parent) {
        init {
            install("method", 2, JsCallable { _, args -> args.size })
            install("name", "proto")
            install("CONST", 1)
            installConstructor("Thing")
            installAccessor("size", JsCallable { ctx, _ -> "size:" + (ctx as CoreContext).thisObject }, null, Attrs.CONFIGURABLE)
        }

        override fun defaultAttrs(name: String): Int =
            if (name == "CONST") 0 else super.defaultAttrs(name)
    }

    @Test
    fun `builtins and identity`() {
        val p = Proto()
        val prev = Engine.enter(Engine())
        try {
            val m = p.getMember("method")
            assertTrue(m is JsBuiltinMethod)
            assertSame(m, p.getMember("method"))
            assertEquals("method", m.name)
            assertEquals(2, m.length)
            assertEquals("proto", p.getMember("name"))
            assertNull(p.getMember("missing"))
            assertTrue(p.isOwnProperty("method"))
            assertEquals(Attrs.WRITABLE or Attrs.CONFIGURABLE, p.getOwnAttrs("method"))
        } finally {
            Engine.exit(prev)
        }
    }

    @Test
    fun `builtin function objects are per engine (Q532)`() {
        val p = Proto()
        val e1 = Engine()
        val e2 = Engine()
        val prev = Engine.enter(e1)
        try {
            val m1 = p.getMember("method")
            val g1 = (p.getOwnSlot("size") as AccessorSlot).getter
            Engine.enter(e2)
            val m2 = p.getMember("method")
            assertTrue(m1 !== m2)
            assertTrue(g1 !== (p.getOwnSlot("size") as AccessorSlot).getter)
            assertSame(m2, p.getMember("method"))
        } finally {
            Engine.exit(prev)
        }
        // outside any engine: fresh objects, writes rejected
        assertTrue(p.getMember("method") !== p.getMember("method"))
        assertFailsWith<IllegalStateException> { p.putMember("x", 1) }
    }

    @Test
    fun `chain falls through to parent`() {
        val parent = Proto()
        val child = object : Prototype(parent) {}
        assertEquals("proto", child.getMember("name"))
        assertSame(parent, child.prototype)
        assertFalse(child.isOwnProperty("name"))
    }

    @Test
    fun `user props win and are per engine`() {
        val p = Proto()
        val e1 = Engine()
        val e2 = Engine()
        val prev = Engine.enter(e1)
        try {
            p.putMember("name", "polyfilled")
            assertEquals("polyfilled", p.getMember("name"))
            Engine.enter(e2)
            assertEquals("proto", p.getMember("name"))
            Engine.enter(e1)
            assertEquals("polyfilled", p.getMember("name"))
            assertEquals(mapOf<String, Any?>("name" to "polyfilled"), p.toMap())
        } finally {
            Engine.exit(prev)
        }
    }

    @Test
    fun `delete tombstones the builtin until reassigned`() {
        val p = Proto()
        val prev = Engine.enter(Engine())
        try {
            p.removeMember("method")
            assertNull(p.getMember("method"))
            assertFalse(p.isOwnProperty("method"))
            p.putMember("method", 1)
            assertEquals(1, p.getMember("method"))
            // write then delete must not resurrect the builtin
            p.removeMember("method")
            assertNull(p.getMember("method"))
        } finally {
            Engine.exit(prev)
        }
    }

    @Test
    fun `non configurable builtin survives delete, non writable ignores writes (Q223)`() {
        val p = Proto()
        val prev = Engine.enter(Engine())
        try {
            p.removeMember("CONST")
            assertEquals(1, p.getMember("CONST"))
            p.putMember("CONST", 2)
            assertEquals(1, p.getMember("CONST"))
            assertFailsWith<JsErrorException> { p.putMember("CONST", 2, null, true) }
        } finally {
            Engine.exit(prev)
        }
    }

    @Test
    fun `defineOwn keeps attrs and accessors run setters`() {
        val p = Proto()
        val prev = Engine.enter(Engine())
        try {
            p.defineOwn("x", 1, Attrs.CONFIGURABLE)
            assertEquals(Attrs.CONFIGURABLE, p.getOwnAttrs("x"))
            p.putMember("x", 2)
            assertEquals(1, p.getMember("x"))
            var set: Any? = null
            p.defineOwnAccessor("acc", null, JsCallable { _, a -> set = a[0]; null }, Attrs.DEFAULT)
            p.putMember("acc", 9, CoreContext(), false)
            assertEquals(9, set)
            assertTrue(p.getOwnSlot("acc") is AccessorSlot)
        } finally {
            Engine.exit(prev)
        }
    }

    @Test
    fun `builtin accessor sees the receiver`() {
        val p = Proto()
        val ctx = CoreContext()
        assertEquals("size:recv", p.getMember("size", "recv", ctx))
        assertTrue(p.getOwnSlot("size") is AccessorSlot)
        assertEquals(Attrs.CONFIGURABLE, p.getOwnAttrs("size"))
    }

    @Test
    fun `constructor reference resolves per engine`() {
        val p = Proto()
        assertNull(p.getMember("constructor"))
        assertTrue(p.isOwnProperty("constructor"))
    }

    @Test
    fun `numeric key pollution is tracked per engine`() {
        val p = Proto()
        val e = Engine()
        val prev = Engine.enter(e)
        try {
            p.putMember("name2", 1)
            assertFalse(e.numericPropPolluted)
            p.putMember("5", 1)
            assertTrue(e.numericPropPolluted)
            assertTrue(Prototype.isNumericPropPolluted())
        } finally {
            Engine.exit(prev)
        }
        assertFalse(Prototype.isNumericPropPolluted())
    }
}
