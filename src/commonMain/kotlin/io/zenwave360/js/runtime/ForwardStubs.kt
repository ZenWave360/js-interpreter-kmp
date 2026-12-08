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

/**
 * JSON text of a host value (maps, lists, engine objects): compact or two-space pretty; a cycle renders
 * as `"[Circular]"`, functions and `undefined` are omitted from objects (`null` in arrays and at the root).
 * No `toJSON` / replacer (no engine context); used by [SimpleObject.jsToString].
 *
 * Upstream: karate-js `StringUtils.formatJson` (karate-core common), reduced to what the engine needs.
 */
internal object StringUtils {
    fun formatJson(value: Any?, pretty: Boolean = false): String =
        JsonStringifier(null, null, null, if (pretty) "  " else "", "[Circular]").serialize(null, "", value) ?: "null"
}
