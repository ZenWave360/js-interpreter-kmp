package io.zenwave360.js.runtime

// Forward stubs for classes owned by later tasks (J.005-J.007 need them to compile). Each is the
// minimal surface the object model uses; the owning task replaces it in place.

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

/** True when [t] is the platform's stack-overflow error (JVM `StackOverflowError`, JS `RangeError`). */
internal expect fun isStackOverflow(t: Throwable): Boolean

/** TODO(J.013): `StringUtils.formatJson` (JSON text of a host map); used by [SimpleObject.jsToString]. */
internal object StringUtils {
    fun formatJson(value: Any?): String =
        throw NotImplementedError("JSON formatting lands with J.013")
}
