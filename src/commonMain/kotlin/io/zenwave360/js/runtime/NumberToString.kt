// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * ECMAScript `Number::toString(x)` (§6.1.6.1.13) for a double: shortest round-trip digits, spec layout
 * (`1e+21`, `1e-7`, `0` for `-0`). Identical on JVM and JS: JS delegates to `String(x)`, JVM computes the
 * digits itself (the JDK's `Double.toString` is not shortest before JDK 19, QUIRK Q232).
 *
 * Upstream: `Terms.numberToString` (built on `Double.toString` + `BigDecimal`).
 */
internal expect fun jsDoubleToString(value: Double): String

/**
 * ECMAScript Number::toString layout, given the shortest round-trip decimal digits of |x| and exponent
 * [n] such that |x| = 0.digits × 10^n. Used by platforms that compute digits themselves.
 */
internal fun formatJsNumber(negative: Boolean, digits: String, n: Int): String {
    val k = digits.length
    val body = when {
        n in k..21 -> digits + "0".repeat(n - k)
        n in 1..21 -> digits.substring(0, n) + "." + digits.substring(n)
        n in -5..0 -> "0." + "0".repeat(-n) + digits
        else -> {
            val e = n - 1
            val sign = if (e < 0) "-" else "+"
            val mantissa = if (k == 1) digits else digits.substring(0, 1) + "." + digits.substring(1)
            "${mantissa}e$sign${if (e < 0) -e else e}"
        }
    }
    return if (negative) "-$body" else body
}
