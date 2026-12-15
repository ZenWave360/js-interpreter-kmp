// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.math.ceil
import kotlin.math.log10

/**
 * Pure Kotlin ECMAScript `Number::toString` (§6.1.6.1.20): shortest round-trip digits by the exact
 * free-format algorithm of Steele & White / Burger & Dybvig (big-integer arithmetic, no estimation error),
 * last digit closest to the exact value, ties to the even digit. Same result as the JVM actual (cross-checked
 * once against it). Kotlin/Native only; JVM and JS keep their actuals.
 */
internal object ShortestDouble {

    fun toJsString(value: Double): String {
        if (value.isNaN()) return "NaN"
        if (value == 0.0) return "0" // +0 and -0
        if (value.isInfinite()) return if (value > 0) "Infinity" else "-Infinity"
        val negative = value < 0
        val abs = if (negative) -value else value
        if (abs < 9.007199254740992E15 && abs == kotlin.math.floor(abs)) {
            val s = abs.toLong().toString()
            return if (negative) "-$s" else s
        }
        val d = digits(abs)
        return formatJsNumber(negative, d.digits, d.n)
    }

    /** Shortest round-trip digits of positive finite [abs]: `abs ≈ 0.digits × 10^n`, no trailing zeros. */
    fun digits(abs: Double): NumberFormat.Decimal {
        val bits = abs.toRawBits()
        val biased = ((bits ushr 52) and 0x7FF).toInt()
        val frac = bits and ((1L shl 52) - 1)
        val f: Long
        val e: Int
        if (biased == 0) {
            f = frac
            e = -1074
        } else {
            f = frac or (1L shl 52)
            e = biased - 1075
        }
        // round-half-even parsing: interval bounds belong to the value when the mantissa is even
        val even = (f and 1L) == 0L
        // at a power of two (not the smallest normal) the gap below is half the gap above
        val closer = frac == 0L && biased > 1
        val r: Big
        val s: Big
        val mPlus: Big
        val mMinus: Big
        if (e >= 0) {
            if (!closer) {
                r = Big.of(f).shl(e + 1); s = Big.of(2); mPlus = Big.of(1).shl(e); mMinus = Big.of(1).shl(e)
            } else {
                r = Big.of(f).shl(e + 2); s = Big.of(4); mPlus = Big.of(1).shl(e + 1); mMinus = Big.of(1).shl(e)
            }
        } else {
            if (!closer) {
                r = Big.of(f).shl(1); s = Big.of(1).shl(1 - e); mPlus = Big.of(1); mMinus = Big.of(1)
            } else {
                r = Big.of(f).shl(2); s = Big.of(1).shl(2 - e); mPlus = Big.of(2); mMinus = Big.of(1)
            }
        }
        var k = ceil(log10(abs)).toInt()
        if (k >= 0) s.mulPow10(k) else {
            r.mulPow10(-k); mPlus.mulPow10(-k); mMinus.mulPow10(-k)
        }
        // fix the estimate: (r + m+) / s must lie in [0.1, 1) (bounds per `even`)
        while (high(r, mPlus, s, even)) {
            s.mulSmall(10)
            k++
        }
        while (true) {
            val r10 = r.copy().also { it.mulSmall(10) }
            val m10 = mPlus.copy().also { it.mulSmall(10) }
            if (high(r10, m10, s, even)) break
            r.mulSmall(10); mPlus.mulSmall(10); mMinus.mulSmall(10)
            k--
        }
        val out = StringBuilder(17)
        while (true) {
            r.mulSmall(10); mPlus.mulSmall(10); mMinus.mulSmall(10)
            var d = 0
            while (r.compareTo(s) >= 0) {
                r.sub(s)
                d++
            }
            val c = r.compareTo(mMinus)
            val tc1 = if (even) c <= 0 else c < 0
            val tc2 = high(r, mPlus, s, even)
            if (!tc1 && !tc2) {
                out.append('0' + d)
                continue
            }
            if (tc1 && tc2) {
                // both d and d + 1 round-trip: the closer one, ties to even
                val twice = r.copy().also { it.mulSmall(2) }.compareTo(s)
                if (twice > 0 || (twice == 0 && d % 2 == 1)) d++
            } else if (tc2) {
                d++
            }
            out.append('0' + d)
            break
        }
        return NumberFormat.Decimal(out.toString().trimEnd('0'), k)
    }

    /** `r + m >= s` (or `>` when the upper bound is excluded). */
    private fun high(r: Big, m: Big, s: Big, even: Boolean): Boolean {
        val c = r.copy().also { it.add(m) }.compareTo(s)
        return if (even) c >= 0 else c > 0
    }

    /** Minimal mutable non-negative big integer: little-endian 32-bit limbs. */
    class Big private constructor(private var mag: IntArray, private var len: Int) {

        fun copy(): Big = Big(mag.copyOf(), len)

        private fun ensure(n: Int) {
            if (mag.size < n) mag = mag.copyOf(maxOf(n, mag.size * 2))
        }

        fun shl(bits: Int): Big {
            if (len == 0 || bits == 0) return this
            val words = bits ushr 5
            val shift = bits and 31
            val newLen = len + words + 1
            val res = IntArray(newLen)
            for (i in 0 until len) {
                val v = mag[i].toLong() and MASK
                val lo = (v shl shift)
                res[i + words] = res[i + words] or lo.toInt()
                res[i + words + 1] = res[i + words + 1] or (lo ushr 32).toInt()
            }
            mag = res
            len = newLen
            trim()
            return this
        }

        fun mulSmall(m: Int) {
            var carry = 0L
            val mm = m.toLong() and MASK
            for (i in 0 until len) {
                val v = (mag[i].toLong() and MASK) * mm + carry
                mag[i] = v.toInt()
                carry = v ushr 32
            }
            if (carry != 0L) {
                ensure(len + 1)
                mag[len++] = carry.toInt()
            }
        }

        fun mulPow10(n: Int) {
            var k = n
            while (k >= 9) {
                mulSmall(1_000_000_000)
                k -= 9
            }
            if (k > 0) mulSmall(POW10[k])
        }

        fun add(o: Big) {
            val n = maxOf(len, o.len)
            ensure(n + 1)
            var carry = 0L
            for (i in 0 until n) {
                val a = if (i < len) mag[i].toLong() and MASK else 0L
                val b = if (i < o.len) o.mag[i].toLong() and MASK else 0L
                val v = a + b + carry
                mag[i] = v.toInt()
                carry = v ushr 32
            }
            len = n
            if (carry != 0L) mag[len++] = carry.toInt()
        }

        /** this -= o; requires this >= o. */
        fun sub(o: Big) {
            var borrow = 0L
            for (i in 0 until len) {
                val a = mag[i].toLong() and MASK
                val b = if (i < o.len) o.mag[i].toLong() and MASK else 0L
                var v = a - b - borrow
                if (v < 0) {
                    v += 1L shl 32
                    borrow = 1
                } else {
                    borrow = 0
                }
                mag[i] = v.toInt()
            }
            trim()
        }

        operator fun compareTo(o: Big): Int {
            if (len != o.len) return if (len < o.len) -1 else 1
            for (i in len - 1 downTo 0) {
                val a = mag[i].toLong() and MASK
                val b = o.mag[i].toLong() and MASK
                if (a != b) return if (a < b) -1 else 1
            }
            return 0
        }

        private fun trim() {
            while (len > 0 && mag[len - 1] == 0) len--
        }

        companion object {
            private const val MASK = 0xFFFFFFFFL
            private val POW10 = intArrayOf(1, 10, 100, 1000, 10_000, 100_000, 1_000_000, 10_000_000, 100_000_000)

            fun of(v: Long): Big {
                val b = Big(IntArray(4), 2)
                b.mag[0] = v.toInt()
                b.mag[1] = (v ushr 32).toInt()
                b.trim()
                return b
            }
        }
    }
}
