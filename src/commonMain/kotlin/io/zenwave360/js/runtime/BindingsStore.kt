// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * One variable binding cell of a [BindingsStore] (an ES §9.1 environment record entry): the [value]
 * plus lexical metadata: declaration kind ([scope]), TDZ ([initialized]), scope [level] with the
 * shadowed [previous] binding, [evalId] (REPL re-declaration), [hidden] (filtered from host views).
 * Identity semantics: never compared structurally.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/BindingSlot.java.
 */
internal class BindingSlot(
    val name: String,
    var value: Any? = null,
    /** `null` = var (or implicit global); [BindScope.LET] / [BindScope.CONST] otherwise. */
    var scope: BindScope? = null,
    /** False for a let/const from its scope's entry ([LexicalScope]) until its declaration runs. */
    var initialized: Boolean = true,
    /** Scope level where this binding was created (0 = function / global lifetime). */
    var level: Int = 0,
    /** Shadowed binding restored by [BindingsStore.popLevel]. */
    var previous: BindingSlot? = null,
) {
    /** Cross-eval REPL re-declaration tracking (see `CoreContext.declare`). */
    var evalId: Short = 0

    /** Visible to the engine's lookup chain, filtered from host views (lazy built-ins, root bindings). */
    var hidden: Boolean = false

    /** Attributes when surfaced as a `globalThis` property; honored only when [attrsExplicit]. */
    var attrs: Int = Attrs.DEFAULT

    /** [attrs] was set by `Object.defineProperty(globalThis, ...)` rather than left at its default. */
    var attrsExplicit: Boolean = false

    /** `delete globalThis.X` of a binding shadowing a lazy built-in: kept so the built-in does not resurrect. */
    var tombstoned: Boolean = false

    /** Intrusive chain of slots pushed at the same level (owned by [BindingsStore]). */
    internal var nextInLevel: BindingSlot? = null

    /** Restored by a pop of its own level: the next pop of that level defers it once more. */
    internal var deferredPop: Boolean = false

    /** Copy for loop-iteration snapshots. */
    constructor(other: BindingSlot) : this(other.name, other.value, other.scope, other.initialized, other.level, other.previous) {
        evalId = other.evalId
        hidden = other.hidden
        attrs = other.attrs
        attrsExplicit = other.attrsExplicit
        tombstoned = other.tombstoned
    }

    /** No value: it may be a cyclic graph. */
    override fun toString(): String = name + (if (scope != null) " ($scope)" else "") + "@L$level"
}

/**
 * Raw bindings store: the engine-internal name -> [BindingSlot] storage. Identity-preserving, no value
 * conversion (the host view is [Bindings]). Keys are names (strings), values are never hashed.
 * Insertion-ordered so iteration is the same on every platform.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/BindingsStore.java.
 */
internal class BindingsStore private constructor(
    private val map: MutableMap<String, BindingSlot>,
    /** Closure-captured snapshot: structural changes are no-ops, value writes still go through. */
    private val immutable: Boolean,
) {
    /** Head of the per-level intrusive slot chain, indexed by level (level 0 is never popped, never chained). */
    private var levelHeads: Array<BindingSlot?>? = null

    constructor() : this(LinkedHashMap(), false)

    /** Copies the entries of a host-supplied map (evalWith locals). */
    constructor(source: Map<String, Any?>?) : this(LinkedHashMap(), false) {
        source?.forEach { (k, v) -> map[k] = BindingSlot(k, v) }
    }

    /** Deep copy for loop-iteration snapshots: each iteration gets its own let/const cells. */
    constructor(other: BindingsStore) : this(LinkedHashMap(), false) {
        for ((k, slot) in other.map) {
            val copy = BindingSlot(slot)
            map[k] = copy
            // shadowed `previous` slots are shared with the source and stay in ITS level chains
            linkLevel(copy, copy.level)
        }
    }

    //=== raw read =====================================================================================================

    fun getMember(key: String): Any? = map[key]?.value

    fun hasMember(key: String): Boolean = map.containsKey(key)

    fun getSlot(key: String): BindingSlot? = map[key]

    fun isHidden(key: String): Boolean = map[key]?.hidden == true

    /** Snapshot of all entries (visible + hidden), raw values. */
    fun getRawMap(): Map<String, Any?> {
        val result = LinkedHashMap<String, Any?>(map.size)
        for ((k, s) in map) result[k] = s.value
        return result
    }

    /** Snapshot of the entries whose `hidden` flag equals [hidden], raw values. */
    fun getRawMap(hidden: Boolean): Map<String, Any?> {
        val result = LinkedHashMap<String, Any?>()
        for ((k, s) in map) if (s.hidden == hidden) result[k] = s.value
        return result
    }

    //=== raw write ====================================================================================================

    /**
     * Updates an existing entry's value (and [scope] / [initialized] if [scope] is given), or inserts a
     * fresh slot. On a captured store only existing-key value updates go through.
     */
    fun putMember(key: String, value: Any?, scope: BindScope? = null, initialized: Boolean = true) {
        val existing = map[key]
        if (existing != null) {
            existing.value = value
            if (scope != null) {
                existing.scope = scope
                existing.initialized = initialized
            }
        } else if (!immutable) {
            map[key] = if (scope != null) BindingSlot(key, value, scope, initialized) else BindingSlot(key, value)
        }
    }

    /** Hidden entry: resolvable by the engine, filtered from host views. */
    fun putHidden(key: String, value: Any?) {
        if (immutable) return
        val existing = map[key]
        if (existing != null) {
            existing.value = value
            existing.hidden = true
        } else {
            map[key] = BindingSlot(key, value).also { it.hidden = true }
        }
    }

    fun remove(key: String) {
        if (immutable) return
        map.remove(key)
    }

    /** Tombstones [key] (created empty if absent) so a deleted global built-in does not resurrect. */
    fun tombstone(key: String) {
        if (immutable) return
        val s = map.getOrPut(key) { BindingSlot(key) }
        s.value = null
        s.tombstoned = true
    }

    fun isTombstoned(key: String): Boolean = map[key]?.tombstoned == true

    fun clearTombstone(key: String) {
        map[key]?.tombstoned = false
    }

    /** Resets the let/const metadata so a re-declaration in the same loop iteration re-initializes cleanly. */
    fun clearBindingScope(key: String) {
        val s = map[key] ?: return
        s.scope = null
        s.initialized = true
    }

    //=== level-aware ==================================================================================================

    /** Pushes a binding at [level], shadowing (and linking as `previous`) any existing one. No-op when captured. */
    fun pushBinding(key: String, value: Any?, scope: BindScope?, level: Int, initialized: Boolean = true) {
        if (immutable) return
        val newSlot = BindingSlot(key, value, scope, initialized, level, map[key])
        map[key] = newSlot
        linkLevel(newSlot, level)
    }

    private fun linkLevel(s: BindingSlot, level: Int) {
        if (level <= 0) return
        var heads = levelHeads
        if (heads == null) {
            heads = arrayOfNulls(maxOf(8, level + 1))
        } else if (level >= heads.size) {
            heads = heads.copyOf(maxOf(heads.size * 2, level + 1))
        }
        levelHeads = heads
        s.nextInLevel = heads[level]
        heads[level] = s
    }

    /**
     * Drops every binding pushed at [level], restoring shadowed predecessors. Walks only that level's
     * chain. A restored shadow of the same level (loop re-declaration) is deferred to the next pop of
     * that level ([BindingSlot.deferredPop]).
     */
    fun popLevel(level: Int) {
        val heads = levelHeads
        if (immutable || heads == null || level >= heads.size) return
        var s = heads[level]
        heads[level] = null
        while (s != null) {
            val next = s.nextInLevel
            s.nextInLevel = null
            if (s.deferredPop) {
                s.deferredPop = false
                s.nextInLevel = heads[level]
                heads[level] = s
            } else if (map[s.name] === s) {
                val prev = s.previous
                if (prev != null) {
                    map[s.name] = prev
                    if (prev.level == level) prev.deferredPop = true
                } else {
                    map.remove(s.name)
                }
            }
            // else: stale (removed or replaced since the push)
            s = next
        }
    }

    //=== bulk =========================================================================================================

    fun isEmpty(): Boolean = map.isEmpty()

    /** Keys (visible + hidden). */
    fun keys(): Iterable<String> = map.keys

    fun clear() {
        if (immutable) return
        map.clear()
        levelHeads = null
    }

    companion object {
        /**
         * Closure-capture snapshot over a prebuilt name -> slot map: structural mutation is a no-op,
         * value writes reach the shared slots (sibling closures observe them).
         */
        fun captured(snapshot: MutableMap<String, BindingSlot>): BindingsStore = BindingsStore(snapshot, true)
    }
}

/**
 * Host-facing [MutableMap] view over a [BindingsStore]: hidden entries are filtered out and values
 * are converted on read ([Engine.toJava]). Engine internals use the store directly. Identity
 * `equals`/`hashCode` (the values form JS graphs); `entries`/`keys`/`values` are snapshots, entry
 * `setValue` writes through.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/Bindings.java (public there; J.017 decides
 * whether hosts get it).
 */
internal class Bindings(val store: BindingsStore) : MutableMap<String, Any?> {

    override val size: Int get() = store.getRawMap(false).size

    override fun isEmpty(): Boolean = size == 0

    override fun containsKey(key: String): Boolean = store.hasMember(key) && !store.isHidden(key)

    override fun containsValue(value: Any?): Boolean =
        store.getRawMap(false).values.any { sameValue(Engine.toJava(it), value) }

    /** Primitives by value, everything else by identity (no structural `equals` on graphs). */
    private fun sameValue(a: Any?, b: Any?): Boolean =
        a === b || ((a is String || a is Number || a is Boolean) && a == b)

    override fun get(key: String): Any? =
        if (!containsKey(key)) null else Engine.toJava(store.getMember(key))

    override fun put(key: String, value: Any?): Any? {
        val previous = get(key)
        store.putMember(key, value)
        return previous
    }

    override fun remove(key: String): Any? {
        if (!containsKey(key)) return null
        val previous = Engine.toJava(store.getMember(key))
        store.remove(key)
        return previous
    }

    override fun putAll(from: Map<out String, Any?>) {
        for ((k, v) in from) store.putMember(k, v)
    }

    override fun clear() = store.clear()

    override val keys: MutableSet<String> get() = LinkedHashSet(store.getRawMap(false).keys)

    override val values: MutableCollection<Any?> get() = store.getRawMap(false).values.mapTo(ArrayList()) { Engine.toJava(it) }

    override val entries: MutableSet<MutableMap.MutableEntry<String, Any?>>
        get() {
            val list = ArrayList<MutableMap.MutableEntry<String, Any?>>()
            for ((k, v) in store.getRawMap(false)) list.add(Entry(k, Engine.toJava(v)))
            // list-backed: a hash set would hash the (JS) values
            return object : AbstractMutableSet<MutableMap.MutableEntry<String, Any?>>() {
                override val size: Int get() = list.size
                override fun add(element: MutableMap.MutableEntry<String, Any?>): Boolean = throw UnsupportedOperationException()
                override fun iterator(): MutableIterator<MutableMap.MutableEntry<String, Any?>> = list.iterator()
            }
        }

    private inner class Entry(override val key: String, private var current: Any?) : MutableMap.MutableEntry<String, Any?> {
        override val value: Any? get() = current

        override fun setValue(newValue: Any?): Any? {
            val old = current
            store.putMember(key, newValue)
            current = Engine.toJava(newValue)
            return old
        }

        override fun toString(): String = "$key=$current"
    }

    override fun equals(other: Any?): Boolean = this === other

    override fun hashCode(): Int = super.hashCode()

    /** Names only: values may be cyclic graphs. */
    override fun toString(): String = "Bindings" + store.getRawMap(false).keys
}
