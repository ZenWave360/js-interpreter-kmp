// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

internal actual class IdentityMap<V : Any> actual constructor() {
    private val map = java.util.IdentityHashMap<Any, V>()

    actual fun get(key: Any): V? = map[key]

    actual fun put(key: Any, value: V) {
        map[key] = value
    }

    actual fun remove(key: Any) {
        map.remove(key)
    }

    actual fun clear() = map.clear()

    actual val size: Int get() = map.size
}
