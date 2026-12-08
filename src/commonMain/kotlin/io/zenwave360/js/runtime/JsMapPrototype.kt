// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * `Map.prototype` (§24.1.3): `get` / `set` / `has` / `delete` / `clear` / `forEach` / `keys` / `values` /
 * `entries` / `@@iterator` (the same function object as `entries`), the `size` accessor, `@@toStringTag`, and the
 * upsert methods `getOrInsert` / `getOrInsertComputed`.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsMapPrototype.java.
 * QUIRK Q530 (fixed): upstream `forEach` / iterators re-walked the `LinkedHashMap` from the start on every step
 * (O(n^2)), `forEach` ignored `thisArg`, callback errors were not checked, `getOrInsertComputed` passed the host key,
 * and `size` / the iterator's `next` were not spec accessors / methods of a `%MapIteratorPrototype%` object;
 * here every step is O(1) over the live table (J.016).
 */
internal object JsMapPrototype : Prototype(JsObjectPrototype) {

    init {
        def("get", 1) { c, a ->
            val e = thisMap(c, "get").table.find(ArrayOps.arg(a, 0))
            if (e == null) JsUndefined else e.value
        }
        def("set", 2) { c, a ->
            val m = thisMap(c, "set")
            m.table.put(ArrayOps.arg(a, 0), ArrayOps.arg(a, 1))
            m
        }
        def("has", 1) { c, a -> thisMap(c, "has").table.has(ArrayOps.arg(a, 0)) }
        def("delete", 1) { c, a -> thisMap(c, "delete").table.remove(ArrayOps.arg(a, 0)) }
        def("clear", 0) { c, _ ->
            thisMap(c, "clear").table.clear()
            JsUndefined
        }
        def("forEach", 1) { c, a -> forEach(c, a) }
        def("keys", 0) { c, _ -> JsMapIterator(thisMap(c, "keys").table, JsTableIterator.KEYS) }
        def("values", 0) { c, _ -> JsMapIterator(thisMap(c, "values").table, JsTableIterator.VALUES) }
        def("entries", 0) { c, _ -> JsMapIterator(thisMap(c, "entries").table, JsTableIterator.ENTRIES) }
        installAlias("@@iterator", "entries")
        installAccessor(
            "size",
            JsBuiltinMethod("get size", 0, JsCallable { c, _ -> thisMap(c, "size").table.size }),
            null,
            Attrs.CONFIGURABLE,
        )
        def("getOrInsert", 2) { c, a ->
            val m = thisMap(c, "getOrInsert")
            val key = ArrayOps.arg(a, 0)
            val e = m.table.find(key)
            if (e != null) e.value else ArrayOps.arg(a, 1).also { m.table.put(key, it) }
        }
        def("getOrInsertComputed", 2) { c, a -> getOrInsertComputed(c, a) }
        install("@@toStringTag", "Map")
        installConstructor("Map")
    }

    override fun toString(): String = "Map.prototype"

    override fun defaultAttrs(name: String): Int =
        if (name == "@@toStringTag") Attrs.CONFIGURABLE else super.defaultAttrs(name)

    private fun def(name: String, length: Int, body: (Context, Array<Any?>) -> Any?) =
        install(name, length, JsCallable { c, a ->
            try {
                body(c, a)
            } catch (_: Pending) {
                JsUndefined
            }
        })

    private fun thisMap(c: Context, method: String): JsMap =
        c.thisObject as? JsMap ?: throw JsErrorException.typeError("Method Map.prototype.$method called on incompatible receiver")

    private fun forEach(c: Context, a: Array<Any?>): Any? {
        val m = thisMap(c, "forEach")
        val cb = ArrayOps.arg(a, 0) as? JsCallable ?: throw JsErrorException.typeError("Map.prototype.forEach: callback is not a function")
        val thisArg = ArrayOps.arg(a, 1)
        var cursor = m.table.start
        while (true) {
            val e = m.table.nextAfter(cursor) ?: break
            cursor = e
            ArrayOps.call(cb, c, thisArg, e.value, e.key, m)
        }
        return JsUndefined
    }

    /** ES2026 upsert: the callback is skipped when the key exists; the insert overwrites what the callback added. */
    private fun getOrInsertComputed(c: Context, a: Array<Any?>): Any? {
        val m = thisMap(c, "getOrInsertComputed")
        val cb = ArrayOps.arg(a, 1) as? JsCallable
        val key = ArrayOps.arg(a, 0)
        if (cb == null) throw JsErrorException.typeError("Map.prototype.getOrInsertComputed: callback is not a function")
        m.table.find(key)?.let { return it.value }
        val canonicalKey = OrderedTable.canonical(key)
        val value = ArrayOps.call(cb, c, JsUndefined, canonicalKey)
        m.table.put(canonicalKey, value)
        return value
    }
}
