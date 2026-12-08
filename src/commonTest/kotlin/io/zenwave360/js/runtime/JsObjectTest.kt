// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsObjectTest.java. Every upstream test there
 * evaluates a script, so the object-model behaviors are ported as direct API tests: extensibility /
 * freeze / seal, attribute readback and enforcement, enumerable filtering, prototype chain,
 * `hasOwn`. Deferred (need the interpreter or builtins): constructor tests (`new Date/Array/String/
 * Number/Boolean/RegExp/Error`, J.010-J.016), `typeof`, bracket access, spread, `Object.*` API,
 * `getOwnPropertyDescriptor(s)`, `defineProperty/ies`, `fromEntries`, symbol-key tests (J.010).
 */
class JsObjectTest {

    private fun obj(vararg entries: Pair<String, Any?>) = JsObject(linkedMapOf(*entries))

    private fun strict(block: () -> Unit): JsErrorException = assertFailsWith<JsErrorException>(block = block)

    @Test
    fun `extensibility predicates`() {
        val o = JsObject()
        assertTrue(o.isExtensible)
        assertFalse(o.isSealed)
        assertFalse(o.isFrozen)
    }

    @Test
    fun `preventExtensions keeps updates, blocks new keys`() {
        val o = obj("a" to 1)
        o.setExtensible(false)
        assertFalse(o.isExtensible)
        o.putMember("a", 2)
        assertEquals(2, o.getMember("a"))
        o.putMember("x", 1)
        assertNull(o.getMember("x"))
        assertFalse(o.isOwnProperty("x"))
        assertEquals("TypeError", strict { o.putMember("x", 1, null, true) }.errorName)
        o.setExtensible(true) // monotonic
        assertFalse(o.isExtensible)
    }

    @Test
    fun `freeze`() {
        val o = obj("a" to 1)
        o.setFrozen(true)
        assertTrue(o.isFrozen)
        assertTrue(o.isSealed)
        assertFalse(o.isExtensible)
        o.putMember("a", 99)
        assertEquals(1, o.getMember("a"))
        strict { o.putMember("a", 99, null, true) }
        o.removeMember("a")
        assertTrue(o.isOwnProperty("a"))
        strict { o.removeMember("a", null, true) }
        o.setFrozen(false)
        assertTrue(o.isFrozen)
    }

    @Test
    fun `seal`() {
        val o = obj("a" to 1)
        o.setSealed(true)
        assertTrue(o.isSealed)
        assertFalse(o.isFrozen)
        o.putMember("a", 99)
        assertEquals(99, o.getMember("a"))
        o.putMember("x", 1)
        assertNull(o.getMember("x"))
        o.removeMember("a")
        assertTrue(o.isOwnProperty("a"))
    }

    @Test
    fun `attribute readback`() {
        val o = obj("a" to 1)
        assertEquals(Attrs.DEFAULT, o.getOwnAttrs("a"))
        o.defineOwn("x", 1, 0)
        assertEquals(0, o.getOwnAttrs("x"))
        assertTrue(o.hasExplicitAttrs("x"))
        assertFalse(o.isWritable("x"))
        assertFalse(o.isEnumerable("x"))
        assertFalse(o.isConfigurable("x"))
    }

    @Test
    fun `writable enforcement`() {
        val o = JsObject()
        o.defineOwn("x", 1, Attrs.CONFIGURABLE)
        o.putMember("x", 99)
        assertEquals(1, o.getMember("x"))
        strict { o.putMember("x", 99, null, true) }
    }

    @Test
    fun `configurable enforcement`() {
        val o = JsObject()
        o.defineOwn("x", 1, 0)
        o.removeMember("x")
        assertEquals(1, o.getMember("x"))
        strict { o.removeMember("x", null, true) }
        o.defineOwn("y", 2, Attrs.CONFIGURABLE)
        o.removeMember("y")
        assertFalse(o.isOwnProperty("y"))
    }

    @Test
    fun `enumerable filters iteration`() {
        val o = obj("a" to 1)
        o.defineOwn("b", 2, 0)
        assertEquals(listOf("a"), o.jsEntries().map { it.key })
        assertEquals(listOf("a", "b"), o.ownKeys())
        assertEquals(mapOf("a" to 1, "b" to 2), o.toMap())
    }

    @Test
    fun `seal and freeze report attrs`() {
        val sealed = obj("a" to 1)
        sealed.setSealed(true)
        assertEquals(0, sealed.getOwnAttrs("a") and Attrs.CONFIGURABLE)
        assertEquals(Attrs.WRITABLE, sealed.getOwnAttrs("a") and Attrs.WRITABLE)
        val frozen = obj("a" to 1)
        frozen.setFrozen(true)
        assertEquals(0, frozen.getOwnAttrs("a") and Attrs.WRITABLE)
    }

    @Test
    fun `prototype chain basic and shadowing`() {
        val parent = obj("x" to 1, "y" to 2)
        val child = JsObject(null, parent)
        assertEquals(1, child.getMember("x"))
        assertFalse(child.isOwnProperty("x"))
        child.putMember("x", 10)
        assertEquals(10, child.getMember("x"))
        assertEquals(1, parent.getMember("x"))
        assertEquals(2, child.getMember("y"))
        assertSame(parent, child.getMember("__proto__"))
        assertSame(parent, child.prototype)
    }

    @Test
    fun `prototype chain multi level`() {
        val a = obj("a" to 1)
        val b = JsObject(mapOf("b" to 2), a)
        val c = JsObject(mapOf("c" to 3), b)
        assertEquals(1, c.getMember("a"))
        assertEquals(2, c.getMember("b"))
        assertEquals(3, c.getMember("c"))
        assertNull(c.getMember("d"))
    }

    @Test
    fun `null prototype stops the chain`() {
        val o = JsObject(mapOf("a" to 1), null)
        assertNull(o.prototype)
        assertNull(o.getMember("toString"))
        o.putMember("__proto__", null)
        assertNull(o.prototype)
    }

    @Test
    fun `hasOwn`() {
        val o = obj("a" to 1)
        assertTrue(o.isOwnProperty("a"))
        assertFalse(o.isOwnProperty("b"))
        assertFalse(JsObject(null, o).isOwnProperty("a"))
    }

    @Test
    fun `delete then reassign`() {
        val o = obj("a" to 1)
        o.removeMember("a")
        assertFalse(o.isOwnProperty("a"))
        o.putMember("a", 2)
        assertEquals(2, o.getMember("a"))
    }

    // ---- object-model specifics (no direct upstream test)

    @Test
    fun `own keys follow OrdinaryOwnPropertyKeys`() {
        val o = JsObject()
        val sym = JsSymbol("s")
        o.putMember("b", 1)
        o.defineOwnSymbol(sym, 0, Attrs.DEFAULT)
        o.putMember("10", 1)
        o.putMember("a", 1)
        o.putMember("2", 1)
        o.putMember("01", 1)
        o.putMember("4294967294", 1)
        o.putMember("2147483648", 1) // above Int.MAX_VALUE (Q219)
        o.putMember("4294967295", 1) // not an array index: a string
        assertEquals(
            listOf("2", "10", "2147483648", "4294967294", "b", "a", "01", "4294967295"),
            o.ownKeys(),
        )
        assertEquals(o.ownKeys() + sym, o.ownPropertyKeys())
        assertEquals(o.ownKeys(), o.toMap().keys.toList())
        assertEquals(listOf("2", "10", "2147483648", "4294967294", "b", "a", "01", "4294967295"), o.jsEntries().map { it.key })
    }

    @Test
    fun `symbol keys stay out of string keys`() {
        val o = obj("@@type" to "user")
        val sym = JsSymbol("t")
        o.setSymbol(sym, 1, null, false)
        assertEquals(listOf("@@type"), o.ownKeys())
        assertEquals(listOf(sym), o.ownSymbols())
        assertEquals(1, o.getSymbol(sym, null))
        assertSame(JsUndefined, o.getSymbol(JsSymbol("other"), null))
        assertTrue(o.removeSymbol(sym, false))
        assertFalse(o.hasSymbol(sym))
    }

    @Test
    fun `symbol lookup walks the prototype chain and frozen blocks adds`() {
        val sym = JsSymbol("t")
        val parent = JsObject()
        parent.defineOwnSymbol(sym, "p", Attrs.DEFAULT)
        val child = JsObject(null, parent)
        assertEquals("p", child.getSymbolMember(sym, child, null))
        child.setFrozen(true)
        child.setSymbol(sym, 1, null, false)
        assertFalse(child.hasSymbol(sym))
        strict { child.setSymbol(sym, 1, null, true) }
    }

    @Test
    fun `intrinsics, tombstones`() {
        class WithIntrinsic : JsObject() {
            override fun resolveOwnIntrinsic(name: String): Any? = if (name == "length") 3 else null
            override fun getOwnAttrs(name: String): Int =
                if (name == "length") Attrs.CONFIGURABLE else super.getOwnAttrs(name)
        }
        val o = WithIntrinsic()
        assertEquals(3, o.getMember("length"))
        assertTrue(o.isOwnProperty("length"))
        o.putMember("length", 9) // non-writable intrinsic
        assertEquals(3, o.getMember("length"))
        o.removeMember("length")
        assertNull(o.getMember("length"))
        assertFalse(o.isOwnProperty("length"))
        assertTrue(o.isTombstoned("length"))
        assertEquals(0, o.size)
        o.putMember("length", 5)
        assertEquals(5, o.getMember("length"))
        assertTrue(o.isOwnProperty("length"))
    }

    @Test
    fun `accessors run with receiver and context`() {
        val parent = JsObject()
        var stored: Any? = null
        parent.defineOwnAccessor(
            "v",
            JsCallable { ctx, _ -> "got:" + (ctx as CoreContext).thisObject.let { if (it is JsObject) "obj" else "?" } },
            JsCallable { _, args -> stored = args[0]; null },
            Attrs.DEFAULT,
        )
        val child = JsObject(null, parent)
        val ctx = CoreContext()
        val outerThis = ctx.thisObject
        assertEquals("got:obj", child.getMember("v", child, ctx))
        assertSame(JsUndefined, child.getMember("v", child, null)) // no context: undefined
        assertNull(child.getMember("v")) // raw read: accessors have no value
        parent.putMember("v", 7, ctx, false)
        assertEquals(7, stored)
        assertSame(outerThis, ctx.thisObject) // restored
    }

    @Test
    fun `get-only accessor rejects writes when strict`() {
        val o = JsObject()
        o.defineOwnAccessor("v", JsCallable { _, _ -> 1 }, null, Attrs.DEFAULT)
        o.putMember("v", 2)
        strict { o.putMember("v", 2, CoreContext(), true) }
    }

    @Test
    fun `frozen object still runs accessor setters (Q222)`() {
        val o = JsObject()
        var stored: Any? = null
        o.defineOwnAccessor("v", null, JsCallable { _, args -> stored = args[0]; null }, Attrs.DEFAULT)
        o.setFrozen(true)
        o.putMember("v", 5, CoreContext(), true)
        assertEquals(5, stored)
    }

    @Test
    fun `__proto__ assignment rejects cycles and non-extensible targets (Q221)`() {
        val a = JsObject()
        val b = JsObject(null, a)
        strict { a.putMember("__proto__", b) }
        strict { a.putMember("__proto__", a) }
        assertSame(JsObjectPrototype, a.prototype)
        a.putMember("__proto__", 5) // non-object: ignored
        assertSame(JsObjectPrototype, a.prototype)
        a.setExtensible(false)
        strict { a.putMember("__proto__", JsObject()) }
        a.putMember("__proto__", JsObjectPrototype) // unchanged: allowed
    }

    @Test
    fun `cyclic objects are safe`() {
        val a = JsObject()
        val b = JsObject()
        a.putMember("b", b)
        b.putMember("a", a)
        assertSame(b, a.getMember("b"))
        assertEquals(1, a.toMap().size)
        assertTrue(a == a)
        assertFalse(a == b)
        a.hashCode()
    }

    @Test
    fun `jsEntries sees mutations during iteration`() {
        val o = obj("a" to 1, "b" to 2, "c" to 3)
        val seen = ArrayList<String>()
        for (kv in o.jsEntries()) {
            seen.add("${kv.key}=${kv.value}")
            if (kv.key == "a") {
                o.putMember("b", 20)
                o.removeMember("c")
            }
        }
        assertEquals(listOf("a=1", "b=20"), seen)
    }

    @Test
    fun `jsEntries with context runs getters`() {
        val o = obj("a" to 1)
        o.defineOwnAccessor("g", JsCallable { _, _ -> "G" }, null, Attrs.DEFAULT)
        assertEquals(listOf<Any?>(1, "G"), o.jsEntries(CoreContext()).map { it.value })
        assertEquals(listOf<Any?>(1, null), o.jsEntries().map { it.value })
    }

    @Test
    fun `seed map is copied`() {
        val seed = linkedMapOf<String, Any?>("a" to 1)
        val o = JsObject(seed)
        seed["b"] = 2
        assertFalse(o.isOwnProperty("b"))
    }

    @Test
    fun `undefined is a singleton wrapper`() {
        assertEquals("undefined", JsUndefined.toString())
        assertSame(JsUndefined, JsUndefined.jsValue)
        val v: JsValue = JsUndefined
        assertTrue(v is JsUndefined)
    }

    @Test
    fun `array index parsing`() {
        assertEquals(0, parseArrayIndex("0"))
        assertEquals(4294967294L, parseArrayIndex("4294967294"))
        for (s in listOf("", "01", "+1", "-1", "1.0", "4294967295", "12345678901", "a")) {
            assertEquals(-1, parseArrayIndex(s), s)
        }
    }
}
