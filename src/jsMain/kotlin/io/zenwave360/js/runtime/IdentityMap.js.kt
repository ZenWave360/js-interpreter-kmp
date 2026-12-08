// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/** A JS `Map`: object keys compare by reference (SameValueZero). */
internal actual class IdentityMap<V : Any> actual constructor() {
    private val map: dynamic = js("new Map()")

    actual fun get(key: Any): V? {
        val v = map.get(key)
        @Suppress("UNCHECKED_CAST")
        return if (v == undefined) null else v as V
    }

    actual fun put(key: Any, value: V) {
        map.set(key, value)
    }

    actual fun remove(key: Any) {
        map.delete(key)
    }

    actual fun clear() {
        map.clear()
    }

    actual val size: Int get() = map.size as Int
}
