// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.Token

/**
 * A JS `Error` instance. `name` / `constructor` live on its [JsErrorPrototype]; `message` / `cause` /
 * `errors` are own data properties only when passed to the constructor (§20.5.1.1, §20.5.7.1).
 * [javaCause] is the host throwable an engine error wraps (kept for the host cause chain, distinct from
 * the JS-visible `cause`).
 *
 * `stack` (not ECMA-262, de facto V8 shape): an own writable, configurable, non-enumerable intrinsic,
 * `Error.prototype.toString` header plus one `"\n    at <source>:<line>:<col>"` frame per enclosing
 * context (innermost first), captured at construction, rendered on first read.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsError.java.
 */
internal class JsError(prototype: JsErrorPrototype, val javaCause: Throwable? = null) : JsObject(null, prototype) {

    private var frames: String? = null
    private var stack: Any? = null
    private var stackResolved = false

    /** Records the source positions of [context]'s chain; the first (outermost-in-time) capture wins. */
    fun captureStack(context: CoreContext?) {
        if (frames != null || stackResolved) return
        val sb = StringBuilder()
        var count = 0
        var c = context
        while (c != null && count < MAX_FRAMES) {
            val token = c.node?.firstToken
            if (token != null && token !== Token.EMPTY) {
                sb.append("\n    at ").append(token.source.name).append(':').append(token.positionDisplay)
                count++
            }
            c = c.parent
        }
        frames = sb.toString()
    }

    override fun resolveOwnIntrinsic(name: String): Any? {
        if (name != "stack") return null
        if (!stackResolved) {
            stack = toString() + (frames ?: "")
            stackResolved = true
        }
        return stack
    }

    override fun ownIntrinsicNames(): Iterable<String> = INTRINSIC_NAMES

    override fun getOwnAttrs(name: String): Int =
        if (name == "stack" && !hasExplicitAttrs(name)) Attrs.WRITABLE or Attrs.CONFIGURABLE else super.getOwnAttrs(name)

    override fun putMember(name: String, value: Any?, ctx: CoreContext?, strict: Boolean) {
        if (name == "stack" && !hasExplicitAttrs(name)) {
            // writable, and not coerced: engines allow any value here
            stack = value
            stackResolved = true
            return
        }
        super.putMember(name, value, ctx, strict)
    }

    /** `Error.prototype.toString` shape, for host logging (never runs user code). */
    override fun toString(): String {
        val nameVal = getMember("name")
        val name = if (nameVal == null || nameVal === JsUndefined) "Error" else Terms.toStringCoerce(nameVal, null)
        val msgVal = getMember("message")
        val msg = if (msgVal == null || msgVal === JsUndefined) "" else Terms.toStringCoerce(msgVal, null)
        return if (msg.isEmpty()) name else "$name: $msg"
    }

    /** Host inspection: `name` (inherited), `message` when set, then the own properties. */
    override fun toMap(): Map<String, Any?> {
        val result = LinkedHashMap<String, Any?>()
        result["name"] = getMember("name")
        val msg = getMember("message")
        if (msg != null && msg !== JsUndefined) result["message"] = msg
        for ((k, v) in super.toMap()) if (!result.containsKey(k)) result[k] = v
        return result
    }

    private companion object {
        const val MAX_FRAMES = 10
        val INTRINSIC_NAMES = listOf("stack")
    }
}
