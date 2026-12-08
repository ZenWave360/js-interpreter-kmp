// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * The `Map` constructor (§24.1.1) and statics `groupBy` / `@@species`; one instance per engine. Requires `new`;
 * an iterable argument is added through the (user-overridable) `set` of the new map.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsMapConstructor.java. `class X extends Map` is out
 * (class syntax, D38), so there is no `newTarget` prototype.
 */
internal class JsMapConstructor : JsFunction() {

    init {
        name = "Map"
        length = 0
        defineOwn("prototype", JsMapPrototype, Attrs.INTRINSIC)
        defineOwn("groupBy", JsBuiltinMethod("groupBy", 2, JsCallable { c, a -> groupBy(c, a) }), Attrs.WRITABLE or Attrs.CONFIGURABLE or Attrs.INTRINSIC)
        defineOwnAccessor("@@species", JsBuiltinMethod("get [Symbol.species]", 0) { ctx, _ -> ctx.thisObject }, null, Attrs.CONFIGURABLE)
    }

    override fun isConstructable(): Boolean = true

    override fun call(context: Context, args: Array<Any?>): Any? {
        if (context.callInfo?.constructor != true) throw JsErrorException.typeError("Constructor Map requires 'new'")
        return try {
            val map = JsMap()
            CollectionInit.fill(context, map, "set", ArrayOps.arg(args, 0), true)
            map
        } catch (_: Pending) {
            JsUndefined
        }
    }

    /** `Map.groupBy` (§24.1.2.1): keys by SameValueZero, `-0` as `+0`. */
    private fun groupBy(context: Context, args: Array<Any?>): Any? {
        val groups = GroupByImpl.run(ArrayOps.arg(args, 0), ArrayOps.arg(args, 1), false, context)
        if ((context as? CoreContext)?.isError() == true) return JsUndefined
        val map = JsMap()
        for (g in groups) map.table.put(g.key, JsArray(ArrayList(g.values)))
        return map
    }

    override fun toString(): String = "function Map() { [native code] }"
}

/** The shared iterable step of the `Map` / `Set` (and later `WeakMap` / `WeakSet`) constructors (§24.1.1.2 AddEntriesFromIterable). */
internal object CollectionInit {

    /**
     * Adds every item of [iterable] to [target] through its [adderName] method (looked up first, so a missing one
     * fails before iteration). With [pairs] each item is an entry object whose `0` / `1` are key and value. Any abrupt
     * completion closes the iterator first.
     */
    fun fill(context: Context, target: ObjectLike, adderName: String, iterable: Any?, pairs: Boolean) {
        if (iterable == null || iterable === JsUndefined) return
        val cc = context as? CoreContext
        val adder = ArrayOps.getProp(target, adderName, cc) as? JsCallable
            ?: throw JsErrorException.typeError("'$adderName' of the new collection is not a function")
        val iter = IterUtils.getIterator(iterable, context)
        ArrayOps.ck(cc)
        try {
            while (iter.hasNext()) {
                val item = iter.next()
                if (pairs) {
                    if (item !is ObjectLike) throw JsErrorException.typeError("Iterator value ${describe(item)} is not an entry object")
                    val k = ArrayOps.getIdx(item, 0L, cc)
                    val v = ArrayOps.getIdx(item, 1L, cc)
                    ArrayOps.call(adder, context, target, k, v)
                } else {
                    ArrayOps.call(adder, context, target, item)
                }
            }
        } catch (e: Pending) {
            iter.close(context, true)
            throw e
        } catch (e: JsErrorException) {
            iter.close(context, true)
            throw e
        }
        ArrayOps.ck(cc) // the iterator itself failed (a throwing `next`)
    }

    private fun describe(v: Any?): String = if (v is ObjectLike) "object" else Terms.toStringCoerce(v, null)
}
