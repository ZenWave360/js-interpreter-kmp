package com.asyncapi.kmp.jsinterpreter.runtime

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Shortest round-trip digits (ECMAScript Number::toString step 5): minimal k such that the k-digit
 * decimal parses back to the same double; among k-digit candidates, the one closest to the exact value.
 * Independent of the JDK's `Double.toString` (not shortest before JDK 19).
 */
internal actual fun jsDoubleToString(value: Double): String {
    if (value.isNaN()) return "NaN"
    if (value == 0.0) return "0" // +0 and -0
    if (value.isInfinite()) return if (value > 0) "Infinity" else "-Infinity"
    val negative = value < 0
    val abs = kotlin.math.abs(value)
    val exact = BigDecimal(abs)
    for (p in 1..17) {
        val rounded = exact.round(MathContext(p, RoundingMode.HALF_EVEN))
        val ulp = rounded.ulp()
        val best = listOf(rounded, rounded.subtract(ulp), rounded.add(ulp))
            .filter { it.signum() > 0 && it.toDouble() == abs }
            .minByOrNull { it.subtract(exact).abs() }
            ?: continue
        val stripped = best.stripTrailingZeros()
        val digits = stripped.unscaledValue().toString()
        val n = digits.length - stripped.scale()
        return formatJsNumber(negative, digits, n)
    }
    error("unreachable: 17 digits always round-trip a double")
}
