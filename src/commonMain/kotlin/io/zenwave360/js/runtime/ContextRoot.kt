// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.NodeType
import io.zenwave360.js.parser.ParserException

/**
 * Engine-state holder and terminal link of every name-resolution chain: when a [CoreContext] walk
 * finds no binding it falls through to [resolveOrInit], which reads the engine's single store or
 * lazily realizes a built-in global (cached as a hidden entry, so host views do not list it).
 *
 * Sandbox (D38): no `console`, timers, `performance`, `structuredClone`, `Java`, binary/text codecs.
 * Built-ins of later tasks register here (Object/Function/Symbol J.010, Array J.011, String/Number/Boolean
 * J.012, Math/JSON J.013, RegExp J.014, Date J.015, Map/Set J.016).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/ContextRoot.java. Dropped: console sink,
 * listener / bridge / debugger hooks, `performance` origin, Promise/BigInt/WeakMap/WeakSet/Reflect/
 * TextEncoder/TextDecoder/Uint8Array/setTimeout/structuredClone/Java globals (D38).
 */
internal class ContextRoot(override val engine: Engine) : Context {

    /** Single shared store, same instance as the engine's. */
    val bindings: BindingsStore get() = engine.bindings

    /** Bumped per top-level eval (REPL re-declaration of top-level let/const). */
    var evalId: Short = 0

    /** Top-level `this` / `globalThis`; child contexts inherit it until a call rebinds `this`. */
    override val thisObject: Any? = JsGlobalThis(this)

    /**
     * `parseInt` / `parseFloat` (§19.2.5 / §19.2.4), per engine (user properties on them must not leak
     * across engines); `Number.parseInt` / `Number.parseFloat` (J.012) reuse them for spec identity.
     */
    val parseIntFunction: JsBuiltinMethod by lazy { JsBuiltinMethod("parseInt", 2, ::parseInt) }
    val parseFloatFunction: JsBuiltinMethod by lazy {
        JsBuiltinMethod("parseFloat", 1) { ctx, args -> Terms.parseFloat(argString(args, ctx), false) }
    }

    /** This engine's built-in constructor instances (per engine: user mutations never leak across engines). */
    private var builtinConstructors: HashMap<String, JsFunction>? = null

    /**
     * Terminal step of [CoreContext.resolve]: the existing slot, or a lazily realized built-in (cached
     * hidden); `null` when [key] is neither bound nor a built-in.
     */
    fun resolveOrInit(key: String): BindingSlot? {
        bindings.getSlot(key)?.let { return it }
        val global = initGlobal(key) ?: return null
        bindings.putHidden(key, global)
        val slot = bindings.getSlot(key)!!
        if (key in VALUE_PROPERTIES) {
            // §19.1: NaN, Infinity, undefined are non-writable, non-enumerable, non-configurable
            slot.attrs = 0
            slot.attrsExplicit = true
        }
        return slot
    }

    /** Value of global [key] ([JsLazy] unwrapped), `undefined` when unbound. */
    fun get(key: String): Any? {
        val v = resolveOrInit(key)?.value ?: return JsUndefined
        return if (v is JsLazy) v.get() else v
    }

    /** True if [key] is bound or a built-in [initGlobal] can produce. No side effects. */
    fun hasKey(key: String): Boolean = bindings.hasMember(key) || key in GLOBAL_NAMES

    /** True if [key] names a built-in global (deleting it must tombstone, not remove). */
    fun isBuiltinGlobal(key: String): Boolean = key in GLOBAL_NAMES

    fun builtinConstructor(name: String): JsFunction? {
        val map = builtinConstructors ?: HashMap<String, JsFunction>().also { builtinConstructors = it }
        map[name]?.let { return it }
        val c: JsFunction = when (name) {
            "Error" -> JsErrorConstructor(JsErrorPrototype.ERROR, 1)
            "TypeError" -> JsErrorConstructor(JsErrorPrototype.TYPE_ERROR, 1)
            "RangeError" -> JsErrorConstructor(JsErrorPrototype.RANGE_ERROR, 1)
            "SyntaxError" -> JsErrorConstructor(JsErrorPrototype.SYNTAX_ERROR, 1)
            "ReferenceError" -> JsErrorConstructor(JsErrorPrototype.REFERENCE_ERROR, 1)
            "URIError" -> JsErrorConstructor(JsErrorPrototype.URI_ERROR, 1)
            "EvalError" -> JsErrorConstructor(JsErrorPrototype.EVAL_ERROR, 1)
            "AggregateError" -> JsErrorConstructor(JsErrorPrototype.AGGREGATE_ERROR, 2)
            "Object" -> JsObjectConstructor()
            "Function" -> JsFunctionConstructor()
            "Symbol" -> JsSymbolConstructor()
            "Array" -> JsArrayConstructor()
            "String" -> JsStringConstructor()
            "Number" -> JsNumberConstructor(this)
            "Date" -> JsDateConstructor()
            "Boolean" -> JsBooleanConstructor()
            "RegExp" -> JsRegexConstructor()
            "Map" -> JsMapConstructor()
            "Set" -> JsSetConstructor()
            else -> return null
        }
        map[name] = c
        // QUIRK Q537 (fixed): a NativeError constructor's [[Prototype]] is %Error% (§20.5.6.2)
        if (c is JsErrorConstructor && name != "Error") c.prototype = builtinConstructor("Error")
        return c
    }

    private fun initGlobal(key: String): Any? = when (key) {
        "undefined" -> JsUndefined
        "NaN" -> Double.NaN
        "Infinity" -> Double.POSITIVE_INFINITY
        "globalThis" -> thisObject
        "parseInt" -> parseIntFunction
        "parseFloat" -> parseFloatFunction
        "isNaN" -> JsBuiltinMethod("isNaN", 1) { ctx, args -> toNumber(args, ctx).toDouble().isNaN() }
        "isFinite" -> JsBuiltinMethod("isFinite", 1) { ctx, args -> toNumber(args, ctx).toDouble().isFinite() }
        "encodeURIComponent" -> uriFunction("encodeURIComponent", UriCodec::encodeUriComponent)
        "decodeURIComponent" -> uriFunction("decodeURIComponent", UriCodec::decodeUriComponent)
        "encodeURI" -> uriFunction("encodeURI", UriCodec::encodeUri)
        "decodeURI" -> uriFunction("decodeURI", UriCodec::decodeUri)
        "eval" -> JsBuiltinMethod("eval", 1) { c, args -> indirectEval(c, args) }
        "Math" -> JsMath()
        "JSON" -> JsJson()
        in CONSTRUCTORS -> builtinConstructor(key)
        else -> null
    }

    /**
     * Indirect eval (§19.2.1.1 with the global realm): a non-string argument is returned as is; the
     * source runs in the global scope; a parse failure is a catchable `SyntaxError`.
     */
    private fun indirectEval(context: Context, args: Array<Any?>): Any? {
        val src = args.firstOrNull() ?: return if (args.isEmpty()) JsUndefined else null
        if (src !is String) return src
        // a direct call (`eval(src)`) from strict code runs strict eval code (§19.2.1.1); the direct-eval
        // scope (the caller's locals) is not modelled: names resolve against the global environment
        val cc = context as? CoreContext
        val callee = cc?.node
        val direct = callee != null && callee.type == NodeType.REF_EXPR && callee.text == "eval"
        try {
            return engine.evalRaw(src, strict = direct && cc?.parent?.strict == true)
        } catch (pe: ParserException) {
            throw JsErrorException.syntaxError(pe.message ?: "syntax error")
        }
    }

    //=== Context ======================================================================================================

    override val parentContext: Context? get() = null
    override val scope: ContextScope get() = ContextScope.ROOT
    override val depth: Int get() = -1
    override val node: Node? get() = null
    override val path: String get() = "ROOT"
    override val iteration: Int get() = -1
    override val callInfo: CallInfo? get() = null
    override val callArgs: Array<Any?>? get() = null
    override val returnValue: Any? get() = null
    override val errorThrown: Any? get() = null
    override val exitType: ExitType? get() = null

    override fun toString(): String = "ROOT"

    companion object {
        /** `NaN`, `Infinity`, `undefined`: the immutable value properties of the global object. */
        val VALUE_PROPERTIES = setOf("NaN", "Infinity", "undefined")

        private val CONSTRUCTORS = setOf(
            "Error", "TypeError", "RangeError", "SyntaxError", "ReferenceError", "URIError", "EvalError", "AggregateError",
            "Object", "Function", "Symbol", "Array", "String", "Number", "Boolean", "RegExp", "Date", "Map", "Set",
        )

        /** Every name [initGlobal] can produce. */
        private val GLOBAL_NAMES: Set<String> = VALUE_PROPERTIES + CONSTRUCTORS + setOf(
            "globalThis", "parseInt", "parseFloat", "isNaN", "isFinite",
            "encodeURIComponent", "decodeURIComponent", "encodeURI", "decodeURI", "eval", "Math", "JSON",
        )

        /**
         * `parseInt(string, radix)` (§19.2.5): ToString then ToInt32(radix).
         * QUIRK Q243 (fixed): upstream's `parseInt` / `parseFloat` read the argument with host
         * `toString` (an object's `toString` / `valueOf` was never called) and the radix with a
         * saturating conversion; `isNaN` / `isFinite` / the URI functions were plain lambdas (`typeof`
         * `"object"`, no `name` / `length`) and `isNaN({valueOf(){return 1}})` was `true`.
         */
        private fun parseInt(ctx: Context, args: Array<Any?>): Any? {
            val s = argString(args, ctx)
            val radix = if (args.size > 1 && args[1] !== JsUndefined) Terms.toInt32(Terms.toNumberCoerce(args[1], ctx as? CoreContext)) else 0
            return Terms.parseInt(s, radix)
        }

        /** Spec ToString of the first argument (`undefined` when absent). */
        private fun argString(args: Array<Any?>, ctx: Context): String {
            val v = if (args.isEmpty()) JsUndefined else args[0]
            val cc = ctx as? CoreContext
            val prim = if (v is ObjectLike) Terms.toPrimitive(v, "string", cc) else v
            return Terms.toStringCoerce(prim, cc)
        }

        /** Spec ToNumber of the first argument (`undefined` -> NaN). */
        private fun toNumber(args: Array<Any?>, ctx: Context): Number {
            val v = if (args.isEmpty()) JsUndefined else args[0]
            return Terms.toNumberCoerce(v, ctx as? CoreContext)
        }

        private fun uriFunction(name: String, codec: (String) -> String): JsBuiltinMethod =
            JsBuiltinMethod(name, 1) { ctx, args -> codec(argString(args, ctx)) }
    }
}
