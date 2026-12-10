// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

/**
 * A host function callable from JS (put it as a global with [JsEngine.put] or as a value inside a host
 * `Map` / `List`). [args] are the JS arguments converted to host values (see [JsEngine]); the return value
 * is converted back to JS. An exception thrown here is a JS `Error` (message = the exception message)
 * that JS `try`/`catch` can intercept; uncaught, it reaches the host as a [JsException] whose cause chain
 * holds the original exception. `this` is not passed.
 */
public fun interface JsHostFunction {
    /** Called with the converted JS arguments (`undefined` -> `null`). */
    public fun call(args: List<Any?>): Any?
}

/**
 * A JS function seen by the host (results of [JsEngine.eval], [JsEngine.get], [JsEngine.call], values in
 * returned maps / lists). [call] runs it in its engine under that engine's step / time budget (fresh
 * budget when called from outside any evaluation): `this` is `undefined`, [args] are converted host ->
 * JS and the result JS -> host; a JS throw surfaces as a [JsException]. Passed back to JS, it is the
 * original function again. The `call*` methods mirror [JsEngine]'s by-name calls (explicit `this`, helper
 * and raw result rules) for a function obtained by reference ([JsEngine.getFunction],
 * [JsEngine.evalFunctions]). Implemented by the engine only (not meant for host implementation).
 */
public interface JsFunctionHandle : JsHostFunction {
    /** The function's `name` (`""` when anonymous). */
    public val name: String

    /** As [JsEngine.callWithThis]: `fn.call(thisValue, ...args)`, result as [call]. */
    public fun callWithThis(thisValue: Any?, vararg args: Any?): Any?

    /** As [JsEngine.callHelper]: `this` = `undefined`, helper result rule. */
    public fun callHelper(vararg args: Any?): Any?

    /** As [JsEngine.callHelperWithThis]. */
    public fun callHelperWithThis(thisValue: Any?, vararg args: Any?): Any?

    /** As [JsEngine.callRaw]: plain host `List` / `Map` copies. */
    public fun callRaw(vararg args: Any?): Any?

    /** As [JsEngine.callRawWithThis]. */
    public fun callRawWithThis(thisValue: Any?, vararg args: Any?): Any?
}

/** Sink for `console.log` / `info` / `warn` / `error` / `debug` (see [JsEngine.logger]). */
public fun interface JsLogger {
    /** One console call: the arguments converted with JS `String()` and joined by a space. */
    public fun log(message: String)
}
