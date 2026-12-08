// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Unwinds a built-in whose user callback / getter threw: the error is pending on the context. */
internal object Pending : RuntimeException("pending JS error")

/**
 * Spec abstract operations over a generic receiver (§7.3): `Get`, `HasProperty`, `Set(..., true)`,
 * `DeletePropertyOrThrow`, `CreateDataPropertyOrThrow`, length and index conversions. A user throw
 * inside a getter / callback is a pending error on the context ([ck] unwinds with [Pending], caught
 * by [JsArrayPrototype.def]).
 */
internal object ArrayOps {

    const val MAX_SAFE = 9007199254740991L

    fun arg(args: Array<Any?>, i: Int): Any? = if (i < args.size) args[i] else JsUndefined

    fun ck(cc: CoreContext?) {
        if (cc != null && cc.isError()) throw Pending
    }

    fun num(l: Long): Number = JsArray.numberOf(l)

    fun toObj(v: Any?): ObjectLike {
        if (v == null || v === JsUndefined) throw JsErrorException.typeError("Array.prototype method called on null or undefined")
        return Terms.toObjectLike(v) ?: throw JsErrorException.typeError("Array.prototype method called on incompatible receiver")
    }

    fun isArray(v: Any?): Boolean = v is JsArray || v is List<*>

    fun getProp(o: ObjectLike, key: String, cc: CoreContext?): Any? {
        val v = when {
            o is JsArray -> o.getProp(key, o, cc)
            cc != null -> PropertyAccess.getByName(o, key, false, cc, false)
            else -> o.getMember(key, o, null) ?: JsUndefined
        }
        ck(cc)
        return v
    }

    fun getIdx(o: ObjectLike, k: Long, cc: CoreContext?): Any? {
        if (o is JsArray) {
            val v = o.getIndexedValue(k, o, cc)
            ck(cc)
            return v
        }
        return getProp(o, k.toString(), cc)
    }

    fun hasProp(o: ObjectLike, key: String): Boolean {
        var cur: ObjectLike? = o
        while (cur != null) {
            if (cur.isOwnProperty(key)) return true
            cur = cur.prototype
        }
        return false
    }

    fun hasIdx(o: ObjectLike, k: Long): Boolean {
        if (o is JsArray && o.hasOwnIndexedSlot(k)) return true
        return hasProp(o, k.toString())
    }

    /** `Set(o, key, value, true)`. */
    fun setProp(o: ObjectLike, key: String, v: Any?, cc: CoreContext?) {
        if (cc != null) {
            val saved = cc.strict
            cc.strict = true
            try {
                PropertyAccess.setByName(o, key, v, cc)
            } finally {
                cc.strict = saved
            }
        } else {
            o.putMember(key, v, null, true)
        }
        ck(cc)
    }

    fun setIdx(o: ObjectLike, k: Long, v: Any?, cc: CoreContext?) {
        if (o is JsArray && k < Int.MAX_VALUE && o.trySetDense(k.toInt(), v)) return
        setProp(o, k.toString(), v, cc)
    }

    fun setLen(o: ObjectLike, n: Long, cc: CoreContext?) = setProp(o, "length", num(n), cc)

    fun deleteIdx(o: ObjectLike, k: Long, cc: CoreContext?) {
        o.removeMember(k.toString(), cc, true)
    }

    /** `CreateDataPropertyOrThrow(a, ToString(k), v)`. */
    fun createData(a: ObjectLike, k: Long, v: Any?, cc: CoreContext?) {
        if (a is JsArray && a.isExtensible && !a.hasAnyDescriptor() && (a.isLengthWritable || k < a.length)) {
            a.createIndex(k, v)
            return
        }
        val d = OwnProps.Desc()
        d.hasValue = true
        d.value = v
        d.writable = true
        d.enumerable = true
        d.configurable = true
        OwnProps.define(a, null, k.toString(), d, cc)
    }

    fun toInteger(v: Any?, cc: CoreContext?): Double {
        val n = Terms.toNumberCoerce(v, cc)
        ck(cc)
        val d = n.toDouble()
        return if (d.isNaN()) 0.0 else if (d.isInfinite()) d else (if (d < 0) ceil(d) else floor(d)) + 0.0
    }

    fun toLength(v: Any?, cc: CoreContext?): Long {
        val d = toInteger(v, cc)
        return if (d <= 0) 0 else min(d, MAX_SAFE.toDouble()).toLong()
    }

    fun lengthOf(o: ObjectLike, cc: CoreContext?): Long {
        if (o is JsArray) return o.length
        return toLength(getProp(o, "length", cc), cc)
    }

    /** Relative index clamp (§23.1.3 `start` / `end` arguments): negative counts from [len]. */
    fun relIndex(v: Any?, len: Long, cc: CoreContext?): Long {
        val d = toInteger(v, cc)
        return when {
            d == Double.NEGATIVE_INFINITY -> 0
            d < 0 -> max(len + d, 0.0).toLong()
            else -> min(d, len.toDouble()).toLong()
        }
    }

    fun callbackArg(args: Array<Any?>, name: String): JsCallable =
        arg(args, 0) as? JsCallable ?: throw JsErrorException.typeError("Array.prototype.$name callback is not a function")

    fun call(fn: JsCallable, context: Context, thisArg: Any?, vararg callArgs: Any?): Any? {
        @Suppress("UNCHECKED_CAST")
        val r = JsFunctionPrototype.invoke(fn, context, thisArg, callArgs as Array<Any?>)
        ck(context as? CoreContext)
        return r
    }

    fun construct(c: JsCallable, args: Array<Any?>, context: Context): Any? {
        val cc = context as? CoreContext
        val r = if (cc != null) Interpreter.constructFromHost(c, args, cc) else c.call(context, args)
        ck(cc)
        return r
    }

    /** §10.4.2.3 ArraySpeciesCreate. */
    fun speciesCreate(o: ObjectLike, len: Long, context: Context): ObjectLike {
        val cc = context as? CoreContext
        if (!isArray(o)) return JsArray.ofLength(len)
        var c = getProp(o, "constructor", cc)
        if (c is ObjectLike) {
            c = getProp(c, "@@species", cc)
            if (c == null) c = JsUndefined
        }
        if (c === JsUndefined || c is JsArrayConstructor) return JsArray.ofLength(len)
        if (c !is JsCallable || !c.isConstructable()) throw JsErrorException.typeError("object.constructor[Symbol.species] is not a constructor")
        return construct(c, arrayOf(num(len)), context) as? ObjectLike
            ?: throw JsErrorException.typeError("species constructor did not return an object")
    }

    fun sameValueZero(a: Any?, b: Any?): Boolean = Terms.eq(a, b, true)
}

/**
 * `Array.prototype` (§23.1.3): every method is generic over its receiver (array-likes work), written
 * against [ArrayOps]. Result arrays of `map` / `filter` / `slice` / `splice` / `concat` / `flat` /
 * `flatMap` go through ArraySpeciesCreate.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsArrayPrototype.java.
 * QUIRK Q509 (fixed): upstream snapshotted the receiver into a host list (non-generic, `int` lengths,
 * `keys` / `entries` returned arrays, holes and accessors mishandled, comparator-less `sort` compared
 * host `toString`); now the spec algorithms with `Long` lengths up to 2^53-1, lazy array iterators,
 * stable merge `sort`, `toLocaleString`, `at`-style relative indices through ToIntegerOrInfinity.
 * Not ported: the non-standard `group`.
 */
internal object JsArrayPrototype : Prototype(JsObjectPrototype) {

    /** The shared `values` / `@@iterator` function body. */
    val VALUES: JsCallable = JsCallable { context, _ -> iteratorObject(context, 0) }

    private val valuesFn: JsBuiltinMethod by lazy { JsBuiltinMethod("values", 0, VALUES) }

    init {
        def("at", 1, ::at)
        def("concat", 1, ::concat)
        def("copyWithin", 2, ::copyWithin)
        def("entries", 0) { c, _ -> iteratorObject(c, 2) }
        def("every", 1, ::every)
        def("fill", 1, ::fill)
        def("filter", 1, ::filter)
        def("find", 1) { c, a -> find(c, a, false, false) }
        def("findIndex", 1) { c, a -> find(c, a, false, true) }
        def("findLast", 1) { c, a -> find(c, a, true, false) }
        def("findLastIndex", 1) { c, a -> find(c, a, true, true) }
        def("flat", 0, ::flat)
        def("flatMap", 1, ::flatMap)
        def("forEach", 1, ::forEach)
        def("includes", 1, ::includes)
        def("indexOf", 1, ::indexOf)
        def("join", 1, ::join)
        def("keys", 0) { c, _ -> iteratorObject(c, 1) }
        def("lastIndexOf", 1, ::lastIndexOf)
        def("map", 1, ::map)
        def("pop", 0, ::pop)
        def("push", 1, ::push)
        def("reduce", 1) { c, a -> reduce(c, a, false) }
        def("reduceRight", 1) { c, a -> reduce(c, a, true) }
        def("reverse", 0, ::reverse)
        def("shift", 0, ::shift)
        def("slice", 2, ::slice)
        def("some", 1, ::some)
        def("sort", 1, ::sort)
        def("splice", 2, ::splice)
        def("toLocaleString", 0, ::toLocaleString)
        def("toReversed", 0, ::toReversed)
        def("toSorted", 1, ::toSorted)
        def("toSpliced", 2, ::toSpliced)
        def("toString", 0, ::toStringMethod)
        def("unshift", 1, ::unshift)
        def("with", 2, ::withMethod)
        install("values", valuesFn)
        install(IterUtils.SYMBOL_ITERATOR, valuesFn)
        val unscopables = JsObject(null, null)
        for (n in listOf(
            "at", "copyWithin", "entries", "fill", "find", "findIndex", "findLast", "findLastIndex", "flat",
            "flatMap", "includes", "keys", "toReversed", "toSorted", "toSpliced", "values",
        )) unscopables.defineOwn(n, true, Attrs.DEFAULT)
        install("@@unscopables", unscopables)
        install("length", 0)
        installConstructor("Array")
    }

    override fun toString(): String = "Array.prototype"

    override fun defaultAttrs(name: String): Int = when (name) {
        "@@unscopables" -> Attrs.CONFIGURABLE
        "length" -> Attrs.WRITABLE
        else -> super.defaultAttrs(name)
    }

    /** Installs a method whose body unwinds on a pending user error. */
    private fun def(name: String, length: Int, body: (Context, Array<Any?>) -> Any?) {
        install(name, length, JsCallable { c, a ->
            try {
                body(c, a)
            } catch (_: Pending) {
                JsUndefined
            }
        })
    }

    private fun cc(c: Context): CoreContext? = c as? CoreContext

    // ---- iteration protocol

    private fun iteratorObject(context: Context, kind: Int): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val iter = object : JsIterator {
            var i = 0L

            override fun hasNext(): Boolean = i < ArrayOps.lengthOf(o, cc)

            override fun next(): Any? {
                if (!hasNext()) throw NoSuchElementException()
                val k = i++
                return when (kind) {
                    1 -> ArrayOps.num(k)
                    0 -> ArrayOps.getIdx(o, k, cc)
                    else -> JsArray(arrayListOf(ArrayOps.num(k), ArrayOps.getIdx(o, k, cc)))
                }
            }
        }
        return IterUtils.toIteratorObject(iter)
    }

    // ---- mutators

    private fun push(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        if (o is JsArray && o.tryAppendDense(args)) return ArrayOps.num(o.length)
        val len = ArrayOps.lengthOf(o, cc)
        if (len + args.size > ArrayOps.MAX_SAFE) throw JsErrorException.typeError("Invalid array length")
        for ((i, v) in args.withIndex()) ArrayOps.setIdx(o, len + i, v, cc)
        ArrayOps.setLen(o, len + args.size, cc)
        return ArrayOps.num(len + args.size)
    }

    private fun pop(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        if (len == 0L) {
            ArrayOps.setLen(o, 0, cc)
            return JsUndefined
        }
        val v = ArrayOps.getIdx(o, len - 1, cc)
        ArrayOps.deleteIdx(o, len - 1, cc)
        ArrayOps.setLen(o, len - 1, cc)
        return v
    }

    private fun shift(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        if (o is JsArray && o.isPlainDense && o.list.isNotEmpty() && o.list[0] !== JsArray.HOLE) {
            return o.list.removeAt(0)
        }
        val len = ArrayOps.lengthOf(o, cc)
        if (len == 0L) {
            ArrayOps.setLen(o, 0, cc)
            return JsUndefined
        }
        val first = ArrayOps.getIdx(o, 0, cc)
        for (k in 1 until len) {
            if (ArrayOps.hasIdx(o, k)) ArrayOps.setIdx(o, k - 1, ArrayOps.getIdx(o, k, cc), cc)
            else ArrayOps.deleteIdx(o, k - 1, cc)
        }
        ArrayOps.deleteIdx(o, len - 1, cc)
        ArrayOps.setLen(o, len - 1, cc)
        return first
    }

    private fun unshift(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        if (o is JsArray && o.isPlainDense) {
            o.list.addAll(0, args.asList())
            return ArrayOps.num(o.length)
        }
        val len = ArrayOps.lengthOf(o, cc)
        val argc = args.size
        if (argc > 0) {
            if (len + argc > ArrayOps.MAX_SAFE) throw JsErrorException.typeError("Invalid array length")
            var k = len
            while (k > 0) {
                val from = k - 1
                val to = k + argc - 1
                if (ArrayOps.hasIdx(o, from)) ArrayOps.setIdx(o, to, ArrayOps.getIdx(o, from, cc), cc)
                else ArrayOps.deleteIdx(o, to, cc)
                k--
            }
            for ((j, v) in args.withIndex()) ArrayOps.setIdx(o, j.toLong(), v, cc)
        }
        ArrayOps.setLen(o, len + argc, cc)
        return ArrayOps.num(len + argc)
    }

    private fun reverse(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val middle = len / 2
        var lower = 0L
        while (lower != middle) {
            val upper = len - lower - 1
            val lowerExists = ArrayOps.hasIdx(o, lower)
            val lowerValue = if (lowerExists) ArrayOps.getIdx(o, lower, cc) else null
            val upperExists = ArrayOps.hasIdx(o, upper)
            val upperValue = if (upperExists) ArrayOps.getIdx(o, upper, cc) else null
            when {
                lowerExists && upperExists -> {
                    ArrayOps.setIdx(o, lower, upperValue, cc)
                    ArrayOps.setIdx(o, upper, lowerValue, cc)
                }
                upperExists -> {
                    ArrayOps.setIdx(o, lower, upperValue, cc)
                    ArrayOps.deleteIdx(o, upper, cc)
                }
                lowerExists -> {
                    ArrayOps.deleteIdx(o, lower, cc)
                    ArrayOps.setIdx(o, upper, lowerValue, cc)
                }
            }
            lower++
        }
        return o
    }

    private fun fill(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        var k = ArrayOps.relIndex(ArrayOps.arg(args, 1), len, cc)
        val end = ArrayOps.arg(args, 2)
        val final = if (end === JsUndefined) len else ArrayOps.relIndex(end, len, cc)
        val value = ArrayOps.arg(args, 0)
        while (k < final) {
            ArrayOps.setIdx(o, k, value, cc)
            k++
        }
        return o
    }

    private fun copyWithin(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        var to = ArrayOps.relIndex(ArrayOps.arg(args, 0), len, cc)
        var from = ArrayOps.relIndex(ArrayOps.arg(args, 1), len, cc)
        val end = ArrayOps.arg(args, 2)
        val final = if (end === JsUndefined) len else ArrayOps.relIndex(end, len, cc)
        var count = min(final - from, len - to)
        var dir = 1L
        if (from < to && to < from + count) {
            dir = -1
            from += count - 1
            to += count - 1
        }
        while (count > 0) {
            if (ArrayOps.hasIdx(o, from)) ArrayOps.setIdx(o, to, ArrayOps.getIdx(o, from, cc), cc)
            else ArrayOps.deleteIdx(o, to, cc)
            from += dir
            to += dir
            count--
        }
        return o
    }

    private fun splice(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val start = ArrayOps.relIndex(ArrayOps.arg(args, 0), len, cc)
        val itemCount = max(args.size - 2, 0)
        val deleteCount = when {
            args.isEmpty() -> 0L
            args.size == 1 -> len - start
            else -> min(max(ArrayOps.toInteger(args[1], cc), 0.0), (len - start).toDouble()).toLong()
        }
        if (len + itemCount - deleteCount > ArrayOps.MAX_SAFE) throw JsErrorException.typeError("Invalid array length")
        val a = ArrayOps.speciesCreate(o, deleteCount, context)
        for (k in 0 until deleteCount) {
            val from = start + k
            if (ArrayOps.hasIdx(o, from)) ArrayOps.createData(a, k, ArrayOps.getIdx(o, from, cc), cc)
        }
        ArrayOps.setLen(a, deleteCount, cc)
        if (itemCount < deleteCount) {
            var k = start
            while (k < len - deleteCount) {
                val from = k + deleteCount
                val to = k + itemCount
                if (ArrayOps.hasIdx(o, from)) ArrayOps.setIdx(o, to, ArrayOps.getIdx(o, from, cc), cc)
                else ArrayOps.deleteIdx(o, to, cc)
                k++
            }
            k = len
            while (k > len - deleteCount + itemCount) {
                ArrayOps.deleteIdx(o, k - 1, cc)
                k--
            }
        } else if (itemCount > deleteCount) {
            var k = len - deleteCount
            while (k > start) {
                val from = k + deleteCount - 1
                val to = k + itemCount - 1
                if (ArrayOps.hasIdx(o, from)) ArrayOps.setIdx(o, to, ArrayOps.getIdx(o, from, cc), cc)
                else ArrayOps.deleteIdx(o, to, cc)
                k--
            }
        }
        for (i in 0 until itemCount) ArrayOps.setIdx(o, start + i, args[i + 2], cc)
        ArrayOps.setLen(o, len - deleteCount + itemCount, cc)
        return a
    }

    // ---- accessors

    private fun at(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val rel = ArrayOps.toInteger(ArrayOps.arg(args, 0), cc)
        val k = if (rel >= 0) rel else len + rel
        if (k < 0 || k >= len) return JsUndefined
        return ArrayOps.getIdx(o, k.toLong(), cc)
    }

    private fun slice(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        var k = ArrayOps.relIndex(ArrayOps.arg(args, 0), len, cc)
        val end = ArrayOps.arg(args, 1)
        val final = if (end === JsUndefined) len else ArrayOps.relIndex(end, len, cc)
        val count = max(final - k, 0)
        val a = ArrayOps.speciesCreate(o, count, context)
        var n = 0L
        while (k < final) {
            if (ArrayOps.hasIdx(o, k)) ArrayOps.createData(a, n, ArrayOps.getIdx(o, k, cc), cc)
            k++
            n++
        }
        ArrayOps.setLen(a, n, cc)
        return a
    }

    private fun isConcatSpreadable(e: Any?, cc: CoreContext?): Boolean {
        if (e !is ObjectLike && e !is List<*>) return false
        val ol = ArrayOps.toObj(e)
        val s = ArrayOps.getProp(ol, "@@isConcatSpreadable", cc)
        if (s !== JsUndefined) return Terms.isTruthy(s)
        return ArrayOps.isArray(e)
    }

    private fun concat(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val a = ArrayOps.speciesCreate(o, 0, context)
        var n = 0L
        val items = ArrayList<Any?>(args.size + 1)
        items.add(o)
        items.addAll(args)
        for (e in items) {
            if (isConcatSpreadable(e, cc)) {
                val eo = ArrayOps.toObj(e)
                val len = ArrayOps.lengthOf(eo, cc)
                if (n + len > ArrayOps.MAX_SAFE) throw JsErrorException.typeError("Invalid array length")
                if (eo is JsArray && eo.isSparse) {
                    // only present elements matter: walk the own indices, then the length
                    for (i in eo.ownIndices()) if (i < len) ArrayOps.createData(a, n + i, ArrayOps.getIdx(eo, i, cc), cc)
                    n += len
                } else {
                    var k = 0L
                    while (k < len) {
                        if (ArrayOps.hasIdx(eo, k)) ArrayOps.createData(a, n, ArrayOps.getIdx(eo, k, cc), cc)
                        n++
                        k++
                    }
                }
            } else {
                if (n >= ArrayOps.MAX_SAFE) throw JsErrorException.typeError("Invalid array length")
                ArrayOps.createData(a, n, e, cc)
                n++
            }
        }
        ArrayOps.setLen(a, n, cc)
        return a
    }

    /** `join` with cycle protection: an array already being joined contributes `""`. */
    private fun joinWith(context: Context, o: ObjectLike, sep: String, locale: Boolean): String {
        val cc = cc(context)
        val stack = context.engine.joinStack
        for (s in stack) if (s === o) return ""
        stack.add(o)
        try {
            val len = ArrayOps.lengthOf(o, cc)
            val sb = StringBuilder()
            var k = 0L
            while (k < len) {
                if (k > 0) sb.append(sep)
                val el = ArrayOps.getIdx(o, k, cc)
                if (el != null && el !== JsUndefined) {
                    if (locale) {
                        val eo = ArrayOps.toObj(el)
                        val f = ArrayOps.getProp(eo, "toLocaleString", cc)
                        if (f !is JsCallable) throw JsErrorException.typeError("toLocaleString is not a function")
                        sb.append(stringOf(ArrayOps.call(f, context, el), cc))
                    } else {
                        sb.append(stringOf(el, cc))
                    }
                }
                k++
            }
            return sb.toString()
        } finally {
            stack.removeAt(stack.size - 1)
        }
    }

    private fun stringOf(v: Any?, cc: CoreContext?): String {
        val prim = if (v is ObjectLike) Terms.toPrimitive(v, "string", cc) else v
        ArrayOps.ck(cc)
        val s = Terms.toStringCoerce(prim, cc)
        ArrayOps.ck(cc)
        return s
    }

    private fun join(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        ArrayOps.lengthOf(o, cc)
        val s = ArrayOps.arg(args, 0)
        val sep = if (s === JsUndefined) "," else stringOf(s, cc)
        return joinWith(context, o, sep, false)
    }

    private fun toLocaleString(context: Context, args: Array<Any?>): Any? =
        joinWith(context, ArrayOps.toObj(context.thisObject), ",", true)

    private fun toStringMethod(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val f = ArrayOps.getProp(o, "join", cc)
        if (f is JsCallable) return ArrayOps.call(f, context, o)
        return JsObjectPrototype.DEFAULT_TO_STRING.call(context, args)
    }

    private fun indexOf(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        if (len == 0L) return -1
        val n = ArrayOps.toInteger(ArrayOps.arg(args, 1), cc)
        if (n == Double.POSITIVE_INFINITY) return -1
        var k = if (n >= 0) n.toLong().coerceAtMost(len) else if (n == Double.NEGATIVE_INFINITY) 0L else max(len + n, 0.0).toLong()
        val target = ArrayOps.arg(args, 0)
        while (k < len) {
            if (ArrayOps.hasIdx(o, k) && Terms.strictEq(ArrayOps.getIdx(o, k, cc), target)) return ArrayOps.num(k)
            k++
        }
        return -1
    }

    private fun lastIndexOf(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        if (len == 0L) return -1
        val n = if (args.size > 1) ArrayOps.toInteger(args[1], cc) else (len - 1).toDouble()
        if (n == Double.NEGATIVE_INFINITY) return -1
        var k = if (n >= 0) min(n, (len - 1).toDouble()).toLong() else (len + n).toLong()
        val target = ArrayOps.arg(args, 0)
        while (k >= 0) {
            if (ArrayOps.hasIdx(o, k) && Terms.strictEq(ArrayOps.getIdx(o, k, cc), target)) return ArrayOps.num(k)
            k--
        }
        return -1
    }

    private fun includes(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        if (len == 0L) return false
        val n = ArrayOps.toInteger(ArrayOps.arg(args, 1), cc)
        if (n == Double.POSITIVE_INFINITY) return false
        var k = if (n >= 0) n.toLong().coerceAtMost(len) else if (n == Double.NEGATIVE_INFINITY) 0L else max(len + n, 0.0).toLong()
        val target = ArrayOps.arg(args, 0)
        while (k < len) {
            if (ArrayOps.sameValueZero(ArrayOps.getIdx(o, k, cc), target)) return true
            k++
        }
        return false
    }

    // ---- callbacks

    private inline fun eachPresent(
        context: Context, name: String, args: Array<Any?>, body: (fn: JsCallable, o: ObjectLike, thisArg: Any?, k: Long, v: Any?, len: Long) -> Boolean,
    ) {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val fn = ArrayOps.callbackArg(args, name)
        val thisArg = ArrayOps.arg(args, 1)
        var k = 0L
        while (k < len) {
            if (ArrayOps.hasIdx(o, k)) {
                val v = ArrayOps.getIdx(o, k, cc)
                if (!body(fn, o, thisArg, k, v, len)) return
            }
            k++
        }
    }

    private fun forEach(context: Context, args: Array<Any?>): Any? {
        eachPresent(context, "forEach", args) { fn, o, t, k, v, _ ->
            ArrayOps.call(fn, context, t, v, ArrayOps.num(k), o)
            true
        }
        return JsUndefined
    }

    private fun every(context: Context, args: Array<Any?>): Any? {
        var result = true
        eachPresent(context, "every", args) { fn, o, t, k, v, _ ->
            if (!Terms.isTruthy(ArrayOps.call(fn, context, t, v, ArrayOps.num(k), o))) {
                result = false
                false
            } else true
        }
        return result
    }

    private fun some(context: Context, args: Array<Any?>): Any? {
        var result = false
        eachPresent(context, "some", args) { fn, o, t, k, v, _ ->
            if (Terms.isTruthy(ArrayOps.call(fn, context, t, v, ArrayOps.num(k), o))) {
                result = true
                false
            } else true
        }
        return result
    }

    private fun map(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val fn = ArrayOps.callbackArg(args, "map")
        val thisArg = ArrayOps.arg(args, 1)
        val a = ArrayOps.speciesCreate(o, len, context)
        var k = 0L
        while (k < len) {
            if (ArrayOps.hasIdx(o, k)) {
                val v = ArrayOps.getIdx(o, k, cc)
                val mapped = ArrayOps.call(fn, context, thisArg, v, ArrayOps.num(k), o)
                ArrayOps.createData(a, k, mapped, cc)
            }
            k++
        }
        return a
    }

    private fun filter(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val fn = ArrayOps.callbackArg(args, "filter")
        val thisArg = ArrayOps.arg(args, 1)
        val a = ArrayOps.speciesCreate(o, 0, context)
        var to = 0L
        var k = 0L
        while (k < len) {
            if (ArrayOps.hasIdx(o, k)) {
                val v = ArrayOps.getIdx(o, k, cc)
                if (Terms.isTruthy(ArrayOps.call(fn, context, thisArg, v, ArrayOps.num(k), o))) {
                    ArrayOps.createData(a, to, v, cc)
                    to++
                }
            }
            k++
        }
        return a
    }

    private fun find(context: Context, args: Array<Any?>, fromEnd: Boolean, wantIndex: Boolean): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val fn = ArrayOps.callbackArg(args, if (fromEnd) "findLast" else "find")
        val thisArg = ArrayOps.arg(args, 1)
        var k = if (fromEnd) len - 1 else 0L
        while (if (fromEnd) k >= 0 else k < len) {
            val v = ArrayOps.getIdx(o, k, cc)
            if (Terms.isTruthy(ArrayOps.call(fn, context, thisArg, v, ArrayOps.num(k), o))) {
                return if (wantIndex) ArrayOps.num(k) else v
            }
            if (fromEnd) k-- else k++
        }
        return if (wantIndex) -1 else JsUndefined
    }

    private fun reduce(context: Context, args: Array<Any?>, right: Boolean): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val fn = ArrayOps.callbackArg(args, if (right) "reduceRight" else "reduce")
        var k = if (right) len - 1 else 0L
        fun inRange() = if (right) k >= 0 else k < len
        fun step() {
            if (right) k-- else k++
        }
        var acc: Any?
        if (args.size >= 2) {
            acc = args[1]
        } else {
            var found = false
            acc = JsUndefined
            while (!found && inRange()) {
                if (ArrayOps.hasIdx(o, k)) {
                    found = true
                    acc = ArrayOps.getIdx(o, k, cc)
                }
                step()
            }
            if (!found) throw JsErrorException.typeError("Reduce of empty array with no initial value")
        }
        while (inRange()) {
            if (ArrayOps.hasIdx(o, k)) {
                val v = ArrayOps.getIdx(o, k, cc)
                acc = ArrayOps.call(fn, context, JsUndefined, acc, v, ArrayOps.num(k), o)
            }
            step()
        }
        return acc
    }

    // ---- flat / flatMap

    private fun flatten(
        context: Context, target: ObjectLike, source: ObjectLike, sourceLen: Long, start: Long, depth: Double,
        mapper: JsCallable?, thisArg: Any?,
    ): Long {
        val cc = cc(context)
        var targetIndex = start
        var si = 0L
        while (si < sourceLen) {
            if (ArrayOps.hasIdx(source, si)) {
                var el = ArrayOps.getIdx(source, si, cc)
                if (mapper != null) el = ArrayOps.call(mapper, context, thisArg, el, ArrayOps.num(si), source)
                if (depth > 0 && ArrayOps.isArray(el)) {
                    val eo = ArrayOps.toObj(el)
                    targetIndex = flatten(context, target, eo, ArrayOps.lengthOf(eo, cc), targetIndex, depth - 1, null, JsUndefined)
                } else {
                    if (targetIndex >= ArrayOps.MAX_SAFE) throw JsErrorException.typeError("Invalid array length")
                    ArrayOps.createData(target, targetIndex, el, cc)
                    targetIndex++
                }
            }
            si++
        }
        return targetIndex
    }

    private fun flat(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val d = ArrayOps.arg(args, 0)
        val depth = if (d === JsUndefined) 1.0 else max(ArrayOps.toInteger(d, cc), 0.0)
        val a = ArrayOps.speciesCreate(o, 0, context)
        flatten(context, a, o, len, 0, depth, null, JsUndefined)
        return a
    }

    private fun flatMap(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val fn = ArrayOps.callbackArg(args, "flatMap")
        val a = ArrayOps.speciesCreate(o, 0, context)
        flatten(context, a, o, len, 0, 1.0, fn, ArrayOps.arg(args, 1))
        return a
    }

    // ---- sort and copying variants

    private fun comparatorOf(args: Array<Any?>): JsCallable? {
        val c = ArrayOps.arg(args, 0)
        if (c === JsUndefined) return null
        return c as? JsCallable ?: throw JsErrorException.typeError("The comparison function must be either a function or undefined")
    }

    /** SortCompare (§23.1.3.30.2): `undefined` last, then comparator or UTF-16 string order. */
    private fun sortCompare(context: Context, cmp: JsCallable?, x: Any?, y: Any?): Int {
        val cc = cc(context)
        if (x === JsUndefined) return if (y === JsUndefined) 0 else 1
        if (y === JsUndefined) return -1
        if (cmp != null) {
            val r = ArrayOps.call(cmp, context, JsUndefined, x, y)
            val d = Terms.toNumberCoerce(r, cc).toDouble()
            ArrayOps.ck(cc)
            return if (d < 0) -1 else if (d > 0) 1 else 0
        }
        val xs = stringOf(x, cc)
        val ys = stringOf(y, cc)
        return xs.compareTo(ys)
    }

    /** Stable merge sort; the comparator may throw ([Pending] or a JS error exception). */
    private fun mergeSort(items: MutableList<Any?>, compare: (Any?, Any?) -> Int) {
        if (items.size < 2) return
        val mid = items.size / 2
        val left = ArrayList(items.subList(0, mid))
        val right = ArrayList(items.subList(mid, items.size))
        mergeSort(left, compare)
        mergeSort(right, compare)
        var i = 0
        var j = 0
        var k = 0
        while (i < left.size && j < right.size) {
            if (compare(right[j], left[i]) < 0) items[k++] = right[j++] else items[k++] = left[i++]
        }
        while (i < left.size) items[k++] = left[i++]
        while (j < right.size) items[k++] = right[j++]
    }

    private fun sort(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val cmp = comparatorOf(args)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val items = ArrayList<Any?>()
        var k = 0L
        while (k < len) {
            if (ArrayOps.hasIdx(o, k)) items.add(ArrayOps.getIdx(o, k, cc))
            k++
        }
        mergeSort(items) { a, b -> sortCompare(context, cmp, a, b) }
        for ((j, v) in items.withIndex()) ArrayOps.setIdx(o, j.toLong(), v, cc)
        var j = items.size.toLong()
        while (j < len) {
            if (ArrayOps.hasIdx(o, j)) ArrayOps.deleteIdx(o, j, cc)
            j++
        }
        return o
    }

    private fun toSorted(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val cmp = comparatorOf(args)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val a = JsArray.ofLength(len)
        val items = ArrayList<Any?>()
        var k = 0L
        while (k < len) {
            items.add(ArrayOps.getIdx(o, k, cc))
            k++
        }
        mergeSort(items) { x, y -> sortCompare(context, cmp, x, y) }
        for ((j, v) in items.withIndex()) a.createIndex(j.toLong(), v)
        return a
    }

    private fun toReversed(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val a = JsArray.ofLength(len)
        var k = 0L
        while (k < len) {
            a.createIndex(k, ArrayOps.getIdx(o, len - k - 1, cc))
            k++
        }
        return a
    }

    private fun toSpliced(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val start = ArrayOps.relIndex(ArrayOps.arg(args, 0), len, cc)
        val insertCount = max(args.size - 2, 0)
        val skip = when {
            args.isEmpty() -> 0L
            args.size == 1 -> len - start
            else -> min(max(ArrayOps.toInteger(args[1], cc), 0.0), (len - start).toDouble()).toLong()
        }
        val newLen = len + insertCount - skip
        if (newLen > ArrayOps.MAX_SAFE) throw JsErrorException.typeError("Invalid array length")
        val a = JsArray.ofLength(newLen)
        var i = 0L
        while (i < start) {
            a.createIndex(i, ArrayOps.getIdx(o, i, cc))
            i++
        }
        for (j in 0 until insertCount) a.createIndex(i++, args[j + 2])
        var r = start + skip
        while (i < newLen) {
            a.createIndex(i++, ArrayOps.getIdx(o, r++, cc))
        }
        return a
    }

    private fun withMethod(context: Context, args: Array<Any?>): Any? {
        val cc = cc(context)
        val o = ArrayOps.toObj(context.thisObject)
        val len = ArrayOps.lengthOf(o, cc)
        val rel = ArrayOps.toInteger(ArrayOps.arg(args, 0), cc)
        val actual = if (rel >= 0) rel else len + rel
        if (actual >= len || actual < 0) throw JsErrorException.rangeError("Invalid index")
        val a = JsArray.ofLength(len)
        var k = 0L
        while (k < len) {
            a.createIndex(k, if (k.toDouble() == actual) ArrayOps.arg(args, 1) else ArrayOps.getIdx(o, k, cc))
            k++
        }
        return a
    }
}
