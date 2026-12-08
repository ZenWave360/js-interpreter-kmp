// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.NodeUtils
import kotlin.test.assertEquals

/**
 * Script-test helpers over the internal [Engine].
 * Upstream: karate-js/src/test/java/io/karatelabs/js/EvalBase.java.
 */
internal open class EvalSupport {

    var engine: Engine = Engine()

    /** Evaluates [src] in a fresh engine; host-converted result (`undefined` -> `null`). */
    fun eval(src: String): Any? {
        engine = Engine()
        return engine.eval(src)
    }

    /** Evaluates [src] in a fresh engine with [vars] as isolated top-level variables. */
    fun eval(src: String, vars: Map<String, Any?>): Any? {
        engine = Engine()
        return engine.evalWith(src, vars)
    }

    /** A global of the last engine, host-converted. */
    fun get(name: String): Any? = Engine.toJava(engine.bindings.getMember(name))

    /** [eval] of an array-valued script as a list. */
    fun evalList(src: String): List<Any?> = list(eval(src))

    /** Elements of a JS array result (holes as `undefined`). */
    fun list(v: Any?): List<Any?> = (v as JsArray).list.map { JsArray.unwrapHole(it) }

    /** Host-side call of a JS function value (no JS caller context). */
    fun callFromHost(fn: Any?, vararg args: Any?): Any? = (fn as JsCallable).call(engine.root, arrayOf(*args))

    /** [actual] (JS objects / arrays converted to maps / lists) equals the lenient-JSON [expected]. */
    fun match(actual: Any?, expected: String) =
        assertEquals(NodeUtils.toJson(NodeUtils.fromJson(expected)), NodeUtils.toJson(toPlain(actual, ArrayList())))

    fun matchEval(src: String, expected: String) = match(eval(src), expected)

    /** Deep plain view of a JS value (cycles rendered as `"<cycle>"`; identity-tracked). */
    private fun toPlain(v: Any?, seen: MutableList<Any>): Any? {
        val value = Engine.toJava(v)
        if (value !is ObjectLike && value !is JsArray) return value
        if (seen.any { it === value }) return "<cycle>"
        seen.add(value)
        try {
            return when (value) {
                is JsArray -> list(value).map { toPlain(it, seen) }
                is JsFunction -> value.toString()
                else -> (value as ObjectLike).toMap().mapValues { toPlain(it.value, seen) }
            }
        } finally {
            seen.removeAt(seen.size - 1)
        }
    }
}
