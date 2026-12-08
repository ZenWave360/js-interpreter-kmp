// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.regex

import io.zenwave360.js.parser.JsLexer

/** A malformed pattern or flags string: surfaces as a JS `SyntaxError` (D15: own JS pattern grammar, §22.2.1 + Annex B.1.2). */
internal class RegexSyntaxException(message: String) : RuntimeException(message)

/** The parsed flag set (`g i m s u y`; `d` and `v` are unsupported, see `docs/port-manifest.md` J.014). */
internal class RegexFlags(
    val global: Boolean,
    val ignoreCase: Boolean,
    val multiline: Boolean,
    val dotAll: Boolean,
    val unicode: Boolean,
    val sticky: Boolean,
) {
    companion object {
        /** @throws RegexSyntaxException on an unknown, duplicate or unsupported flag. */
        fun parse(flags: String): RegexFlags {
            var g = false
            var i = false
            var m = false
            var s = false
            var u = false
            var y = false
            for (c in flags) {
                val dup = when (c) {
                    'g' -> g.also { g = true }
                    'i' -> i.also { i = true }
                    'm' -> m.also { m = true }
                    's' -> s.also { s = true }
                    'u' -> u.also { u = true }
                    'y' -> y.also { y = true }
                    'd', 'v' -> throw RegexSyntaxException("Unsupported regular expression flag '$c'")
                    else -> true
                }
                if (dup) throw RegexSyntaxException("Invalid flags supplied to RegExp constructor '$flags'")
            }
            return RegexFlags(g, i, m, s, u, y)
        }
    }
}

/** Sorted, merged, inclusive code point ranges (`[lo0, hi0, lo1, hi1, ...]`). */
internal class RangeSet(private val r: IntArray) {

    fun contains(cp: Int): Boolean {
        var lo = 0
        var hi = r.size / 2 - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            when {
                cp < r[2 * mid] -> hi = mid - 1
                cp > r[2 * mid + 1] -> lo = mid + 1
                else -> return true
            }
        }
        return false
    }

    fun complement(): RangeSet {
        val out = ArrayList<Int>()
        var next = 0
        for (k in 0 until r.size / 2) {
            if (r[2 * k] > next) {
                out.add(next)
                out.add(r[2 * k] - 1)
            }
            next = r[2 * k + 1] + 1
        }
        if (next <= MAX_CP) {
            out.add(next)
            out.add(MAX_CP)
        }
        return RangeSet(out.toIntArray())
    }

    internal fun forEachRange(f: (Int, Int) -> Unit) {
        for (k in 0 until r.size / 2) f(r[2 * k], r[2 * k + 1])
    }

    companion object {
        const val MAX_CP = 0x10FFFF
    }
}

internal class RangeBuilder {
    private val pairs = ArrayList<IntArray>()

    fun add(lo: Int, hi: Int) {
        pairs.add(intArrayOf(lo, hi))
    }

    fun add(cp: Int) = add(cp, cp)

    fun add(set: RangeSet) = set.forEachRange { lo, hi -> add(lo, hi) }

    fun build(): RangeSet {
        pairs.sortBy { it[0] }
        val out = ArrayList<Int>()
        var curLo = -1
        var curHi = -2
        for (p in pairs) {
            if (curLo < 0) {
                curLo = p[0]
                curHi = p[1]
            } else if (p[0] <= curHi + 1) {
                if (p[1] > curHi) curHi = p[1]
            } else {
                out.add(curLo)
                out.add(curHi)
                curLo = p[0]
                curHi = p[1]
            }
        }
        if (curLo >= 0) {
            out.add(curLo)
            out.add(curHi)
        }
        return RangeSet(out.toIntArray())
    }
}

/** Pattern syntax tree. */
internal sealed class Ast {
    class Ch(val cp: Int, val ic: Boolean) : Ast()
    class AnyChar(val dotAll: Boolean) : Ast()
    class Cls(val set: RangeSet, val negated: Boolean, val ic: Boolean) : Ast()
    class Seq(val items: List<Ast>) : Ast()
    class Alt(val alts: List<Ast>) : Ast()
    class Group(val index: Int, val body: Ast) : Ast()
    class Backref(var index: Int, val name: String?, val ic: Boolean) : Ast()
    class Assert(val kind: Int, val multiline: Boolean, val ic: Boolean) : Ast()
    class Look(val negative: Boolean, val body: Ast) : Ast()
    class Quant(val body: Ast, val min: Int, val max: Int, val greedy: Boolean, val groupLo: Int, val groupHi: Int) : Ast()

    companion object {
        const val BOL = 0
        const val EOL = 1
        const val WORD = 2
        const val NOT_WORD = 3
        const val INF = Int.MAX_VALUE
    }
}

internal class ParsedPattern(val root: Ast, val groupCount: Int, val groupNames: List<Pair<String, Int>>)

/**
 * Recursive-descent parser of the ECMAScript pattern grammar (§22.2.1) including the Annex B.1.2
 * extensions in non-unicode mode (legacy octal escapes, literal `{` / `]`, quantifiable lookahead,
 * `\c` fallbacks). Early errors are [RegexSyntaxException]s. Unsupported (reported as errors):
 * lookbehind, `\p{..}` property escapes.
 */
internal class RegexParser(private val src: String, private val flags: RegexFlags) {
    private val u = flags.unicode

    /** Current modifier state (`i`, `m`, `s`): the flags, changed inside `(?ims-ims:...)` groups. */
    private var ic = flags.ignoreCase
    private var multiline = flags.multiline
    private var dotAll = flags.dotAll
    private var pos = 0
    private var groupCounter = 0
    private var totalGroups = 0
    private var hasNamed = false
    private val names = LinkedHashMap<String, Int>()
    private val backrefs = ArrayList<Ast.Backref>()

    fun parse(): ParsedPattern {
        prescan()
        val body = parseDisjunction()
        if (pos < src.length) fail(if (src[pos] == ')') "Unmatched ')'" else "Unexpected character")
        for (b in backrefs) {
            if (b.name != null) b.index = names[b.name] ?: fail("Invalid named capture referenced")
        }
        return ParsedPattern(body, groupCounter, names.entries.map { it.key to it.value })
    }

    private fun ch(cp: Int): Ast = Ast.Ch(cp, ic)

    private fun assertion(kind: Int): Ast = Ast.Assert(kind, multiline, ic)

    private fun fail(msg: String): Nothing = throw RegexSyntaxException("Invalid regular expression: /$src/: $msg")

    private fun prescan() {
        var i = 0
        var inClass = false
        val n = src.length
        while (i < n) {
            val c = src[i]
            when {
                c == '\\' -> i++
                inClass -> if (c == ']') inClass = false
                c == '[' -> inClass = true
                c == '(' -> {
                    if (i + 1 < n && src[i + 1] == '?') {
                        if (i + 3 < n && src[i + 2] == '<' && src[i + 3] != '=' && src[i + 3] != '!') {
                            totalGroups++
                            hasNamed = true
                        }
                    } else {
                        totalGroups++
                    }
                }
            }
            i++
        }
    }

    // ---- reading

    private fun peek(off: Int = 0): Int = if (pos + off < src.length) src[pos + off].code else -1

    private fun readCp(): Int {
        val c = src[pos]
        if (u && c.isHighSurrogate() && pos + 1 < src.length && src[pos + 1].isLowSurrogate()) {
            val cp = 0x10000 + ((c.code - 0xD800) shl 10) + (src[pos + 1].code - 0xDC00)
            pos += 2
            return cp
        }
        pos++
        return c.code
    }

    private fun hexValue(c: Int): Int = when (c) {
        in '0'.code..'9'.code -> c - '0'.code
        in 'a'.code..'f'.code -> c - 'a'.code + 10
        in 'A'.code..'F'.code -> c - 'A'.code + 10
        else -> -1
    }

    /** [n] hex digits at [at], or -1. */
    private fun hexAt(at: Int, n: Int): Int {
        if (at + n > src.length) return -1
        var v = 0
        for (k in 0 until n) {
            val h = hexValue(src[at + k].code)
            if (h < 0) return -1
            v = v * 16 + h
        }
        return v
    }

    // ---- disjunction / terms

    private fun parseDisjunction(): Ast {
        val alts = ArrayList<Ast>()
        alts.add(parseAlternative())
        while (pos < src.length && src[pos] == '|') {
            pos++
            alts.add(parseAlternative())
        }
        return if (alts.size == 1) alts[0] else Ast.Alt(alts)
    }

    private fun parseAlternative(): Ast {
        val items = ArrayList<Ast>()
        while (pos < src.length && src[pos] != '|' && src[pos] != ')') items.add(parseTerm())
        return if (items.size == 1) items[0] else Ast.Seq(items)
    }

    private fun expectClose() {
        if (pos >= src.length || src[pos] != ')') fail("Unterminated group")
        pos++
    }

    private fun parseTerm(): Ast {
        val c = src[pos]
        val groupsBefore = groupCounter
        var quantifiable = true
        val atom: Ast
        when (c) {
            '^' -> {
                pos++
                atom = assertion(Ast.BOL)
                quantifiable = false
            }
            '$' -> {
                pos++
                atom = assertion(Ast.EOL)
                quantifiable = false
            }
            '(' -> {
                when {
                    src.startsWith("(?=", pos) || src.startsWith("(?!", pos) -> {
                        val neg = src[pos + 2] == '!'
                        pos += 3
                        val body = parseDisjunction()
                        expectClose()
                        atom = Ast.Look(neg, body)
                        quantifiable = !u
                    }
                    src.startsWith("(?<=", pos) || src.startsWith("(?<!", pos) -> fail("Lookbehind is not supported")
                    src.startsWith("(?:", pos) -> {
                        pos += 3
                        val body = parseDisjunction()
                        expectClose()
                        atom = body
                    }
                    src.startsWith("(?<", pos) -> {
                        pos += 3
                        val name = parseGroupName()
                        if (names.containsKey(name)) fail("Duplicate capture group name")
                        val idx = ++groupCounter
                        names[name] = idx
                        val body = parseDisjunction()
                        expectClose()
                        atom = Ast.Group(idx, body)
                    }
                    src.startsWith("(?", pos) && peek(2).let { it == 'i'.code || it == 'm'.code || it == 's'.code || it == '-'.code } -> {
                        atom = parseModifierGroup()
                    }
                    src.startsWith("(?", pos) -> fail("Invalid group")
                    else -> {
                        pos++
                        val idx = ++groupCounter
                        val body = parseDisjunction()
                        expectClose()
                        atom = Ast.Group(idx, body)
                    }
                }
            }
            '.' -> {
                pos++
                atom = Ast.AnyChar(dotAll)
            }
            '[' -> atom = parseClass()
            '\\' -> {
                atom = parseAtomEscape()
                if (atom is Ast.Assert) quantifiable = false
            }
            '*', '+', '?' -> fail("Nothing to repeat")
            '{' -> {
                if (u) fail("Incomplete quantifier")
                val save = pos
                if (parseBrace() != null) fail("Nothing to repeat")
                pos = save + 1
                atom = ch('{'.code)
            }
            '}', ']' -> {
                if (u) fail("Lone quantifier brackets")
                pos++
                atom = ch(c.code)
            }
            else -> atom = ch(readCp())
        }
        if (pos >= src.length) return atom
        val min: Int
        val max: Int
        when (src[pos]) {
            '*' -> {
                pos++
                min = 0
                max = Ast.INF
            }
            '+' -> {
                pos++
                min = 1
                max = Ast.INF
            }
            '?' -> {
                pos++
                min = 0
                max = 1
            }
            '{' -> {
                val q = parseBrace()
                if (q == null) {
                    if (u) fail("Incomplete quantifier")
                    return atom
                }
                min = q.first
                max = q.second
                if (min > max) fail("numbers out of order in {} quantifier")
            }
            else -> return atom
        }
        if (!quantifiable) fail("Nothing to repeat")
        var greedy = true
        if (pos < src.length && src[pos] == '?') {
            greedy = false
            pos++
        }
        return Ast.Quant(atom, min, max, greedy, groupsBefore + 1, groupCounter)
    }

    /** `(?ims-ims:Disjunction)` (regexp-modifiers): the body is parsed under the changed `i` / `m` / `s` state. */
    private fun parseModifierGroup(): Ast {
        pos += 2
        val add = parseModifierLetters()
        var remove = ""
        var hasDash = false
        if (pos < src.length && src[pos] == '-') {
            hasDash = true
            pos++
            remove = parseModifierLetters()
        }
        if (pos >= src.length || src[pos] != ':') fail("Invalid group")
        pos++
        if (add.any { it in remove } || (hasDash && add.isEmpty() && remove.isEmpty())) fail("Invalid regular expression modifiers")
        val saved = Triple(ic, multiline, dotAll)
        if ('i' in add) ic = true
        if ('m' in add) multiline = true
        if ('s' in add) dotAll = true
        if ('i' in remove) ic = false
        if ('m' in remove) multiline = false
        if ('s' in remove) dotAll = false
        val body = parseDisjunction()
        expectClose()
        ic = saved.first
        multiline = saved.second
        dotAll = saved.third
        return body
    }

    private fun parseModifierLetters(): String {
        val start = pos
        while (pos < src.length && (src[pos] == 'i' || src[pos] == 'm' || src[pos] == 's')) pos++
        val letters = src.substring(start, pos)
        if (letters.toSet().size != letters.length) fail("Repeated flag in modifiers")
        return letters
    }

    /** `{n}`, `{n,}`, `{n,m}` at [pos]: consumed and returned, or `null` with [pos] unchanged. */
    private fun parseBrace(): Pair<Int, Int>? {
        val save = pos
        pos++ // {
        val min = parseInt() ?: run { pos = save; return null }
        var max = min
        if (pos < src.length && src[pos] == ',') {
            pos++
            max = if (pos < src.length && src[pos] == '}') Ast.INF else parseInt() ?: run { pos = save; return null }
        }
        if (pos >= src.length || src[pos] != '}') {
            pos = save
            return null
        }
        pos++
        return min to max
    }

    private fun parseInt(): Int? {
        val start = pos
        var v = 0L
        while (pos < src.length && src[pos] in '0'..'9') {
            v = minOf(v * 10 + (src[pos] - '0'), Int.MAX_VALUE.toLong())
            pos++
        }
        return if (pos == start) null else v.toInt()
    }

    // ---- group names

    /** After `<`: the name up to and including `>`. */
    private fun parseGroupName(): String {
        val sb = StringBuilder()
        var first = true
        while (true) {
            if (pos >= src.length) fail("Invalid capture group name")
            var cp: Int
            val c = src[pos]
            if (c == '>') {
                pos++
                break
            }
            if (c == '\\') {
                pos++
                if (pos >= src.length || src[pos] != 'u') fail("Invalid capture group name")
                pos++
                cp =parseUnicodeEscapeBody(true)
            } else {
                cp = c.code
                pos++
                if (c.isHighSurrogate() && pos < src.length && src[pos].isLowSurrogate()) {
                    cp = 0x10000 + ((c.code - 0xD800) shl 10) + (src[pos].code - 0xDC00)
                    pos++
                }
            }
            val ok = if (first) JsLexer.isIdentifierStart(cp) else JsLexer.isIdentifierPart(cp)
            if (!ok) fail("Invalid capture group name")
            appendCp(sb, cp)
            first = false
        }
        if (sb.isEmpty()) fail("Invalid capture group name")
        return sb.toString()
    }

    // ---- escapes

    private fun backref(n: Int): Ast = Ast.Backref(n, null, ic)

    /** At `\` (outside a class). */
    private fun parseAtomEscape(): Ast {
        pos++
        if (pos >= src.length) fail("\\ at end of pattern")
        val c = src[pos]
        when (c) {
            'b' -> {
                pos++
                return assertion(Ast.WORD)
            }
            'B' -> {
                pos++
                return assertion(Ast.NOT_WORD)
            }
            in '1'..'9' -> {
                val save = pos
                val n = parseInt()!!
                if (n <= totalGroups) return backref(n).also { backrefs.add(it as Ast.Backref) }
                if (u) fail("Invalid escape")
                pos = save
                if (c >= '8') {
                    pos++
                    return ch(c.code)
                }
                return ch(parseLegacyOctal())
            }
            '0' -> {
                if (peek(1) in '0'.code..'9'.code) {
                    if (u) fail("Invalid decimal escape")
                    return ch(parseLegacyOctal())
                }
                pos++
                return ch(0)
            }
            'k' -> {
                if (!u && !hasNamed) {
                    pos++
                    return ch('k'.code)
                }
                pos++
                if (pos >= src.length || src[pos] != '<') fail("Invalid named reference")
                pos++
                val name = parseGroupName()
                return Ast.Backref(-1, name, ic).also { backrefs.add(it) }
            }
            'd', 'D', 's', 'S', 'w', 'W' -> {
                pos++
                return classEscape(c)
            }
            'p', 'P' -> if (u) fail("Unicode property escapes are not supported")
        }
        return ch(parseCharacterEscape(false))
    }

    private fun parseLegacyOctal(): Int {
        val d1 = src[pos] - '0'
        pos++
        var v = d1
        if (pos < src.length && src[pos] in '0'..'7') {
            v = v * 8 + (src[pos] - '0')
            pos++
            if (d1 <= 3 && pos < src.length && src[pos] in '0'..'7') {
                v = v * 8 + (src[pos] - '0')
                pos++
            }
        }
        return v
    }

    /** At the character after `\`; returns the code point it denotes. */
    private fun parseCharacterEscape(inClass: Boolean): Int {
        val c = src[pos]
        when (c) {
            'f' -> { pos++; return 12 }
            'n' -> { pos++; return 10 }
            'r' -> { pos++; return 13 }
            't' -> { pos++; return 9 }
            'v' -> { pos++; return 11 }
            'c' -> {
                val n = peek(1)
                if (n in 'a'.code..'z'.code || n in 'A'.code..'Z'.code) {
                    pos += 2
                    return n % 32
                }
                if (u) fail("Invalid unicode escape")
                if (inClass && (n in '0'.code..'9'.code || n == '_'.code)) {
                    pos += 2
                    return n % 32
                }
                return '\\'.code // the `c` is parsed as the next atom
            }
            'x' -> {
                val v = hexAt(pos + 1, 2)
                if (v >= 0) {
                    pos += 3
                    return v
                }
                if (u) fail("Invalid escape")
                pos++
                return 'x'.code
            }
            'u' -> {
                val save = pos
                pos++
                val v = parseUnicodeEscapeBody(false)
                if (v >= 0) return v
                pos = save
                if (u) fail("Invalid Unicode escape")
                pos++
                return 'u'.code
            }
        }
        if (u) {
            if (c in "^$\\.*+?()[]{}|/" || (inClass && c == '-')) {
                pos++
                return c.code
            }
            fail("Invalid escape")
        }
        if (c == 'k' && hasNamed) fail("Invalid named reference")
        return readCp()
    }

    /**
     * After `\u` (pos at the first character after the `u`): `XXXX`, `{X...}` (unicode / names) and
     * surrogate-pair combination. Returns -1 (pos unchanged) when malformed and [strict] is false.
     */
    private fun parseUnicodeEscapeBody(strict: Boolean): Int {
        val start = pos
        val unicodeLike = u || strict
        if (unicodeLike && peek() == '{'.code) {
            var p = pos + 1
            var v = 0L
            val digitsStart = p
            while (p < src.length && hexValue(src[p].code) >= 0) {
                v = v * 16 + hexValue(src[p].code)
                if (v > 0x10FFFF) fail("Invalid Unicode escape")
                p++
            }
            if (p == digitsStart || p >= src.length || src[p] != '}') fail("Invalid Unicode escape")
            pos = p + 1
            return v.toInt()
        }
        val lead = hexAt(pos, 4)
        if (lead < 0) {
            if (strict) fail("Invalid Unicode escape")
            pos = start
            return -1
        }
        pos += 4
        if (unicodeLike && lead in 0xD800..0xDBFF && src.startsWith("\\u", pos)) {
            val trail = hexAt(pos + 2, 4)
            if (trail in 0xDC00..0xDFFF) {
                pos += 6
                return 0x10000 + ((lead - 0xD800) shl 10) + (trail - 0xDC00)
            }
        }
        return lead
    }

    // ---- classes

    private fun classEscape(c: Char): Ast.Cls {
        val base = when (c) {
            'd', 'D' -> DIGIT
            's', 'S' -> SPACE
            else -> if (ic && u) WORD_IU else WORD
        }
        return Ast.Cls(if (c.isUpperCase()) base.complement() else base, false, ic)
    }

    private class ClassAtom(val cp: Int, val set: RangeSet?)

    private fun parseClass(): Ast {
        pos++ // [
        var negated = false
        if (pos < src.length && src[pos] == '^') {
            negated = true
            pos++
        }
        val b = RangeBuilder()
        while (true) {
            if (pos >= src.length) fail("Unterminated character class")
            if (src[pos] == ']') {
                pos++
                break
            }
            val a = parseClassAtom()
            if (pos + 1 < src.length && src[pos] == '-' && src[pos + 1] != ']') {
                pos++
                val z = parseClassAtom()
                if (a.set != null || z.set != null) {
                    if (u) fail("Invalid character class")
                    addAtom(b, a)
                    b.add('-'.code)
                    addAtom(b, z)
                } else {
                    if (a.cp > z.cp) fail("Range out of order in character class")
                    b.add(a.cp, z.cp)
                }
            } else {
                addAtom(b, a)
            }
        }
        return Ast.Cls(b.build(), negated, ic)
    }

    private fun addAtom(b: RangeBuilder, a: ClassAtom) {
        if (a.set != null) b.add(a.set) else b.add(a.cp)
    }

    private fun parseClassAtom(): ClassAtom {
        if (src[pos] != '\\') return ClassAtom(readCp(), null)
        pos++
        if (pos >= src.length) fail("\\ at end of pattern")
        val c = src[pos]
        when (c) {
            'd', 'D', 's', 'S', 'w', 'W' -> {
                pos++
                return ClassAtom(0, (classEscape(c)).set)
            }
            'b' -> {
                pos++
                return ClassAtom(8, null)
            }
            'B' -> {
                if (u) fail("Invalid escape")
                pos++
                return ClassAtom('B'.code, null)
            }
            'p', 'P' -> if (u) fail("Unicode property escapes are not supported")
            in '0'..'9' -> {
                if (u) {
                    if (c == '0' && peek(1) !in '0'.code..'9'.code) {
                        pos++
                        return ClassAtom(0, null)
                    }
                    fail("Invalid class escape")
                }
                if (c >= '8') {
                    pos++
                    return ClassAtom(c.code, null)
                }
                return ClassAtom(parseLegacyOctal(), null)
            }
        }
        return ClassAtom(parseCharacterEscape(true), null)
    }

    companion object {
        val DIGIT: RangeSet = RangeBuilder().apply { add('0'.code, '9'.code) }.build()
        val WORD: RangeSet = RangeBuilder().apply {
            add('a'.code, 'z'.code)
            add('A'.code, 'Z'.code)
            add('0'.code, '9'.code)
            add('_'.code)
        }.build()

        /** `\w` under `/iu` (§22.2.2.9 WordCharacters): plus U+017F and U+212A, whose case folds are word characters. */
        val WORD_IU: RangeSet = RangeBuilder().apply {
            add(WORD)
            add(0x17F)
            add(0x212A)
        }.build()
        val SPACE: RangeSet = RangeBuilder().apply {
            add(9, 13)
            add(0x20)
            add(0xA0)
            add(0x1680)
            add(0x2000, 0x200A)
            add(0x2028, 0x2029)
            add(0x202F)
            add(0x205F)
            add(0x3000)
            add(0xFEFF)
        }.build()

        internal fun appendCp(sb: StringBuilder, cp: Int) {
            if (cp > 0xFFFF) {
                val v = cp - 0x10000
                sb.append((0xD800 + (v shr 10)).toChar()).append((0xDC00 + (v and 0x3FF)).toChar())
            } else {
                sb.append(cp.toChar())
            }
        }
    }
}
