// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.acosh
import kotlin.math.asin
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.atanh
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.expm1
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh
import kotlin.math.truncate
import kotlin.random.Random

/**
 * The `Math` global (ES 21.3), one instance per engine ([ContextRoot]). Constants are all-false
 * attributes; methods are writable + configurable, non-enumerable [JsBuiltinMethod]s (so
 * `Math.cos.length === 1` and `Math.cos === Math.cos`). Every argument goes through ToNumber (user
 * `valueOf` runs; a throw unwinds via [Pending]).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsMath.java.
 * QUIRK Q520 (fixed): upstream swallowed any exception into NaN, read `args[0]` without an arity check
 * (`Math.abs()` threw a host exception), coerced `fround` / `imul` with host `Number.intValue()`
 * (saturating, not ToInt32), threw a RangeError from `acosh(x < 1)` (spec: NaN), used the naive
 * `log(x) / log(2)` for `log2` (`Math.log2(8)` was not exactly 3) and `pow(1, Infinity)` was 1 (JVM
 * `Math.pow`; spec: NaN). The numeric kernels are `kotlin.math` (same results on JVM and JS except where
 * the spec differs; those cases are guarded explicitly).
 */
internal class JsMath : JsObject() {

    init {
        val constant = Attrs.INTRINSIC
        defineOwn("E", 2.718281828459045, constant)
        defineOwn("LN10", 2.302585092994046, constant)
        defineOwn("LN2", 0.6931471805599453, constant)
        defineOwn("LOG2E", 1.4426950408889634, constant)
        defineOwn("LOG10E", 0.4342944819032518, constant)
        defineOwn("PI", 3.141592653589793, constant)
        defineOwn("SQRT1_2", 0.7071067811865476, constant)
        defineOwn("SQRT2", 1.4142135623730951, constant)
        defineOwn("@@toStringTag", "Math", Attrs.CONFIGURABLE or Attrs.INTRINSIC)

        unary("abs") { abs(it) }
        unary("acos") { acos(it) }
        unary("acosh") { if (it < 1.0) Double.NaN else acosh(it) }
        unary("asin") { asin(it) }
        unary("asinh") { if (it.isNaN() || it == 0.0 || it.isInfinite()) it else asinh(it) }
        unary("atan") { atan(it) }
        binary("atan2") { y, x -> atan2(y, x) }
        unary("atanh") {
            when {
                it.isNaN() || abs(it) > 1.0 -> Double.NaN
                it == 1.0 -> Double.POSITIVE_INFINITY
                it == -1.0 -> Double.NEGATIVE_INFINITY
                it == 0.0 -> it // keeps -0
                else -> atanh(it)
            }
        }
        unary("cbrt") { cbrt(it) }
        unary("ceil") { ceil(it) }
        method("clz32", 1) { cc, args -> arg(args, 0, cc).let { Terms.toInt32(it).countLeadingZeroBits() } }
        unary("cos") { cos(it) }
        unary("cosh") { cosh(it) }
        unary("exp") { exp(it) }
        unary("expm1") { expm1(it) }
        unary("floor") { floor(it) }
        unary("fround") { fround(it) }
        method("hypot", 2) { cc, args -> hypotOf(DoubleArray(args.size) { arg(args, it, cc).toDouble() }) }
        method("imul", 2) { cc, args ->
            val a = Terms.toInt32(arg(args, 0, cc))
            val b = Terms.toInt32(arg(args, 1, cc))
            a * b
        }
        unary("log") { ln(it) }
        unary("log10") { log10(it) }
        unary("log1p") { ln1p(it) }
        unary("log2") { log2(it) }
        method("max", 2) { cc, args -> extremum(args, cc, Double.NEGATIVE_INFINITY) { a, b -> max(a, b) } }
        method("min", 2) { cc, args -> extremum(args, cc, Double.POSITIVE_INFINITY) { a, b -> min(a, b) } }
        binary("pow") { x, y -> pow(x, y) }
        method("random", 0) { _, _ -> Random.nextDouble() }
        unary("round") { JsScalars.round(it) }
        unary("sign") { if (it.isNaN() || it == 0.0) it else if (it > 0) 1.0 else -1.0 }
        unary("sin") { sin(it) }
        unary("sinh") { sinh(it) }
        unary("sqrt") { sqrt(it) }
        unary("tan") { tan(it) }
        unary("tanh") { tanh(it) }
        unary("trunc") { truncate(it) }
    }

    override fun toString(): String = "[object Math]"

    private fun method(name: String, length: Int, body: (CoreContext?, Array<Any?>) -> Any?) {
        val fn = JsCallable { c, a ->
            try {
                body(c as? CoreContext, a).let { if (it is Double) Terms.narrow(it) else it }
            } catch (_: Pending) {
                JsUndefined
            }
        }
        defineOwn(name, JsBuiltinMethod(name, length, fn), Attrs.WRITABLE or Attrs.CONFIGURABLE or Attrs.INTRINSIC)
    }

    private fun unary(name: String, f: (Double) -> Double) =
        method(name, 1) { cc, args -> f(arg(args, 0, cc).toDouble()) }

    private fun binary(name: String, f: (Double, Double) -> Double) =
        method(name, 2) { cc, args ->
            val x = arg(args, 0, cc).toDouble()
            f(x, arg(args, 1, cc).toDouble())
        }

    companion object {
        private const val LN2 = 0.6931471805599453

        /** ToNumber of argument [i] (`undefined` when absent); a user throw unwinds via [Pending]. */
        private fun arg(args: Array<Any?>, i: Int, cc: CoreContext?): Number {
            val n = Terms.toNumberCoerce(if (i < args.size) args[i] else JsUndefined, cc)
            ArrayOps.ck(cc)
            return n
        }

        /** 21.3.2.24-25: every argument is coerced (left to right) before the fold; NaN wins. */
        private inline fun extremum(args: Array<Any?>, cc: CoreContext?, start: Double, fold: (Double, Double) -> Double): Double {
            val coerced = DoubleArray(args.size) { arg(args, it, cc).toDouble() }
            var r = start
            for (d in coerced) {
                if (d.isNaN()) return Double.NaN
                r = fold(r, d)
            }
            return r
        }

        /** 21.3.2.18: an infinity wins over NaN; no arguments is +0. */
        private fun hypotOf(values: DoubleArray): Double {
            if (values.any { it.isInfinite() }) return Double.POSITIVE_INFINITY
            if (values.any { it.isNaN() }) return Double.NaN
            if (values.isEmpty()) return 0.0
            var r = abs(values[0])
            for (i in 1 until values.size) r = hypot(r, values[i])
            return r
        }

        /**
         * Number::exponentiate (6.1.6.1.3): `pow(1, +-Infinity)` and `pow(+-1, NaN)` are NaN (JVM
         * `Math.pow` says 1).
         */
        fun pow(x: Double, y: Double): Double {
            if (y.isNaN()) return Double.NaN
            if (y.isInfinite() && abs(x) == 1.0) return Double.NaN
            return x.pow(y)
        }

        /** Exact for powers of two (`log2(8) == 3`), else `ln(x) / ln(2)`. */
        fun log2(x: Double): Double {
            if (x.isNaN() || x < 0.0) return Double.NaN
            if (x == 0.0) return Double.NEGATIVE_INFINITY
            if (x.isInfinite()) return x
            val bits = x.toRawBits()
            val exponent = ((bits ushr 52) and 0x7FF).toInt()
            if (exponent != 0 && (bits and 0xFFFFFFFFFFFFFL) == 0L) return (exponent - 1023).toDouble()
            return ln(x) / LN2
        }
    }
}
