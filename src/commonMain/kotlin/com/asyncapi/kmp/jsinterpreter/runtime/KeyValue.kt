package com.asyncapi.kmp.jsinterpreter.runtime

/**
 * One entry of an iteration over an object. [parent] is the iterated object (a graph node: never
 * compared or hashed structurally, hence a plain class).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/KeyValue.java.
 */
internal class KeyValue(val parent: Any?, val index: Int, val key: String, val value: Any?)
