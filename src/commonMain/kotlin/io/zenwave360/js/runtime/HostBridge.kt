// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsException
import io.zenwave360.js.JsFunctionHandle
import io.zenwave360.js.JsHostFunction

/**
 * Host <-> JS value conversion of one [Engine] (`docs/host-contract.md`). Sandboxed: no reflection, no
 * host class access (D38); only `Map`, `List`, [JsHostFunction] and primitives cross, everything else is
 * an opaque value JS can hold and hand back.
 *
 * Host -> JS ([toJs]): `null`, `String`, `Boolean` as is; `Char` -> string; numbers -> JS numbers (Int as
 * is, any other `Number`, e.g. `Long`, `Double`, JVM `BigDecimal`, via `toDouble()`); `Map` -> a live
 * read-only object view ([HostMapView], `String` keys only); `List` -> a live read-only array view
 * ([HostListView]); [JsHostFunction] -> a JS function ([HostFunctionObject]). Views wrap lazily (a nested
 * value is converted when read) and are cached by identity of the host object until the outermost host
 * entry (eval / call) ends (views of globals put by the host for good), so `a.self === a` and cycles
 * terminate (`JSON.stringify` reports them).
 * Values that came from JS (the views below, function handles) unwrap to the original JS value.
 *
 * JS -> host ([toHost]): `undefined` -> `null`; numbers -> `Int` when integral in `Int` range, `Long` when
 * integral beyond, else `Double` (fractions, NaN, infinities, `-0`); strings, booleans (boxed ones
 * unwrapped); arrays -> live read-only `List` view ([JsArrayListView]); other objects -> live read-only
 * `Map` view of the own enumerable string-keyed data properties ([JsObjectMapView]; accessors read
 * `null`); a JS `Map` / `Set` -> live read-only `Map` / `Set` view in insertion order ([JsMapHostView] /
 * [JsSetHostView], OQ105; keys and values converted on read); functions -> [JsFunctionHandle]; host views -> the original host object; symbols -> their
 * description string.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/{ExternalBridge,JavaUtils,JsJava}.java (behaviors
 * only; reflection-based Java interop dropped, D38).
 */
internal class HostBridge(private val engine: Engine) {

    /** Raw host object (by identity) -> its JS view; cleared at the end of each outermost host entry. */
    private val views = IdentityMap<Any>()

    /** Views of host values put as globals, by global name: identity survives the per-entry cache reset. */
    private val pinned = LinkedHashMap<String, Any>()

    private var viewIds = 0

    fun nextViewId(): Int = ++viewIds

    fun clearViews() = views.clear()

    //=== host -> JS ===================================================================================================

    fun toJs(value: Any?): Any? = toJs(value, null)

    /** [name]: the property / global the value is read from (names a host function). */
    fun toJs(value: Any?, name: String?): Any? = when (value) {
        null -> null
        is String, is Boolean, is Int -> value
        is Number -> Terms.narrow(value.toDouble())
        is Char -> value.toString()
        // values that came from JS: the original
        is HostView -> value
        is JsObjectMapView -> value.target
        is JsArrayListView -> value.target
        is JsMapHostView -> value.target
        is JsSetHostView -> value.target
        is HostFunctionHandle -> value.fn
        is Map<*, *> -> cached(value) { HostMapView(this, value) }
        is List<*> -> cached(value) { HostListView(this, value) }
        is JsHostFunction -> cached(value) { HostFunctionObject(this, value, name ?: "") }
        else -> value // engine values as is; unknown host values opaque
    }

    /** [toJs] for the global [name] (host `put`): its view keeps its identity across evals. */
    fun toGlobal(name: String, value: Any?): Any? {
        val js = toJs(value, name)
        if (js is HostView || js is HostFunctionObject) pinned[name] = js!! else pinned.remove(name)
        return js
    }

    fun unpin(name: String) {
        pinned.remove(name)
    }

    private fun pinnedView(raw: Any): Any? {
        for (v in pinned.values) {
            val r = if (v is HostView) v.raw else (v as HostFunctionObject).fn
            if (r === raw) return v
        }
        return null
    }

    private inline fun cached(raw: Any, create: () -> Any): Any {
        views.get(raw)?.let { return it }
        pinnedView(raw)?.let { return it }
        val view = create()
        views.put(raw, view)
        return view
    }

    //=== JS -> host ===================================================================================================

    /**
     * Deep JS -> host conversion (`JsEngine.callRaw`): arrays -> `ArrayList`, a JS `Set` -> `ArrayList`
     * (insertion order), a JS `Map` -> `LinkedHashMap` (keys must convert to `String` / number / boolean /
     * `null`), any other object -> `LinkedHashMap` of its own enumerable string keys (getters run under the
     * budget), recursively; host views -> the original host object (not copied); primitives, `undefined`,
     * `Date` as [toHost]. A function or a cycle is a `TypeError`. [check] rethrows a JS error a getter left in
     * [ctx]. Graph walk by identity ([IdentityMap]), never `equals` / `hashCode` on JS values.
     */
    fun toHostRaw(value: Any?, ctx: CoreContext, check: () -> Unit): Any? = raw(value, ctx, check, IdentityMap())

    private fun raw(v: Any?, ctx: CoreContext, check: () -> Unit, active: IdentityMap<Any>): Any? = when (v) {
        is HostView -> v.raw
        is JsCallable -> throw JsErrorException.typeError("a function cannot be returned as a host value")
        is JsPrimitive, is JsDate -> toHost(v)
        is JsArray -> nested(v, active) { ArrayList<Any?>(v.size).also { out -> for (i in 0 until v.size) out.add(raw(v.getIndexedValue(i, v, ctx).also { check() }, ctx, check, active)) } }
        is JsSet -> nested(v, active) {
            val out = ArrayList<Any?>(v.table.size)
            var e = v.table.nextAfter(v.table.start)
            while (e != null) {
                out.add(raw(e.key, ctx, check, active))
                e = v.table.nextAfter(e)
            }
            out
        }
        is JsMap -> nested(v, active) {
            val out = LinkedHashMap<Any?, Any?>()
            var e = v.table.nextAfter(v.table.start)
            while (e != null) {
                val k = raw(e.key, ctx, check, active)
                if (k != null && k !is String && k !is Number && k !is Boolean) {
                    throw JsErrorException.typeError("a Map key must be a string, number or boolean to be returned as a host value")
                }
                out[k] = raw(e.value, ctx, check, active)
                e = v.table.nextAfter(e)
            }
            out
        }
        is ObjectLike -> nested(v, active) {
            val out = LinkedHashMap<String, Any?>()
            for (k in JsonStringifier.enumerableKeys(v)) out[k] = raw(v.getMember(k, v, ctx).also { check() }, ctx, check, active)
            out
        }
        else -> toHost(v)
    }

    private inline fun nested(v: Any, active: IdentityMap<Any>, copy: () -> Any): Any {
        if (active.get(v) != null) throw JsErrorException.typeError("a cyclic value cannot be returned as a host value")
        active.put(v, v)
        try {
            return copy()
        } finally {
            active.remove(v)
        }
    }

    fun toHost(value: Any?): Any? = when (value) {
        null, JsUndefined -> null
        is String, is Boolean -> value
        is Number -> numberToHost(value)
        is JsSymbol -> value.toString()
        is JsPrimitive -> toHost(value.jsValue)
        is JsDate -> value.toHostValue() // OQ104: epoch ms (Long), null when invalid
        is HostView -> value.raw
        is HostFunctionObject -> value.fn
        is JsFunctionWrapper -> HostFunctionHandle(engine, value.delegate)
        is JsArray -> JsArrayListView(this, value)
        is JsMap -> JsMapHostView(this, value) // OQ105: live read-only Map view
        is JsSet -> JsSetHostView(this, value) // OQ105: live read-only Set view
        is JsCallable -> HostFunctionHandle(engine, value)
        is ObjectLike -> JsObjectMapView(this, value)
        else -> value
    }

    companion object {
        private const val TWO_63 = 9.223372036854775807E18

        /** `Int` when integral in range, `Long` when integral beyond, else `Double` (`-0` stays `Double`). */
        fun numberToHost(n: Number): Number {
            // no `is Int` shortcut: on Kotlin/JS every JS number passes `is Int`
            val d = n.toDouble()
            if (d.isNaN() || d.isInfinite() || d != kotlin.math.floor(d) || d >= TWO_63 || d < -TWO_63) return d
            if (d == 0.0 && 1.0 / d < 0) return d
            val l = d.toLong()
            return if (l >= Int.MIN_VALUE && l <= Int.MAX_VALUE) l.toInt() else l
        }

        /**
         * A host exception escaping a [JsHostFunction]: JS-facing failures (engine errors, budget, a nested
         * JS throw) as is, anything else wrapped as a JS `Error` (cause kept) that JS `catch` can see.
         */
        fun hostFailure(e: Exception): RuntimeException = when {
            e is JsException || e is JsErrorException || e is FlowControlSignal -> e as RuntimeException
            else -> JsErrorException.wrap(e)
        }

        fun readOnly(name: String): Nothing =
            throw JsErrorException.typeError("Cannot modify property '$name' of a read-only host object")
    }
}

/** A JS-side view of a host object: [raw] is what the host gets back. */
internal interface HostView : ObjectLike {
    val raw: Any

    /** `[[Get]]` for property access: an own host `null` stays `null`, absence reads the prototype chain, else `undefined`. */
    fun jsGet(name: String, ctx: CoreContext?): Any?

    override fun putMember(name: String, value: Any?) = HostBridge.readOnly(name)

    override fun putMember(name: String, value: Any?, ctx: CoreContext?, strict: Boolean) = HostBridge.readOnly(name)

    override fun removeMember(name: String) = HostBridge.readOnly(name)

    override fun removeMember(name: String, ctx: CoreContext?, strict: Boolean) = HostBridge.readOnly(name)

    override val isExtensible: Boolean get() = false

    override val isSealed: Boolean get() = true

    override val isFrozen: Boolean get() = true
}

/** Live read-only JS object view of a host `Map` (only `String` keys are visible). */
internal class HostMapView(private val bridge: HostBridge, map: Map<*, *>) : HostView {

    @Suppress("UNCHECKED_CAST")
    private val map: Map<Any?, Any?> = map as Map<Any?, Any?>

    override val raw: Any get() = map

    override val prototype: ObjectLike get() = JsObjectPrototype

    private fun own(name: String): Any? = bridge.toJs(map[name], name)

    override fun getMember(name: String): Any? = if (map.containsKey(name)) own(name) else null

    override fun getMember(name: String, receiver: Any?, ctx: CoreContext?): Any? =
        if (map.containsKey(name)) own(name) else JsObjectPrototype.getMember(name, receiver, ctx)

    override fun jsGet(name: String, ctx: CoreContext?): Any? =
        if (map.containsKey(name)) own(name) else JsObjectPrototype.getMember(name, this, ctx) ?: JsUndefined

    override fun isOwnProperty(name: String): Boolean = map.containsKey(name)

    override fun toMap(): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for ((k, v) in map) if (k is String) out[k] = bridge.toJs(v, k)
        return out
    }

    override fun toString(): String = "[object Object]"
}

/** Live read-only JS array view of a host `List`; its `List` face yields JS values (engine list paths). */
internal class HostListView(private val bridge: HostBridge, private val list: List<*>) : AbstractList<Any?>(), HostView {

    private val id = bridge.nextViewId()

    override val raw: Any get() = list

    override val prototype: ObjectLike get() = JsArrayPrototype

    override val size: Int get() = list.size

    override fun get(index: Int): Any? = bridge.toJs(list[index])

    private fun index(name: String): Int {
        val i = parseArrayIndex(name)
        return if (i >= 0 && i < list.size) i.toInt() else -1
    }

    override fun getMember(name: String): Any? {
        if (name == "length") return list.size
        val i = index(name)
        return if (i >= 0) get(i) else null
    }

    override fun getMember(name: String, receiver: Any?, ctx: CoreContext?): Any? {
        if (name == "length") return list.size
        val i = index(name)
        return if (i >= 0) get(i) else JsArrayPrototype.getMember(name, receiver, ctx)
    }

    override fun jsGet(name: String, ctx: CoreContext?): Any? {
        if (name == "length") return list.size
        val i = index(name)
        return if (i >= 0) get(i) else JsArrayPrototype.getMember(name, this, ctx) ?: JsUndefined
    }

    override fun isOwnProperty(name: String): Boolean = name == "length" || index(name) >= 0

    override fun toMap(): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (i in list.indices) out[i.toString()] = get(i)
        return out
    }

    // a graph node: identity only (never structural over a possibly cyclic host list)
    override fun equals(other: Any?): Boolean = this === other

    override fun hashCode(): Int = id

    override fun toString(): String = "[object Array]"
}

/** A [JsHostFunction] as a JS function (`typeof` "function", not constructable). */
internal class HostFunctionObject(private val bridge: HostBridge, val fn: JsHostFunction, name: String) : JsFunction() {

    init {
        this.name = name
    }

    override fun call(context: Context, args: Array<Any?>): Any? {
        val hostArgs = ArrayList<Any?>(args.size)
        for (a in args) hostArgs.add(bridge.toHost(a))
        val result = try {
            fn.call(hostArgs)
        } catch (e: Exception) {
            throw HostBridge.hostFailure(e)
        }
        return bridge.toJs(result)
    }
}

/** Host handle of a JS function: calls run in [engine] under its budget. */
internal class HostFunctionHandle(private val engine: Engine, val fn: JsCallable) : JsFunctionHandle {

    override val name: String get() = (fn as? JsFunction)?.name ?: ""

    override fun call(args: List<Any?>): Any? = engine.callFromHost(fn, args)

    override fun callWithThis(thisValue: Any?, vararg args: Any?): Any? =
        engine.callFromHost(fn, thisValue, args.asList(), Engine.ResultMode.VIEW)

    override fun callHelper(vararg args: Any?): Any? = engine.callFromHost(fn, Engine.NO_THIS, args.asList(), Engine.ResultMode.HELPER)

    override fun callHelperWithThis(thisValue: Any?, vararg args: Any?): Any? =
        engine.callFromHost(fn, thisValue, args.asList(), Engine.ResultMode.HELPER)

    override fun callRaw(vararg args: Any?): Any? = engine.callFromHost(fn, Engine.NO_THIS, args.asList(), Engine.ResultMode.RAW)

    override fun callRawWithThis(thisValue: Any?, vararg args: Any?): Any? =
        engine.callFromHost(fn, thisValue, args.asList(), Engine.ResultMode.RAW)

    override fun toString(): String = "function $name"
}

/** Live read-only host `Map` view of a JS object: own enumerable string-keyed properties, values converted on read. */
internal class JsObjectMapView(private val bridge: HostBridge, val target: ObjectLike) : AbstractMap<String, Any?>() {

    private fun keyList(): List<String> = JsonStringifier.enumerableKeys(target)

    private fun value(key: String): Any? = bridge.toHost(target.getMember(key))

    override val entries: Set<Map.Entry<String, Any?>>
        get() = object : AbstractSet<Map.Entry<String, Any?>>() {
            override val size: Int get() = keyList().size

            override fun iterator(): Iterator<Map.Entry<String, Any?>> {
                val keys = keyList().iterator()
                return object : Iterator<Map.Entry<String, Any?>> {
                    override fun hasNext(): Boolean = keys.hasNext()

                    override fun next(): Map.Entry<String, Any?> {
                        val k = keys.next()
                        return Entry(k, value(k))
                    }
                }
            }
        }

    override val keys: Set<String> get() = LinkedHashSet(keyList())

    override val size: Int get() = keyList().size

    override fun containsKey(key: String): Boolean = keyList().contains(key)

    override fun get(key: String): Any? = if (containsKey(key)) value(key) else null

    // OQ102: identity of the JS object (views are created per read); never structural over a possibly cyclic graph
    override fun equals(other: Any?): Boolean = this === other || (other is JsObjectMapView && other.target === target)

    override fun hashCode(): Int = target.hashCode()

    /** JSON text (cycles as `"[Circular]"`), never a structural walk. */
    override fun toString(): String = StringUtils.formatJson(target)

    private class Entry(override val key: String, override val value: Any?) : Map.Entry<String, Any?> {
        override fun equals(other: Any?): Boolean = other is Map.Entry<*, *> && other.key == key && other.value == value

        override fun hashCode(): Int = key.hashCode() xor (value?.hashCode() ?: 0)

        override fun toString(): String = "$key=..."
    }
}

/** Live read-only host `List` view of a JS array (holes read `null`). */
internal class JsArrayListView(private val bridge: HostBridge, val target: JsArray) : AbstractList<Any?>() {

    override val size: Int get() = target.size

    override fun get(index: Int): Any? {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("index $index, size $size")
        return bridge.toHost(target.getIndexedValue(index, target, null))
    }

    // OQ102: identity of the JS array (views are created per read); never structural over a possibly cyclic graph
    override fun equals(other: Any?): Boolean = this === other || (other is JsArrayListView && other.target === target)

    override fun hashCode(): Int = target.hashCode()

    /** JSON text (cycles as `"[Circular]"`), never a structural walk. */
    override fun toString(): String = StringUtils.formatJson(target)
}

/** Host key lookup shared by the Map / Set views: a primitive host key is a table hit, anything else is found by `==` on the converted keys. */
private fun findEntry(bridge: HostBridge, table: OrderedTable, key: Any?): OrderedTable.Entry? {
    if (key == null || key is String || key is Boolean || key is Number) return table.find(if (key is Number) Terms.narrow(key.toDouble()) else key)
    for (e in table.snapshot()) if (bridge.toHost(e.key) == key) return e
    return null
}

/** Live read-only host `Map` view of a JS `Map` (OQ105): insertion order, keys / values converted on read, identity `equals`. */
internal class JsMapHostView(private val bridge: HostBridge, val target: JsMap) : AbstractMap<Any?, Any?>() {

    override val entries: Set<Map.Entry<Any?, Any?>>
        get() = object : AbstractSet<Map.Entry<Any?, Any?>>() {
            override val size: Int get() = target.table.size

            override fun iterator(): Iterator<Map.Entry<Any?, Any?>> {
                val live = target.table
                var cursor = live.start
                return object : Iterator<Map.Entry<Any?, Any?>> {
                    private var upcoming: OrderedTable.Entry? = live.nextAfter(cursor)

                    override fun hasNext(): Boolean = upcoming != null

                    override fun next(): Map.Entry<Any?, Any?> {
                        val e = upcoming ?: throw NoSuchElementException()
                        cursor = e
                        upcoming = live.nextAfter(cursor)
                        return Entry(bridge.toHost(e.key), bridge.toHost(e.value))
                    }
                }
            }
        }

    override val size: Int get() = target.table.size

    override fun containsKey(key: Any?): Boolean = findEntry(bridge, target.table, key) != null

    override fun get(key: Any?): Any? = findEntry(bridge, target.table, key)?.let { bridge.toHost(it.value) }

    override fun equals(other: Any?): Boolean = this === other || (other is JsMapHostView && other.target === target)

    override fun hashCode(): Int = target.hashCode()

    override fun toString(): String = "Map(${target.table.size})"

    private class Entry(override val key: Any?, override val value: Any?) : Map.Entry<Any?, Any?> {
        override fun equals(other: Any?): Boolean = other is Map.Entry<*, *> && other.key == key && other.value == value

        override fun hashCode(): Int = (key?.hashCode() ?: 0) xor (value?.hashCode() ?: 0)

        override fun toString(): String = "entry"
    }
}

/** Live read-only host `Set` view of a JS `Set` (OQ105): insertion order, elements converted on read, identity `equals`. */
internal class JsSetHostView(private val bridge: HostBridge, val target: JsSet) : AbstractSet<Any?>() {

    override val size: Int get() = target.table.size

    override fun contains(element: Any?): Boolean = findEntry(bridge, target.table, element) != null

    override fun iterator(): Iterator<Any?> {
        val live = target.table
        var cursor = live.start
        return object : Iterator<Any?> {
            private var upcoming: OrderedTable.Entry? = live.nextAfter(cursor)

            override fun hasNext(): Boolean = upcoming != null

            override fun next(): Any? {
                val e = upcoming ?: throw NoSuchElementException()
                cursor = e
                upcoming = live.nextAfter(cursor)
                return bridge.toHost(e.key)
            }
        }
    }

    override fun equals(other: Any?): Boolean = this === other || (other is JsSetHostView && other.target === target)

    override fun hashCode(): Int = target.hashCode()

    override fun toString(): String = "Set(${target.table.size})"
}
