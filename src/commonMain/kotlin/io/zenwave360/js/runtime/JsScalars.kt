// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * The scalar bodies behind `Math.round` (J.013) and `Number.prototype.toFixed`, reachable without an
 * engine. Public API is not needed by the host contract, so this stays internal (D9).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsScalars.java. Digit generation is
 * [NumberFormat] (exact, JVM/JS identical; QUIRK Q513).
 */
internal object JsScalars {

    /** Spec §21.3.2.28: ties toward +Infinity (`round(-1.5) == -1`), not away from zero. */
    fun round(x: Double): Double = NumberFormat.round(x)

    /** Spec §21.1.3.3 with the RangeError text the installed method throws. */
    fun toFixed(value: Double, digits: Int): String {
        if (digits < 0 || digits > 100) throw JsErrorException.rangeError("toFixed() digits argument must be between 0 and 100")
        if (value.isNaN()) return "NaN"
        if (value == Double.POSITIVE_INFINITY) return "Infinity"
        if (value == Double.NEGATIVE_INFINITY) return "-Infinity"
        if (kotlin.math.abs(value) >= 1e21) return Terms.numberToString(value)
        return NumberFormat.toFixed(value, digits)
    }
}
