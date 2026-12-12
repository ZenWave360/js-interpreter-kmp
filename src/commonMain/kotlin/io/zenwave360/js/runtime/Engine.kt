// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsBudgetExceededException
import io.zenwave360.js.JsException
import io.zenwave360.js.parser.JsParser
import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.NodeType
import io.zenwave360.js.parser.ParserException
import io.zenwave360.js.parser.Source
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.datetime.TimeZone
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The engine executing JS on this thread (JVM: thread-local; JS: a plain variable). */
internal expect fun currentEngine(): Engine?

internal expect fun setCurrentEngine(engine: Engine?)

/**
 * A JS realm: one global store (user bindings, hidden lazy built-ins, host root bindings), its
 * [ContextRoot] / `globalThis`, its own built-in objects (constructors, globals, the per-engine
 * function / accessor / object members of the shared immutable prototype templates, [intrinsic]) and
 * overlay of user properties on those prototypes, and the step / time budget. Single-threaded; separate engines may run in parallel.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/Engine.java. Dropped: the async scope, JS lock,
 * poisoning and drain timeout (async/Promise out, D38), debugger / listener / Java-bridge hooks (D38),
 * file and `Resource` sources. Thread-interrupt cancellation replaced by [maxSteps] / [timeoutMillis]
 * ([JsBudgetExceededException]).
 */
internal class Engine {

    init {
        RuntimeWarmup.ensure()
    }

    /** Single global store, shared with [root] (hidden entries: lazy built-ins, [putRootBinding]). */
    val bindings: BindingsStore = BindingsStore()

    /** Host-facing view of the visible bindings (stable identity). */
    val bindingsView: Bindings by lazy { Bindings(bindings) }

    val root: ContextRoot = ContextRoot(this)

    /** True iff user code put a canonical numeric key on a built-in prototype in this engine. */
    var numericPropPolluted: Boolean = false

    /** Arrays being joined (identity), so a cyclic `join` / `toString` yields `""` for the cycle. */
    val joinStack = ArrayList<Any>()

    private var protoUserProps: LinkedHashMap<Prototype, LinkedHashMap<String, PropertySlot>>? = null

    /** This engine's materialized built-in members, keyed by their immutable install-time ref (identity). */
    private var intrinsics: IdentityMap<Any>? = null

    /** Parse a leading anonymous `function(){}` as an expression (see [JsParser.leadingFunctionExpression]). */
    var leadingFunctionExpression: Boolean = false

    /** Loop iterations + function calls allowed per outermost eval; 0 = unlimited. */
    var maxSteps: Long = 0

    /** Wall-clock budget per outermost eval in milliseconds; 0 = unlimited. */
    var timeoutMillis: Long = 0

    /** Max nested JS function calls (incl. callbacks from built-ins); 0 = unlimited (platform stack only). */
    var maxCallDepth: Int = DEFAULT_MAX_CALL_DEPTH

    /** Current nesting of JS function calls. */
    private var callDepth = 0

    /** Enters a JS function call; deterministic `RangeError` past [maxCallDepth] (same on every platform). */
    fun enterCall() {
        if ((maxCallDepth > 0 && callDepth >= maxCallDepth) || (platformMaxCallDepth > 0 && callDepth >= platformMaxCallDepth)) {
            throw JsErrorException.rangeError("Maximum call stack size exceeded")
        }
        callDepth++
    }

    fun exitCall() {
        callDepth--
    }

    /** Local time zone for `Date` (`null` = system default); injectable for deterministic tests (J.015). */
    var dateZone: TimeZone? = null

    /** Clock for `Date.now()` / `new Date()` in ms (`null` = system clock); injectable for tests (J.015). */
    var dateNow: (() -> Double)? = null

    /** Host <-> JS conversion (J.017), created on first use. */
    val bridge: HostBridge get() = hostBridge ?: HostBridge(this).also { hostBridge = it }

    private var hostBridge: HostBridge? = null

    /** Names of global function declarations, first declaration order (strings only, never JS values). */
    private val declaredFunctions = LinkedHashSet<String>()

    private var steps: Long = 0
    private var deadline: TimeMark? = null
    private var evalDepth = 0

    /** Per-engine user-property overlay for [proto]; `null` when absent and [create] is false. */
    fun protoUserProps(proto: Prototype, create: Boolean): LinkedHashMap<String, PropertySlot>? {
        var all = protoUserProps
        if (all == null) {
            if (!create) return null
            all = LinkedHashMap()
            protoUserProps = all
        }
        var map = all[proto]
        if (map == null && create) {
            map = LinkedHashMap()
            all[proto] = map
        }
        return map
    }

    /**
     * This engine's instance of the built-in member described by [ref] (an immutable, engine-shared
     * recipe), created by [create] on first use: built-in objects are never shared across engines.
     */
    fun intrinsic(ref: Any, create: () -> Any): Any {
        val map = intrinsics ?: IdentityMap<Any>().also { intrinsics = it }
        map.get(ref)?.let { return it }
        val v = create()
        map.put(ref, v)
        return v
    }

    /** This engine's built-in constructor registered as global [name] (stable identity). */
    fun builtinConstructor(name: String): JsFunction? = root.builtinConstructor(name)

    //=== budget =======================================================================================================

    /**
     * Safe point (loop back-edge, function entry): counts a step and throws
     * [JsBudgetExceededException] once [maxSteps] or [timeoutMillis] is exhausted. The clock is read
     * every 1024 steps.
     */
    fun step() {
        val n = ++steps
        if (maxSteps > 0 && n > maxSteps) throw JsBudgetExceededException("step budget exceeded ($maxSteps steps)")
        val d = deadline
        if (d != null && (n and 0x3FF) == 0L && d.hasPassedNow()) {
            throw JsBudgetExceededException("time budget exceeded (${timeoutMillis}ms)")
        }
    }

    /** Runs [block] as an eval: the outermost one starts a fresh budget and establishes [current]. */
    fun <T> budgeted(block: () -> T): T {
        if (evalDepth == 0) {
            callDepth = 0
            steps = 0
            deadline = if (timeoutMillis > 0) TimeSource.Monotonic.markNow() + timeoutMillis.milliseconds else null
        }
        evalDepth++
        val prev = enter(this)
        try {
            return block()
        } finally {
            exit(prev)
            evalDepth--
            // host views are identity-cached per outermost host entry only
            if (evalDepth == 0) hostBridge?.clearViews()
        }
    }

    //=== eval =========================================================================================================

    private fun parse(source: Source): Node {
        val parser = JsParser(source)
        return (if (leadingFunctionExpression) parser.leadingFunctionExpression() else parser).parse()
    }

    /** Parses and evaluates [text] as a script; host-converted result. [ParserException] on bad syntax. */
    fun eval(text: String, sourceName: String = DEFAULT_SOURCE_NAME): Any? = evalInternal(parse(Source(text, sourceName)), null)

    fun eval(program: Node): Any? = evalInternal(program, null)

    /** Evaluates with [vars] as an isolated top scope: its declarations and the vars do not leak into the globals. */
    fun evalWith(text: String, vars: Map<String, Any?>?): Any? = evalInternal(parse(Source(text)), vars)

    fun evalWith(program: Node, vars: Map<String, Any?>?): Any? = evalInternal(program, vars)

    /** The raw JS completion value (no host conversion); also the back end of indirect `eval`. */
    fun evalRaw(text: String, strict: Boolean = false): Any? {
        val program = JsParser(Source(text), initialStrict = strict).parse()
        return budgeted {
            val context = if (strict || Interpreter.hasUseStrictDirective(program)) {
                // QUIRK Q553 (fixed): strict eval code (own directive, or a direct eval from strict code)
                // gets its own variable environment: declarations do not reach the global (§19.2.1.1
                // step 16); upstream ran every eval as sloppy global code
                val parent = CoreContext(root, null, -1, Node(NodeType.ROOT), ContextScope.GLOBAL, bindings)
                CoreContext(root, parent, 0, program, ContextScope.GLOBAL, BindingsStore()).also { it.strict = true }
            } else {
                CoreContext(root, null, 0, program, ContextScope.GLOBAL, bindings)
            }
            Interpreter.evalProgram(program, context, hostCompletion = false)
        }
    }

    /**
     * Evaluates [text] in its own top-level scope (child of the global one): its `var` / `let` / `const` /
     * function declarations stay in that scope, so two scripts can declare the same names; built-ins, host
     * globals and earlier global declarations stay visible. Returns the top-level function declarations
     * (source order) that still hold a function after the run, bound to that scope.
     */
    fun evalScoped(text: String, sourceName: String): Map<String, JsCallable> {
        val program = parse(Source(text, sourceName))
        val names = LinkedHashSet<String>()
        for (i in 0 until program.size) {
            val stmt = program[i]
            if (Interpreter.isFunctionDeclarationStatement(stmt)) names.add(stmt.first()[1].text)
        }
        val local = BindingsStore()
        try {
            budgeted {
                root.evalId++
                val parent = CoreContext(root, null, -1, Node(NodeType.ROOT), ContextScope.GLOBAL, bindings)
                val context = CoreContext(root, parent, 0, program, ContextScope.GLOBAL, local)
                Interpreter.eval(program, context)
            }
        } catch (e: Throwable) {
            throw hostFacing(e, program)
        }
        val out = LinkedHashMap<String, JsCallable>()
        for (n in names) (local.getMember(n) as? JsCallable)?.let { out[n] = it }
        return out
    }

    /** [eval] for the public API: the raw JS completion value (the caller converts with [bridge]). */
    fun evalForHost(text: String, sourceName: String): Any? = evalInternal(parse(Source(text, sourceName)), null, false)

    private fun evalInternal(program: Node, localVars: Map<String, Any?>?, convert: Boolean = true): Any? {
        if (localVars == null) {
            for (i in 0 until program.size) {
                val stmt = program[i]
                if (Interpreter.isFunctionDeclarationStatement(stmt)) declaredFunctions.add(stmt.first()[1].text)
            }
        }
        try {
            return budgeted {
                root.evalId++
                val context = if (localVars == null) {
                    CoreContext(root, null, 0, program, ContextScope.GLOBAL, bindings)
                } else {
                    val parent = CoreContext(root, null, -1, Node(NodeType.ROOT), ContextScope.GLOBAL, bindings)
                    CoreContext(root, parent, 0, program, ContextScope.GLOBAL, BindingsStore(localVars))
                }
                val result = Interpreter.eval(program, context)
                if (convert) toJava(result) else result
            }
        } catch (e: Throwable) {
            throw hostFacing(e, program)
        }
    }

    /** A failure leaving the engine towards the host, structured as a [JsException] where it is a JS error. */
    private fun hostFacing(e: Throwable, node: Node?): Throwable {
        // host flow control, budget exhaustion, parse failures and already-structured errors: as is
        if (e is FlowControlSignal || e is JsException || e is ParserException) return e
        // a stack overflow outside any function frame, or an error raised outside a statement
        val jex = if (isStackOverflow(e)) JsErrorException.rangeError("Maximum call stack size exceeded") else e as? JsErrorException
        val message = jex?.message ?: e.message ?: (e::class.simpleName ?: "error")
        return EngineException.at(message, e, jex?.errorName, jex?.jsMessage, node)
    }

    //=== host calls ===================================================================================================

    /**
     * Calls [fn] from the host with `this` = `undefined`: [args] converted host -> JS, the result JS -> host.
     * Runs under the budget (fresh when outermost); an uncaught JS throw is a [JsException].
     * [helper]: script-helper result (`docs/host-contract.md`): primitives as [HostBridge.toHost], any
     * other value as JS `String(value)` (its `toString` runs inside the budget).
     */
    fun callFromHost(fn: JsCallable, args: List<Any?>, helper: Boolean = false): Any? =
        callFromHost(fn, NO_THIS, args, if (helper) ResultMode.HELPER else ResultMode.VIEW)

    /**
     * [callFromHost] with an explicit `this` ([NO_THIS] = `undefined`, else converted host -> JS like an
     * argument: `fn.call(thisValue, ...args)`; arrow functions keep their lexical `this`) and a result [mode].
     */
    fun callFromHost(fn: JsCallable, thisValue: Any?, args: List<Any?>, mode: ResultMode): Any? {
        val b = bridge
        val jsArgs = arrayOfNulls<Any?>(args.size)
        for (i in args.indices) jsArgs[i] = b.toJs(args[i])
        val node = (fn as? JsFunctionNode)?.node
        try {
            return budgeted {
                val jsThis = if (thisValue === NO_THIS) JsUndefined else b.toJs(thisValue)
                val context = CoreContext(root, null, 0, node ?: Node(NodeType.ROOT), ContextScope.GLOBAL, bindings)
                val result = JsFunctionPrototype.invoke(fn, context, jsThis, jsArgs)
                if (context.isError()) throw Interpreter.errorAsException(context, node ?: Node(NodeType.ROOT))
                when (mode) {
                    ResultMode.VIEW -> b.toHost(result)
                    ResultMode.HELPER -> helperResult(result, context, node)
                    ResultMode.RAW -> b.toHostRaw(result, context) {
                        if (context.isError()) throw Interpreter.errorAsException(context, node ?: Node(NodeType.ROOT))
                    }
                }
            }
        } catch (e: Throwable) {
            throw hostFacing(e, node)
        }
    }

    /** How [callFromHost] converts a result: live views ([HostBridge.toHost]), helper text, or deep host copies. */
    enum class ResultMode { VIEW, HELPER, RAW }

    private fun helperResult(result: Any?, context: CoreContext, node: Node?): Any? {
        val v = if (result is JsPrimitive) result.jsValue else result
        return when (v) {
            null, JsUndefined, is String, is Boolean, is Number -> bridge.toHost(v)
            is JsSymbol -> v.toString()
            else -> {
                val s = Terms.toStringCoerce(v, context)
                if (context.isError()) throw Interpreter.errorAsException(context, node ?: Node(NodeType.ROOT))
                s
            }
        }
    }

    /** Calls the global function [name] from the host (TypeError when it is not a function). */
    fun callFromHost(name: String, args: List<Any?>, helper: Boolean = false): Any? =
        callFromHost(name, NO_THIS, args, if (helper) ResultMode.HELPER else ResultMode.VIEW)

    /** Calls the global function [name] with an explicit `this` (TypeError when it is not a function). */
    fun callFromHost(name: String, thisValue: Any?, args: List<Any?>, mode: ResultMode): Any? {
        val fn = root.get(name)
        if (fn !is JsCallable) {
            val what = if (!root.hasKey(name)) "not defined" else "not a function"
            throw EngineException("TypeError: $name is $what", null, "TypeError", "$name is $what")
        }
        return callFromHost(fn, thisValue, args, mode)
    }

    /** Global function declarations evaluated so far whose binding still holds a function, declaration order. */
    fun functionNames(): List<String> = declaredFunctions.filter { bindings.getMember(it) is JsCallable }

    //=== bindings =====================================================================================================

    /** A visible global, host-converted. */
    fun get(name: String): Any? = toJava(bindings.getMember(name))

    fun put(name: String, value: Any?) = bindings.putMember(name, value)

    /** A hidden global: resolvable by scripts, not listed in [bindingsView]. */
    fun putRootBinding(name: String, value: Any?) = bindings.putHidden(name, value)

    fun remove(name: String) = bindings.remove(name)

    companion object {
        /** No explicit `this` for [callFromHost]: the callee sees `undefined`. */
        val NO_THIS = Any()

        const val DEFAULT_SOURCE_NAME = "<eval>"

        /** Parses [text] without evaluating it (tools that need positions and structure). */
        fun parse(text: String): Node = JsParser(Source(text)).parse()

        /**
         * TODO(J.017): JS -> host conversion of a value: `undefined` -> `null`, boxed primitives
         * unwrapped, functions wrapped so their results convert too (an existing wrapper as is).
         */
        fun toJava(value: Any?): Any? = when (value) {
            JsUndefined -> null
            is JsPrimitive -> value.jsValue
            is JsDate -> value.toHostValue()
            is JsFunctionWrapper -> value
            is JsFunction -> JsFunctionWrapper(value)
            else -> value
        }

        /** The engine currently executing JS on this thread, `null` outside JS execution. */
        val current: Engine? get() = currentEngine()

        /** Makes [engine] current; returns the previous one, which the caller restores via [exit]. */
        fun enter(engine: Engine?): Engine? {
            val prev = currentEngine()
            setCurrentEngine(engine)
            return prev
        }

        fun exit(prev: Engine?) = setCurrentEngine(prev)
    }
}

/**
 * Default [Engine.maxCallDepth]. Measured worst case (callbacks through `replace`/`toJSON`/`sort`) before a
 * real stack overflow: ~250 nested calls on a 1 MB JVM thread stack, ~96 on 512 KB (OQ112).
 */
internal const val DEFAULT_MAX_CALL_DEPTH = 100
