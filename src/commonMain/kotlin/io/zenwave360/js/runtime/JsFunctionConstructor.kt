// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.ParserException

/**
 * The global `Function` constructor (§20.2.1): `new Function('a', 'b', 'return a+b')` compiles a
 * function from source strings (all but the last argument are parameters, the last is the body) by
 * evaluating `(function anonymous(a,b\n) {\nbody\n})` in the global scope. Eval-like; sandbox-safe
 * (the function sees only globals). Call and construct forms are identical.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsFunctionConstructor.java.
 */
internal class JsFunctionConstructor : JsFunction() {

    init {
        name = "Function"
        length = 1
        defineOwn("prototype", JsFunctionPrototype, Attrs.INTRINSIC)
    }

    override fun isConstructable(): Boolean = true

    override fun call(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val src = StringBuilder("(function anonymous(")
        if (args.isEmpty()) {
            src.append(") {\n})")
        } else {
            for (i in 0 until args.size - 1) {
                if (i > 0) src.append(',')
                src.append(argToString(args[i], cc) ?: return JsUndefined)
            }
            src.append("\n) {\n")
            src.append(argToString(args.last(), cc) ?: return JsUndefined)
            src.append("\n})")
        }
        try {
            return context.engine.evalRaw(src.toString())
        } catch (e: ParserException) {
            // CreateDynamicFunction: an unparsable body is a JS SyntaxError, not a host parse exception
            throw JsErrorException.syntaxError(e.message ?: "syntax error")
        }
    }

    /** ToString of a parameter / body argument; `null` when its coercion threw (pending on [cc]). */
    private fun argToString(arg: Any?, cc: CoreContext?): String? {
        if (arg === JsUndefined) return "undefined"
        val prim = if (arg is ObjectLike) Terms.toPrimitive(arg, "string", cc) else arg
        if (cc != null && cc.isError()) return null
        return Terms.toStringCoerce(prim, cc)
    }
}
