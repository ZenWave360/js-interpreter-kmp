// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * The `Set` constructor (§24.2.1) and `@@species`; one instance per engine. Requires `new`; an iterable argument is
 * added through the (user-overridable) `add` of the new set.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsSetConstructor.java.
 */
internal class JsSetConstructor : JsFunction() {

    init {
        name = "Set"
        length = 0
        defineOwn("prototype", JsSetPrototype, Attrs.INTRINSIC)
        defineOwnAccessor("@@species", JsBuiltinMethod("get [Symbol.species]", 0) { ctx, _ -> ctx.thisObject }, null, Attrs.CONFIGURABLE)
    }

    override fun isConstructable(): Boolean = true

    override fun call(context: Context, args: Array<Any?>): Any? {
        if (context.callInfo?.constructor != true) throw JsErrorException.typeError("Constructor Set requires 'new'")
        return try {
            val set = JsSet()
            CollectionInit.fill(context, set, "add", ArrayOps.arg(args, 0), false)
            set
        } catch (_: Pending) {
            JsUndefined
        }
    }

    override fun toString(): String = "function Set() { [native code] }"
}
