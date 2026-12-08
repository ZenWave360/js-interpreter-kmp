// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Script-test helpers over the minimal `Engine.eval` stub (TODO(J.009): switch to the real engine API).
 * Upstream: karate-js/src/test/java/io/karatelabs/js/EvalBase.java.
 */
internal open class EvalSupport {

    var engine: Engine = Engine()

    /** Evaluates [src] in a fresh engine; host-converted result (`undefined` -> `null`). */
    fun eval(src: String): Any? {
        engine = Engine()
        return engine.eval(src)
    }

    /** A global of the last engine, host-converted. */
    fun get(name: String): Any? = Engine.toJava(engine.bindings.getMember(name))

    /** Elements of a JS array result (holes as `undefined`). */
    fun list(v: Any?): List<Any?> = (v as JsArray).list.map { JsArray.unwrapHole(it) }

    /** Host-side call of a JS function value (no JS caller context). */
    fun callFromHost(fn: Any?, vararg args: Any?): Any? = (fn as JsCallable).call(engine.root, arrayOf(*args))
}
