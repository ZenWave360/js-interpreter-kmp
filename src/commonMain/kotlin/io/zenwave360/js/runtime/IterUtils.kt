// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Spec-style values iterator ([IterUtils.getIterator]): for-of, spread, destructuring, `Array.from`.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsIterator.java.
 */
internal interface JsIterator : Iterator<Any?> {

    /**
     * IteratorClose (§7.4.6) when iteration ends before exhaustion. With [dueToError] the surrounding
     * completion is already a throw: `return`'s result and errors are discarded. Built-in iterators have
     * no observable `return` (no-op).
     */
    fun close(context: Context, dueToError: Boolean) {}
}

/**
 * The iteration protocol seam (§7.4): built-in iterables (arrays, host lists, strings) take fast paths;
 * other objects go through `obj[@@iterator]()` and `.next()` / `{value, done}`. The string key
 * [SYMBOL_ITERATOR] stands in for `Symbol.iterator`.
 *
 * Errors thrown by user code (`throw` in `next()`, a getter) arrive as the context's cooperative THROW
 * completion: iterators then report exhausted so callers unwind with the error still pending.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/IterUtils.java. Dropped: Java native arrays
 * (D38).
 */
internal object IterUtils {

    /** Stand-in key for `Symbol.iterator`. */
    const val SYMBOL_ITERATOR: String = "@@iterator"

    private val EMPTY_ARGS = arrayOf<Any?>()

    /**
     * The shared `@@iterator` implementation of built-in iterable prototypes: iterates `this` via
     * [getIterator] and wraps it as an iterator object.
     */
    val SYMBOL_ITERATOR_METHOD: JsCallable = JsCallable { ctx, _ -> toIteratorObject(getIterator(ctx.thisObject, ctx)) }

    /** GetIterator (§7.4.1): TypeError when [source] is not iterable. */
    fun getIterator(source: Any?, context: Context): JsIterator =
        tryGetIterator(source, context) ?: throw JsErrorException.typeError("${describe(source)} is not iterable")

    /** [getIterator] returning `null` for a non-iterable. */
    fun tryGetIterator(source: Any?, context: Context): JsIterator? {
        if (source == null || source === JsUndefined) return null
        if (source is JsArray) {
            // the dense fast path only while the untampered built-in @@iterator still resolves
            val fn = readMember(source, SYMBOL_ITERATOR, context)
            if (fn is JsBuiltinMethod && (fn.delegate === SYMBOL_ITERATOR_METHOD || fn.delegate === JsArrayPrototype.VALUES)) {
                return source.valuesIterator(context as? CoreContext)
            }
            if (isJsErrored(context)) return EXHAUSTED // a throwing @@iterator getter propagates
            if (fn is JsCallable) return userIterator(fn, source, context)
            return null // deleted / non-callable
        }
        if (source is JsString) return stringIterator(source.value)
        if (source is String) return stringIterator(source)
        if (source is List<*>) return listIterator(source)
        if (source is ObjectLike) {
            val iteratorFn = readMember(source, SYMBOL_ITERATOR, context)
            if (isJsErrored(context)) return EXHAUSTED
            if (iteratorFn is JsCallable) return userIterator(iteratorFn, source, context)
        }
        return null
    }

    fun isIterable(source: Any?, context: Context): Boolean = tryGetIterator(source, context) != null

    /**
     * GetIteratorFromMethod: calls [factory] with [receiver] as `this`. Lenient: a result without a
     * callable `next` is iterated through [getIterator] (built-ins may return lists).
     */
    fun iteratorFromCallable(factory: JsCallable, receiver: ObjectLike, context: Context): JsIterator {
        val result = callWithThis(factory, receiver, context)
        if (result == null || result === JsUndefined) throw JsErrorException.typeError("Result of iterator method is not an object")
        if (result is ObjectLike && result.getMember("next") is JsCallable) return IteratorObjectWalker(result, context)
        return getIterator(result, context)
    }

    /** Wraps [iter] as a user-visible iterator object (`next()` -> `{value, done}`, `@@iterator` returns itself). */
    fun toIteratorObject(iter: JsIterator): JsObject {
        val result = JsObject()
        result.putMember("next", JsCallable { _, _ ->
            val step = JsObject()
            if (iter.hasNext()) {
                step.putMember("value", iter.next())
                step.putMember("done", false)
            } else {
                step.putMember("value", JsUndefined)
                step.putMember("done", true)
            }
            step
        })
        result.putMember(SYMBOL_ITERATOR, JsCallable { _, _ -> result })
        return result
    }

    //=== built-in fast paths ==========================================================================================

    fun listIterator(list: List<Any?>): JsIterator = object : JsIterator {
        var i = 0

        override fun hasNext(): Boolean = i < list.size

        override fun next(): Any? {
            if (i >= list.size) throw NoSuchElementException()
            // holes read as undefined (`[...[1,,3]]`)
            return JsArray.unwrapHole(list[i++])
        }
    }

    /** By code point (§22.1.5.1): a surrogate pair is one element. */
    internal fun stringIterator(text: String): JsIterator = object : JsIterator {
        var i = 0

        override fun hasNext(): Boolean = i < text.length

        override fun next(): Any? {
            if (i >= text.length) throw NoSuchElementException()
            val start = i
            i += if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
            return text.substring(start, i)
        }
    }

    private val EXHAUSTED: JsIterator = object : JsIterator {
        override fun hasNext(): Boolean = false

        override fun next(): Any? = throw NoSuchElementException()
    }

    //=== user iterators ===============================================================================================

    private fun userIterator(iteratorFn: JsCallable, receiver: ObjectLike, context: Context): JsIterator {
        val iter = callWithThis(iteratorFn, receiver, context)
        // a throw inside @@iterator wins over the not-an-object TypeError
        if (isJsErrored(context)) return EXHAUSTED
        if (iter !is ObjectLike) throw JsErrorException.typeError("Result of the Symbol.iterator method is not an object")
        return UserIterator(iter, context)
    }

    /** Walks an iterator object's `next()`. */
    private open class IteratorObjectWalker(val iterObj: ObjectLike, val context: Context) : JsIterator {
        private var pending: Any? = null
        private var fetched = false
        var done = false

        private fun fetch() {
            if (fetched || done) return
            val nextFn = iterObj.getMember("next") as? JsCallable
                ?: throw JsErrorException.typeError("iterator.next is not a function")
            val step = callWithThis(nextFn, iterObj, context)
            if (isJsErrored(context)) {
                done = true
                return
            }
            if (step !is ObjectLike) throw JsErrorException.typeError("iterator result is not an object")
            if (Terms.isTruthy(readMember(step, "done", context))) {
                done = true
                return
            }
            if (isJsErrored(context)) {
                done = true
                return
            }
            var v = readMember(step, "value", context)
            // an absent `value` reads as undefined (GetV): a destructuring default fires on undefined only
            if (v == null && !hasProperty(step, "value")) v = JsUndefined
            if (isJsErrored(context)) {
                done = true
                return
            }
            pending = v
            fetched = true
        }

        override fun hasNext(): Boolean {
            fetch()
            return !done
        }

        override fun next(): Any? {
            fetch()
            if (done) throw NoSuchElementException()
            fetched = false
            val v = pending
            pending = null
            return v
        }
    }

    private class UserIterator(iterObj: ObjectLike, context: Context) : IteratorObjectWalker(iterObj, context) {

        override fun close(context: Context, dueToError: Boolean) {
            // [[done]]: IteratorClose is a no-op; marking it makes a second close one too
            if (done) return
            done = true
            // park the in-flight throw (the completion that triggered this close) so the checks below
            // only see errors raised by `return`; on dueToError it is restored and wins
            val cc = context as? CoreContext
            val hadError = cc != null && cc.isError()
            val savedError = if (hadError) cc!!.errorThrown else null
            if (hadError) cc!!.reset()
            try {
                val retFn = readMember(iterObj, "return", context)
                if (isJsErrored(context)) {
                    if (dueToError) clearError(context) // throwing `return` getter, discarded
                    return
                }
                if (retFn == null || retFn === JsUndefined) return
                if (retFn !is JsCallable) {
                    if (dueToError) return
                    throw JsErrorException.typeError("iterator 'return' is not a function")
                }
                val result = callWithThis(retFn, iterObj, context)
                if (isJsErrored(context)) {
                    if (dueToError) clearError(context) // return() threw: discarded
                    return // else its throw propagates
                }
                if (!dueToError && result !is ObjectLike) {
                    throw JsErrorException.typeError("iterator 'return' result is not an object")
                }
            } finally {
                if (hadError) cc!!.stopAndThrow(savedError) // the original completion wins
            }
        }
    }

    //=== helpers ======================================================================================================

    /** Calls [fn] with `this` = [receiver] on [context] (no args). */
    private fun callWithThis(fn: JsCallable, receiver: ObjectLike, context: Context): Any? {
        if (context is CoreContext) {
            val saved = context.thisObject
            context.thisObject = receiver
            try {
                return fn.call(context, EMPTY_ARGS)
            } finally {
                context.thisObject = saved
            }
        }
        return fn.call(context, EMPTY_ARGS)
    }

    private fun clearError(ctx: Context) {
        if (ctx is CoreContext && ctx.isError()) ctx.reset()
    }

    private fun isJsErrored(context: Context): Boolean = context is CoreContext && context.isError()

    /** True when [name] exists anywhere on [obj]'s prototype chain. */
    private fun hasProperty(obj: ObjectLike, name: String): Boolean {
        var o: ObjectLike? = obj
        while (o != null) {
            if (o.isOwnProperty(name)) return true
            o = o.prototype
        }
        return false
    }

    /** Receiver-aware read: an accessor runs its getter. */
    private fun readMember(obj: ObjectLike, name: String, context: Context): Any? = obj.getMember(name, obj, context as? CoreContext)

    private fun describe(source: Any?): String = when {
        source == null -> "null"
        source === JsUndefined -> "undefined"
        else -> Terms.toStringCoerce(source, null)
    }
}
