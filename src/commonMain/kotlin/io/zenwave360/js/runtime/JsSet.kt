// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * A `Set` instance: an ordered collection of unique values under SameValueZero. Elements are the keys of an
 * [OrderedTable] (each entry's value is the element itself, which `values()` / `entries()` read).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsSet.java.
 */
internal class JsSet : JsObject(null, JsSetPrototype) {

    val table = OrderedTable()

    fun add(value: Any?) {
        if (!table.has(value)) {
            val k = OrderedTable.canonical(value)
            table.put(k, k)
        }
    }

    override fun toString(): String = "[object Set]"
}

/** `%SetIteratorPrototype%` instance: the iterator `values()` / `keys()` / `entries()` / `@@iterator` return. */
internal class JsSetIterator(table: OrderedTable, kind: Int) : JsTableIterator(table, kind, JsSetIteratorPrototype) {

    override fun toString(): String = "[object Set Iterator]"
}

/** §24.2.5.2 `%SetIteratorPrototype%`. */
internal object JsSetIteratorPrototype : Prototype(JsIteratorPrototype) {

    init {
        install("next", 0, JsCallable { c, _ ->
            val it = c.thisObject as? JsSetIterator
                ?: throw JsErrorException.typeError("Set Iterator.prototype.next called on incompatible receiver")
            it.step()
        })
        install("@@toStringTag", "Set Iterator")
    }

    override fun toString(): String = "Set Iterator.prototype"

    override fun defaultAttrs(name: String): Int =
        if (name == "@@toStringTag") Attrs.CONFIGURABLE else super.defaultAttrs(name)
}
