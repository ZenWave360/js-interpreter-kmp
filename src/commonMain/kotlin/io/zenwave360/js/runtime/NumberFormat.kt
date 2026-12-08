// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.math.floor
import kotlin.math.nextUp

/**
 * Exact number formatting for `Number.prototype.toFixed` / `toExponential` / `toPrecision` /
 * `toString(radix)` / `toLocaleString` and `Math.round`, in common code so JVM and JS agree digit for
 * digit (no `String.format`, `BigDecimal`, `DecimalFormat`).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsScalars.java (`toFixed`, `round`) and the
 * formatting bodies of `JsNumberPrototype.java`.
 * QUIRK Q513 (fixed): upstream rounded `toFixed` on the shortest decimal form (`1.005.toFixed(2)` was
 * `"1.01"`; the exact binary value is below 1.005), `toPrecision` / `toExponential` used `String.format`
 * and `DecimalFormat` (JDK dependent, `toExponential(undefined)` capped at 16 digits), and
 * `toString(radix)` of a non-integer was base 10. All now round the exact value, half up (§21.1.3.3
 * "pick the larger n"); `toString(radix)` emits fractional digits.
 */
internal object NumberFormat {

    /** A positive decimal `0.digits * 10^n`; [digits] has no leading zero (trailing zeros possible). */
    class Decimal(val digits: String, val n: Int)

    /** Exact value of [abs] (> 0, finite). */
    fun exact(abs: Double): Decimal {
        val bits = abs.toRawBits()
        val biased = ((bits ushr 52) and 0x7FF).toInt()
        val frac = bits and ((1L shl 52) - 1)
        val m: Long
        val e: Int
        if (biased == 0) {
            m = frac
            e = -1074
        } else {
            m = frac or (1L shl 52)
            e = biased - 1075
        }
        val limbs = ArrayList<Long>() // little-endian base 1e9
        var rest = m
        while (rest > 0) {
            limbs.add(rest % BASE)
            rest /= BASE
        }
        if (e >= 0) {
            var k = e
            while (k > 0) {
                val step = if (k > 29) 29 else k
                mulSmall(limbs, 1L shl step)
                k -= step
            }
            val s = limbsToString(limbs)
            return Decimal(s, s.length)
        }
        var k = -e
        while (k > 0) {
            val step = if (k > 13) 13 else k
            mulSmall(limbs, POW5[step])
            k -= step
        }
        val s = limbsToString(limbs)
        return Decimal(s, s.length + e)
    }

    private const val BASE = 1_000_000_000L
    private val POW5 = LongArray(14).also {
        it[0] = 1
        for (i in 1..13) it[i] = it[i - 1] * 5
    }

    private fun mulSmall(limbs: MutableList<Long>, f: Long) {
        var carry = 0L
        for (i in limbs.indices) {
            val v = limbs[i] * f + carry
            limbs[i] = v % BASE
            carry = v / BASE
        }
        while (carry > 0) {
            limbs.add(carry % BASE)
            carry /= BASE
        }
    }

    private fun limbsToString(limbs: List<Long>): String {
        val sb = StringBuilder()
        sb.append(limbs[limbs.size - 1])
        for (i in limbs.size - 2 downTo 0) sb.append(limbs[i].toString().padStart(9, '0'))
        return sb.toString()
    }

    /** [digits] (exactly `keep` of them, zero padded) of a rounded [Decimal]; [n] grows on carry-out. */
    class Rounded(val digits: String, val n: Int)

    /** Rounds [d] to [keep] (>= 1) leading digits, half up on the exact value. */
    fun roundTo(d: Decimal, keep: Int): Rounded {
        val digits = d.digits
        if (keep >= digits.length) return Rounded(digits + "0".repeat(keep - digits.length), d.n)
        val head = digits.substring(0, keep).toCharArray()
        if (digits[keep] >= '5') {
            var i = keep - 1
            while (i >= 0) {
                if (head[i] == '9') {
                    head[i] = '0'
                    i--
                } else {
                    head[i]++
                    break
                }
            }
            if (i < 0) return Rounded("1" + head.concatToString().dropLast(1), d.n + 1)
        }
        return Rounded(head.concatToString(), d.n)
    }

    /** Shortest round-trip digits of positive finite [abs], read off the spec Number::toString text. */
    fun shortest(abs: Double): Decimal {
        val s = jsDoubleToString(abs)
        val ePos = s.indexOf('e')
        val mant = if (ePos < 0) s else s.substring(0, ePos)
        val exp = if (ePos < 0) 0 else s.substring(ePos + 1).toInt()
        val dot = mant.indexOf('.')
        val intLen = if (dot < 0) mant.length else dot
        val all = mant.replace(".", "")
        val lead = all.indexOfFirst { it != '0' }
        val digits = all.substring(lead).trimEnd('0')
        return Decimal(digits, intLen - lead + exp)
    }

    /** N = round(abs * 10^f) as decimal digits (no leading zeros), [abs] >= 0 finite. */
    private fun scaledInteger(abs: Double, f: Int): String {
        if (abs == 0.0) return "0"
        val d = exact(abs)
        val keep = d.n + f
        return when {
            keep < 0 -> "0"
            keep == 0 -> if (d.digits[0] >= '5') "1" else "0"
            else -> {
                val r = roundTo(d, keep)
                // carry-out: the integer gained a digit, so append the zero that [roundTo] dropped
                if (r.n > d.n) r.digits + "0" else r.digits
            }
        }
    }

    /** `toFixed` body for finite `|x| < 1e21`, [f] in 0..100 (§21.1.3.3 steps 8-12). */
    fun toFixed(x: Double, f: Int): String {
        val neg = x < 0
        var n = scaledInteger(if (neg) -x else x, f)
        if (f != 0) {
            if (n.length <= f) n = "0".repeat(f + 1 - n.length) + n
            n = n.substring(0, n.length - f) + "." + n.substring(n.length - f)
        }
        return if (neg) "-$n" else n
    }

    private fun exponent(e: Int): String = (if (e < 0) "-" else "+") + (if (e < 0) -e else e)

    /** `toExponential` for finite non-zero [x]; [f] is the fraction digits, -1 for "as many as necessary". */
    fun toExponential(x: Double, f: Int): String {
        val neg = x < 0
        val a = if (neg) -x else x
        val digits: String
        val n: Int
        if (f < 0) {
            val d = shortest(a)
            digits = d.digits
            n = d.n
        } else {
            val r = roundTo(exact(a), f + 1)
            digits = r.digits
            n = r.n
        }
        val mant = if (digits.length == 1) digits else digits[0] + "." + digits.substring(1)
        return (if (neg) "-" else "") + mant + "e" + exponent(n - 1)
    }

    /** `toPrecision` for finite non-zero [x] and [p] in 1..100. */
    fun toPrecision(x: Double, p: Int): String {
        val neg = x < 0
        val r = roundTo(exact(if (neg) -x else x), p)
        val e = r.n - 1
        val digits = r.digits
        val body = when {
            e < -6 || e >= p -> {
                val mant = if (p == 1) digits else digits[0] + "." + digits.substring(1)
                mant + "e" + exponent(e)
            }
            e == p - 1 -> digits
            e >= 0 -> digits.substring(0, e + 1) + "." + digits.substring(e + 1)
            else -> "0." + "0".repeat(-(e + 1)) + digits
        }
        return if (neg) "-$body" else body
    }

    private const val CHARS = "0123456789abcdefghijklmnopqrstuvwxyz"

    /** `toString(radix)` for finite non-zero [x], [radix] in 2..36 (digit generation as V8's `DoubleToRadixCString`). */
    fun toRadix(x: Double, radix: Int): String {
        val neg = x < 0
        val value = if (neg) -x else x
        var integer = floor(value)
        var fraction = value - integer
        var delta = maxOf(0.0.nextUp(), 0.5 * (value.nextUp() - value))
        val frac = StringBuilder()
        if (fraction >= delta) {
            do {
                fraction *= radix
                delta *= radix
                val digit = fraction.toInt()
                frac.append(CHARS[digit])
                fraction -= digit
                if ((fraction > 0.5 || (fraction == 0.5 && (digit and 1) == 1)) && fraction + delta > 1) {
                    // round up, propagating the carry through the fraction digits
                    while (true) {
                        if (frac.isEmpty()) {
                            integer += 1
                            break
                        }
                        val dv = CHARS.indexOf(frac[frac.length - 1])
                        frac.setLength(frac.length - 1)
                        if (dv + 1 < radix) {
                            frac.append(CHARS[dv + 1])
                            break
                        }
                    }
                    break
                }
            } while (fraction >= delta)
        }
        val intPart = StringBuilder()
        var zeros = 0
        while (integer >= 9007199254740992.0) { // low digits are not representable
            integer /= radix
            zeros++
        }
        do {
            val rem = integer % radix
            intPart.append(CHARS[rem.toInt()])
            integer = (integer - rem) / radix
        } while (integer > 0)
        val sb = StringBuilder()
        if (neg) sb.append('-')
        sb.append(intPart.reversed())
        repeat(zeros) { sb.append('0') }
        if (frac.isNotEmpty()) sb.append('.').append(frac)
        return sb.toString()
    }

    /**
     * Locale-independent `toLocaleString` (sandbox: no host locale; en-US grouping and decimal point).
     * Rounds half up on the exact value to [maxFrac] digits, keeps at least [minFrac].
     */
    fun toLocale(x: Double, minFrac: Int, maxFrac: Int): String {
        if (x.isNaN()) return "NaN"
        if (x.isInfinite()) return if (x > 0) "∞" else "-∞"
        val neg = x < 0
        val a = if (neg) -x else x
        var n = scaledInteger(a, maxFrac)
        if (n.length <= maxFrac) n = "0".repeat(maxFrac + 1 - n.length) + n
        val intPart = n.substring(0, n.length - maxFrac)
        var fracPart = n.substring(n.length - maxFrac).trimEnd('0')
        if (fracPart.length < minFrac) fracPart = fracPart.padEnd(minFrac, '0')
        val sb = StringBuilder()
        val isZero = intPart.all { it == '0' } && fracPart.all { it == '0' }
        if (neg && !isZero) sb.append('-')
        for ((i, c) in intPart.withIndex()) {
            if (i > 0 && (intPart.length - i) % 3 == 0) sb.append(',')
            sb.append(c)
        }
        if (fracPart.isNotEmpty()) sb.append('.').append(fracPart)
        return sb.toString()
    }

    /** Spec §21.3.2.28 `Math.round`: ties toward +Infinity; the integer short-circuit matters near 2^53. */
    fun round(x: Double): Double {
        if (x.isNaN() || x.isInfinite() || x == 0.0) return x
        if (x == floor(x)) return x
        if (x > 0 && x < 0.5) return 0.0
        if (x < 0 && x >= -0.5) return -0.0
        return floor(x + 0.5)
    }
}
