// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.math.ceil
import kotlin.math.floor

/**
 * `Set.prototype` (§24.2.4): `add` / `has` / `delete` / `clear` / `forEach` / `values` (also `keys` and
 * `@@iterator`: the same function object) / `entries`, the `size` accessor, `@@toStringTag` and the ES2025
 * set methods `union` / `intersection` / `difference` / `symmetricDifference` / `isSubsetOf` / `isSupersetOf` /
 * `isDisjointFrom` over a set-like argument (`GetSetRecord`, §24.2.1.2). The set methods build their result
 * directly (never through the user-visible `add`) and read the receiver live, as the spec's index loops do.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsSetPrototype.java.
 * QUIRK Q531 (fixed): upstream set methods re-read the other set-like's `next` on every step, snapshot the receiver
 * (a mutation by `has` was missed), skipped IteratorClose on early exit, and `size` / iteration shared the O(n^2)
 * cursor of Q530; here the spec algorithms run over the live table (J.016).
 */
internal object JsSetPrototype : Prototype(JsObjectPrototype) {

    private val DONE = Any()

    init {
        def("add", 1) { c, a ->
            val s = thisSet(c, "add")
            s.add(ArrayOps.arg(a, 0))
            s
        }
        def("has", 1) { c, a -> thisSet(c, "has").table.has(ArrayOps.arg(a, 0)) }
        def("delete", 1) { c, a -> thisSet(c, "delete").table.remove(ArrayOps.arg(a, 0)) }
        def("clear", 0) { c, _ ->
            thisSet(c, "clear").table.clear()
            JsUndefined
        }
        def("forEach", 1) { c, a -> forEach(c, a) }
        def("values", 0) { c, _ -> JsSetIterator(thisSet(c, "values").table, JsTableIterator.VALUES) }
        installAlias("keys", "values")
        installAlias("@@iterator", "values")
        def("entries", 0) { c, _ -> JsSetIterator(thisSet(c, "entries").table, JsTableIterator.ENTRIES) }
        installAccessor(
            "size",
            JsBuiltinMethod("get size", 0, JsCallable { c, _ -> thisSet(c, "size").table.size }),
            null,
            Attrs.CONFIGURABLE,
        )
        def("union", 1) { c, a -> union(c, a) }
        def("intersection", 1) { c, a -> intersection(c, a) }
        def("difference", 1) { c, a -> difference(c, a) }
        def("symmetricDifference", 1) { c, a -> symmetricDifference(c, a) }
        def("isSubsetOf", 1) { c, a -> isSubsetOf(c, a) }
        def("isSupersetOf", 1) { c, a -> isSupersetOf(c, a) }
        def("isDisjointFrom", 1) { c, a -> isDisjointFrom(c, a) }
        install("@@toStringTag", "Set")
        installConstructor("Set")
    }

    override fun toString(): String = "Set.prototype"

    override fun defaultAttrs(name: String): Int =
        if (name == "@@toStringTag") Attrs.CONFIGURABLE else super.defaultAttrs(name)

    private fun def(name: String, length: Int, body: (Context, Array<Any?>) -> Any?) =
        install(name, length, JsCallable { c, a ->
            try {
                body(c, a)
            } catch (_: Pending) {
                JsUndefined
            }
        })

    private fun thisSet(c: Context, method: String): JsSet =
        c.thisObject as? JsSet ?: throw JsErrorException.typeError("Method Set.prototype.$method called on incompatible receiver")

    private fun forEach(c: Context, a: Array<Any?>): Any? {
        val s = thisSet(c, "forEach")
        val cb = ArrayOps.arg(a, 0) as? JsCallable ?: throw JsErrorException.typeError("Set.prototype.forEach: callback is not a function")
        val thisArg = ArrayOps.arg(a, 1)
        var cursor = s.table.start
        while (true) {
            val e = s.table.nextAfter(cursor) ?: break
            cursor = e
            ArrayOps.call(cb, c, thisArg, e.key, e.key, s)
        }
        return JsUndefined
    }

    //=== set methods (ES2025) =========================================================================================

    /** §24.2.1.2 Set Record: the set-like's object, integer size (may be `Infinity`), `has` and `keys`. */
    private class SetRecord(val obj: ObjectLike, val size: Double, val has: JsCallable, val keys: JsCallable)

    private fun getSetRecord(other: Any?, c: Context): SetRecord {
        if (other !is ObjectLike) throw JsErrorException.typeError("Set method argument is not an object")
        val cc = c as? CoreContext
        val rawSize = ArrayOps.getProp(other, "size", cc)
        val num = Terms.toNumberCoerce(rawSize, cc).toDouble()
        ArrayOps.ck(cc)
        if (num.isNaN()) throw JsErrorException.typeError("Set-like object's size is not a number")
        val intSize = if (num.isInfinite()) num else if (num < 0) ceil(num) else floor(num)
        if (intSize < 0) throw JsErrorException.rangeError("Set-like object's size is negative")
        val has = ArrayOps.getProp(other, "has", cc) as? JsCallable ?: throw JsErrorException.typeError("Set-like object's 'has' is not a function")
        val keys = ArrayOps.getProp(other, "keys", cc) as? JsCallable ?: throw JsErrorException.typeError("Set-like object's 'keys' is not a function")
        return SetRecord(other, intSize + 0.0, has, keys)
    }

    /** `GetIteratorFromMethod` over the set-like's `keys()`: `next` is read once (§7.4.2 GetIteratorDirect). */
    private class KeysIterator(rec: SetRecord, private val c: Context) {
        private val cc = c as? CoreContext
        private val iter: ObjectLike
        private val next: Any?

        init {
            val it = ArrayOps.call(rec.keys, c, rec.obj)
            if (it !is ObjectLike) throw JsErrorException.typeError("keys() result is not an object")
            iter = it
            next = ArrayOps.getProp(it, "next", cc)
        }

        /** Next value, or [DONE]. */
        fun step(): Any? {
            val fn = next as? JsCallable ?: throw JsErrorException.typeError("keys() iterator's next is not a function")
            val res = ArrayOps.call(fn, c, iter)
            if (res !is ObjectLike) throw JsErrorException.typeError("iterator result is not an object")
            if (Terms.isTruthy(ArrayOps.getProp(res, "done", cc))) return DONE
            return ArrayOps.getProp(res, "value", cc)
        }

        /** IteratorClose with a normal completion. */
        fun close() {
            val ret = ArrayOps.getProp(iter, "return", cc)
            if (ret == null || ret === JsUndefined) return
            if (ret !is JsCallable) throw JsErrorException.typeError("iterator 'return' is not a function")
            if (ArrayOps.call(ret, c, iter) !is ObjectLike) throw JsErrorException.typeError("iterator 'return' result is not an object")
        }
    }

    private fun otherHas(rec: SetRecord, value: Any?, c: Context): Boolean = Terms.isTruthy(ArrayOps.call(rec.has, c, rec.obj, value))

    private fun copyOf(s: JsSet): JsSet {
        val r = JsSet()
        for (e in s.table.snapshot()) r.table.put(e.key, e.key)
        return r
    }

    private fun union(c: Context, a: Array<Any?>): Any? {
        val o = thisSet(c, "union")
        val rec = getSetRecord(ArrayOps.arg(a, 0), c)
        val keys = KeysIterator(rec, c)
        val result = copyOf(o)
        while (true) {
            val v = keys.step()
            if (v === DONE) break
            result.add(v)
        }
        return result
    }

    private fun intersection(c: Context, a: Array<Any?>): Any? {
        val o = thisSet(c, "intersection")
        val rec = getSetRecord(ArrayOps.arg(a, 0), c)
        val result = JsSet()
        if (o.table.size <= rec.size) {
            var cursor = o.table.start
            while (true) {
                val e = o.table.nextAfter(cursor) ?: break
                cursor = e
                if (otherHas(rec, e.key, c)) result.add(e.key)
            }
        } else {
            val keys = KeysIterator(rec, c)
            while (true) {
                val v = keys.step()
                if (v === DONE) break
                if (o.table.has(v)) result.add(v)
            }
        }
        return result
    }

    private fun difference(c: Context, a: Array<Any?>): Any? {
        val o = thisSet(c, "difference")
        val rec = getSetRecord(ArrayOps.arg(a, 0), c)
        val result = copyOf(o)
        if (o.table.size <= rec.size) {
            var cursor = o.table.start
            while (true) {
                val e = o.table.nextAfter(cursor) ?: break
                cursor = e
                if (otherHas(rec, e.key, c)) result.table.remove(e.key)
            }
        } else {
            val keys = KeysIterator(rec, c)
            while (true) {
                val v = keys.step()
                if (v === DONE) break
                result.table.remove(v)
            }
        }
        return result
    }

    private fun symmetricDifference(c: Context, a: Array<Any?>): Any? {
        val o = thisSet(c, "symmetricDifference")
        val rec = getSetRecord(ArrayOps.arg(a, 0), c)
        val keys = KeysIterator(rec, c)
        val result = copyOf(o)
        while (true) {
            val v = keys.step()
            if (v === DONE) break
            if (o.table.has(v)) result.table.remove(v) else result.add(v)
        }
        return result
    }

    private fun isSubsetOf(c: Context, a: Array<Any?>): Any? {
        val o = thisSet(c, "isSubsetOf")
        val rec = getSetRecord(ArrayOps.arg(a, 0), c)
        if (o.table.size > rec.size) return false
        var cursor = o.table.start
        while (true) {
            val e = o.table.nextAfter(cursor) ?: break
            cursor = e
            if (!otherHas(rec, e.key, c)) return false
        }
        return true
    }

    private fun isSupersetOf(c: Context, a: Array<Any?>): Any? {
        val o = thisSet(c, "isSupersetOf")
        val rec = getSetRecord(ArrayOps.arg(a, 0), c)
        if (o.table.size < rec.size) return false
        val keys = KeysIterator(rec, c)
        while (true) {
            val v = keys.step()
            if (v === DONE) break
            if (!o.table.has(v)) {
                keys.close()
                return false
            }
        }
        return true
    }

    private fun isDisjointFrom(c: Context, a: Array<Any?>): Any? {
        val o = thisSet(c, "isDisjointFrom")
        val rec = getSetRecord(ArrayOps.arg(a, 0), c)
        if (o.table.size <= rec.size) {
            var cursor = o.table.start
            while (true) {
                val e = o.table.nextAfter(cursor) ?: break
                cursor = e
                if (otherHas(rec, e.key, c)) return false
            }
        } else {
            val keys = KeysIterator(rec, c)
            while (true) {
                val v = keys.step()
                if (v === DONE) break
                if (o.table.has(v)) {
                    keys.close()
                    return false
                }
            }
        }
        return true
    }
}
