// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.identityHashCode

/** Buckets by `identityHashCode`, keys compared with `===` (never `equals` / `hashCode`). */
@OptIn(ExperimentalNativeApi::class)
internal actual class IdentityMap<V : Any> actual constructor() {
    private class Entry<V>(val key: Any, var value: V)

    private val buckets = HashMap<Int, ArrayList<Entry<V>>>()

    actual fun get(key: Any): V? = buckets[key.identityHashCode()]?.firstOrNull { it.key === key }?.value

    actual fun put(key: Any, value: V) {
        val bucket = buckets.getOrPut(key.identityHashCode()) { ArrayList(1) }
        val e = bucket.firstOrNull { it.key === key }
        if (e != null) {
            e.value = value
        } else {
            bucket.add(Entry(key, value))
            count++
        }
    }

    actual fun remove(key: Any) {
        val h = key.identityHashCode()
        val bucket = buckets[h] ?: return
        if (bucket.removeAll { it.key === key }) {
            count--
            if (bucket.isEmpty()) buckets.remove(h)
        }
    }

    actual fun clear() {
        buckets.clear()
        count = 0
    }

    private var count = 0

    actual val size: Int get() = count
}
