package io.zenwave360.js.runtime

// Forward stubs for classes owned by later tasks (J.005-J.007 need them to compile). Each is the
// minimal surface the object model uses; the owning task replaces it in place.

/** True when [t] is the platform's stack-overflow error (JVM `StackOverflowError`, JS `RangeError`). */
internal expect fun isStackOverflow(t: Throwable): Boolean

/** True where a class first initialized during a stack overflow stays unusable (JVM): [RuntimeWarmup] runs there. */
internal expect val classInitCanFailOnOverflow: Boolean

/**
 * Hard cap on nested JS calls where a real stack overflow cannot be caught (Kotlin/Native: the process dies);
 * applies even when [Engine.maxCallDepth] is 0 or larger. 0 = none (JVM, JS: overflow is a catchable error).
 */
internal expect val platformMaxCallDepth: Int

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
