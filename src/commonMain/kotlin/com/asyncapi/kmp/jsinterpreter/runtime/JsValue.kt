package com.asyncapi.kmp.jsinterpreter.runtime

/**
 * Marker for JS values that are engine wrapper types (the `undefined` singleton, primitive wrapper
 * objects, Date; later tasks add implementations in this package).
 *
 * Plain JS values travel as `Any?`: `null` is JS `null`, `Double`/`Int` numbers, `String`, `Boolean`,
 * [JsUndefined], [ObjectLike].
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsValue.java. `getJavaValue` and
 * `getOriginalJavaValue` (Java interop) dropped; J.017 owns the host bridge. `JsBinaryValue`
 * (Uint8Array) excluded.
 */
internal sealed interface JsValue {

    /**
     * Raw internal value for JS operations (comparison, arithmetic, ...): "unwrap first, then
     * switch on raw types".
     */
    val jsValue: Any?
}

/**
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsPrimitive.java.
 * Implementations: `JsNumber`, `JsString`, `JsBoolean` (J.012); `JsBigInt` excluded.
 */
internal sealed interface JsPrimitive : JsValue

/** The `undefined` singleton. Upstream: karate-js/src/main/java/io/karatelabs/js/JsUndefined.java. */
internal object JsUndefined : JsValue {

    /** Returns itself so operations can tell `undefined` from `null` (`undefined + 5` is NaN). */
    override val jsValue: Any? get() = this

    override fun toString(): String = "undefined"
}
