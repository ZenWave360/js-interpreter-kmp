// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/** Deferred value, resolved on first read by the holder. Upstream: karate-js/.../js/JsLazy.java. */
internal fun interface JsLazy {
    fun get(): Any?
}
