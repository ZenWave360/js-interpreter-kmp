// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

import io.zenwave360.js.parser.ParserException
import io.zenwave360.js.runtime.Engine
import io.zenwave360.js.runtime.JsConsole
import kotlin.jvm.JvmOverloads

/**
 * A sandboxed JavaScript engine (D38: no I/O, timers or host access unless the host injects it).
 * Each engine is one realm with its own globals; it is single-threaded, separate engines may run in
 * parallel. Every failure surfaces as a [JsException] ([JsBudgetExceededException] when a budget runs
 * out).
 *
 * Host -> JS (arguments, [put]): `null`; `String`, `Boolean`, `Char` (string); any `Number` (`Int`,
 * `Long`, `Double`, JVM `BigDecimal`, ...) as a JS number; `Map` (`String` keys) and `List` as live
 * read-only views (no copy; nested values wrapped when read; cyclic / shared graphs fine: the same host
 * object is the same JS object within one [eval] / [call], and a value [put] as a global is always that
 * global's object); a [JsHostFunction] as a JS function. Writes
 * to a view (`o.x = 1`, `delete o.x`, `arr.push(1)`) throw `TypeError`, also in sloppy mode. Any other
 * host value is opaque: JS can hold it and hand it back, not inspect it (sandbox, no reflection).
 *
 * JS -> host (results of [eval], [get], [call], arguments of a [JsHostFunction]): `undefined` / `null`
 * -> `null`; a number -> `Int` when integral in `Int` range, `Long` when integral beyond, else `Double`
 * (fractions, `NaN`, infinities, `-0`); string -> `String`; boolean -> `Boolean`; array -> live read-only
 * `List`; other object -> live read-only `Map` of its own enumerable string-keyed properties (accessor
 * properties read `null`); function -> [JsFunctionHandle]; a host view -> the original host object.
 * Returned views use identity `equals` / `hashCode` (same JS object = equal; never structural, so cyclic
 * results are safe in a `HashSet` / `HashMap`) and print as JSON (`toString`, cycle-safe).
 *
 * All conversions are lazy and identity-based: no copy, no structural walk of host or JS graphs.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/Engine.java (host-facing part).
 */
public class JsEngine {

    internal val engine = Engine()

    /** Loop iterations + function calls allowed per [eval]; 0 (default) = unlimited. */
    public var maxSteps: Long
        get() = engine.maxSteps
        set(value) {
            require(value >= 0) { "maxSteps must be >= 0" }
            engine.maxSteps = value
        }

    /**
     * Max nested JS function calls, callbacks from built-ins (`map`, `sort`, getters, `toJSON`) included;
     * past it a JS `RangeError` ("Maximum call stack size exceeded"), catchable by the script, identical on
     * every platform. Default 100; 0 = only the platform stack. Raise it only together with a bigger thread
     * stack (JVM: run the engine on `Thread(null, task, "js", stackSize)`), see README.
     */
    public var maxCallDepth: Int
        get() = engine.maxCallDepth
        set(value) {
            require(value >= 0) { "maxCallDepth must be >= 0" }
            engine.maxCallDepth = value
        }

    /** Wall-clock budget per [eval] in milliseconds; 0 (default) = unlimited. */
    public var timeoutMillis: Long
        get() = engine.timeoutMillis
        set(value) {
            require(value >= 0) { "timeoutMillis must be >= 0" }
            engine.timeoutMillis = value
        }

    /**
     * Sink for `console.log` / `info` / `debug` / `warn` / `error`; `null` (default) = no `console` global
     * (sandbox: scripts that call `console.log` then fail with a `ReferenceError`).
     */
    public var logger: JsLogger? = null
        set(value) {
            field = value
            if (value == null) engine.remove("console") else engine.putRootBinding("console", JsConsole.create(value))
        }

    /**
     * Evaluates [source] as a script in this engine's global scope and returns its completion value,
     * converted to a host value. [sourceName] names the script in errors (`JsException.sourceName`, stack
     * frames).
     */
    @JvmOverloads
    public fun eval(source: String, sourceName: String = "<eval>"): Any? {
        try {
            return engine.bridge.toHost(engine.evalForHost(source, sourceName))
        } catch (e: ParserException) {
            throw JsException(
                e.message ?: "SyntaxError", e, "SyntaxError", e.message?.substringBefore('\n'), sourceName, e.line, e.column,
            )
        }
    }

    /**
     * Calls the global function [name] with [args] (converted host -> JS), `this` = `undefined`; returns
     * the converted result. Runs under [maxSteps] / [timeoutMillis] (a fresh budget, like [eval]). Throws
     * [JsException] (`TypeError` when [name] is not a function, or the JS error the call threw).
     */
    public fun call(name: String, vararg args: Any?): Any? = engine.callFromHost(name, args.asList())

    /**
     * [call] for a template script helper (`docs/host-contract.md`): same arguments (by convention the
     * helper params then the `options` map: `hash`, `data.root`, `name`), result converted as a helper
     * return: a string as is, a boolean / number as [call] converts it (so `{{#if (fn)}}` sees a real
     * boolean), `undefined` / `null` -> `null`, any other value (object, array, function, host view) ->
     * JS `String(value)` (its `toString` runs under the budget; a throw there is a [JsException]).
     */
    public fun callHelper(name: String, vararg args: Any?): Any? = engine.callFromHost(name, args.asList(), helper = true)

    /**
     * [call] with an explicit `this`: JS `fn.call(thisValue, ...args)`. [thisValue] is converted host -> JS
     * like an argument (a `Map` / `List` becomes a live read-only view, `null` is JS `null`); an arrow
     * function keeps its lexical `this`. Result converted as [call]; same budgets and errors.
     */
    public fun callWithThis(name: String, thisValue: Any?, vararg args: Any?): Any? =
        engine.callFromHost(name, thisValue, args.asList(), Engine.ResultMode.VIEW)

    /**
     * [callHelper] with an explicit `this` (Handlebars.js style: `this` = the current template context,
     * [args] = the template params, by convention followed by the `options` map). Result converted as
     * [callHelper].
     */
    public fun callHelperWithThis(name: String, thisValue: Any?, vararg args: Any?): Any? =
        engine.callFromHost(name, thisValue, args.asList(), Engine.ResultMode.HELPER)

    /**
     * [call] returning plain host values instead of live views: a JS array or `Set` -> `List`, a JS `Map`
     * (primitive keys) or any other object (own enumerable string keys, getters run) -> `Map`, recursively,
     * as new mutable `ArrayList` / `LinkedHashMap` copies; primitives as [call] (`undefined` -> `null`,
     * integral numbers -> `Int` / `Long`, `Date` -> epoch ms); a host `Map` / `List` passed in comes back as
     * the same instance (not copied). A function or a cyclic value anywhere in the result is a `TypeError`
     * [JsException]. The conversion runs under the same budgets.
     */
    public fun callRaw(name: String, vararg args: Any?): Any? =
        engine.callFromHost(name, Engine.NO_THIS, args.asList(), Engine.ResultMode.RAW)

    /** [callRaw] with an explicit `this`, as [callWithThis]. */
    public fun callRawWithThis(name: String, thisValue: Any?, vararg args: Any?): Any? =
        engine.callFromHost(name, thisValue, args.asList(), Engine.ResultMode.RAW)

    /**
     * The global [name] as a callable handle (see [JsFunctionHandle] for its `call*` methods); `null` when
     * unbound or not a function. The handle keeps that function even if the global is reassigned later.
     */
    public fun getFunction(name: String): JsFunctionHandle? = engine.bridge.toHost(engine.root.get(name)) as? JsFunctionHandle

    /**
     * Evaluates a script in its own top-level scope and returns its top-level `function` declarations by
     * name (source order) as handles. The script's declarations (`function`, `var`, `let`, `const`) stay in
     * that scope: nothing is added to the globals or to [functionNames], so scripts that declare the same
     * names do not collide (one per template `{{{{js}}}}` block); calls between its own functions resolve
     * within the script. Built-ins, [put] globals and globals declared by [eval] stay visible. Runs under
     * the budgets; a syntax error or an uncaught throw is a [JsException].
     */
    @JvmOverloads
    public fun evalFunctions(source: String, sourceName: String = "<eval>"): Map<String, JsFunctionHandle> {
        val fns = try {
            engine.evalScoped(source, sourceName)
        } catch (e: ParserException) {
            throw JsException(
                e.message ?: "SyntaxError", e, "SyntaxError", e.message?.substringBefore('\n'), sourceName, e.line, e.column,
            )
        }
        val out = LinkedHashMap<String, JsFunctionHandle>()
        for ((name, fn) in fns) out[name] = engine.bridge.toHost(fn) as JsFunctionHandle
        return out
    }

    /**
     * Names of the top-level `function` declarations evaluated so far by [eval], in first-declaration
     * order, whose global still holds a function. All names are listed (`_private` ones included: hosts
     * apply their own naming rules).
     */
    public fun functionNames(): List<String> = engine.functionNames()

    /** The global [name] converted to a host value; `null` when unbound (or `null` / `undefined`). */
    public fun get(name: String): Any? = engine.bridge.toHost(engine.root.get(name))

    /**
     * Sets the global [name] to [value] (converted host -> JS: a `Map` / `List` becomes a live read-only
     * view, a [JsHostFunction] a function named [name]). Overwrites a script global of the same name.
     */
    public fun put(name: String, value: Any?) {
        engine.put(name, engine.bridge.toGlobal(name, value))
    }

    /** Removes the global [name] (a later read is a `ReferenceError`); no-op when unbound. */
    public fun remove(name: String) {
        engine.bridge.unpin(name)
        engine.remove(name)
    }
}
