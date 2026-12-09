// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Anything JS can call. [isConstructable]: whether `new` may target it (user non-arrow functions,
 * [JsFunction] subclasses, built-in constructors opt in). [isExternal]: arguments cross a host
 * boundary and are marshalled first (`undefined` -> `null`; the host bridge, J.017, opts in).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsCallable.java. `JsConstructor` (Java-bridge
 * type marker) dropped (D38).
 */
internal fun interface JsCallable {
    fun call(context: Context, args: Array<Any?>): Any?

    fun isExternal(): Boolean = false

    fun isConstructable(): Boolean = false
}

/**
 * Context-free callable (lambda-style built-ins).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsInvokable.java.
 */
internal fun interface JsInvokable : JsCallable {
    fun invoke(args: Array<Any?>): Any?

    override fun call(context: Context, args: Array<Any?>): Any? = invoke(args)
}

/**
 * Base class of JS function objects: `name`, `length`, the lazily created `prototype` object, the
 * intrinsic attribute defaults of §10.2.4 / §10.2.5. Inherits from `Function.prototype`.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsFunction.java (`JavaCallable` dropped, D38).
 */
internal abstract class JsFunction : JsObject(null, JsFunctionPrototype), JsCallable {

    /** Function `name`; `null` reads as `""`. */
    var name: String? = null

    /** Spec `length` (§10.2.4): expected argument count. */
    var length: Int = 0

    private var functionPrototype: JsObject? = null

    override val isJsFunction: Boolean get() = true

    override fun isConstructable(): Boolean = true

    /** Source text of a user-defined function, `null` for built-ins. */
    open val source: String? get() = null

    override fun toString(): String = source ?: "function ${name ?: ""}() { [native code] }"

    /** The object `new` uses as the instance prototype; created on first access with `constructor` pointing back. */
    fun getFunctionPrototype(): JsObject =
        functionPrototype ?: JsObject().also {
            // QUIRK Q538 (fixed): `constructor` is non-enumerable (§10.2.5 MakeConstructor)
            it.defineOwn("constructor", this, Attrs.WRITABLE or Attrs.CONFIGURABLE)
            functionPrototype = it
        }

    /**
     * `length` / `name`: non-writable, non-enumerable, configurable; `prototype` (user functions):
     * writable only; `constructor`: writable + configurable. Explicitly recorded attributes win.
     */
    override fun getOwnAttrs(name: String): Int {
        if (hasExplicitAttrs(name)) return getAttrs(name)
        return when (name) {
            "length", "name" -> Attrs.CONFIGURABLE
            "prototype" -> Attrs.WRITABLE
            "constructor" -> Attrs.WRITABLE or Attrs.CONFIGURABLE
            else -> super.getOwnAttrs(name)
        }
    }

    override fun resolveOwnIntrinsic(name: String): Any? = when (name) {
        "prototype" -> getFunctionPrototype()
        "name" -> this.name ?: ""
        "length" -> length
        else -> null // `constructor` is inherited from Function.prototype
    }

    /** [resolveOwnIntrinsic] for wrappers delegating to another function. */
    internal fun intrinsic(name: String): Any? = resolveOwnIntrinsic(name)

    override fun ownIntrinsicNames(): Iterable<String> = INTRINSIC_NAMES

    private companion object {
        val INTRINSIC_NAMES = listOf("prototype", "name", "length")
    }
}

/**
 * A built-in method: a callable with spec `name` and `length`, not constructable unless asked.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsBuiltinMethod.java.
 */
internal class JsBuiltinMethod(
    name: String,
    length: Int,
    /** The wrapped built-in: callers identity-check it (e.g. the untampered `Array.prototype[@@iterator]`). */
    val delegate: JsCallable,
) : JsFunction() {
    private var constructable = false

    init {
        this.name = name
        this.length = length
    }

    /** A constructable built-in (`new` allowed). */
    constructor(name: String, length: Int, delegate: JsCallable, constructable: Boolean) : this(name, length, delegate) {
        this.constructable = constructable
    }

    override fun call(context: Context, args: Array<Any?>): Any? = delegate.call(context, args)

    override fun isConstructable(): Boolean = constructable

    /** QUIRK Q511 (fixed): every function had an own `prototype`; a non-constructor built-in has none (§10.3). */
    override fun resolveOwnIntrinsic(name: String): Any? =
        if (name == "prototype" && !constructable) null else super.resolveOwnIntrinsic(name)

    override fun ownIntrinsicNames(): Iterable<String> =
        if (constructable) super.ownIntrinsicNames() else super.ownIntrinsicNames().filter { it != "prototype" }
}

/**
 * Host-facing view of a JS function: return values are converted with [Engine.toJava] (`undefined` ->
 * `null`). Members and intrinsics forward to the wrapped function.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsFunctionWrapper.java.
 */
internal class JsFunctionWrapper(val delegate: JsFunction) : JsFunction() {

    override fun call(context: Context, args: Array<Any?>): Any? = Engine.toJava(delegate.call(context, args))

    override fun isConstructable(): Boolean = delegate.isConstructable()

    override val source: String? get() = delegate.source

    override fun toString(): String = delegate.toString()

    override fun getMember(name: String): Any? = delegate.getMember(name)

    override fun getMember(name: String, receiver: Any?, ctx: CoreContext?): Any? = delegate.getMember(name, receiver, ctx)

    override fun resolveOwnIntrinsic(name: String): Any? = delegate.intrinsic(name)

    override fun putMember(name: String, value: Any?) = delegate.putMember(name, value)
}
