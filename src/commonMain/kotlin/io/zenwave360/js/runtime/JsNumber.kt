// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Boxed `Number` (`new Number(x)`); the primitive is a host `Number` (`Int` or `Double`).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsNumber.java.
 */
internal class JsNumber(val value: Number) : JsObject(null, JsNumberPrototype), JsPrimitive {
    override val jsValue: Any? get() = value

    override fun toString(): String = Terms.numberToString(value)
}

/**
 * The `Number` constructor (§21.1.1) and statics, one instance per engine ([ContextRoot.builtinConstructor]).
 * `Number.parseInt` / `parseFloat` are the engine's own `parseInt` / `parseFloat` (identity, §21.1.2.12-13).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsNumberConstructor.java (+ `JsNumber.getObject`).
 * Integral constants are `Double` (no `Long` in the value domain). BigInt is out of scope (D38).
 */
internal class JsNumberConstructor(root: ContextRoot) : JsFunction() {

    init {
        name = "Number"
        length = 1
        val constant = Attrs.INTRINSIC
        defineOwn("EPSILON", 2.220446049250313E-16, constant)
        defineOwn("MAX_VALUE", Double.MAX_VALUE, constant)
        defineOwn("MIN_VALUE", Double.MIN_VALUE, constant)
        defineOwn("MAX_SAFE_INTEGER", 9007199254740991.0, constant)
        defineOwn("MIN_SAFE_INTEGER", -9007199254740991.0, constant)
        defineOwn("POSITIVE_INFINITY", Double.POSITIVE_INFINITY, constant)
        defineOwn("NEGATIVE_INFINITY", Double.NEGATIVE_INFINITY, constant)
        defineOwn("NaN", Double.NaN, constant)
        method("isFinite", 1) { v -> v is Number && v.toDouble().isFinite() }
        method("isInteger", 1) { v -> v is Number && isInteger(v.toDouble()) }
        method("isNaN", 1) { v -> v is Number && v.toDouble().isNaN() }
        method("isSafeInteger", 1) { v ->
            v is Number && isInteger(v.toDouble()) && kotlin.math.abs(v.toDouble()) <= 9007199254740991.0
        }
        val methodAttrs = Attrs.WRITABLE or Attrs.CONFIGURABLE or Attrs.INTRINSIC
        defineOwn("parseInt", root.parseIntFunction, methodAttrs)
        defineOwn("parseFloat", root.parseFloatFunction, methodAttrs)
        defineOwn("prototype", JsNumberPrototype, Attrs.INTRINSIC)
    }

    private fun isInteger(d: Double): Boolean = d.isFinite() && kotlin.math.floor(d) == d

    private fun method(name: String, length: Int, body: (Any?) -> Any?) {
        val fn = JsBuiltinMethod(name, length, JsCallable { _, args -> body(if (args.isEmpty()) JsUndefined else args[0]) })
        defineOwn(name, fn, Attrs.WRITABLE or Attrs.CONFIGURABLE or Attrs.INTRINSIC)
    }

    override fun isConstructable(): Boolean = true

    /** §21.1.1.1: ToNumeric of the argument (`0` when absent); boxed under `new`. */
    override fun call(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        var n: Number = 0
        if (args.isNotEmpty()) {
            n = Terms.toNumberCoerce(args[0], cc)
            if (cc != null && cc.isError()) return JsUndefined
        }
        return if (context.callInfo?.constructor == true) JsNumber(n) else n
    }

    override fun toString(): String = "function Number() { [native code] }"
}

/**
 * `Number.prototype` (§21.1.3), itself a Number object with value `+0`. Methods require a Number
 * receiver (TypeError otherwise).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsNumberPrototype.java. Formatting is [NumberFormat]
 * (Q513). QUIRK Q514 (fixed): `toString(radix)` / `toFixed` / `toPrecision` / `toExponential` argument
 * coercion and range checks follow the spec order (receiver check, then ToIntegerOrInfinity of the
 * argument, then NaN / Infinity short-circuits, then the range check); `toLocaleString` is
 * locale-independent (sandbox: en-US style grouping, `minimumFractionDigits` / `maximumFractionDigits`
 * honored) instead of using the JVM default locale.
 */
internal object JsNumberPrototype : Prototype(JsObjectPrototype) {

    init {
        def("toFixed", 1, ::toFixed)
        def("toPrecision", 1, ::toPrecision)
        def("toExponential", 1, ::toExponential)
        def("toLocaleString", 0, ::toLocaleString)
        def("toString", 1, ::toStringMethod)
        def("valueOf", 0) { c, _ -> thisNumber(c) }
        installConstructor("Number")
    }

    override fun toString(): String = "Number.prototype"

    private fun def(name: String, length: Int, body: (Context, Array<Any?>) -> Any?) {
        install(name, length, JsCallable { c, a ->
            try {
                body(c, a)
            } catch (_: Pending) {
                JsUndefined
            }
        })
    }

    /** §21.1.3 thisNumberValue. */
    private fun thisNumber(context: Context): Number {
        return when (val t = context.thisObject) {
            is Number -> t
            is JsNumber -> t.value
            JsNumberPrototype -> 0
            else -> throw JsErrorException.typeError("Number.prototype method called on incompatible receiver")
        }
    }

    private fun arg(args: Array<Any?>, i: Int): Any? = if (i < args.size) args[i] else JsUndefined

    private fun integerArg(args: Array<Any?>, i: Int, context: Context): Double =
        ArrayOps.toInteger(arg(args, i), context as? CoreContext)

    private fun toStringMethod(context: Context, args: Array<Any?>): Any? {
        val n = thisNumber(context)
        val r = arg(args, 0)
        val radix = if (r === JsUndefined) 10.0 else integerArg(args, 0, context)
        if (radix < 2 || radix > 36) throw JsErrorException.rangeError("toString() radix must be between 2 and 36")
        val d = n.toDouble()
        if (radix == 10.0 || d.isNaN() || d.isInfinite() || d == 0.0) return Terms.numberToString(n)
        return NumberFormat.toRadix(d, radix.toInt())
    }

    private fun toFixed(context: Context, args: Array<Any?>): Any? {
        val x = thisNumber(context).toDouble()
        val f = integerArg(args, 0, context)
        if (!f.isFinite() || f < 0 || f > 100) throw JsErrorException.rangeError("toFixed() digits argument must be between 0 and 100")
        return JsScalars.toFixed(x, f.toInt())
    }

    private fun toExponential(context: Context, args: Array<Any?>): Any? {
        val x = thisNumber(context).toDouble()
        val fArg = integerArg(args, 0, context)
        if (x.isNaN()) return "NaN"
        if (x.isInfinite()) return if (x > 0) "Infinity" else "-Infinity"
        if (!fArg.isFinite() || fArg < 0 || fArg > 100) throw JsErrorException.rangeError("toExponential() fractionDigits must be between 0 and 100")
        val f = if (arg(args, 0) === JsUndefined) -1 else fArg.toInt()
        if (x == 0.0) return if (f <= 0) "0e+0" else "0." + "0".repeat(f) + "e+0"
        return NumberFormat.toExponential(x, f)
    }

    private fun toPrecision(context: Context, args: Array<Any?>): Any? {
        val x = thisNumber(context).toDouble()
        if (arg(args, 0) === JsUndefined) return Terms.numberToString(x)
        val p = integerArg(args, 0, context)
        if (x.isNaN()) return "NaN"
        if (x.isInfinite()) return if (x > 0) "Infinity" else "-Infinity"
        if (!p.isFinite() || p < 1 || p > 100) throw JsErrorException.rangeError("toPrecision() precision must be between 1 and 100")
        if (x == 0.0) return if (p == 1.0) "0" else "0." + "0".repeat(p.toInt() - 1)
        return NumberFormat.toPrecision(x, p.toInt())
    }

    /** Locale-independent (sandbox); `[locales, options]`, only the fraction-digit options are honored. */
    private fun toLocaleString(context: Context, args: Array<Any?>): Any? {
        val x = thisNumber(context).toDouble()
        val cc = context as? CoreContext
        val options = arg(args, 1) as? ObjectLike
        var minFrac = 0
        var maxFrac = 3
        if (options != null) {
            val mn = options.getMember("minimumFractionDigits", options, cc)
            val mx = options.getMember("maximumFractionDigits", options, cc)
            if (mn is Number) minFrac = mn.toInt().coerceIn(0, 100)
            if (mx is Number) maxFrac = mx.toInt().coerceIn(0, 100)
            if (mn is Number && mx !is Number && maxFrac < minFrac) maxFrac = minFrac
            if (mx is Number && mn !is Number && minFrac > maxFrac) minFrac = maxFrac
            if (minFrac > maxFrac) throw JsErrorException.rangeError("maximumFractionDigits value is out of range.")
        }
        return NumberFormat.toLocale(x, minFrac, maxFrac)
    }
}
