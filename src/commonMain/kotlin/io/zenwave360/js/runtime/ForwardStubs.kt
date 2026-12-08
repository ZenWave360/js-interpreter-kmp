package io.zenwave360.js.runtime

// Forward stubs for classes owned by later tasks (J.005-J.007 need them to compile). Each is the
// minimal surface the object model uses; the owning task replaces it in place.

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

/** True when [t] is the platform's stack-overflow error (JVM `StackOverflowError`, JS `RangeError`). */
internal expect fun isStackOverflow(t: Throwable): Boolean

/** TODO(J.013): `StringUtils.formatJson` (JSON text of a host map); used by [SimpleObject.jsToString]. */
internal object StringUtils {
    fun formatJson(value: Any?): String =
        throw NotImplementedError("JSON formatting lands with J.013")
}
