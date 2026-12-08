// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Boxed `Boolean` (`new Boolean(x)`).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsBoolean.java.
 */
internal class JsBoolean(val value: Boolean) : JsObject(null, JsBooleanPrototype), JsPrimitive {
    override val jsValue: Any? get() = value

    override fun toString(): String = value.toString()
}

/**
 * The `Boolean` constructor (§20.3.1): ToBoolean of the first argument, boxed under `new`.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsBooleanConstructor.java.
 */
internal class JsBooleanConstructor : JsFunction() {

    init {
        name = "Boolean"
        length = 1
        defineOwn("prototype", JsBooleanPrototype, Attrs.INTRINSIC)
    }

    override fun isConstructable(): Boolean = true

    override fun call(context: Context, args: Array<Any?>): Any? {
        val b = args.isNotEmpty() && Terms.isTruthy(args[0])
        return if (context.callInfo?.constructor == true) JsBoolean(b) else b
    }

    override fun toString(): String = "function Boolean() { [native code] }"
}

/**
 * `Boolean.prototype` (§20.3.3), itself a Boolean object with value `false`.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsBooleanPrototype.java.
 * QUIRK Q515 (fixed): `toString` / `valueOf` on a non-Boolean receiver returned `false` / `"false"`;
 * the spec (thisBooleanValue) throws a TypeError.
 */
internal object JsBooleanPrototype : Prototype(JsObjectPrototype) {

    init {
        install("toString", 0, JsCallable { c, _ -> thisBoolean(c).toString() })
        install("valueOf", 0, JsCallable { c, _ -> thisBoolean(c) })
        installConstructor("Boolean")
    }

    override fun toString(): String = "Boolean.prototype"

    private fun thisBoolean(context: Context): Boolean = when (val t = context.thisObject) {
        is Boolean -> t
        is JsBoolean -> t.value
        JsBooleanPrototype -> false
        else -> throw JsErrorException.typeError("Boolean.prototype method called on incompatible receiver")
    }
}
