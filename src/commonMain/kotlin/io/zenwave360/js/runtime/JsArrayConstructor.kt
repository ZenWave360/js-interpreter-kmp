// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * The `Array` constructor (§23.1.1) and its statics `from` / `isArray` / `of` / `@@species`, one
 * instance per engine ([ContextRoot.builtinConstructor]). `Array(...)` and `new Array(...)` behave the
 * same. `from` / `of` honor a custom `this` constructor (ArrayCreate when it is not one).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsArrayConstructor.java (+ `JsArray.create`).
 * QUIRK Q510 (fixed): `Array.from` ignored array-likes other than host maps and passed `(v, index)`
 * from a host walk, `isArray` accepted only host lists, `of` ignored the receiver; `Array(n)`
 * rejected lengths above `Int.MAX_VALUE` and `Array(1.5)` message-only; `Array(n)` with a non-numeric
 * single argument now builds a one-element array.
 */
internal class JsArrayConstructor : JsFunction() {

    init {
        name = "Array"
        length = 1
        method("from", 1, ::from)
        method("isArray", 1) { _, args -> ArrayOps.isArray(ArrayOps.arg(args, 0)) }
        method("of", 0, ::of)
        defineOwnAccessor("@@species", JsCallable { ctx, _ -> ctx.thisObject }, null, Attrs.CONFIGURABLE)
        defineOwn("prototype", JsArrayPrototype, Attrs.INTRINSIC)
    }

    private fun method(name: String, length: Int, fn: JsCallable) {
        defineOwn(name, JsBuiltinMethod(name, length, fn), Attrs.WRITABLE or Attrs.CONFIGURABLE or Attrs.INTRINSIC)
    }

    override fun isConstructable(): Boolean = true

    /** §23.1.1.1 with no `newTarget`. */
    override fun call(context: Context, args: Array<Any?>): Any? {
        if (args.size == 1) {
            val a = args[0]
            if (a is Number) {
                val d = a.toDouble()
                if (d.isNaN() || d.isInfinite() || d < 0 || d != kotlin.math.floor(d) || d > JsArray.MAX_LENGTH) {
                    throw JsErrorException.rangeError("Invalid array length")
                }
                return JsArray.ofLength(d.toLong())
            }
        }
        return JsArray(ArrayList(args.asList()))
    }

    /** New array from the `this` constructor of a static (`Array.from.call(C, ...)`): ArrayCreate unless `C` constructs. */
    private fun newTarget(context: Context, lengthArg: Long?): ObjectLike {
        val c = context.thisObject
        if (c is JsCallable && c.isConstructable() && c !is JsArrayConstructor) {
            val args: Array<Any?> = if (lengthArg == null) arrayOf() else arrayOf(ArrayOps.num(lengthArg))
            return ArrayOps.construct(c, args, context) as? ObjectLike
                ?: throw JsErrorException.typeError("constructor did not return an object")
        }
        return JsArray.ofLength(lengthArg ?: 0)
    }

    private fun from(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        try {
            val items = ArrayOps.arg(args, 0)
            val mapFn = ArrayOps.arg(args, 1)
            val thisArg = ArrayOps.arg(args, 2)
            val mapper: JsCallable? = when {
                mapFn === JsUndefined -> null
                mapFn is JsCallable -> mapFn
                else -> throw JsErrorException.typeError("Array.from: when provided, the second argument must be a function")
            }
            // §23.1.2.1: the target is constructed before the iterator is obtained
            val iterable = when (items) {
                is JsArray, is String, is List<*> -> true
                is ObjectLike -> {
                    val m = ArrayOps.getProp(items, "@@iterator", cc)
                    m !== JsUndefined && m != null
                }
                else -> false
            }
            if (iterable) {
                val a = newTarget(context, null)
                val iter = IterUtils.getIterator(items, context)
                ArrayOps.ck(cc)
                var k = 0L
                while (iter.hasNext()) {
                    var v = iter.next()
                    ArrayOps.ck(cc)
                    if (mapper != null) v = ArrayOps.call(mapper, context, thisArg, v, ArrayOps.num(k))
                    ArrayOps.createData(a, k, v, cc)
                    k++
                }
                ArrayOps.ck(cc)
                ArrayOps.setLen(a, k, cc)
                return a
            }
            val o = ArrayOps.toObj(items)
            val len = ArrayOps.lengthOf(o, cc)
            val a = newTarget(context, len)
            var k = 0L
            while (k < len) {
                var v = ArrayOps.getIdx(o, k, cc)
                if (mapper != null) v = ArrayOps.call(mapper, context, thisArg, v, ArrayOps.num(k))
                ArrayOps.createData(a, k, v, cc)
                k++
            }
            ArrayOps.setLen(a, len, cc)
            return a
        } catch (_: Pending) {
            return JsUndefined
        }
    }

    private fun of(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        try {
            val a = newTarget(context, args.size.toLong())
            for ((k, v) in args.withIndex()) ArrayOps.createData(a, k.toLong(), v, cc)
            ArrayOps.setLen(a, args.size.toLong(), cc)
            return a
        } catch (_: Pending) {
            return JsUndefined
        }
    }
}
