// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/** Property attribute bits. Upstream: PropertySlot.java constants. */
internal object Attrs {
    /** Writable (data descriptors only). */
    const val WRITABLE: Int = 0b0001

    /** Enumerable. */
    const val ENUMERABLE: Int = 0b0010

    /** Configurable. */
    const val CONFIGURABLE: Int = 0b0100

    /** Install-time intrinsic (vs user-set). Informational. */
    const val INTRINSIC: Int = 0b1000

    /** Default for new own properties: writable, enumerable, configurable. */
    const val DEFAULT: Int = WRITABLE or ENUMERABLE or CONFIGURABLE
}

/**
 * One own property: name, attribute bits, tombstone flag. A [tombstoned] slot shadows an intrinsic /
 * built-in entry deleted by the user: it stays in the owning map so lookups skip the intrinsic and
 * fall through to the prototype chain.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/PropertySlot.java.
 */
internal sealed class PropertySlot(val name: String) {

    open var attrs: Int = Attrs.DEFAULT

    var tombstoned: Boolean = false

    val isWritable: Boolean get() = (attrs and Attrs.WRITABLE) != 0

    val isEnumerable: Boolean get() = (attrs and Attrs.ENUMERABLE) != 0

    val isConfigurable: Boolean get() = (attrs and Attrs.CONFIGURABLE) != 0

    val isIntrinsic: Boolean get() = (attrs and Attrs.INTRINSIC) != 0

    abstract val isAccessor: Boolean

    /** Effective value: stored value, or the getter's result (`undefined` without getter/context). */
    abstract fun read(receiver: Any?, ctx: CoreContext?): Any?

    /** Stores the value if writable / invokes the setter. Rejection: no-op, or TypeError when [strict]. */
    abstract fun write(receiver: Any?, newValue: Any?, ctx: CoreContext?, strict: Boolean)

    // No value in toString: slot values are graph nodes and may be cyclic.
    override fun toString(): String = name
}

/** Data property. Upstream: karate-js/src/main/java/io/karatelabs/js/DataSlot.java. */
internal open class DataSlot(name: String, value: Any? = null) : PropertySlot(name) {

    open var value: Any? = value

    override val isAccessor: Boolean get() = false

    override fun read(receiver: Any?, ctx: CoreContext?): Any? = value

    override fun write(receiver: Any?, newValue: Any?, ctx: CoreContext?, strict: Boolean) {
        if (!isWritable) {
            if (strict) throw JsErrorException.typeError("Cannot assign to read only property '$name'")
            return
        }
        value = newValue
    }
}

/** Accessor property. Upstream: karate-js/src/main/java/io/karatelabs/js/AccessorSlot.java. */
internal class AccessorSlot(
    name: String,
    var getter: JsCallable? = null,
    var setter: JsCallable? = null,
) : PropertySlot(name) {

    override val isAccessor: Boolean get() = true

    override fun read(receiver: Any?, ctx: CoreContext?): Any? {
        val g = getter
        if (g == null || ctx == null) return JsUndefined
        return Interpreter.invokeGetter(g, receiver, ctx)
    }

    override fun write(receiver: Any?, newValue: Any?, ctx: CoreContext?, strict: Boolean) {
        val s = setter
        if (s == null) {
            if (strict) throw JsErrorException.typeError("Cannot set property '$name' which has only a getter")
            return
        }
        if (ctx != null) Interpreter.invokeSetter(s, receiver, newValue, ctx)
    }
}
