package com.asyncapi.kmp.jsinterpreter.runtime

// Forward stubs for classes owned by later tasks (J.005 needs them to compile). Each is the
// minimal surface the object model uses; the owning task replaces it in place.

/** TODO(J.007): replace with the call context (`Context`). */
internal interface Context

/** TODO(J.007): replace with the real `CoreContext` (scopes, bindings, call info). */
internal open class CoreContext(
    /** `this` of the running call; accessor invocation rebinds it. */
    var thisObject: Any? = null,
    val engine: Engine? = null,
) : Context

/** TODO(J.008): replace with the real `JsCallable`. */
internal fun interface JsCallable {
    fun call(context: Context, args: Array<Any?>): Any?

    fun isConstructable(): Boolean = false
}

/** TODO(J.008): `JsBuiltinMethod` is a `JsFunction` (name, length, delegate) there. */
internal class JsBuiltinMethod(
    val name: String,
    val length: Int,
    val delegate: JsCallable,
) : JsObject(), JsCallable {
    override fun call(context: Context, args: Array<Any?>): Any? = delegate.call(context, args)
}

/** TODO(J.008): accessor invocation lives in the interpreter. */
internal object Interpreter {
    private val EMPTY_ARGS = arrayOf<Any?>()

    /** Invokes an accessor getter with `this` bound to [thisObj]. */
    fun invokeGetter(getter: JsCallable, thisObj: Any?, context: CoreContext): Any? {
        val saved = context.thisObject
        context.thisObject = thisObj
        try {
            return getter.call(context, EMPTY_ARGS)
        } finally {
            context.thisObject = saved
        }
    }

    /** Invokes an accessor setter with `this` bound to [thisObj]. */
    fun invokeSetter(setter: JsCallable, thisObj: Any?, value: Any?, context: CoreContext) {
        val saved = context.thisObject
        context.thisObject = thisObj
        try {
            setter.call(context, arrayOf(value))
        } finally {
            context.thisObject = saved
        }
    }
}

/** TODO(J.009): replace with the real error hierarchy (`JsError` payload, error prototypes). */
internal class JsErrorException(val errorName: String, message: String) : RuntimeException(message) {
    companion object {
        fun error(message: String) = JsErrorException("Error", message)
        fun typeError(message: String) = JsErrorException("TypeError", message)
        fun rangeError(message: String) = JsErrorException("RangeError", message)
    }
}

/**
 * TODO(J.009): replace with the real engine. Only what [Prototype] needs: the per-engine overlay of
 * user properties on built-in prototypes, the numeric-key pollution flag, constructor registry.
 *
 * Upstream `Engine.current()` is a thread-local; the real engine must make [current] safe for
 * concurrent engines (expect/actual) when it replaces this.
 */
internal class Engine {
    var numericPropPolluted: Boolean = false

    private var protoUserProps: LinkedHashMap<Prototype, LinkedHashMap<String, PropertySlot>>? = null

    /** Per-engine user-property overlay for [proto]; `null` when absent and [create] is false. */
    fun protoUserProps(proto: Prototype, create: Boolean): LinkedHashMap<String, PropertySlot>? {
        var all = protoUserProps
        if (all == null) {
            if (!create) return null
            all = LinkedHashMap()
            protoUserProps = all
        }
        var map = all[proto]
        if (map == null && create) {
            map = LinkedHashMap()
            all[proto] = map
        }
        return map
    }

    /** TODO(J.009): this engine's built-in constructor registered as global [name]. */
    fun builtinConstructor(name: String): Any? = null

    companion object {
        /** The engine currently executing JS, `null` outside JS execution. */
        var current: Engine? = null
            private set

        /** Makes [engine] current; returns the previous one, which the caller restores via [exit]. */
        fun enter(engine: Engine?): Engine? {
            val prev = current
            current = engine
            return prev
        }

        fun exit(prev: Engine?) {
            current = prev
        }
    }
}

/**
 * TODO(J.010): replace with the real `Symbol` value. Compared by identity (no `equals`).
 */
internal class JsSymbol(val description: String?) {
    override fun toString(): String = "Symbol(${description ?: ""})"
}

/** TODO(J.010): `Object.prototype` with its built-in methods. */
internal object JsObjectPrototype : Prototype(null)

/** TODO(J.013): `StringUtils.formatJson` (JSON text of a host map); used by [SimpleObject.jsToString]. */
internal object StringUtils {
    fun formatJson(value: Any?): String =
        throw NotImplementedError("JSON formatting lands with J.013")
}
