// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/BindingsTest.java (raw store tests). Engine-driven
 * ones (auto-unwrap of Date / boxed primitives / undefined via `Engine.get`/`getBindings`, `evalWith`,
 * `JsFunctionWrapper`, function round trip) are in `io.zenwave360.js.HostBridgeTest` (J.017, public API). Level push/pop, captured
 * stores and the [Bindings] view are tested beyond upstream.
 */
class BindingsTest {

    @Test
    fun storeBasicOperations() {
        val store = BindingsStore()
        store.putMember("x", 1)
        store.putMember("y", 2)
        store.putMember("z", 3)
        assertEquals(1, store.getMember("x"))
        assertEquals(2, store.getMember("y"))
        assertEquals(3, store.getMember("z"))
        assertTrue(store.hasMember("x"))
        assertFalse(store.hasMember("w"))
        assertEquals(3, store.getRawMap().size)
    }

    @Test
    fun storeNullValues() {
        val store = BindingsStore()
        store.putMember("x", null)
        assertTrue(store.hasMember("x"))
        assertNull(store.getMember("x"))
        assertFalse(store.hasMember("y"))
    }

    @Test
    fun storeManyBindings() {
        for (n in listOf(6, 20)) {
            val store = BindingsStore()
            for (i in 0 until n) store.putMember("key$i", i)
            assertEquals(n, store.getRawMap().size)
            for (i in 0 until n) assertEquals(i, store.getMember("key$i"))
            assertEquals((0 until n).map { "key$it" }, store.keys().toList(), "insertion order")
        }
    }

    @Test
    fun storeSlotScope() {
        val store = BindingsStore()
        store.putMember("x", 42, BindScope.CONST, true)
        store.putMember("y", "hello", BindScope.LET, true)
        store.putMember("z", 100)
        assertEquals(BindScope.CONST, store.getSlot("x")!!.scope)
        assertEquals(BindScope.LET, store.getSlot("y")!!.scope)
        assertNull(store.getSlot("z")!!.scope)
    }

    @Test
    fun storeClearBindingScope() {
        val store = BindingsStore()
        store.putMember("x", 1, BindScope.LET, false)
        assertNotNull(store.getSlot("x")!!.scope)
        store.clearBindingScope("x")
        assertNull(store.getSlot("x")!!.scope)
        assertTrue(store.getSlot("x")!!.initialized)
        assertEquals(1, store.getMember("x"))
    }

    @Test
    fun storeCopyConstructor() {
        val original = BindingsStore()
        original.putMember("x", 1, BindScope.LET, true)
        original.putMember("y", 2)
        val copy = BindingsStore(original)
        assertEquals(1, copy.getMember("x"))
        assertEquals(2, copy.getMember("y"))
        assertEquals(BindScope.LET, copy.getSlot("x")!!.scope)
        copy.putMember("x", 100)
        assertEquals(1, original.getMember("x"))
    }

    @Test
    fun storeFromHostMap() {
        val store = BindingsStore(mapOf("a" to 1, "b" to null))
        assertEquals(1, store.getMember("a"))
        assertTrue(store.hasMember("b"))
        assertTrue(BindingsStore(null as Map<String, Any?>?).isEmpty())
    }

    @Test
    fun storeRemoveClearUpdate() {
        val store = BindingsStore()
        store.putMember("x", 1)
        store.putMember("y", 2)
        store.putMember("z", 3)
        store.remove("y")
        assertEquals(2, store.getRawMap().size)
        assertFalse(store.hasMember("y"))
        store.putMember("x", 2)
        assertEquals(2, store.getMember("x"))
        assertEquals(2, store.getRawMap().size)
        store.clear()
        assertTrue(store.isEmpty())
    }

    @Test
    fun storeUpdateAddsBindingScope() {
        val store = BindingsStore()
        store.putMember("x", 1)
        store.putMember("x", 2, BindScope.CONST, true)
        assertEquals(2, store.getMember("x"))
        assertEquals(BindScope.CONST, store.getSlot("x")!!.scope)
    }

    @Test
    fun storeHiddenFiltersOutOfRawMap() {
        val store = BindingsStore()
        store.putMember("user", 1)
        store.putHidden("internal", 2)
        assertEquals(2, store.getRawMap().size)
        assertEquals(setOf("user"), store.getRawMap(false).keys)
        assertEquals(setOf("internal"), store.getRawMap(true).keys)
        assertTrue(store.isHidden("internal"))
        assertFalse(store.isHidden("user"))
    }

    @Test
    fun storeTombstone() {
        val store = BindingsStore()
        store.tombstone("Math")
        assertTrue(store.isTombstoned("Math"))
        assertNull(store.getMember("Math"))
        store.clearTombstone("Math")
        assertFalse(store.isTombstoned("Math"))
    }

    @Test
    fun pushAndPopLevelRestoresShadowed() {
        val store = BindingsStore()
        store.putMember("x", "outer")
        store.pushBinding("x", "inner", BindScope.LET, 1)
        store.pushBinding("y", "only-inner", BindScope.LET, 1)
        store.pushBinding("x", "deeper", BindScope.CONST, 2)
        assertEquals("deeper", store.getMember("x"))
        store.popLevel(2)
        assertEquals("inner", store.getMember("x"))
        store.popLevel(1)
        assertEquals("outer", store.getMember("x"))
        assertFalse(store.hasMember("y"))
        store.popLevel(0) // level 0 is never popped
        assertEquals("outer", store.getMember("x"))
        store.popLevel(99) // beyond any pushed level: no-op
    }

    @Test
    fun sameLevelReDeclarationIsDeferredOnePop() {
        // the loop-iteration path: a let re-pushed at its own level shadows the previous iteration's cell
        val store = BindingsStore()
        store.pushBinding("i", 0, BindScope.LET, 1)
        store.pushBinding("i", 1, BindScope.LET, 1)
        store.popLevel(1)
        assertEquals(0, store.getMember("i"), "first pop restores the previous iteration's cell")
        store.popLevel(1)
        assertFalse(store.hasMember("i"), "the deferred cell goes with the next pop")
    }

    @Test
    fun capturedStoreSharesCellsButFreezesShape() {
        val source = BindingsStore()
        source.putMember("a", 1)
        val slot = source.getSlot("a")!!
        val captured = BindingsStore.captured(linkedMapOf("a" to slot))
        captured.putMember("a", 2)
        assertEquals(2, source.getMember("a"), "value writes reach the shared cell")
        captured.putMember("b", 3)
        captured.pushBinding("a", 9, BindScope.LET, 1)
        captured.putHidden("c", 1)
        captured.remove("a")
        captured.tombstone("a")
        captured.clear()
        assertFalse(captured.hasMember("b"))
        assertSame(slot, captured.getSlot("a"))
        assertEquals(2, captured.getMember("a"))
    }

    @Test
    fun bindingsViewFiltersHiddenAndConverts() {
        val store = BindingsStore()
        store.putMember("u", JsUndefined)
        store.putMember("n", 1)
        store.putHidden("Math", "builtin")
        val view = Bindings(store)
        assertEquals(2, view.size)
        assertTrue(view.containsKey("n"))
        assertFalse(view.containsKey("Math"))
        assertNull(view["Math"])
        assertNull(view["u"], "undefined becomes null")
        assertTrue(view.containsKey("u"))
        assertTrue(view.containsValue(1))
        assertEquals(1, view.put("n", 2))
        assertEquals(2, store.getMember("n"))
        assertEquals(listOf("u", "n"), view.keys.toList())
        assertEquals(listOf(null, 2), view.values.toList())
        val entry = view.entries.first { it.key == "n" }
        assertEquals(2, entry.setValue(5))
        assertEquals(5, store.getMember("n"))
        assertEquals(5, view.remove("n"))
        assertNull(view.remove("Math"), "hidden entries cannot be removed through the view")
        assertTrue(store.hasMember("Math"))
        view.putAll(mapOf("k" to "v"))
        assertEquals("v", store.getMember("k"))
    }

    @Test
    fun bindingsViewHasIdentityEquality() {
        val a = Bindings(BindingsStore())
        val b = Bindings(BindingsStore())
        assertNotEquals<Any>(a, b)
        assertEquals<Any>(a, a)
        assertEquals("Bindings[]", a.toString())
    }
}
