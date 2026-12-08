// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.AsiHint
import io.zenwave360.js.parser.Node

/**
 * Kotlin carrier of a JS [JsError] value. Engine code throws `JsErrorException.typeError("...")` (or
 * another factory); the catch boundaries (JS `catch` in `Interpreter.evalTryStmt`, the statement /
 * engine boundary for the host) read [payload], a plain [JsError] on the right [JsErrorPrototype], so
 * `.name`, `.message`, `.constructor` and `instanceof` follow the prototype chain. A wrapped host
 * throwable is kept as the Kotlin [cause].
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsErrorException.java.
 */
internal open class JsErrorException(val payload: JsError) : RuntimeException(payload.toString(), payload.javaCause) {

    /** The payload's JS `name` (`TypeError`, ...). */
    val errorName: String?
        get() = payload.getMember("name")?.let { if (it === JsUndefined) null else Terms.toStringCoerce(it, null) }

    /** The payload's JS `message`, `null` when absent. */
    val jsMessage: String?
        get() = payload.getMember("message")?.let { if (it === JsUndefined) null else Terms.toStringCoerce(it, null) }

    /**
     * ReferenceError for a `let` / `const` binding read or written in its temporal dead zone: a
     * distinct type so `typeof` (which maps an unresolvable reference to `"undefined"`) lets it
     * propagate (§13.5.3).
     */
    class Uninitialized(payload: JsError) : JsErrorException(payload)

    companion object {
        private const val MESSAGE_ATTRS = Attrs.WRITABLE or Attrs.CONFIGURABLE

        private fun build(proto: JsErrorPrototype, message: String?, cause: Throwable?): JsError {
            val e = JsError(proto, cause)
            if (message != null) e.defineOwn("message", message, MESSAGE_ATTRS)
            return e
        }

        fun error(message: String) = JsErrorException(build(JsErrorPrototype.ERROR, message, null))
        fun typeError(message: String) = JsErrorException(build(JsErrorPrototype.TYPE_ERROR, message, null))
        fun rangeError(message: String) = JsErrorException(build(JsErrorPrototype.RANGE_ERROR, message, null))
        fun referenceError(message: String) = JsErrorException(build(JsErrorPrototype.REFERENCE_ERROR, message, null))
        fun syntaxError(message: String) = JsErrorException(build(JsErrorPrototype.SYNTAX_ERROR, message, null))
        fun uriError(message: String) = JsErrorException(build(JsErrorPrototype.URI_ERROR, message, null))

        /** TDZ access. */
        fun uninitialized(name: String): JsErrorException =
            Uninitialized(build(JsErrorPrototype.REFERENCE_ERROR, "cannot access '$name' before initialization", null))

        /**
         * Calling something not callable: names the callee's source text; when the call's `(` begins a
         * line, hints at the likely omitted `;` on the line before.
         */
        fun notAFunction(callee: Node): JsErrorException {
            val hint = AsiHint.forOpener(callee.lastToken.nextPrimary)
            return typeError(callee.textIncludingWhitespace + " is not a function" + (if (hint == null) "" else " — $hint"))
        }

        /**
         * A non-[JsErrorException] host throwable as a generic `Error`, so JS `catch` sees a spec-shaped
         * value (`e instanceof Error`); the throwable stays the Kotlin cause (not the JS `cause`).
         */
        fun wrap(cause: Throwable): JsErrorException =
            JsErrorException(build(JsErrorPrototype.ERROR, cause.message ?: (cause::class.simpleName ?: "Error"), cause))
    }
}
