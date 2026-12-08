package io.zenwave360.js.runtime

import io.zenwave360.js.parser.Node

// Forward stubs for classes owned by later tasks (J.005-J.007 need them to compile). Each is the
// minimal surface the object model uses; the owning task replaces it in place.

/**
 * TODO(J.009): replace with the real `ContextRoot` (lazy built-in globals, `JsGlobalThis`, console).
 * Stub: the engine's shared store, `this` = undefined, no built-ins.
 */
internal class ContextRoot(override val engine: Engine) : Context {
    /** Single shared store, same instance as the engine's. */
    val bindings: BindingsStore get() = engine.bindings

    /** Bumped per top-level eval (REPL re-declaration of top-level let/const). */
    var evalId: Short = 0

    override val thisObject: Any? get() = JsUndefined

    /** TODO(J.009): lazily realizes built-in globals (cached hidden). */
    fun resolveOrInit(key: String): BindingSlot? = bindings.getSlot(key)

    override val parentContext: Context? get() = null
    override val scope: ContextScope get() = ContextScope.ROOT
    override val depth: Int get() = -1
    override val node: Node? get() = null
    override val path: String get() = "ROOT"
    override val iteration: Int get() = -1
    override val callInfo: CallInfo? get() = null
    override val callArgs: Array<Any?>? get() = null
    override val returnValue: Any? get() = null
    override val errorThrown: Any? get() = null
    override val exitType: ExitType? get() = null

    override fun toString(): String = "ROOT"
}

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
    override val isJsFunction: Boolean get() = true

    override fun call(context: Context, args: Array<Any?>): Any? = delegate.call(context, args)
}

/** TODO(J.008): raw invokable (lambda-style built-ins: `parseInt`, `eval`, ...). */
internal fun interface JsInvokable {
    fun invoke(context: Context, args: Array<Any?>): Any?
}

/** TODO(J.008): replace with the real `JsFunction` (name, length, prototype, `call`/`apply`/`bind`). */
internal abstract class JsFunction : JsObject(), JsCallable {
    override val isJsFunction: Boolean get() = true

    /** Function `name`; anonymous ones get the binding name on first binding (`CoreContext.declare`). */
    var name: String? = null
}

/** TODO(J.008): accessor invocation and AST evaluation live in the interpreter. */
internal object Interpreter {
    /** TODO(J.008): evaluates [node] in [context]; `null` on abrupt completion (see `isStopped`). */
    fun eval(node: Node, context: CoreContext): Any? = throw NotImplementedError("J.008: interpreter")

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
        fun referenceError(message: String) = JsErrorException("ReferenceError", message)
        fun syntaxError(message: String) = JsErrorException("SyntaxError", message)

        /** TDZ access (upstream subclass `Uninitialized`). */
        fun uninitialized(name: String) = referenceError("cannot access '$name' before initialization")

        /** TODO(J.009): "<source> is not a function" for a call target. */
        fun notAFunction(node: Node) = typeError("${node.text} is not a function")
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

    /** The global bindings store (shared with the root context). */
    val bindings: BindingsStore = BindingsStore()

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
        /** TODO(J.017): JS -> host conversion of a binding value (stub: `undefined` -> `null`). */
        fun toJava(value: Any?): Any? = if (value === JsUndefined) null else value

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

    companion object {
        /**
         * TODO(J.010): the minted symbol [key] denotes, `null` when [key] is not a symbol or a
         * well-known one (string-keyed `@@name` stand-ins). The stub has no well-known symbols.
         */
        fun keyedBy(key: Any?): JsSymbol? = key as? JsSymbol
    }
}

/**
 * TODO(J.011): replace with the real `JsArray` (holes, dense/sparse storage, descriptors, `length`
 * semantics, `List` implementation). Stub = list-backed view with the surface [PropertyAccess] needs.
 */
internal open class JsArray(val list: MutableList<Any?> = ArrayList()) : ObjectLike {
    override fun getMember(name: String): Any? = resolveOwnIntrinsic(name)

    override fun putMember(name: String, value: Any?) {}

    override fun removeMember(name: String) {}

    override fun toMap(): Map<String, Any?> = LinkedHashMap<String, Any?>().also { m ->
        for (i in list.indices) if (list[i] !== HOLE) m[i.toString()] = list[i]
    }

    val size: Int get() = list.size

    fun getOwnSlot(name: String): PropertySlot? = null

    fun resolveOwnIntrinsic(name: String): Any? {
        if (name == "length") return list.size
        val i = parseArrayIndex(name)
        if (i in 0 until list.size) return list[i.toInt()].takeIf { it !== HOLE }
        return null
    }

    fun hasOwnIndexedSlot(index: Long): Boolean = index in 0 until list.size && list[index.toInt()] !== HOLE

    fun hasIndexedDescriptor(index: Int): Boolean = false

    fun getIndexedValue(index: Int, receiver: Any?, ctx: CoreContext?): Any? =
        if (index < list.size) unwrapHole(list[index]) else JsUndefined

    /** Guard against absurd dense padding (`a[4294967294] = 1`). */
    fun checkDensePad(index: Int) {}

    fun handleLengthAssign(value: Any?, ctx: CoreContext?): Unit =
        throw NotImplementedError("J.011: array length assignment")

    fun jsEntries(ctx: CoreContext?): Iterable<KeyValue> {
        val out = ArrayList<KeyValue>()
        for (i in list.indices) if (list[i] !== HOLE) out.add(KeyValue(this, out.size, i.toString(), list[i]))
        return out
    }

    companion object {
        /** Sentinel for an absent element. */
        val HOLE: Any = object {
            override fun toString(): String = "<<hole>>"
        }

        fun unwrapHole(v: Any?): Any? = if (v === HOLE) JsUndefined else v
    }
}

/** TODO(J.012): replace with the real boxed `String` (prototype, `length`, index properties). */
internal class JsString(val value: String) : JsObject(), JsPrimitive {
    override val jsValue: Any? get() = value

    override fun toString(): String = value
}

/** TODO(J.012): replace with the real boxed `Number`. */
internal class JsNumber(val value: Number) : JsObject(), JsPrimitive {
    override val jsValue: Any? get() = value

    override fun toString(): String = Terms.numberToString(value)
}

/** TODO(J.012): replace with the real boxed `Boolean`. */
internal class JsBoolean(val value: Boolean) : JsObject(), JsPrimitive {
    override val jsValue: Any? get() = value

    override fun toString(): String = value.toString()
}

/** TODO(J.010): `Object.prototype` with its built-in methods. */
internal object JsObjectPrototype : Prototype(null)

/** TODO(J.013): `StringUtils.formatJson` (JSON text of a host map); used by [SimpleObject.jsToString]. */
internal object StringUtils {
    fun formatJson(value: Any?): String =
        throw NotImplementedError("JSON formatting lands with J.013")
}
