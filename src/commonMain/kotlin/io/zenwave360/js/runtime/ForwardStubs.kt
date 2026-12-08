package io.zenwave360.js.runtime

import io.zenwave360.js.parser.JsParser
import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.ParserException
import io.zenwave360.js.parser.Source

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

    /**
     * TODO(J.009): lazily realizes built-in globals (cached hidden). Stub: only `undefined`, `NaN`,
     * `Infinity`.
     */
    fun resolveOrInit(key: String): BindingSlot? {
        bindings.getSlot(key)?.let { return it }
        val v: Any? = when (key) {
            "undefined" -> JsUndefined
            "NaN" -> Double.NaN
            "Infinity" -> Double.POSITIVE_INFINITY
            else -> return null
        }
        bindings.putHidden(key, v)
        return bindings.getSlot(key)
    }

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

/** TODO(J.009): replace with the real error hierarchy (`JsError` payload, error prototypes). */
internal class JsErrorException(val errorName: String, message: String) : RuntimeException(message) {

    /** TODO(J.009): the JS-visible error object (`JsError` with the right prototype). Stub: `{name, message}`. */
    val payload: JsObject by lazy {
        JsObject().also {
            it.putMember("name", errorName)
            it.putMember("message", message ?: "")
        }
    }

    companion object {
        /** A host throwable as a generic `Error`. */
        fun wrap(t: Throwable): JsErrorException = JsErrorException("Error", t.message ?: (t::class.simpleName ?: "error"))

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

    /** The root context (shared global store). */
    val root: ContextRoot by lazy { ContextRoot(this) }

    /** TODO(J.009): replace with the real `eval` (budget, evalWith, host conversion). Parses and evaluates [text]. */
    fun eval(text: String): Any? = eval(JsParser(Source(text)).parse())

    fun eval(program: Node): Any? = toJava(evalRaw(program))

    /** The raw JS result (no host conversion). */
    fun evalRaw(program: Node): Any? {
        root.evalId++
        val context = CoreContext(root, null, 0, program, ContextScope.GLOBAL, bindings)
        val prev = enter(this)
        try {
            return Interpreter.eval(program, context)
        } catch (e: Exception) {
            if (e is EngineException || e is ParserException || e is FlowControlSignal) throw e
            throw EngineException(e.message ?: (e::class.simpleName ?: "error"), e, (e as? JsErrorException)?.errorName, e.message)
        } finally {
            exit(prev)
        }
    }

    companion object {
        /**
         * TODO(J.017): JS -> host conversion of a value: `undefined` -> `null`, boxed primitives
         * unwrapped, functions wrapped so their results convert too (an existing wrapper as is).
         */
        fun toJava(value: Any?): Any? = when (value) {
            JsUndefined -> null
            is JsPrimitive -> value.jsValue
            is JsFunctionWrapper -> value
            is JsFunction -> JsFunctionWrapper(value)
            else -> value
        }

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
        // TODO(J.011): inherited from Array.prototype
        if (name == IterUtils.SYMBOL_ITERATOR) return ARRAY_ITERATOR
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

        private val ARRAY_ITERATOR = JsBuiltinMethod("[Symbol.iterator]", 0, IterUtils.SYMBOL_ITERATOR_METHOD)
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

/** TODO(J.010): `Function.prototype` (`call`, `apply`, `bind`, `toString`, ...). */
internal object JsFunctionPrototype : Prototype(JsObjectPrototype)

/**
 * TODO(J.009): replace with the real host-facing exception (source name, line, column; J.019). An
 * uncaught JS error: [jsErrorName] / [jsMessage] are the JS-side `name` / `message`; an authored
 * `throw` keeps its [thrownValue] and 1-based [throwLine].
 */
internal class EngineException(
    message: String,
    cause: Throwable? = null,
    val jsErrorName: String? = null,
    val jsMessage: String? = null,
    val authoredThrow: Boolean = false,
    val thrownValue: Any? = null,
    val throwLine: Int = 0,
) : RuntimeException(message, cause)

/** True when [t] is the platform's stack-overflow error (JVM `StackOverflowError`, JS `RangeError`). */
internal expect fun isStackOverflow(t: Throwable): Boolean

/** TODO(J.013): `StringUtils.formatJson` (JSON text of a host map); used by [SimpleObject.jsToString]. */
internal object StringUtils {
    fun formatJson(value: Any?): String =
        throw NotImplementedError("JSON formatting lands with J.013")
}
