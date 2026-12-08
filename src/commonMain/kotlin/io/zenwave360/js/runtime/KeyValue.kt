// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * One entry of an iteration over an object. [parent] is the iterated object (a graph node: never
 * compared or hashed structurally, hence a plain class).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/KeyValue.java.
 */
internal class KeyValue(val parent: Any?, val index: Int, val key: String, val value: Any?)
