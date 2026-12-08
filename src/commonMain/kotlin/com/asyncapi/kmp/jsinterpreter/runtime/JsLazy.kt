package com.asyncapi.kmp.jsinterpreter.runtime

/** Deferred value, resolved on first read by the holder. Upstream: karate-js/.../js/JsLazy.java. */
internal fun interface JsLazy {
    fun get(): Any?
}
