// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Map keyed by object identity (never `equals` / `hashCode`): safe for cyclic or structurally equal host
 * graphs (JVM `IdentityHashMap`, JS `Map`).
 */
internal expect class IdentityMap<V : Any>() {
    fun get(key: Any): V?

    fun put(key: Any, value: V)

    fun remove(key: Any)

    fun clear()

    val size: Int
}
