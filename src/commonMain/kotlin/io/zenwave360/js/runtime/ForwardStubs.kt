package io.zenwave360.js.runtime

// Forward stubs for classes owned by later tasks (J.005-J.007 need them to compile). Each is the
// minimal surface the object model uses; the owning task replaces it in place.

/**
 * TODO(J.014): `RegExp` hooks for `String.prototype.{match, matchAll, search, split, replace, replaceAll}`;
 * J.014 replaces this in place (`create` = RegExpCreate, `isRegExpObject` = the `[[RegExpMatcher]]` slot
 * check of IsRegExp).
 */
internal object RegExpStub {
    fun create(pattern: Any?, flags: Any?, context: Context): Any? =
        throw JsErrorException.typeError("RegExp is not available yet (J.014)")

    fun isRegExpObject(value: Any?): Boolean = false
}

/** True when [t] is the platform's stack-overflow error (JVM `StackOverflowError`, JS `RangeError`). */
internal expect fun isStackOverflow(t: Throwable): Boolean

/** TODO(J.013): `StringUtils.formatJson` (JSON text of a host map); used by [SimpleObject.jsToString]. */
internal object StringUtils {
    fun formatJson(value: Any?): String =
        throw NotImplementedError("JSON formatting lands with J.013")
}
