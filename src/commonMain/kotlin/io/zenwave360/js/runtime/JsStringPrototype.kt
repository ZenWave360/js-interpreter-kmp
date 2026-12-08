// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Unicode normalization (`String.prototype.normalize`): [form] is one of NFC / NFD / NFKC / NFKD
 * (validated by the caller). JVM `java.text.Normalizer`, JS `String.prototype.normalize`.
 */
internal expect fun normalizeString(s: String, form: String): String

/** Largest string length a built-in will allocate (`repeat`, `padStart`, `padEnd`): beyond it a RangeError. */
private const val MAX_STRING_LENGTH = 1 shl 29

/**
 * `String.prototype` (§22.1.3), itself a String object with value `""`. Every method starts with
 * `RequireObjectCoercible(this)` + `ToString(this)` and works on UTF-16 code units. Regular-expression
 * behavior is delegated through the well-known `@@match` / `@@matchAll` / `@@replace` / `@@search` /
 * `@@split` methods of the argument (installed by `RegExp.prototype`, J.014); a string pattern for
 * `match` / `matchAll` / `search` creates a `RegExp` ([RegExpOps.create]).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsStringPrototype.java.
 * QUIRK Q512 (fixed): argument coercion and clamping followed Java rather than the spec (`int`
 * saturation, `charAt` / `indexOf` with huge or NaN indices, `lastIndexOf` NaN position, `endsWith` /
 * `startsWith` / `includes` accepted a RegExp, `padStart` / `padEnd` ignored ToLength, `repeat` of
 * `Infinity`, `slice` / `substring` with `Infinity`), `replace` / `replaceAll` with a string pattern
 * ignored the `$` substitution patterns and string `split` / `replace` coerced `this` before the
 * argument's `@@split` / `@@replace` lookup, `at()` with no argument read index 0 as undefined.
 * QUIRK Q516 (fixed): `trimLeft` / `trimRight` are the same function objects as `trimStart` / `trimEnd`
 * (name `"trimStart"` / `"trimEnd"`, Annex B); `toString` / `valueOf` throw a TypeError on a
 * non-String receiver (and `toString` was a copy of `valueOf` under another name); `localeCompare`
 * is a locale-independent canonical-equivalence comparison (NFC, then case-insensitive code-unit
 * order, lower case first on ties; upstream `compareToIgnoreCase` made `"a".localeCompare("A")` 0).
 * Locale-sensitive methods (`toLocaleLowerCase`, `toLocaleUpperCase`, `localeCompare`) ignore their
 * `locales` argument: the sandbox has no host locale. Dropped: `getBytes` (Java `byte[]`, D38).
 * Added: `isWellFormed`, `toWellFormed`, the Annex B HTML methods.
 */
internal object JsStringPrototype : Prototype(JsObjectPrototype) {

    private val trimStartFn = JsBuiltinMethod("trimStart", 0, guard { c, _ -> trim(thisStr(c, "trimStart"), true, false) })
    private val trimEndFn = JsBuiltinMethod("trimEnd", 0, guard { c, _ -> trim(thisStr(c, "trimEnd"), false, true) })
    private val iteratorFn = JsBuiltinMethod("[Symbol.iterator]", 0, guard { c, _ ->
        IterUtils.toIteratorObject(IterUtils.stringIterator(thisStr(c, "[Symbol.iterator]")))
    })

    init {
        def("at", 1, ::at)
        def("charAt", 1, ::charAt)
        def("charCodeAt", 1, ::charCodeAt)
        def("codePointAt", 1, ::codePointAt)
        def("concat", 1, ::concat)
        def("endsWith", 1, ::endsWith)
        def("includes", 1, ::includes)
        def("indexOf", 1, ::indexOf)
        def("isWellFormed", 0, ::isWellFormed)
        def("lastIndexOf", 1, ::lastIndexOf)
        def("localeCompare", 1, ::localeCompare)
        def("match", 1, ::match)
        def("matchAll", 1, ::matchAll)
        def("normalize", 0, ::normalize)
        def("padEnd", 1) { c, a -> pad(c, a, false) }
        def("padStart", 1) { c, a -> pad(c, a, true) }
        def("repeat", 1, ::repeat)
        def("replace", 2, ::replace)
        def("replaceAll", 2, ::replaceAll)
        def("search", 1, ::search)
        def("slice", 2, ::slice)
        def("split", 2, ::split)
        def("startsWith", 1, ::startsWith)
        def("substr", 2, ::substr)
        def("substring", 2, ::substring)
        def("toLocaleLowerCase", 0) { c, _ -> thisStr(c, "toLocaleLowerCase").lowercase() }
        def("toLocaleUpperCase", 0) { c, _ -> thisStr(c, "toLocaleUpperCase").uppercase() }
        def("toLowerCase", 0) { c, _ -> thisStr(c, "toLowerCase").lowercase() }
        def("toUpperCase", 0) { c, _ -> thisStr(c, "toUpperCase").uppercase() }
        def("toString", 0) { c, _ -> thisStringValue(c, "toString") }
        def("toWellFormed", 0, ::toWellFormed)
        def("trim", 0) { c, _ -> trim(thisStr(c, "trim"), true, true) }
        def("valueOf", 0) { c, _ -> thisStringValue(c, "valueOf") }
        install("trimStart", trimStartFn)
        install("trimLeft", trimStartFn)
        install("trimEnd", trimEndFn)
        install("trimRight", trimEndFn)
        install(IterUtils.SYMBOL_ITERATOR, iteratorFn)
        // Annex B.2.2 HTML methods
        html("anchor", "a", "name")
        html("big", "big", null)
        html("blink", "blink", null)
        html("bold", "b", null)
        html("fixed", "tt", null)
        html("fontcolor", "font", "color")
        html("fontsize", "font", "size")
        html("italics", "i", null)
        html("link", "a", "href")
        html("small", "small", null)
        html("strike", "strike", null)
        html("sub", "sub", null)
        html("sup", "sup", null)
        install("length", 0)
        installConstructor("String")
    }

    override fun toString(): String = "String.prototype"

    override fun defaultAttrs(name: String): Int = if (name == "length") 0 else super.defaultAttrs(name)

    private fun guard(body: (Context, Array<Any?>) -> Any?): JsCallable = JsCallable { c, a ->
        try {
            body(c, a)
        } catch (_: Pending) {
            JsUndefined
        }
    }

    private fun def(name: String, length: Int, body: (Context, Array<Any?>) -> Any?) = install(name, length, guard(body))

    private fun html(name: String, tag: String, attribute: String?) {
        def(name, if (attribute == null) 0 else 1) { c, a ->
            val s = thisStr(c, name)
            val sb = StringBuilder("<").append(tag)
            if (attribute != null) {
                val v = argStr(a, 0, c).replace("\"", "&quot;")
                sb.append(' ').append(attribute).append("=\"").append(v).append('"')
            }
            sb.append('>').append(s).append("</").append(tag).append('>').toString()
        }
    }

    // ---- coercions

    private fun cc(c: Context): CoreContext? = c as? CoreContext

    private fun arg(args: Array<Any?>, i: Int): Any? = if (i < args.size) args[i] else JsUndefined

    private fun str(v: Any?, c: Context): String {
        if (v is String) return v
        val s = Terms.toStringCoerce(v, cc(c))
        ArrayOps.ck(cc(c))
        return s
    }

    /** RequireObjectCoercible(this) + ToString(this). */
    private fun thisStr(c: Context, method: String): String {
        val t = c.thisObject
        if (t is String) return t
        Terms.requireObjectCoercible(t, "String.prototype.$method")
        if (t is JsString) return t.value
        return str(t, c)
    }

    private fun argStr(args: Array<Any?>, i: Int, c: Context): String = str(arg(args, i), c)

    /** ToIntegerOrInfinity of argument [i]. */
    private fun intArg(args: Array<Any?>, i: Int, c: Context): Double = ArrayOps.toInteger(arg(args, i), cc(c))

    private fun clamp(d: Double, lo: Int, hi: Int): Int = if (d <= lo) lo else if (d >= hi) hi else d.toInt()

    /** §22.1.3.35.1 thisStringValue (`toString` / `valueOf`). */
    private fun thisStringValue(c: Context, method: String): String = when (val t = c.thisObject) {
        is String -> t
        is JsString -> t.value
        JsStringPrototype -> ""
        else -> throw JsErrorException.typeError("String.prototype.$method requires that 'this' be a String")
    }

    /** GetMethod(v, key): `null` when absent / nullish, TypeError when not callable. */
    private fun getMethod(v: Any?, key: String, c: Context): JsCallable? {
        val o = v as? ObjectLike ?: return null
        val m = ArrayOps.getProp(o, key, cc(c))
        if (m == null || m === JsUndefined) return null
        return m as? JsCallable ?: throw JsErrorException.typeError("$key is not a function")
    }

    /** §7.2.8 IsRegExp (the `@@match` flag, else a RegExp object). */
    internal fun isRegExp(v: Any?, c: Context): Boolean {
        val o = v as? ObjectLike ?: return false
        val m = ArrayOps.getProp(o, "@@match", cc(c))
        return if (m !== JsUndefined && m != null) Terms.isTruthy(m) else v is JsRegex
    }

    private fun requireNotRegExp(v: Any?, c: Context, method: String) {
        if (isRegExp(v, c)) throw JsErrorException.typeError("First argument to String.prototype.$method must not be a regular expression")
    }

    // ---- character access

    private fun at(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "at")
        val rel = intArg(args, 0, c)
        val k = if (rel >= 0) rel else s.length + rel
        return if (k < 0 || k >= s.length) JsUndefined else s[k.toInt()].toString()
    }

    private fun charAt(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "charAt")
        val p = intArg(args, 0, c)
        return if (p < 0 || p >= s.length) "" else s[p.toInt()].toString()
    }

    private fun charCodeAt(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "charCodeAt")
        val p = intArg(args, 0, c)
        return if (p < 0 || p >= s.length) Double.NaN else s[p.toInt()].code
    }

    private fun codePointAt(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "codePointAt")
        val p = intArg(args, 0, c)
        if (p < 0 || p >= s.length) return JsUndefined
        val i = p.toInt()
        val hi = s[i]
        if (hi.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
            return 0x10000 + ((hi.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
        }
        return hi.code
    }

    private fun concat(c: Context, args: Array<Any?>): Any? {
        val sb = StringBuilder(thisStr(c, "concat"))
        for (i in args.indices) sb.append(argStr(args, i, c))
        return sb.toString()
    }

    // ---- searching

    private fun indexOf(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "indexOf")
        val search = argStr(args, 0, c)
        val start = clamp(intArg(args, 1, c), 0, s.length)
        return s.indexOf(search, start)
    }

    private fun lastIndexOf(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "lastIndexOf")
        val search = argStr(args, 0, c)
        val numPos = Terms.toNumberCoerce(arg(args, 1), cc(c)).toDouble()
        ArrayOps.ck(cc(c))
        val pos = if (numPos.isNaN()) Double.POSITIVE_INFINITY else if (numPos.isInfinite()) numPos else (if (numPos < 0) kotlin.math.ceil(numPos) else floor(numPos))
        val start = min(clamp(pos, 0, s.length), s.length - search.length)
        var i = start
        while (i >= 0) {
            if (s.startsWith(search, i)) return i
            i--
        }
        return -1
    }

    private fun includes(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "includes")
        requireNotRegExp(arg(args, 0), c, "includes")
        val search = argStr(args, 0, c)
        val start = clamp(intArg(args, 1, c), 0, s.length)
        return s.indexOf(search, start) >= 0
    }

    private fun startsWith(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "startsWith")
        requireNotRegExp(arg(args, 0), c, "startsWith")
        val search = argStr(args, 0, c)
        val start = clamp(intArg(args, 1, c), 0, s.length)
        return s.startsWith(search, start)
    }

    private fun endsWith(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "endsWith")
        requireNotRegExp(arg(args, 0), c, "endsWith")
        val search = argStr(args, 0, c)
        val end = if (arg(args, 1) === JsUndefined) s.length else clamp(intArg(args, 1, c), 0, s.length)
        val start = end - search.length
        return start >= 0 && s.startsWith(search, start)
    }

    // ---- slicing

    private fun slice(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "slice")
        val len = s.length
        val from = relative(intArg(args, 0, c), len)
        val to = if (arg(args, 1) === JsUndefined) len else relative(intArg(args, 1, c), len)
        return if (from >= to) "" else s.substring(from, to)
    }

    private fun relative(d: Double, len: Int): Int = if (d < 0) max(len + d, 0.0).toInt() else min(d, len.toDouble()).toInt()

    private fun substring(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "substring")
        val len = s.length
        val a = clamp(intArg(args, 0, c), 0, len)
        val b = if (arg(args, 1) === JsUndefined) len else clamp(intArg(args, 1, c), 0, len)
        return s.substring(min(a, b), max(a, b))
    }

    /** Annex B.2.2.1. */
    private fun substr(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "substr")
        val size = s.length
        val start = relative(intArg(args, 0, c), size)
        val length = if (arg(args, 1) === JsUndefined) size.toDouble() else intArg(args, 1, c)
        val intLength = if (length <= 0) 0 else min(length, size.toDouble()).toInt()
        val end = min(start.toLong() + intLength, size.toLong()).toInt()
        return if (start >= end) "" else s.substring(start, end)
    }

    // ---- padding / repeat

    private fun pad(c: Context, args: Array<Any?>, atStart: Boolean): Any? {
        val s = thisStr(c, if (atStart) "padStart" else "padEnd")
        val maxLength = ArrayOps.toLength(arg(args, 0), cc(c))
        if (maxLength <= s.length) return s
        val fill = if (arg(args, 1) === JsUndefined) " " else argStr(args, 1, c)
        if (fill.isEmpty()) return s
        if (maxLength > MAX_STRING_LENGTH) throw JsErrorException.rangeError("Invalid string length")
        val fillLen = maxLength.toInt() - s.length
        val sb = StringBuilder(maxLength.toInt())
        if (!atStart) sb.append(s)
        var i = 0
        while (i < fillLen) {
            sb.append(fill[i % fill.length])
            i++
        }
        if (atStart) sb.append(s)
        return sb.toString()
    }

    private fun repeat(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "repeat")
        val n = intArg(args, 0, c)
        if (n < 0 || n.isInfinite()) throw JsErrorException.rangeError("Invalid count value")
        if (n == 0.0 || s.isEmpty()) return ""
        if (n * s.length > MAX_STRING_LENGTH) throw JsErrorException.rangeError("Invalid string length")
        return s.repeat(n.toInt())
    }

    // ---- trimming / case / well-formedness

    private fun trim(s: String, leading: Boolean, trailing: Boolean): String {
        var start = 0
        var end = s.length
        if (leading) while (start < end && Terms.isJsWhiteSpace(s[start])) start++
        if (trailing) while (end > start && Terms.isJsWhiteSpace(s[end - 1])) end--
        return s.substring(start, end)
    }

    private fun isWellFormed(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "isWellFormed")
        return firstLoneSurrogate(s) < 0
    }

    private fun toWellFormed(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "toWellFormed")
        if (firstLoneSurrogate(s) < 0) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
                sb.append(ch).append(s[i + 1])
                i += 2
            } else {
                sb.append(if (ch.isSurrogate()) '�' else ch)
                i++
            }
        }
        return sb.toString()
    }

    private fun firstLoneSurrogate(s: String): Int {
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
                i += 2
                continue
            }
            if (ch.isSurrogate()) return i
            i++
        }
        return -1
    }

    private fun normalize(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "normalize")
        val form = if (arg(args, 0) === JsUndefined) "NFC" else argStr(args, 0, c)
        if (form != "NFC" && form != "NFD" && form != "NFKC" && form != "NFKD") {
            throw JsErrorException.rangeError("The normalization form should be one of NFC, NFD, NFKC, NFKD")
        }
        return normalizeString(s, form)
    }

    private fun localeCompare(c: Context, args: Array<Any?>): Any? {
        val s = thisStr(c, "localeCompare")
        val other = argStr(args, 0, c)
        val x = normalizeString(s, "NFC")
        val y = normalizeString(other, "NFC")
        if (x == y) return 0
        val cmp = x.lowercase().compareTo(y.lowercase())
        if (cmp != 0) return if (cmp < 0) -1 else 1
        for (i in 0 until min(x.length, y.length)) {
            if (x[i] != y[i]) return if (x[i].isLowerCase()) -1 else 1
        }
        return 0
    }

    // ---- split / replace / match / search

    /** The receiver passed on to a delegate (`@@match` ...): the primitive string, not its engine-made wrapper (§22.1.3 `O`). */
    private fun receiver(c: Context): Any? = c.thisObject.let { if (it is JsString) it.value else it }

    private fun split(c: Context, args: Array<Any?>): Any? {
        val thisValue = receiver(c)
        Terms.requireObjectCoercible(thisValue, "String.prototype.split")
        val separator = arg(args, 0)
        val limit = arg(args, 1)
        if (separator != null && separator !== JsUndefined) {
            val splitter = getMethod(separator, "@@split", c)
            if (splitter != null) return ArrayOps.call(splitter, c, separator, thisValue, limit)
        }
        val s = thisStr(c, "split")
        val lim = if (limit === JsUndefined) 4294967295L else {
            val n = Terms.toNumberCoerce(limit, cc(c))
            ArrayOps.ck(cc(c))
            Terms.toUint32(n)
        }
        val r = str(separator, c)
        val out = ArrayList<Any?>()
        if (lim == 0L) return JsArray(out)
        if (separator === JsUndefined) {
            out.add(s)
            return JsArray(out)
        }
        if (r.isEmpty()) {
            val n = min(lim, s.length.toLong()).toInt()
            for (i in 0 until n) out.add(s[i].toString())
            return JsArray(out)
        }
        if (s.isEmpty()) {
            out.add(s)
            return JsArray(out)
        }
        var p = 0
        while (true) {
            val q = s.indexOf(r, p)
            if (q < 0) break
            out.add(s.substring(p, q))
            if (out.size.toLong() == lim) return JsArray(out)
            p = q + r.length
        }
        out.add(s.substring(p))
        return JsArray(out)
    }

    private fun replace(c: Context, args: Array<Any?>): Any? {
        val thisValue = receiver(c)
        Terms.requireObjectCoercible(thisValue, "String.prototype.replace")
        val search = arg(args, 0)
        var replaceValue = arg(args, 1)
        if (search != null && search !== JsUndefined) {
            val replacer = getMethod(search, "@@replace", c)
            if (replacer != null) return ArrayOps.call(replacer, c, search, thisValue, replaceValue)
        }
        val s = thisStr(c, "replace")
        val searchStr = str(search, c)
        val functional = replaceValue is JsCallable
        if (!functional) replaceValue = str(replaceValue, c)
        val pos = s.indexOf(searchStr)
        if (pos < 0) return s
        val replacement = if (functional) {
            str(ArrayOps.call(replaceValue as JsCallable, c, JsUndefined, searchStr, pos, s), c)
        } else {
            getSubstitution(searchStr, s, pos, emptyList(), JsUndefined, replaceValue as String, c)
        }
        return s.substring(0, pos) + replacement + s.substring(pos + searchStr.length)
    }

    private fun replaceAll(c: Context, args: Array<Any?>): Any? {
        val thisValue = receiver(c)
        Terms.requireObjectCoercible(thisValue, "String.prototype.replaceAll")
        val search = arg(args, 0)
        var replaceValue = arg(args, 1)
        if (search != null && search !== JsUndefined) {
            if (isRegExp(search, c)) {
                val flags = ArrayOps.getProp(search as ObjectLike, "flags", cc(c))
                Terms.requireObjectCoercible(flags, "String.prototype.replaceAll flags")
                if (!str(flags, c).contains('g')) {
                    throw JsErrorException.typeError("replaceAll must be called with a global RegExp")
                }
            }
            val replacer = getMethod(search, "@@replace", c)
            if (replacer != null) return ArrayOps.call(replacer, c, search, thisValue, replaceValue)
        }
        val s = thisStr(c, "replaceAll")
        val searchStr = str(search, c)
        val functional = replaceValue is JsCallable
        if (!functional) replaceValue = str(replaceValue, c)
        val advance = max(1, searchStr.length)
        val positions = ArrayList<Int>()
        var pos = s.indexOf(searchStr, 0)
        while (pos >= 0) {
            positions.add(pos)
            if (pos + advance > s.length) break
            pos = s.indexOf(searchStr, pos + advance)
        }
        var end = 0
        val sb = StringBuilder()
        for (p in positions) {
            val replacement = if (functional) {
                str(ArrayOps.call(replaceValue as JsCallable, c, JsUndefined, searchStr, p, s), c)
            } else {
                getSubstitution(searchStr, s, p, emptyList(), JsUndefined, replaceValue as String, c)
            }
            sb.append(s, end, p).append(replacement)
            end = p + searchStr.length
        }
        if (end < s.length) sb.append(s, end, s.length)
        return sb.toString()
    }

    private fun match(c: Context, args: Array<Any?>): Any? = delegate(c, args, "match", "@@match")

    private fun search(c: Context, args: Array<Any?>): Any? = delegate(c, args, "search", "@@search")

    /** `match` / `search`: the argument's own method, else a `RegExp` built from it. */
    private fun delegate(c: Context, args: Array<Any?>, method: String, key: String): Any? {
        val thisValue = receiver(c)
        Terms.requireObjectCoercible(thisValue, "String.prototype.$method")
        val regexp = arg(args, 0)
        if (regexp != null && regexp !== JsUndefined) {
            val m = getMethod(regexp, key, c)
            if (m != null) return ArrayOps.call(m, c, regexp, thisValue)
        }
        val s = thisStr(c, method)
        val rx = RegExpOps.create(regexp, JsUndefined, c)
        val m = getMethod(rx, key, c) ?: throw JsErrorException.typeError("RegExp.prototype[$key] is not a function")
        return ArrayOps.call(m, c, rx, s)
    }

    private fun matchAll(c: Context, args: Array<Any?>): Any? {
        val thisValue = receiver(c)
        Terms.requireObjectCoercible(thisValue, "String.prototype.matchAll")
        val regexp = arg(args, 0)
        if (regexp != null && regexp !== JsUndefined) {
            if (isRegExp(regexp, c)) {
                val flags = ArrayOps.getProp(regexp as ObjectLike, "flags", cc(c))
                Terms.requireObjectCoercible(flags, "String.prototype.matchAll flags")
                if (!str(flags, c).contains('g')) {
                    throw JsErrorException.typeError("String.prototype.matchAll called with a non-global RegExp argument")
                }
            }
            val m = getMethod(regexp, "@@matchAll", c)
            if (m != null) return ArrayOps.call(m, c, regexp, thisValue)
        }
        val s = thisStr(c, "matchAll")
        val rx = RegExpOps.create(regexp, "g", c)
        val m = getMethod(rx, "@@matchAll", c) ?: throw JsErrorException.typeError("RegExp.prototype[@@matchAll] is not a function")
        return ArrayOps.call(m, c, rx, s)
    }

    /**
     * §22.1.3.19.1 GetSubstitution: `$$`, `$&`, `` $` ``, `$'`, `$n` / `$nn` (1-based capture, [captures]
     * holds the capture values, `undefined` for non-participating groups), `$<name>` ([namedCaptures] an
     * object, else literal). Shared with `RegExp.prototype[@@replace]` (J.014).
     */
    internal fun getSubstitution(
        matched: String,
        input: String,
        position: Int,
        captures: List<Any?>,
        namedCaptures: Any?,
        replacement: String,
        c: Context,
    ): String {
        if (replacement.indexOf('$') < 0) return replacement
        val sb = StringBuilder()
        val m = captures.size
        var i = 0
        while (i < replacement.length) {
            val ch = replacement[i]
            if (ch != '$' || i + 1 >= replacement.length) {
                sb.append(ch)
                i++
                continue
            }
            val next = replacement[i + 1]
            when {
                next == '$' -> {
                    sb.append('$')
                    i += 2
                }
                next == '&' -> {
                    sb.append(matched)
                    i += 2
                }
                next == '`' -> {
                    sb.append(input, 0, position)
                    i += 2
                }
                next == '\'' -> {
                    val tail = min(position + matched.length, input.length)
                    sb.append(input, tail, input.length)
                    i += 2
                }
                next in '0'..'9' -> {
                    var digits = 1
                    var index = next - '0'
                    if (i + 2 < replacement.length && replacement[i + 2] in '0'..'9') {
                        val two = index * 10 + (replacement[i + 2] - '0')
                        if (two in 1..m) {
                            index = two
                            digits = 2
                        }
                    }
                    if (index in 1..m) {
                        val cap = captures[index - 1]
                        if (cap !== JsUndefined) sb.append(str(cap, c))
                        i += 1 + digits
                    } else {
                        sb.append('$')
                        i++
                    }
                }
                next == '<' -> {
                    val close = if (namedCaptures === JsUndefined || namedCaptures == null) -1 else replacement.indexOf('>', i + 2)
                    if (close < 0) {
                        sb.append("$<")
                        i += 2
                    } else {
                        val name = replacement.substring(i + 2, close)
                        val cap = ArrayOps.getProp(ArrayOps.toObj(namedCaptures), name, cc(c))
                        if (cap !== JsUndefined) sb.append(str(cap, c))
                        i = close + 1
                    }
                }
                else -> {
                    sb.append('$')
                    i++
                }
            }
        }
        return sb.toString()
    }
}
