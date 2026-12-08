// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.Node

/**
 * Execution context seen by callables (built-ins, host functions): engine, `this`, call info and
 * arguments, completion state.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/Context.java. Java getters are properties;
 * `getParent` is [parentContext] (the implementation keeps its own `parent` link). Dropped (debugger
 * hooks, D38): `getLocalVariables`, `evalWithLocals`.
 */
internal interface Context {
    val engine: Engine

    /** Dynamic parent (caller / enclosing context); the root context at script level, `null` for the root. */
    val parentContext: Context?

    val scope: ContextScope

    val depth: Int

    val node: Node?

    /** Debug path (`PROGRAM.FN_EXPR[2]...`). */
    val path: String

    /** Loop iteration of this context, -1 outside loops. */
    val iteration: Int

    val thisObject: Any?

    /** Non-null only for special invocations (`new`). */
    val callInfo: CallInfo?

    val callArgs: Array<Any?>?

    val returnValue: Any?

    val errorThrown: Any?

    val exitType: ExitType?
}

/** Kind of a context or of a scope pushed on it. Upstream: karate-js/src/main/java/io/karatelabs/js/ContextScope.java. */
internal enum class ContextScope { ROOT, GLOBAL, FUNCTION, BLOCK, LOOP_INIT, LOOP_BODY, CATCH }

/** Abrupt (or loop) completion kind. Upstream: karate-js/src/main/java/io/karatelabs/js/ExitType.java. */
internal enum class ExitType { CONDITION_FALSE, BREAK, CONTINUE, RETURN, THROW, ALL_ITERATIONS_COMPLETED }

/** Declaration kind of a binding. Upstream: karate-js/src/main/java/io/karatelabs/js/BindScope.java. */
internal enum class BindScope { VAR, LET, CONST }

/**
 * How a callable was invoked, for callables that behave differently under `new` (`Number(5)` vs
 * `new Number(5)`). `null` on the context for plain calls.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/CallInfo.java.
 */
internal class CallInfo(
    /** True when invoked with `new`. */
    val constructor: Boolean,
    /** The callable being invoked. */
    val called: Any?,
)

/**
 * Marker for exceptions thrown by host functions that are flow control, not errors: the engine lets
 * them through unwrapped and JS `catch`/`finally` never intercept them. Implementations extend
 * [RuntimeException].
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/FlowControlSignal.java (public there; J.017/J.019
 * decide whether hosts need it).
 */
internal interface FlowControlSignal

/** One entry of a context's scope stack. Upstream: karate-js/src/main/java/io/karatelabs/js/ScopeEntry.java. */
internal class ScopeEntry(val level: Int, val scope: ContextScope, val node: Node?) {
    override fun toString(): String = "$scope@L$level"
}
