// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.JsLexer
import io.zenwave360.js.parser.Token
import io.zenwave360.js.parser.TokenType
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/**
 * ECMAScript abstract operations and operators over JS values: conversions (ToPrimitive, ToNumber,
 * ToString, ToBoolean, ToPropertyKey, ToInt32, ToUint32), equality, relational, arithmetic, bitwise,
 * string concatenation, number literal values, iteration helpers.
 *
 * JS value representation: `null` = JS null, [JsUndefined], `Boolean`, `String`, numbers as `Int` or
 * `Double` ([narrow] yields `Int` when the double is an integer in `Int` range and not `-0`; any other
 * `Number` subtype is read through `toDouble()`), [ObjectLike] objects, host `Map`/`List` (live views).
 * Errors of user code (`valueOf`/`toString`/getters) surface via `CoreContext.isError()`; callers check
 * after each coercion and bail with [UNDEFINED]. Spec violations throw [JsErrorException].
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/Terms.java. Dropped: BigInt (excluded; `BIGINT`
 * tokens are rejected by the parser), `java.util.Date`/`java.time` and native-array/XML host values
 * (J.017 owns the host bridge), `incDecStep` (BigInt only). Methods keep the upstream names (`min` is
 * subtraction) so the interpreter port (J.008) maps 1:1.
 */
internal object Terms {

    val UNDEFINED: JsUndefined = JsUndefined

    // ---- number <-> string -------------------------------------------------------------------

    /**
     * Collapses an arithmetic result to `Int` when it is an integer in `Int` range (the common case
     * for array indices and counters); `-0.0`, fractions, NaN, infinities and larger magnitudes stay
     * `Double`. Upstream also produced `Long` for integers up to 2^63; every integral double is
     * exactly representable, so `Double` is kept instead (no `Long` in the value domain).
     */
    fun narrow(d: Double): Number {
        val i = d.toInt()
        if (i.toDouble() != d) return d
        if (i == 0 && 1.0 / d < 0) return d // -0.0 stays a double (observable via 1/x)
        return i
    }

    /**
     * Spec `Number::toString` (§6.1.6.1.13): every user-visible number to string site routes through
     * here. Same output on JVM and JS ([jsDoubleToString]).
     * QUIRK Q232 (fixed): upstream built on `Double.toString`, whose digits are not shortest before
     * JDK 19 (and which formats `1.0E21`, `30.0` differently), reshaped by string surgery.
     */
    fun numberToString(n: Number): String = if (n is Int) n.toString() else jsDoubleToString(n.toDouble())

    internal fun isJsWhiteSpace(c: Char): Boolean = when (c.code) {
        0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x20, 0xA0, 0x1680, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000, 0xFEFF -> true
        else -> c.code in 0x2000..0x200A
    }

    /**
     * Strips ECMAScript WhiteSpace + LineTerminator (§12.2, §12.3) from both ends.
     * QUIRK Q228 (fixed): upstream used `Character.isWhitespace` (accepts U+001C..U+001F, rejects
     * U+2007 and U+202F) and `String.trim` (anything <= U+0020, rejects NBSP) for parseInt/parseFloat.
     */
    fun stripJsWhiteSpace(s: String): String {
        val len = s.length
        var start = 0
        while (start < len && isJsWhiteSpace(s[start])) start++
        var end = len
        while (end > start && isJsWhiteSpace(s[end - 1])) end--
        return if (start == 0 && end == len) s else s.substring(start, end)
    }

    private fun digitOf(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'z' -> ch - 'a' + 10
        in 'A'..'Z' -> ch - 'A' + 10
        else -> -1
    }

    /**
     * Value of the digits `s[from, to)` (all valid for [radix]) as the nearest double: exact (round
     * half even) for radix 10 and powers of two as the spec requires, accumulated otherwise (the spec
     * allows an approximation for other radices).
     * QUIRK Q233 (fixed): upstream accumulated in a `long` that silently overflowed past 2^63.
     */
    private fun digitsToDouble(s: String, from: Int, to: Int, radix: Int): Double {
        if (radix == 10) return s.substring(from, to).toDouble()
        val bitsPer = when (radix) {
            2 -> 1
            4 -> 2
            8 -> 3
            16 -> 4
            32 -> 5
            else -> 0
        }
        if (bitsPer == 0) {
            var v = 0.0
            for (i in from until to) v = v * radix + digitOf(s[i])
            return v
        }
        var mant = 0L
        var bitLen = 0
        var dropped = 0
        var round = false
        var sticky = false
        for (i in from until to) {
            val d = digitOf(s[i])
            for (b in bitsPer - 1 downTo 0) {
                val bit = (d shr b) and 1
                if (bitLen == 0 && bit == 0) continue
                if (bitLen < 53) {
                    mant = (mant shl 1) or bit.toLong()
                    bitLen++
                } else {
                    if (dropped == 0) round = bit == 1 else if (bit == 1) sticky = true
                    dropped++
                }
            }
        }
        if (round && (sticky || (mant and 1L) == 1L)) mant++
        return mant.toDouble() * 2.0.pow(dropped)
    }

    /**
     * Global `parseInt` core (§19.2.5). Prefix `0x` is stripped for radix 0 and 16 only.
     * QUIRK Q233 (fixed): `parseInt('-0')` is `-0`, long digit strings no longer wrap.
     */
    fun parseInt(str: String?, radix: Int): Number {
        if (str == null) return Double.NaN
        val s = stripJsWhiteSpace(str)
        if (s.isEmpty()) return Double.NaN
        var negative = false
        var index = 0
        if (s[0] == '-') {
            negative = true
            index++
        } else if (s[0] == '+') {
            index++
        }
        var r = radix
        if (r != 0 && (r < 2 || r > 36)) return Double.NaN
        // Spec §19.2.5 step 10: the `0x`/`0X` prefix is stripped both when the radix is unspecified
        // (it then implies 16) and when 16 was passed explicitly. Any other radix leaves it alone.
        if ((r == 0 || r == 16) && radixPrefix(s, index) == 16) {
            r = 16
            index += 2
        } else if (r == 0) {
            r = 10
        }
        val start = index
        while (index < s.length) {
            val digit = digitOf(s[index])
            if (digit < 0 || digit >= r) break
            index++
        }
        if (index == start) return Double.NaN
        val value = digitsToDouble(s, start, index, r)
        return narrow(if (negative) -value else value)
    }

    /**
     * Global `parseFloat` core (§19.2.4): longest StrDecimalLiteral prefix; signed `Infinity` accepted,
     * radix prefixes are not (`parseFloat("0x10")` is 0). [asInt] reads integers only (radix prefix
     * allowed, no fraction/exponent).
     */
    fun parseFloat(str: String?, asInt: Boolean = false): Number {
        if (str == null) return Double.NaN
        val s = stripJsWhiteSpace(str)
        if (s.isEmpty()) return Double.NaN
        var index = 0
        if (s[index] == '-' || s[index] == '+') index++
        if (!asInt && s.startsWith("Infinity", index)) {
            return if (s[0] == '-') Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        }
        if (asInt) {
            val radix = fromRadixPrefix(s)
            if (radix != null) return narrow(radix.toDouble())
        }
        var foundDigit = false
        var seenDot = false
        while (index < s.length) {
            val ch = s[index]
            if (ch == '.' && !asInt && !seenDot) {
                seenDot = true
                index++
                continue
            }
            if (ch < '0' || ch > '9') break
            foundDigit = true
            index++
        }
        if (!foundDigit) return Double.NaN
        // ExponentPart is only consumed when well-formed: `parseFloat('1e')` is 1.
        if (!asInt && index < s.length && (s[index] == 'e' || s[index] == 'E')) {
            var p = index + 1
            if (p < s.length && (s[p] == '+' || s[p] == '-')) p++
            val digitsStart = p
            while (p < s.length && s[p] >= '0' && s[p] <= '9') p++
            if (p > digitsStart) index = p
        }
        return narrow(s.substring(0, index).toDouble())
    }

    /**
     * Spec ToNumber for a primitive/wrapper without invoking user code: objects are NaN here, callers
     * that must honor `valueOf`/`toString` use [toNumberCoerce]. `null` is 0, `undefined` NaN.
     */
    fun objectToNumber(o: Any?): Number {
        // a JsDate is a JsValue whose jsValue is its time value (NaN when invalid)
        val v = if (o is JsValue) o.jsValue else o
        return when (v) {
            is Number -> v
            is Boolean -> if (v) 1 else 0
            is String -> stringToNumber(v)
            null -> 0
            else -> Double.NaN // includes undefined
        }
    }

    /**
     * Spec ToNumber for built-ins that must invoke a host object's `@@toPrimitive` / `valueOf` /
     * `toString`. Errors from those propagate via `context.isError()`: callers check and bail.
     */
    fun toNumberCoerce(o: Any?, context: CoreContext?): Number {
        val prim = toPrimitive(o, "number", context)
        if (context != null && context.isError()) return Double.NaN
        return objectToNumber(prim)
    }

    /**
     * Spec StringToNumber (§7.1.4.1) of text that is already trimmed: empty is 0, `0x`/`0o`/`0b`
     * integers, signed decimal / `Infinity`, anything else NaN. Never throws.
     * QUIRK Q229 (fixed): upstream delegated to `Double.parseDouble`, which accepts Java syntax
     * (`1d`, `1f`, `0x1p3`) that JS rejects. QUIRK Q230 (fixed): the radix path used
     * `Long.parseLong`, accepting signs (`0x-1`) and returning NaN past 2^63.
     */
    fun toNumber(text: String): Number {
        if (text.isEmpty()) return 0
        val radix = radixPrefix(text, 0)
        if (radix != 0) return radixLiteral(text, radix)
        return decimalLiteral(text)
    }

    /** StrDecimalLiteral: `[+-] (Infinity | digits [. digits] [exp] | . digits [exp])`, whole text. */
    private fun decimalLiteral(text: String): Number {
        var i = 0
        val n = text.length
        if (text[0] == '+' || text[0] == '-') i++
        if (text.startsWith("Infinity", i) && i + 8 == n) {
            return if (text[0] == '-') Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        }
        var digits = 0
        while (i < n && text[i] in '0'..'9') {
            i++
            digits++
        }
        if (i < n && text[i] == '.') {
            i++
            while (i < n && text[i] in '0'..'9') {
                i++
                digits++
            }
        }
        if (digits == 0) return Double.NaN
        if (i < n && (text[i] == 'e' || text[i] == 'E')) {
            i++
            if (i < n && (text[i] == '+' || text[i] == '-')) i++
            val expStart = i
            while (i < n && text[i] in '0'..'9') i++
            if (i == expStart) return Double.NaN
        }
        if (i != n) return Double.NaN
        return narrow(text.toDouble())
    }

    private fun radixLiteral(text: String, radix: Int): Number {
        val n = text.length
        if (n == 2) return Double.NaN
        for (i in 2 until n) {
            val d = digitOf(text[i])
            if (d < 0 || d >= radix) return Double.NaN
        }
        return narrow(digitsToDouble(text, 2, n, radix))
    }

    /**
     * Spec ToNumber for string runtime input (StringNumericLiteral): strips spec whitespace, rejects
     * numeric separators (`_`), accepts `0b`/`0o`/`0x`, returns NaN on malformed input.
     */
    fun stringToNumber(text: String): Number = toNumber(stripJsWhiteSpace(text))

    /**
     * Value of a lexer-validated NUMBER token (separators allowed).
     * QUIRK Q231 (fixed): legacy octal literals (`017`) were read as decimal 17.
     */
    fun literalToNumber(text: String): Number {
        val t = if (text.indexOf('_') >= 0) text.replace("_", "") else text
        if (t.length > 1 && t[0] == '0' && t.all { it in '0'..'7' }) {
            var v = 0.0
            for (i in 1 until t.length) v = v * 8 + (t[i] - '0')
            return narrow(v)
        }
        return toNumber(t)
    }

    /**
     * Value of a literal token, memoized on the token (a literal in a loop body is evaluated on every
     * iteration). String literals yield the StringValue (escapes decoded).
     * QUIRK Q234 (fixed): upstream returned the raw body and left unescaping to one caller, so
     * string-literal property keys (`{'a\n': 1}`) kept their backslashes.
     */
    fun literalValue(token: Token): Any? {
        token.cachedLiteral?.let { return it }
        val value = computeLiteralValue(token)
        if (value != null) token.cachedLiteral = value // `null` is only the NULL keyword
        return value
    }

    private fun computeLiteralValue(token: Token): Any? = when (token.type) {
        TokenType.S_STRING, TokenType.D_STRING -> {
            val text = token.text
            JsLexer.unescapeStringLiteral(text.substring(1, text.length - 1))
        }
        TokenType.NUMBER -> literalToNumber(token.text)
        TokenType.BIGINT -> throw JsErrorException.syntaxError("BigInt literals are not supported")
        TokenType.TRUE -> true
        TokenType.FALSE -> false
        else -> null // includes NULL
    }

    /**
     * Radix implied by an `0x`/`0b`/`0o` prefix at [from], 0 when there is none. A bare prefix with no
     * digits still counts: callers then fail on the empty remainder (`Number('0x')` is NaN).
     */
    fun radixPrefix(s: String, from: Int): Int {
        if (s.length > from + 1 && s[from] == '0') {
            when (s[from + 1]) {
                'x', 'X' -> return 16
                'b', 'B' -> return 2
                'o', 'O' -> return 8
            }
        }
        return 0
    }

    fun fromRadixPrefix(text: String): Number? {
        val radix = radixPrefix(text, 0)
        if (radix == 0) return null
        return radixLiteral(text, radix)
    }

    // ---- integer conversions -----------------------------------------------------------------

    /**
     * Spec ToInt32 (§7.1.6): truncate, wrap modulo 2^32 into the signed range; NaN/infinities are 0.
     * QUIRK Q226 (fixed): upstream used Java `intValue()`, which saturates doubles (`4294967295.5 | 0`,
     * `1e21 | 0` and `Infinity | 0` were 2147483647).
     */
    fun toInt32(value: Any?): Int {
        // no `is Int` shortcut: on Kotlin/JS every number (NaN, -0, 1e300) can satisfy it
        val d = objectToNumber(value).toDouble()
        if (d.isNaN() || d.isInfinite()) return 0
        val truncated = if (d < 0) ceil(d) else floor(d)
        return (truncated % 4294967296.0).toLong().toInt()
    }

    /**
     * Spec ToUint32 (§7.1.7), for arguments typed as a 32-bit unsigned count where a negative input
     * wraps to a huge positive one (`'a,b'.split(',', -1)` keeps every segment).
     */
    fun toUint32(value: Any?): Long = toInt32(value).toLong() and 0xFFFFFFFFL

    // ---- equality ----------------------------------------------------------------------------

    /**
     * Spec SameValue (§7.2.10): like `===` except `NaN` is SameValue to itself and `+0`/`-0` differ.
     * Used by descriptor-redefinition checks and `Object.is`.
     */
    fun sameValue(lhs: Any?, rhs: Any?): Boolean {
        if (lhs is Number && rhs is Number) {
            val a: Double = lhs.toDouble()
            val b: Double = rhs.toDouble()
            if (a.isNaN() && b.isNaN()) return true
            if (a == 0.0 && b == 0.0) return a.toRawBits() == b.toRawBits()
            return a == b
        }
        return eq(lhs, rhs, true)
    }

    /**
     * Equality core. `strict` is SameValueZero (`NaN` equals itself, `+0` equals `-0`): the notion Map /
     * Set keys and `includes` want; the `===` operator is [strictEq]. Non-strict additionally unwraps
     * boxed primitives and compares numerically across String/Number.
     * Objects compare by identity (graph values never use structural equality).
     */
    fun eq(lhs: Any?, rhs: Any?, strict: Boolean): Boolean {
        if (lhs == null) return rhs == null || (!strict && rhs === UNDEFINED)
        if (lhs === UNDEFINED) return rhs === UNDEFINED || (!strict && rhs == null)
        // null/undefined are only loosely equal to each other, not to anything else
        if (rhs == null || rhs === UNDEFINED) return false
        if (lhs === rhs) return true
        if (lhs !is JsPrimitive && (lhs is List<*> || lhs is Map<*, *>)) return false
        if (primitiveEquals(lhs, rhs)) return true
        if (strict) return false
        // loose equality: unwrap boxed primitives
        val l = if (lhs is JsPrimitive) lhs.jsValue else lhs
        val r = if (rhs is JsPrimitive) rhs.jsValue else rhs
        if (l == null || r == null) return l == r
        if (primitiveEquals(l, r)) return true
        if (l is Number || r is Number) { // coerce to number
            return objectToNumber(l).toDouble() == objectToNumber(r).toDouble()
        }
        return false
    }

    /** Value equality of two primitives of the same type (numbers: SameValueZero); false otherwise. */
    private fun primitiveEquals(a: Any, b: Any): Boolean = when {
        a is String && b is String -> a == b
        a is Boolean && b is Boolean -> a == b
        a is Number && b is Number -> {
            val x: Double = a.toDouble()
            val y: Double = b.toDouble()
            x == y || (x.isNaN() && y.isNaN())
        }
        else -> false
    }

    private fun isNotANumber(o: Any?): Boolean = o is Number && o.toDouble().isNaN()

    /** Spec IsStrictlyEqual (§7.2.15) for `===` / `!==`: [eq] strict, except `NaN !== NaN`. */
    fun strictEq(lhs: Any?, rhs: Any?): Boolean {
        if (isNotANumber(lhs) || isNotANumber(rhs)) return false
        return eq(lhs, rhs, true)
    }

    /** True for values that are objects to JS (ToPrimitive applies): engine objects, host `Map`/`List`, symbols. */
    private fun isObjectish(o: Any?): Boolean = o is ObjectLike || o is Map<*, *> || o is List<*> || o is JsSymbol

    /**
     * Spec IsLooselyEqual (§7.2.14) for `==` / `!=`. An object operand facing a primitive is
     * ToPrimitive'd (default hint) and the ladder re-entered; two objects compare by reference.
     * Errors from user `@@toPrimitive`/`valueOf`/`toString` flow through `context.isError()`; the
     * result is meaningless once that is set.
     */
    fun looseEq(lhsIn: Any?, rhsIn: Any?, context: CoreContext?): Boolean {
        var lhs = lhsIn
        var rhs = rhsIn
        // a symbol is a primitive that equals only itself: never ToPrimitive'd
        if (lhs is JsSymbol || rhs is JsSymbol) return lhs === rhs
        val lObj = lhs is ObjectLike || lhs is Map<*, *> || lhs is List<*>
        val rObj = rhs is ObjectLike || rhs is Map<*, *> || rhs is List<*>
        if (lObj) {
            if (rObj) return lhs === rhs
            if (rhs == null || rhs === UNDEFINED) return false
            lhs = toPrimitive(lhs, "default", context)
            if (context != null && context.isError()) return false
        } else if (rObj) {
            if (lhs == null || lhs === UNDEFINED) return false
            rhs = toPrimitive(rhs, "default", context)
            if (context != null && context.isError()) return false
        }
        if (isNotANumber(lhs) || isNotANumber(rhs)) return false
        // §7.2.14 steps 8-9: a Boolean operand becomes a Number first (puts `'' == false` on String~Number)
        if (lhs is Boolean) lhs = if (lhs) 1 else 0
        if (rhs is Boolean) rhs = if (rhs) 1 else 0
        return eq(lhs, rhs, false)
    }

    // ---- relational --------------------------------------------------------------------------

    /** Spec IsLessThan yields undefined when an operand is NaN; every relational operator maps that to false. */
    const val LESS_UNDEFINED: Int = -1

    /**
     * Spec IsLessThan (§7.2.13): `1` / `0` / [LESS_UNDEFINED]. [leftFirst] is the spec's LeftFirst flag:
     * `x > y` is `IsLessThan(y, x, false)`, and clearing it keeps the two ToPrimitive calls in source
     * order. Two strings compare as UTF-16 code unit sequences; everything else numerically.
     */
    fun isLessThan(lhsIn: Any?, rhsIn: Any?, leftFirst: Boolean, context: CoreContext?): Int {
        var lhs = lhsIn
        var rhs = rhsIn
        if (lhs is Number && rhs is Number) {
            val a: Double = lhs.toDouble()
            val b: Double = rhs.toDouble()
            if (a.isNaN() || b.isNaN()) return LESS_UNDEFINED
            return if (a < b) 1 else 0
        }
        if (isObjectish(lhs) || isObjectish(rhs)) {
            if (leftFirst) {
                lhs = toPrimitive(lhs, "number", context)
                if (context != null && context.isError()) return LESS_UNDEFINED
                rhs = toPrimitive(rhs, "number", context)
            } else {
                rhs = toPrimitive(rhs, "number", context)
                if (context != null && context.isError()) return LESS_UNDEFINED
                lhs = toPrimitive(lhs, "number", context)
            }
            if (context != null && context.isError()) return LESS_UNDEFINED
        }
        if (lhs is String && rhs is String) return if (lhs < rhs) 1 else 0
        val a = objectToNumber(lhs).toDouble()
        val b = objectToNumber(rhs).toDouble()
        if (a.isNaN() || b.isNaN()) return LESS_UNDEFINED
        return if (a < b) 1 else 0
    }

    // ---- arithmetic / bitwise ----------------------------------------------------------------

    /**
     * Spec ToNumeric for a numeric-operator operand: objects route through `@@toPrimitive` /
     * `valueOf` / `toString` with the live context (an abrupt completion there surfaces via
     * `context.isError()`: callers check and bail with [UNDEFINED]); everything else is
     * [objectToNumber]. QUIRK Q235 (fixed): upstream skipped ToPrimitive for host `Map`/`List` operands.
     */
    fun toNumeric(o: Any?, context: CoreContext?): Number {
        if (isObjectish(o)) {
            val prim = toPrimitive(o, "number", context)
            if (context != null && context.isError()) return Double.NaN
            return objectToNumber(prim)
        }
        return objectToNumber(o)
    }

    private inline fun numericOp(l: Any?, r: Any?, context: CoreContext?, f: (Number, Number) -> Any?): Any? {
        val a = toNumeric(l, context)
        if (context != null && context.isError()) return UNDEFINED
        val b = toNumeric(r, context)
        if (context != null && context.isError()) return UNDEFINED
        return f(a, b)
    }

    fun bitAnd(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> toInt32(a) and toInt32(b) }

    fun bitOr(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> toInt32(a) or toInt32(b) }

    fun bitXor(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> toInt32(a) xor toInt32(b) }

    /** `>>` (shift count is ToUint32 & 31). */
    fun bitShiftRight(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> toInt32(a) shr (toInt32(b) and 31) }

    /** `<<`. */
    fun bitShiftLeft(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> toInt32(a) shl (toInt32(b) and 31) }

    /**
     * `>>>`. QUIRK Q227 (fixed): upstream shifted a `long` (count masked by 63): `1 >>> 32` was 0
     * instead of 1.
     */
    fun bitShiftRightUnsigned(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> narrow((toUint32(a) ushr (toInt32(b) and 31)).toDouble()) }

    fun bitNot(value: Any?, context: CoreContext?): Any? {
        val n = toNumeric(value, context)
        if (context != null && context.isError()) return UNDEFINED
        return toInt32(n).inv()
    }

    fun mul(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> narrow(a.toDouble() * b.toDouble()) }

    /** IEEE 754 division is exactly Number::divide; [narrow] preserves `-0`. */
    fun div(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> narrow(a.toDouble() / b.toDouble()) }

    /** Subtraction (upstream name). */
    fun min(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> narrow(a.toDouble() - b.toDouble()) }

    fun mod(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> narrow(a.toDouble() % b.toDouble()) }

    fun exp(l: Any?, r: Any?, context: CoreContext?): Any? =
        numericOp(l, r, context) { a, b -> narrow(JsMath.pow(a.toDouble(), b.toDouble())) }

    /**
     * Binary `+`: ToPrimitive both operands (default hint), then string concatenation if either is a
     * string, else numeric addition.
     */
    fun add(lhsIn: Any?, rhsIn: Any?, context: CoreContext?): Any? {
        var lhs = lhsIn
        var rhs = rhsIn
        if (isObjectish(lhs)) {
            lhs = toPrimitive(lhs, "default", context)
            if (context != null && context.isError()) return UNDEFINED
        }
        if (isObjectish(rhs)) {
            rhs = toPrimitive(rhs, "default", context)
            if (context != null && context.isError()) return UNDEFINED
        }
        if (lhs is String || rhs is String) return toStringCoerce(lhs, null) + toStringCoerce(rhs, null)
        return narrow(objectToNumber(lhs).toDouble() + objectToNumber(rhs).toDouble())
    }

    // ---- host value wrapping -----------------------------------------------------------------

    fun toJsValue(o: Any?): JsValue? = when (o) {
        null -> null
        is String -> JsString(o)
        is Number -> JsNumber(o)
        is Boolean -> JsBoolean(o)
        // no host Date type (D38 / OQ104): hosts pass epoch ms as a number
        else -> null
    }

    @Suppress("UNCHECKED_CAST")
    private fun asMutableList(list: List<*>): MutableList<Any?> =
        (list as? MutableList<Any?>) ?: ArrayList<Any?>(list)

    /** Plain `JsObject` snapshot of a host map (keys through ToPropertyKey). */
    private fun hostMapToObject(map: Map<*, *>): JsObject {
        val seed = LinkedHashMap<String, Any?>(map.size)
        for ((k, v) in map) seed[toPropertyKey(k)] = v
        return JsObject(seed)
    }

    /**
     * ToObject-ish view for property access and coercion: engine objects as is, host `List` as a live
     * [JsArray], host `Map` as a snapshot object, boxed primitives; `null` when [o] has no object form
     * (null, undefined, unknown host value).
     * QUIRK Q235 (fixed): host `Map` had no view, so `String(map)` and `map + ''` leaked the host
     * `toString()` (unbounded on cycles); unknown host values did too.
     */
    fun toObjectLike(o: Any?): ObjectLike? = when (o) {
        is ObjectLike -> o
        is List<*> -> JsArray(asMutableList(o))
        is Map<*, *> -> hostMapToObject(o)
        else -> toJsValue(o) as? ObjectLike
    }

    fun toIterable(o: Any?): Iterable<KeyValue> = toIterable(o, null)

    /**
     * Own enumerable entries in spec order: the back-end of `Object.keys/values/entries/assign`. With a
     * non-null [ctx] accessor getters run and their value surfaces; host callers pass `null` and see
     * accessors as `null`. A string yields its code units by index.
     */
    fun toIterable(o: Any?, ctx: CoreContext?): Iterable<KeyValue> = when (o) {
        is JsArray -> o.jsEntries(ctx)
        is JsObject -> o.jsEntries(ctx)
        is List<*> -> JsArray(asMutableList(o)).jsEntries(ctx)
        is Map<*, *> -> hostMapToObject(o).jsEntries(ctx)
        is String -> o.mapIndexed { i, c -> KeyValue(o, i, i.toString(), c.toString()) }
        // Generic ObjectLike host bridges (lazy proxies, adapters): read via toMap() for live state.
        is ObjectLike -> JsObject(o.toMap()).jsEntries(ctx)
        else -> JsObject().jsEntries(ctx)
    }

    /**
     * Spec §7.3.26 CopyDataProperties: the seam behind `Object.assign`, object spread and
     * destructuring rest. Own enumerable string keys in OrdinaryOwnPropertyKeys order; an accessor's
     * getter runs at copy time and its result is stored as a data property. null/undefined sources are
     * a no-op; [excluded] is the rest pattern's already-bound key set. Own enumerable symbols copy too
     * when both sides are [JsObject]. [target] is a [JsObject] or a host `MutableMap`.
     */
    @Suppress("UNCHECKED_CAST")
    fun copyDataProperties(target: Any, source: Any?, excluded: Set<String>?, ctx: CoreContext?) {
        if (source == null || source === UNDEFINED || (ctx != null && ctx.isError())) return
        for (kv in toIterable(source, ctx)) {
            if (ctx != null && ctx.isError()) return // a getter threw: nothing copies past it
            if (excluded == null || !excluded.contains(kv.key)) {
                if (target is JsObject) target.put(kv.key, kv.value) else (target as MutableMap<String, Any?>)[kv.key] = kv.value
            }
        }
        if (source is JsObject && target is JsObject) {
            // CreateDataProperty, not Set: spread never runs a target setter
            for (sym in source.ownEnumerableSymbols()) {
                if (ctx != null && ctx.isError()) return
                val v = source.getSymbol(sym, ctx)
                if (ctx != null && ctx.isError()) return
                target.defineOwnSymbol(sym, v, Attrs.DEFAULT)
            }
        }
    }

    /**
     * Spec §14.7.5.6 EnumerateObjectProperties: back-end of `for...in`. Each enumerable string key of
     * the receiver and its prototype chain once (closer level wins); receiver entries carry their
     * value, inherited ones `null` (for-in binds keys only).
     * QUIRK Q236 (fixed): a non-enumerable own key at a closer level did not shadow a same-named
     * enumerable inherited key (upstream documented limitation).
     */
    fun forInIterable(o: Any?, ctx: CoreContext?): Iterable<KeyValue> {
        if (o == null || o === UNDEFINED) return emptyList()
        return Iterable {
            val out = ArrayList<KeyValue>()
            val seen = HashSet<String>()
            var yieldCount = 0
            for (kv in toIterable(o, ctx)) {
                if (seen.add(kv.key)) out.add(KeyValue(o, yieldCount++, kv.key, kv.value))
            }
            val closer = ArrayList<ObjectLike>()
            var cur: ObjectLike? = o as? ObjectLike
            if (cur != null) {
                closer.add(cur)
                cur = cur.prototype
            }
            while (cur != null) {
                for (key in enumerableOwnKeysAtLevel(cur)) {
                    if (!seen.add(key)) continue
                    if (closer.none { it.isOwnProperty(key) }) out.add(KeyValue(o, yieldCount++, key, null))
                }
                closer.add(cur)
                cur = cur.prototype
            }
            out.iterator()
        }
    }

    private fun enumerableOwnKeysAtLevel(ol: ObjectLike): List<String> = when (ol) {
        is JsArray -> ol.jsEntries(null).map { it.key }
        is JsObject -> ol.jsEntries(null).map { it.key }
        // Prototype.toMap surfaces user props; built-in methods are non-enumerable by default.
        is Prototype -> ol.toMap().keys.filter { (ol.getOwnAttrs(it) and Attrs.ENUMERABLE) != 0 }
        else -> emptyList()
    }

    // ---- ToBoolean / typeof / kinds ----------------------------------------------------------

    /** Spec ToBoolean. Boxed primitives are objects: always truthy. */
    fun isTruthy(value: Any?): Boolean {
        if (value == null || value === UNDEFINED) return false
        if (value is JsPrimitive) return true
        return when (value) {
            is Boolean -> value
            is Number -> {
                val d = value.toDouble()
                d != 0.0 && !d.isNaN()
            }
            is String -> value.isNotEmpty()
            else -> true
        }
    }

    fun isPrimitive(value: Any?): Boolean =
        value == null || value === UNDEFINED || value is String || value is Number || value is Boolean

    fun typeOf(value: Any?): String = when {
        value is String -> "string"
        value is JsSymbol -> "symbol"
        value is JsInvokable -> "function"
        value is JsObject && value.isJsFunction -> "function"
        value === JsFunctionPrototype -> "function"
        // raw JsCallable method refs (not objects)
        value is JsCallable && value !is ObjectLike -> "function"
        value is JsPrimitive -> "object" // boxed primitives
        value is Number -> "number"
        value is Boolean -> "boolean"
        value === UNDEFINED -> "undefined"
        else -> "object"
    }

    /**
     * True iff exactly a plain engine object: every built-in subtype (Map, Set, RegExp, Error, symbol,
     * function, ...) is false, as is a host `Map` or other host value.
     */
    fun isPlainObject(value: Any?): Boolean = value != null && value::class == JsObject::class

    /** True iff exactly a plain engine array: a typed array and a host `List` are false. */
    fun isPlainArray(value: Any?): Boolean = value != null && value::class == JsArray::class

    /** True iff an engine symbol value, minted or well-known; never a host value. */
    fun isSymbol(value: Any?): Boolean = value is JsSymbol

    fun instanceOf(lhs: Any?, rhs: Any?): Boolean {
        // built-ins that are callable but not JsFunction (registered globals that double as instances)
        if (rhs is JsCallable && rhs !is JsFunction) {
            if (lhs != null && lhs::class == rhs::class) return true
        }
        if (lhs is JsValue && rhs is JsValue) return lhs::class == rhs::class
        if (lhs is ObjectLike && rhs is ObjectLike) {
            val target = rhs.getMember("prototype")
            var current = lhs.prototype
            while (current != null) {
                if (current === target) return true
                current = current.prototype
            }
        }
        return false
    }

    /**
     * Relational `in` (§13.10.1): true iff [rhs] or its chain has `ToPropertyKey(lhs)`; TypeError when
     * [rhs] is not an object.
     */
    fun inOperator(lhs: Any?, rhs: Any?): Boolean {
        val obj: ObjectLike = when (rhs) {
            is ObjectLike -> rhs
            is Map<*, *>, is List<*> -> toObjectLike(rhs)!!
            else -> throw JsErrorException.typeError(
                "Cannot use 'in' operator to search for '${describe(lhs)}' in ${describe(rhs)}",
            )
        }
        val sym = JsSymbol.keyedBy(lhs)
        if (sym != null) {
            var walk: ObjectLike? = obj
            while (walk != null) {
                if (walk is JsObject && walk.hasSymbol(sym)) return true
                walk = walk.prototype
            }
            return false
        }
        val key = toPropertyKey(lhs)
        var current: ObjectLike? = obj
        while (current != null) {
            if (current.isOwnProperty(key)) return true
            current = current.prototype
        }
        return false
    }

    /** Short, graph-safe description of a value for error messages (never calls `toString` on objects). */
    fun describe(v: Any?): String = when (v) {
        null -> "null"
        is String, is Number, is Boolean, JsUndefined -> toStringCoerce(v, null)
        else -> typeOf(v)
    }

    // ---- ToPrimitive / ToString / ToPropertyKey ----------------------------------------------

    /**
     * Spec ToPrimitive (§7.1.1). [hint] is `"number"`, `"string"` or `"default"`. `@@toPrimitive`
     * wins over OrdinaryToPrimitive; an object result is a TypeError. Errors from user code flow via
     * `context.isError()` (returns [UNDEFINED] as placeholder). Without a [context] objects come back
     * unchanged (no dispatch possible).
     */
    fun toPrimitive(value: Any?, hint: String?, context: CoreContext?): Any? {
        if (value == null || value === UNDEFINED) return value
        // §7.1.1: a symbol IS a primitive; every arithmetic / string coercion that reaches it throws
        if (value is JsSymbol) throw JsErrorException.typeError("Cannot convert a Symbol value to a string")
        if (value is JsPrimitive && context == null) return value.jsValue
        if (isPrimitive(value)) return value
        val ol = toObjectLike(value)
        if (ol == null || context == null) return value
        // QUIRK Q528 (fixed): `@@toPrimitive` was read without running accessors (a throwing getter was ignored)
        val exotic = ol.getMember("@@toPrimitive", ol, context)
        if (context.isError()) return UNDEFINED
        if (exotic != null && exotic !== UNDEFINED) {
            if (exotic !is JsCallable) throw JsErrorException.typeError("Symbol.toPrimitive method is not callable")
            val callCtx = CoreContext(context, null, null)
            callCtx.thisObject = ol
            val r = exotic.call(callCtx, arrayOf<Any?>(hint ?: "default"))
            if (callCtx.isError()) {
                context.updateFrom(callCtx)
                return UNDEFINED
            }
            if (isPrimitive(r)) return r
            throw JsErrorException.typeError("Cannot convert object to primitive value")
        }
        return ordinaryToPrimitive(ol, hint, context)
    }

    /** Spec §7.1.1.1 OrdinaryToPrimitive: `valueOf`/`toString` dispatch (order by [hint]); TypeError if neither yields a primitive. */
    fun ordinaryToPrimitive(ol: ObjectLike, hint: String?, context: CoreContext): Any? {
        val order = if (hint == "string") arrayOf("toString", "valueOf") else arrayOf("valueOf", "toString")
        for (methodName in order) {
            // JS-semantic read: an accessor (`get valueOf() {...}`) runs; a throw there is pending on the context
            val fn = ol.getMember(methodName, ol, context)
            if (context.isError()) return UNDEFINED
            if (fn !is JsCallable) continue
            val callCtx = CoreContext(context, null, null)
            callCtx.thisObject = ol
            val r = fn.call(callCtx, arrayOf<Any?>())
            if (callCtx.isError()) {
                context.updateFrom(callCtx)
                return UNDEFINED
            }
            // a primitive wins; an object falls through to the next method
            if (isPrimitive(r)) return r
        }
        throw JsErrorException.typeError("Cannot convert object to primitive value")
    }

    /**
     * Spec ToPropertyKey (§7.1.19): property name string of [o]. Objects go through
     * ToPrimitive(string) when a [ctx] is given (a throwing `toString` propagates via `ctx.isError()`,
     * result then `""`). A symbol maps to its descriptive string: callers route minted symbols to the
     * symbol store before getting here.
     */
    fun toPropertyKey(o: Any?, ctx: CoreContext? = null): String {
        if (o == null) return "null"
        if (o is String) return o
        if (o is JsSymbol) return o.toString()
        if (o === UNDEFINED) return "undefined"
        if (o is JsPrimitive) return toPropertyKey(o.jsValue, ctx)
        if (o is Number) return numberToString(o)
        if (o is Boolean) return o.toString()
        if (ctx != null) {
            val prim = toPrimitive(o, "string", ctx)
            if (ctx.isError()) return ""
            if (prim !== o) return toPropertyKey(prim, ctx)
        }
        return toStringCoerce(o, null)
    }

    /** Spec RequireObjectCoercible (§7.2.1): TypeError on null/undefined. */
    fun requireObjectCoercible(value: Any?, methodName: String) {
        if (value == null || value === UNDEFINED) {
            throw JsErrorException.typeError("$methodName called on null or undefined")
        }
    }

    /**
     * Spec ToString (§7.1.17). Objects call their `toString` through the prototype chain (user
     * overrides honored) when a [context] is given; without one, or when nothing usable is found,
     * `[object Object]`. A throw from user code propagates via the context (`""` returned).
     * QUIRK Q235 (fixed): unknown host values (map, list, callable) fell back to the host `toString()`.
     */
    fun toStringCoerce(o: Any?, context: CoreContext?): String {
        if (o is String) return o
        // §7.1.17 ToString throws for a symbol (String(sym) is special-cased by its caller)
        if (o is JsSymbol) throw JsErrorException.typeError("Cannot convert a Symbol value to a string")
        if (o is Number) return numberToString(o)
        if (o == null) return "null"
        if (o === UNDEFINED) return "undefined"
        if (o is Boolean) return o.toString()
        if (o is JsValue && context == null) return o.toString()
        val ol = toObjectLike(o)
        if (ol != null) {
            if (context != null) {
                // QUIRK Q518 (fixed): only `toString` was called (never `valueOf`, `@@toPrimitive`, or a
                // fallback when `toString` returned an object); now ToPrimitive(hint string) (J.012).
                // A throw from user code propagates via the context (the original JS value keeps its identity).
                val prim = toPrimitive(ol, "string", context)
                if (context.isError()) return ""
                return toStringCoerce(prim, null)
            }
            return "[object Object]"
        }
        if (o is JsCallable) return "function () { [native code] }"
        return "[object Object]"
    }
}
