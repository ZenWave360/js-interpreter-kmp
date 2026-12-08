// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Insertion-ordered SameValueZero table behind `Map` and `Set` (§24.1.1 / §24.2.1 `[[MapData]]` / `[[SetData]]`).
 *
 * Keys are JS values that may be cyclic graphs, so no structural hashing ever touches them (rule 7):
 *  - primitives (string, boolean, `null`, `undefined`, numbers with `-0` -> `+0`, every NaN one key, all numeric
 *    types one number) live in a hash map keyed by a normalized primitive ([primKey]);
 *  - everything else (objects, functions, symbols, host values, boxed primitives) is keyed by identity
 *    ([IdentityMap]).
 * Entries form a doubly linked list in insertion order. A removed entry keeps its `prev` link, so a live iterator
 * resting on it walks back to the nearest live predecessor and continues with that entry's `next`: entries added
 * during iteration are visited, removed ones skipped, and `clear` + re-add continues (§24.1.5.1 `%MapIteratorPrototype%.next`).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/{JsMap,JsSet}.java (`LinkedHashMap` keyed by the host value with
 * a linear scan for cross-type numbers, and an O(n) cursor per step).
 * QUIRK Q529 (fixed): upstream unwrapped boxed primitives as keys (`new Number(1)` collided with `1`) and relied on
 * host `equals` / `hashCode` of the key; here wrappers are objects (identity) and no structural hashing occurs.
 */
internal class OrderedTable {

    /** One key / value pair; [removed] entries are unlinked but keep [prev] for resting iterators. */
    class Entry(val key: Any?, var value: Any?) {
        var next: Entry? = null
        var prev: Entry? = null
        var removed = false
    }

    /** Sentinel before the first entry; never removed. An iterator starts here. */
    val start = Entry(null, null)

    private var tail: Entry = start
    private val prims = HashMap<Any, Entry>()
    private val objects = IdentityMap<Entry>()

    var size = 0
        private set

    fun find(key: Any?): Entry? {
        val p = primKey(key)
        return if (p != null) prims[p] else objects.get(key!!)
    }

    fun has(key: Any?): Boolean = find(key) != null

    /** Adds [key] or replaces the value of the existing entry (its position is kept). Returns the entry. */
    fun put(key: Any?, value: Any?): Entry {
        val canonical = canonical(key)
        find(canonical)?.let {
            it.value = value
            return it
        }
        val e = Entry(canonical, value)
        e.prev = tail
        tail.next = e
        tail = e
        val p = primKey(canonical)
        if (p != null) prims[p] = e else objects.put(canonical!!, e)
        size++
        return e
    }

    fun remove(key: Any?): Boolean {
        val e = find(key) ?: return false
        val p = primKey(key)
        if (p != null) prims.remove(p) else objects.remove(key!!)
        unlink(e)
        return true
    }

    fun clear() {
        var e = start.next
        while (e != null) {
            e.removed = true
            e = e.next
        }
        start.next = null
        tail = start
        prims.clear()
        objects.clear()
        size = 0
    }

    /** The live entry after [cursor] (an entry or [start], possibly removed meanwhile), `null` at the end. */
    fun nextAfter(cursor: Entry): Entry? {
        var e = cursor
        while (e.removed) e = e.prev!!
        return e.next
    }

    /** Live entries now, in order (a snapshot). */
    fun snapshot(): List<Entry> {
        val out = ArrayList<Entry>(size)
        var e = start.next
        while (e != null) {
            out.add(e)
            e = e.next
        }
        return out
    }

    private fun unlink(e: Entry) {
        val prev = e.prev!!
        val next = e.next
        prev.next = next
        if (next != null) next.prev = prev else tail = prev
        e.removed = true
        size--
    }

    companion object {
        private object NullKey

        private object NaNKey

        /** The hash key of a primitive JS value, `null` for a value compared by identity. */
        fun primKey(key: Any?): Any? = when (key) {
            null -> NullKey
            is String, is Boolean, JsUndefined -> key
            is Number -> {
                val d = key.toDouble()
                if (d.isNaN()) NaNKey else if (d == 0.0) 0.0 else d
            }
            else -> null
        }

        /** CanonicalizeKeyedCollectionKey (§24.5.1): `-0` becomes `+0`. */
        fun canonical(key: Any?): Any? = if (key is Number && key.toDouble() == 0.0) 0 else key
    }
}

/** `%IteratorPrototype%` (§27.1.2): `@@iterator` returns the receiver. Parent of the Map / Set iterator prototypes. */
internal object JsIteratorPrototype : Prototype(JsObjectPrototype) {

    init {
        install("@@iterator", "[Symbol.iterator]", 0, JsCallable { c, _ -> c.thisObject })
    }

    override fun toString(): String = "Iterator.prototype"
}

/**
 * A `Map` / `Set` iterator (§24.1.5 / §24.2.5): walks a live [OrderedTable] from a cursor; once exhausted it stays
 * exhausted. [kind] is [KEYS], [VALUES] or [ENTRIES].
 */
internal abstract class JsTableIterator(
    private var table: OrderedTable?,
    private val kind: Int,
    proto: ObjectLike,
) : JsObject(null, proto) {

    private var cursor: OrderedTable.Entry = table!!.start

    /** The `{value, done}` result of one `next()` step. */
    fun step(): JsObject {
        val t = table
        val e = if (t == null) null else t.nextAfter(cursor)
        val result = JsObject()
        if (e == null) {
            table = null
            result.putMember("value", JsUndefined)
            result.putMember("done", true)
            return result
        }
        cursor = e
        result.putMember(
            "value",
            when (kind) {
                KEYS -> e.key
                VALUES -> e.value
                else -> JsArray(arrayListOf(e.key, e.value))
            },
        )
        result.putMember("done", false)
        return result
    }

    companion object {
        const val KEYS = 0
        const val VALUES = 1
        const val ENTRIES = 2
    }
}
