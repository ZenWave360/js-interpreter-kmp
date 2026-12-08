// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.regex

/**
 * A compiled JS pattern (D15): own backtracking matcher over UTF-16 (or code points under `u`), same
 * result on JVM and JS. Immutable and shareable; all match state lives in a per-call [MatchState].
 * Semantics follow §22.2.2 (RepeatMatcher empty check and capture reset, backreferences to unset
 * groups match empty, atomic lookahead, Canonicalize for `i`).
 *
 * [tick] is called regularly while matching (engine step budget).
 */
internal class RegexProgram private constructor(
    val source: String,
    val flags: RegexFlags,
    val groupCount: Int,
    /** Named groups in source order: name to group index. */
    val groupNames: List<Pair<String, Int>>,
    private val start: N,
    private val loopCount: Int,
) {

    /**
     * Searches from [from] (only at [from] when [sticky]); the capture array (`2 * (groupCount + 1)`
     * offsets, -1 = unset; group 0 = the match) or `null`.
     */
    fun match(input: String, from: Int, sticky: Boolean, tick: (() -> Unit)?): IntArray? {
        val st = MatchState(input, groupCount, loopCount, tick)
        var i = from
        while (i <= input.length) {
            st.caps.fill(-1)
            if (start.m(st, i)) {
                st.caps[0] = i
                st.caps[1] = st.end
                return st.caps
            }
            if (sticky) return null
            tick?.let { st.tick() }
            i += if (flags.unicode && i < input.length && isPair(input, i)) 2 else 1
        }
        return null
    }

    internal class MatchState(val input: String, groups: Int, loops: Int, private val tickFn: (() -> Unit)?) {
        val caps = IntArray(2 * (groups + 1)) { -1 }
        val gs = IntArray(groups + 1)
        val cnt = IntArray(loops)
        val start = IntArray(loops)
        var end = 0
        private var ticks = 0

        fun tick() {
            if (tickFn != null && (++ticks and 63) == 0) tickFn.invoke()
        }
    }

    // ---- nodes

    internal abstract class N {
        abstract fun m(s: MatchState, i: Int): Boolean
    }

    private object Accept : N() {
        override fun m(s: MatchState, i: Int): Boolean {
            s.end = i
            return true
        }
    }

    private object LookAccept : N() {
        override fun m(s: MatchState, i: Int): Boolean = true
    }

    /** A node consuming exactly one character: [step] returns the new index or -1. */
    private abstract class Single(val next: N?) : N() {
        abstract fun step(s: MatchState, i: Int): Int

        override fun m(s: MatchState, i: Int): Boolean {
            val j = step(s, i)
            return j >= 0 && next!!.m(s, j)
        }
    }

    private class CharN(val cp: Int, val ic: Boolean, val u: Boolean, next: N?) : Single(next) {
        private val canonCp = if (ic) canon(cp, u) else cp

        override fun step(s: MatchState, i: Int): Int {
            val inp = s.input
            if (i >= inp.length) return -1
            if (u) {
                val c = cpAt(inp, i)
                if (c == cp || (ic && canon(c, true) == canonCp)) return i + (if (c > 0xFFFF) 2 else 1)
                return -1
            }
            val c = inp[i].code
            return if (c == cp || (ic && canon(c, false) == canonCp)) i + 1 else -1
        }
    }

    private class AnyN(val dotAll: Boolean, val u: Boolean, next: N?) : Single(next) {
        override fun step(s: MatchState, i: Int): Int {
            val inp = s.input
            if (i >= inp.length) return -1
            val c = if (u) cpAt(inp, i) else inp[i].code
            if (!dotAll && isLineTerminator(c)) return -1
            return i + (if (c > 0xFFFF) 2 else 1)
        }
    }

    private class ClassN(val set: RangeSet, val negated: Boolean, val ic: Boolean, val u: Boolean, next: N?) : Single(next) {
        override fun step(s: MatchState, i: Int): Int {
            val inp = s.input
            if (i >= inp.length) return -1
            val c = if (u) cpAt(inp, i) else inp[i].code
            if (matches(c) == negated) return -1
            return i + (if (c > 0xFFFF) 2 else 1)
        }

        private fun matches(c: Int): Boolean {
            if (set.contains(c)) return true
            if (!ic) return false
            val cc = canon(c, u)
            for (x in variants(c)) if (x != c && set.contains(x) && canon(x, u) == cc) return true
            return false
        }
    }

    private class AssertN(val kind: Int, val multiline: Boolean, val ic: Boolean, val u: Boolean, val next: N) : N() {
        override fun m(s: MatchState, i: Int): Boolean {
            val inp = s.input
            val ok = when (kind) {
                Ast.BOL -> i == 0 || (multiline && isLineTerminator(inp[i - 1].code))
                Ast.EOL -> i == inp.length || (multiline && isLineTerminator(inp[i].code))
                else -> {
                    val a = i > 0 && isWord(inp[i - 1].code)
                    val b = i < inp.length && isWord(inp[i].code)
                    (a != b) == (kind == Ast.WORD)
                }
            }
            return ok && next.m(s, i)
        }

        private fun isWord(c: Int): Boolean =
            c < 128 && (c == '_'.code || c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code) ||
                (ic && u && (c == 0x17F || c == 0x212A))
    }

    private class GroupStartN(val idx: Int, var next: N?) : N() {
        override fun m(s: MatchState, i: Int): Boolean {
            val old = s.gs[idx]
            s.gs[idx] = i
            if (next!!.m(s, i)) return true
            s.gs[idx] = old
            return false
        }
    }

    private class GroupEndN(val idx: Int, val next: N) : N() {
        override fun m(s: MatchState, i: Int): Boolean {
            val o0 = s.caps[2 * idx]
            val o1 = s.caps[2 * idx + 1]
            s.caps[2 * idx] = s.gs[idx]
            s.caps[2 * idx + 1] = i
            if (next.m(s, i)) return true
            s.caps[2 * idx] = o0
            s.caps[2 * idx + 1] = o1
            return false
        }
    }

    private class BackrefN(val idx: Int, val ic: Boolean, val u: Boolean, val next: N) : N() {
        override fun m(s: MatchState, i: Int): Boolean {
            val st = s.caps[2 * idx]
            val en = s.caps[2 * idx + 1]
            if (st < 0 || en < 0) return next.m(s, i)
            val len = en - st
            if (i + len > s.input.length) return false
            var k = 0
            while (k < len) {
                val a = s.input[st + k]
                val b = s.input[i + k]
                if (a != b) {
                    if (!ic) return false
                    if (u) {
                        val ca = cpAt(s.input, st + k)
                        val cb = cpAt(s.input, i + k)
                        if (canon(ca, true) != canon(cb, true)) return false
                        if (ca > 0xFFFF) k++
                    } else if (canon(a.code, false) != canon(b.code, false)) {
                        return false
                    }
                }
                k++
            }
            return next.m(s, i + len)
        }
    }

    private class AltN(val branches: Array<N>) : N() {
        override fun m(s: MatchState, i: Int): Boolean {
            for (b in branches) {
                s.tick()
                if (b.m(s, i)) return true
            }
            return false
        }
    }

    private class LookN(val negative: Boolean, val body: N, val next: N) : N() {
        override fun m(s: MatchState, i: Int): Boolean {
            val saved = s.caps.copyOf()
            val r = body.m(s, i)
            if (negative) {
                saved.copyInto(s.caps)
                return !r && next.m(s, i)
            }
            if (!r) return false
            if (next.m(s, i)) return true
            saved.copyInto(s.caps)
            return false
        }
    }

    /** Quantified single-character atom, iterative (no recursion per repetition). */
    private class IterQuant(val body: Single, val min: Int, val max: Int, val greedy: Boolean, val u: Boolean, val next: N) : N() {
        override fun m(s: MatchState, i: Int): Boolean {
            var n = 0
            var j = i
            if (greedy) {
                while (n < max) {
                    val k = body.step(s, j)
                    if (k < 0) break
                    j = k
                    n++
                    s.tick()
                }
                if (n < min) return false
                while (true) {
                    if (next.m(s, j)) return true
                    if (n == min) return false
                    n--
                    j -= if (u && j - i >= 2 && s.input[j - 1].isLowSurrogate() && s.input[j - 2].isHighSurrogate()) 2 else 1
                    s.tick()
                }
            }
            while (n < min) {
                val k = body.step(s, j)
                if (k < 0) return false
                j = k
                n++
            }
            while (true) {
                if (next.m(s, j)) return true
                if (n >= max) return false
                val k = body.step(s, j)
                if (k < 0) return false
                j = k
                n++
                s.tick()
            }
        }
    }

    private class QuantN(
        val id: Int,
        val min: Int,
        val max: Int,
        val greedy: Boolean,
        val lo: Int,
        val hi: Int,
        val next: N,
    ) : N() {
        lateinit var body: N

        override fun m(s: MatchState, i: Int): Boolean {
            val oc = s.cnt[id]
            val os = s.start[id]
            s.cnt[id] = 0
            s.start[id] = -1
            if (loop(s, i)) return true
            s.cnt[id] = oc
            s.start[id] = os
            return false
        }

        fun loop(s: MatchState, i: Int): Boolean {
            s.tick()
            val c = s.cnt[id]
            if (c < min) return iterate(s, i, c)
            if (greedy) {
                if (c < max && iterate(s, i, c)) return true
                return next.m(s, i)
            }
            if (next.m(s, i)) return true
            return c < max && iterate(s, i, c)
        }

        private fun iterate(s: MatchState, i: Int, c: Int): Boolean {
            var saved: IntArray? = null
            if (lo <= hi) {
                saved = s.caps.copyOfRange(2 * lo, 2 * hi + 2)
                s.caps.fill(-1, 2 * lo, 2 * hi + 2)
            }
            val ps = s.start[id]
            s.start[id] = i
            s.cnt[id] = c + 1
            if (body.m(s, i)) return true
            s.cnt[id] = c
            s.start[id] = ps
            saved?.copyInto(s.caps, 2 * lo)
            return false
        }
    }

    private class LoopEndN(val q: QuantN) : N() {
        override fun m(s: MatchState, i: Int): Boolean {
            if (s.cnt[q.id] > q.min && i == s.start[q.id]) return false
            return q.loop(s, i)
        }
    }

    // ---- compiler

    private class Compiler(val flags: RegexFlags) {
        var loops = 0
        val u = flags.unicode

        fun comp(a: Ast, next: N): N = when (a) {
            is Ast.Ch -> CharN(a.cp, a.ic, u, next)
            is Ast.AnyChar -> AnyN(a.dotAll, u, next)
            is Ast.Cls -> ClassN(a.set, a.negated, a.ic, u, next)
            is Ast.Seq -> a.items.foldRight(next) { x, acc -> comp(x, acc) }
            is Ast.Alt -> AltN(Array(a.alts.size) { comp(a.alts[it], next) })
            is Ast.Group -> GroupStartN(a.index, comp(a.body, GroupEndN(a.index, next)))
            is Ast.Backref -> BackrefN(a.index, a.ic, u, next)
            is Ast.Assert -> AssertN(a.kind, a.multiline, a.ic, u, next)
            is Ast.Look -> LookN(a.negative, comp(a.body, LookAccept), next)
            is Ast.Quant -> quant(a, next)
        }

        private fun quant(a: Ast.Quant, next: N): N {
            if (a.max == 0) return next
            val b = a.body
            if (b is Ast.Ch || b is Ast.AnyChar || b is Ast.Cls) {
                return IterQuant(comp(b, Accept) as Single, a.min, a.max, a.greedy, u, next)
            }
            val q = QuantN(loops++, a.min, a.max, a.greedy, a.groupLo, a.groupHi, next)
            q.body = comp(b, LoopEndN(q))
            return q
        }
    }

    companion object {
        /** @throws RegexSyntaxException */
        fun compile(source: String, flags: String): RegexProgram = compile(source, RegexFlags.parse(flags))

        fun compile(source: String, flags: RegexFlags): RegexProgram {
            val parsed = RegexParser(source, flags).parse()
            val c = Compiler(flags)
            val start = c.comp(parsed.root, Accept)
            return RegexProgram(source, flags, parsed.groupCount, parsed.groupNames, start, c.loops)
        }

        private fun isPair(s: String, i: Int): Boolean = s[i].isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()

        internal fun cpAt(s: String, i: Int): Int {
            val c = s[i]
            if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
                return 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
            }
            return c.code
        }

        private fun isLineTerminator(c: Int): Boolean = c == 10 || c == 13 || c == 0x2028 || c == 0x2029

        private fun cpString(cp: Int): String {
            val sb = StringBuilder(2)
            RegexParser.appendCp(sb, cp)
            return sb.toString()
        }

        private fun singleCp(s: String): Int? {
            if (s.length == 1) return s[0].code
            if (s.length == 2 && s[0].isHighSurrogate() && s[1].isLowSurrogate()) return cpAt(s, 0)
            return null
        }

        private fun upperCp(c: Int): Int = singleCp(cpString(c).uppercase()) ?: c

        private fun lowerCp(c: Int): Int = singleCp(cpString(c).lowercase()) ?: c

        /** §22.2.2.7.3 Canonicalize: toUppercase (non-unicode, never non-ASCII to ASCII) or simple case folding (`u`). */
        internal fun canon(c: Int, unicode: Boolean): Int {
            if (c < 128) {
                return if (unicode) (if (c in 'A'.code..'Z'.code) c + 32 else c)
                else (if (c in 'a'.code..'z'.code) c - 32 else c)
            }
            if (!unicode) {
                if (c > 0xFFFF) return c
                val u = upperCp(c)
                return if (u < 128) c else u
            }
            if (c == 0x130 || c == 0x131) return c
            // simple case folding entries newer than the platform's Unicode tables (Unicode 15.1)
            when (c) {
                0x1FD3 -> return 0x390
                0x1FE3 -> return 0x3B0
                0xFB05 -> return 0xFB06
            }
            return lowerCp(upperCp(c))
        }

        private val EXTRA_EQUIV = intArrayOf(
            0x3C2, 0x3C3, 0x17F, 0x73, 0x212A, 0x6B, 0x212B, 0xE5, 0x1E9E, 0xDF, 0xB5, 0x3BC, 0x3D0, 0x3B2,
            0x3D1, 0x3B8, 0x3D5, 0x3C6, 0x3D6, 0x3C0, 0x3F0, 0x3BA, 0x3F1, 0x3C1, 0x3F5, 0x3B5, 0x1E9B, 0x1E61,
            0x1FBE, 0x3B9, 0x345, 0x3B9, 0x2126, 0x3C9, 0x1FD3, 0x390, 0x1FE3, 0x3B0, 0xFB05, 0xFB06,
        )

        /** Characters that might share [c]'s canonical form (candidates; callers verify with [canon]). */
        private fun variants(c: Int): List<Int> {
            val out = ArrayList<Int>(8)
            out.add(c)
            repeat(2) {
                for (x in ArrayList(out)) {
                    for (y in intArrayOf(lowerCp(x), upperCp(x))) if (y !in out) out.add(y)
                    var k = 0
                    while (k < EXTRA_EQUIV.size) {
                        if (EXTRA_EQUIV[k] == x && EXTRA_EQUIV[k + 1] !in out) out.add(EXTRA_EQUIV[k + 1])
                        if (EXTRA_EQUIV[k + 1] == x && EXTRA_EQUIV[k] !in out) out.add(EXTRA_EQUIV[k])
                        k += 2
                    }
                }
            }
            return out
        }
    }
}
