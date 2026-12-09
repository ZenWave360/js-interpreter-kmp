// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Prototype of `Error` and its native subclasses (§20.5): one singleton per error type, each with its
 * own `name` and per-engine `constructor`. Chain: `TypeError.prototype` -> `Error.prototype` ->
 * `Object.prototype`. Only [ERROR] installs `message` and `toString`; subclass prototypes inherit them.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsErrorPrototype.java.
 */
internal class JsErrorPrototype private constructor(
    /** Error type name (`Error`, `TypeError`, ...). */
    val typeName: String,
    parent: Prototype,
    isRoot: Boolean,
) : Prototype(parent) {

    init {
        install("name", typeName)
        installConstructor(typeName)
        // QUIRK Q537 (fixed): every NativeError prototype has its own `message` "" (§20.5.6.3.2), not only Error's
        install("message", "")
        if (isRoot) install("toString", 0, JsCallable(::toStringMethod))
    }

    override fun toString(): String = "$typeName.prototype"

    companion object {
        val ERROR = JsErrorPrototype("Error", JsObjectPrototype, true)
        val TYPE_ERROR = JsErrorPrototype("TypeError", ERROR, false)
        val RANGE_ERROR = JsErrorPrototype("RangeError", ERROR, false)
        val SYNTAX_ERROR = JsErrorPrototype("SyntaxError", ERROR, false)
        val REFERENCE_ERROR = JsErrorPrototype("ReferenceError", ERROR, false)
        val URI_ERROR = JsErrorPrototype("URIError", ERROR, false)
        val EVAL_ERROR = JsErrorPrototype("EvalError", ERROR, false)
        val AGGREGATE_ERROR = JsErrorPrototype("AggregateError", ERROR, false)

        /**
         * §20.5.3.4 `Error.prototype.toString`: `name` / `message` read through the receiver (defaults
         * `"Error"` / `""` when undefined), both through ToString (a throwing coercion propagates).
         */
        private fun toStringMethod(context: Context, @Suppress("UNUSED_PARAMETER") args: Array<Any?>): Any? {
            val obj = context.thisObject as? ObjectLike
                ?: throw JsErrorException.typeError("Error.prototype.toString called on non-object")
            val cc = context as? CoreContext
            val name = readToString(obj, "name", "Error", cc) ?: return JsUndefined
            val msg = readToString(obj, "message", "", cc) ?: return JsUndefined
            if (name.isEmpty()) return msg
            if (msg.isEmpty()) return name
            return "$name: $msg"
        }

        /** ToString of [key] read through [obj], [default] when undefined; `null` when a coercion threw (on [cc]). */
        private fun readToString(obj: ObjectLike, key: String, default: String, cc: CoreContext?): String? {
            var v = if (cc != null) obj.getMember(key, obj, cc) else obj.getMember(key)
            if (cc != null && cc.isError()) return null
            // QUIRK Q246 (fixed): a JS null stringifies to "null" (upstream took it as absent)
            if (v == null && !obj.hasProperty(key)) v = JsUndefined
            if (v === JsUndefined) return default
            if (v is ObjectLike && cc != null) {
                v = Terms.toPrimitive(v, "string", cc)
                if (cc.isError()) return null
            }
            return Terms.toStringCoerce(v, cc)
        }

        private fun ObjectLike.hasProperty(name: String): Boolean {
            var o: ObjectLike? = this
            while (o != null) {
                if (o.isOwnProperty(name)) return true
                o = o.prototype
            }
            return false
        }
    }
}
