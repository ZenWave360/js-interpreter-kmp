// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Shared GroupBy (§7.3.35) of `Object.groupBy` (property keys) and `Map.groupBy` (zero keys, J.016).
 * Groups are kept in first-seen-key order; key equality is [Terms.sameValue] by linear search (keys
 * may be arbitrary graph values: never hashed).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/GroupByImpl.java. `toMap` / `toStringKeyedMap`
 * are not ported (`Map.groupBy` lands with J.016).
 */
internal object GroupByImpl {

    /** A key and the values whose callback result was that key. */
    class Group(val key: Any?) {
        val values = ArrayList<Any?>()
    }

    /**
     * Iterates [items], calls `callback(value, k)` and groups by the result: ToPropertyKey when
     * [propertyMode], else `-0` normalized to `+0`. Stops early when the callback (or key coercion)
     * throws: the error is pending on [context], the groups so far are returned.
     */
    fun run(items: Any?, callback: Any?, propertyMode: Boolean, context: Context): List<Group> {
        if (items == null || items === JsUndefined) throw JsErrorException.typeError("groupBy called with null or undefined items")
        if (callback !is JsCallable) throw JsErrorException.typeError("groupBy callback is not a function")
        val cc = context as? CoreContext
        val iter = IterUtils.getIterator(items, context)
        val groups = ArrayList<Group>()
        var k = 0
        while (iter.hasNext()) {
            val value = iter.next()
            val rawKey = JsFunctionPrototype.invoke(callback, context, JsUndefined, arrayOf(value, k))
            if (cc != null && cc.isError()) return groups
            val key: Any?
            if (propertyMode) {
                key = Terms.toPropertyKey(rawKey, cc)
                if (cc != null && cc.isError()) return groups
            } else {
                key = if (rawKey is Number && rawKey.toDouble() == 0.0) 0 else rawKey
            }
            var existing: Group? = null
            for (g in groups) {
                if (Terms.sameValue(g.key, key)) {
                    existing = g
                    break
                }
            }
            if (existing == null) {
                existing = Group(key)
                groups.add(existing)
            }
            existing.values.add(value)
            k++
        }
        return groups
    }

    /** `Object.groupBy` result: a null-prototype object of arrays. */
    fun toNullProtoObject(groups: List<Group>): JsObject {
        val result = JsObject(null, null)
        for (g in groups) result.defineOwn(g.key as String, JsArray(ArrayList(g.values)), Attrs.DEFAULT)
        return result
    }
}
