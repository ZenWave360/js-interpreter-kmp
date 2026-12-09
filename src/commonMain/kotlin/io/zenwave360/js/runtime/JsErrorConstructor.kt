// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Constructor of `Error` and its native subclasses (§20.5), one instance per error type per engine
 * ([ContextRoot.builtinConstructor]). Call and construct forms are identical (§20.5.1.1 step 1).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsErrorConstructor.java.
 */
internal class JsErrorConstructor(val errorPrototype: JsErrorPrototype, length: Int) : JsFunction() {

    init {
        this.name = errorPrototype.typeName
        this.length = length
        defineOwn("prototype", errorPrototype, Attrs.INTRINSIC)
        if (errorPrototype === JsErrorPrototype.ERROR) {
            // ES2026 `Error.isError` (§20.5.2.1): has an [[ErrorData]] slot
            defineOwn("isError", JsBuiltinMethod("isError", 1) { _, args -> args.isNotEmpty() && args[0] is JsError }, Attrs.WRITABLE or Attrs.CONFIGURABLE)
        }
    }

    override fun call(context: Context, args: Array<Any?>): Any? {
        if (errorPrototype === JsErrorPrototype.AGGREGATE_ERROR) return constructAggregate(context, args)
        val cc = context as? CoreContext
        var message: String? = null
        // QUIRK Q246 (fixed): only undefined means "no message" (upstream also skipped null)
        if (args.isNotEmpty() && args[0] !== JsUndefined) {
            message = toMessageString(args[0], cc) ?: return JsUndefined
        }
        val instance = JsError(errorPrototype)
        if (message != null) instance.defineOwn("message", message, MESSAGE_ATTRS)
        instance.captureStack(cc)
        if (!installCauseFromOptions(instance, args, 1, cc)) return JsUndefined
        return instance
    }

    /** `AggregateError(errors, message?, options?)` (§20.5.7.1.1): `errors` iterated into an own array. */
    private fun constructAggregate(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val errorsArg = if (args.isNotEmpty()) args[0] else JsUndefined
        // QUIRK Q246 (fixed): §20.5.7.1.1 order, message and cause before the iteration
        var message: String? = null
        if (args.size > 1 && args[1] !== JsUndefined) {
            message = toMessageString(args[1], cc) ?: return JsUndefined
        }
        val instance = JsError(errorPrototype)
        if (message != null) instance.defineOwn("message", message, MESSAGE_ATTRS)
        instance.captureStack(cc)
        if (!installCauseFromOptions(instance, args, 2, cc)) return JsUndefined
        val collected = ArrayList<Any?>()
        val iter = IterUtils.getIterator(errorsArg, context)
        while (iter.hasNext()) {
            collected.add(iter.next())
            if (cc != null && cc.isError()) return JsUndefined
        }
        instance.defineOwn("errors", JsArray(collected), MESSAGE_ATTRS)
        return instance
    }

    private companion object {
        const val MESSAGE_ATTRS = Attrs.WRITABLE or Attrs.CONFIGURABLE

        /** ToString of the message argument; objects via ToPrimitive(string). `null` when it threw (on [cc]). */
        fun toMessageString(value: Any?, cc: CoreContext?): String? {
            var v = value
            if (v is ObjectLike && cc != null) {
                v = Terms.toPrimitive(v, "string", cc)
                if (cc.isError()) return null
            }
            return Terms.toStringCoerce(v, cc)
        }

        /**
         * §20.5.8.1 InstallErrorCause: when `options` is an object that HAS (own or inherited) `cause`, its
         * value becomes a non-enumerable own `cause`. `false` when reading it threw (on [cc]).
         */
        fun installCauseFromOptions(instance: JsError, args: Array<Any?>, optionsIndex: Int, cc: CoreContext?): Boolean {
            if (args.size <= optionsIndex) return true
            val opts = args[optionsIndex] as? ObjectLike ?: return true
            var o: ObjectLike? = opts
            var has = false
            while (o != null && !has) {
                has = o.isOwnProperty("cause")
                o = o.prototype
            }
            if (!has) return true
            val causeVal = if (cc != null) opts.getMember("cause", opts, cc) else opts.getMember("cause")
            if (cc != null && cc.isError()) return false
            instance.defineOwn("cause", causeVal, MESSAGE_ATTRS)
            return true
        }
    }
}
