// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * A `Map` instance: an ordered key -> value collection keyed by SameValueZero ([OrderedTable]).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsMap.java. `size` is a real prototype accessor here
 * (upstream surfaced it as an own intrinsic).
 */
internal class JsMap : JsObject(null, JsMapPrototype) {

    val table = OrderedTable()

    override fun toString(): String = "[object Map]"
}

/** `%MapIteratorPrototype%` instance: the iterator `keys()` / `values()` / `entries()` / `@@iterator` return. */
internal class JsMapIterator(table: OrderedTable, kind: Int) : JsTableIterator(table, kind, JsMapIteratorPrototype) {

    override fun toString(): String = "[object Map Iterator]"
}

/** §24.1.5.2 `%MapIteratorPrototype%`. */
internal object JsMapIteratorPrototype : Prototype(JsIteratorPrototype) {

    init {
        install("next", 0, JsCallable { c, _ ->
            val it = c.thisObject as? JsMapIterator
                ?: throw JsErrorException.typeError("Map Iterator.prototype.next called on incompatible receiver")
            it.step()
        })
        install("@@toStringTag", "Map Iterator")
    }

    override fun toString(): String = "Map Iterator.prototype"

    override fun defaultAttrs(name: String): Int =
        if (name == "@@toStringTag") Attrs.CONFIGURABLE else super.defaultAttrs(name)
}
