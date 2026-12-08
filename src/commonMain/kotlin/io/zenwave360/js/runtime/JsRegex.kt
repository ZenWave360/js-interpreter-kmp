// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.regex.RegexProgram
import io.zenwave360.js.regex.RegexSyntaxException

/**
 * A `RegExp` instance: the compiled pattern ([program], own matcher under D15, not the host's regex
 * engine) plus the own data property `lastIndex` (writable only).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsRegex.java (java.util.regex wrapper; replaced).
 */
internal class JsRegex(val program: RegexProgram, val originalSource: String, val originalFlags: String) :
    JsObject(null, JsRegexPrototype) {

    init {
        defineOwn("lastIndex", 0, Attrs.WRITABLE)
    }

    override fun toString(): String = "/${RegExpOps.escapeSource(originalSource)}/$originalFlags"
}

/**
 * The `RegExp` constructor (§22.2.4) and `RegExp[@@species]`, one instance per engine.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsRegexConstructor.java.
 * QUIRK Q522 (fixed): upstream built `RegExp` over `java.util.regex` (Java pattern syntax and escape
 * rules, flags mapped onto `Pattern` flags, no early errors for JS-invalid patterns, `\d` / `\w` / `\s`
 * and case folding of the JVM); here the pattern is parsed and matched by own code (`io.zenwave360.js.regex`),
 * identical on JVM and JS.
 */
internal class JsRegexConstructor : JsFunction() {

    init {
        name = "RegExp"
        length = 2
        defineOwn("prototype", JsRegexPrototype, Attrs.INTRINSIC)
        defineOwnAccessor("@@species", JsBuiltinMethod("get [Symbol.species]", 0) { ctx, _ -> ctx.thisObject }, null, Attrs.CONFIGURABLE)
        defineOwn("escape", JsBuiltinMethod("escape", 1, JsCallable { _, a -> RegExpOps.escape(ArrayOps.arg(a, 0)) }), Attrs.WRITABLE or Attrs.CONFIGURABLE or Attrs.INTRINSIC)
    }

    override fun isConstructable(): Boolean = true

    override fun call(context: Context, args: Array<Any?>): Any? {
        try {
            val cc = context as? CoreContext
            val isNew = context.callInfo?.constructor == true
            val pattern = ArrayOps.arg(args, 0)
            val flags = ArrayOps.arg(args, 1)
            val patternIsRegExp = JsStringPrototype.isRegExp(pattern, context)
            ArrayOps.ck(cc)
            if (!isNew && patternIsRegExp && flags === JsUndefined) {
                val pc = ArrayOps.getProp(pattern as ObjectLike, "constructor", cc)
                if (pc === this) return pattern
            }
            val p: Any?
            val f: Any?
            if (pattern is JsRegex) {
                p = pattern.originalSource
                f = if (flags === JsUndefined) pattern.originalFlags else flags
            } else if (patternIsRegExp) {
                p = ArrayOps.getProp(pattern as ObjectLike, "source", cc)
                f = if (flags === JsUndefined) ArrayOps.getProp(pattern, "flags", cc) else flags
            } else {
                p = pattern
                f = flags
            }
            return RegExpOps.create(p, f, context)
        } catch (_: Pending) {
            return JsUndefined
        }
    }

    override fun toString(): String = "function RegExp() { [native code] }"
}

/** §22.2.7 abstract operations over regular expression objects. */
internal object RegExpOps {

    fun cc(c: Context): CoreContext? = c as? CoreContext

    fun str(v: Any?, c: Context): String {
        if (v is String) return v
        val s = Terms.toStringCoerce(v, cc(c))
        ArrayOps.ck(cc(c))
        return s
    }

    fun get(o: ObjectLike, key: String, c: Context): Any? = ArrayOps.getProp(o, key, cc(c))

    fun set(o: ObjectLike, key: String, v: Any?, c: Context) = ArrayOps.setProp(o, key, v, cc(c))

    fun setLastIndex(o: ObjectLike, v: Long, c: Context) = set(o, "lastIndex", ArrayOps.num(v), c)

    fun toLength(v: Any?, c: Context): Long = ArrayOps.toLength(v, cc(c))

    /** `RegExp.escape(S)` (ES2025): [text] escaped so that it matches literally when embedded in a pattern. */
    fun escape(text: Any?): String {
        if (text !is String) throw JsErrorException.typeError("RegExp.escape requires a string")
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            var cp = ch.code
            var units = 1
            if (ch.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                cp = 0x10000 + ((ch.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
                units = 2
            }
            if (sb.isEmpty() && cp < 128 && (ch in '0'..'9' || ch in 'a'..'z' || ch in 'A'..'Z')) {
                sb.append(BS).append('x').append(hex(cp, 2))
            } else when {
                cp < 128 && SYNTAX.indexOf(ch) >= 0 -> sb.append(BS).append(ch)
                cp == 9 -> sb.append(BS).append('t')
                cp == 10 -> sb.append(BS).append('n')
                cp == 11 -> sb.append(BS).append('v')
                cp == 12 -> sb.append(BS).append('f')
                cp == 13 -> sb.append(BS).append('r')
                cp < 128 && PUNCTUATORS.indexOf(ch) >= 0 -> sb.append(BS).append('x').append(hex(cp, 2))
                isWhiteSpaceOrLineTerminator(cp) || (units == 1 && (ch.isHighSurrogate() || ch.isLowSurrogate())) -> {
                    if (cp <= 0xFF) sb.append(BS).append('x').append(hex(cp, 2)) else sb.append(BS).append('u').append(hex(ch.code, 4))
                }
                else -> sb.append(text, i, i + units)
            }
            i += units
        }
        return sb.toString()
    }

    private const val BS = '\\'
    private const val SYNTAX = "^$\\.*+?()[]{}|/"
    private const val PUNCTUATORS = ",-=<>#&!%:;@~'`" + '"'

    private fun hex(v: Int, digits: Int): String = v.toString(16).padStart(digits, '0')

    private fun isWhiteSpaceOrLineTerminator(cp: Int): Boolean =
        cp == 0x20 || cp == 0xA0 || cp == 0xFEFF || cp == 0x1680 || cp in 0x2000..0x200A || cp == 0x202F ||
            cp == 0x205F || cp == 0x3000 || cp == 0x2028 || cp == 0x2029

    /** §22.2.3.1 RegExpCreate / RegExpInitialize: `undefined` pattern or flags are empty. */
    fun create(pattern: Any?, flags: Any?, c: Context): JsRegex {
        val p = if (pattern === JsUndefined) "" else str(pattern, c)
        val f = if (flags === JsUndefined) "" else str(flags, c)
        return compile(p, f)
    }

    fun compile(source: String, flags: String): JsRegex {
        try {
            return JsRegex(RegexProgram.compile(source, flags), source, flags)
        } catch (e: RegexSyntaxException) {
            throw JsErrorException.syntaxError(e.message ?: "Invalid regular expression")
        }
    }

    /** A regex literal `/body/flags` (the parser already rejected malformed ones). */
    fun literal(text: String): JsRegex {
        val end = text.lastIndexOf('/')
        return compile(text.substring(1, end), text.substring(end + 1))
    }

    /** §22.2.6.13.1 EscapeRegExpPattern: `/` and line terminators escaped so that `/source/` round-trips. */
    fun escapeSource(src: String): String {
        if (src.isEmpty()) return "(?:)"
        val sb = StringBuilder()
        var inClass = false
        var i = 0
        while (i < src.length) {
            val c = src[i]
            when {
                c == '\\' && i + 1 < src.length -> {
                    val n = src[i + 1]
                    if (n == '\n' || n == '\r' || n == ' ' || n == ' ') sb.append('\\').append(lineTerminatorEscape(n))
                    else sb.append(c).append(n)
                    i++
                }
                c == '\n' || c == '\r' || c == ' ' || c == ' ' -> sb.append('\\').append(lineTerminatorEscape(c))
                c == '[' -> {
                    inClass = true
                    sb.append(c)
                }
                c == ']' -> {
                    inClass = false
                    sb.append(c)
                }
                c == '/' && !inClass -> sb.append("\\/")
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    private fun lineTerminatorEscape(c: Char): String = when (c) {
        '\n' -> "n"
        '\r' -> "r"
        ' ' -> "u2028"
        else -> "u2029"
    }

    /** §22.2.7.1 RegExpExec. */
    fun regExpExec(r: ObjectLike, s: String, c: Context): Any? {
        val exec = get(r, "exec", c)
        if (exec is JsCallable) {
            val res = ArrayOps.call(exec, c, r, s)
            if (res != null && res !is ObjectLike) throw JsErrorException.typeError("object or null expected as result of RegExp exec")
            return res
        }
        if (r !is JsRegex) throw JsErrorException.typeError("RegExp.prototype.exec called on incompatible receiver")
        return builtinExec(r, s, c)
    }

    /** §22.2.7.2 RegExpBuiltinExec. */
    fun builtinExec(r: JsRegex, s: String, c: Context): Any? {
        val lastIndexValue = toLength(get(r, "lastIndex", c), c)
        val flags = r.program.flags
        val usesLastIndex = flags.global || flags.sticky
        val lastIndex = if (usesLastIndex) lastIndexValue else 0L
        if (lastIndex > s.length) {
            if (usesLastIndex) setLastIndex(r, 0, c)
            return null
        }
        val engine = c.engine
        val caps = r.program.match(s, lastIndex.toInt(), flags.sticky) { engine.step() }
        if (caps == null) {
            if (usesLastIndex) setLastIndex(r, 0, c)
            return null
        }
        if (usesLastIndex) setLastIndex(r, caps[1].toLong(), c)
        val list = ArrayList<Any?>(r.program.groupCount + 1)
        for (g in 0..r.program.groupCount) {
            val st = caps[2 * g]
            list.add(if (st < 0) JsUndefined else s.substring(st, caps[2 * g + 1]))
        }
        val a = JsArray(list)
        defineData(a, "index", ArrayOps.num(caps[0].toLong()), c)
        defineData(a, "input", s, c)
        var groups: Any? = JsUndefined
        if (r.program.groupNames.isNotEmpty()) {
            val g = JsObject(null, null)
            for ((name, idx) in r.program.groupNames) g.defineOwn(name, list[idx], Attrs.DEFAULT)
            groups = g
        }
        defineData(a, "groups", groups, c)
        return a
    }

    /** CreateDataProperty: a define, not a Set (inherited setters and `__proto__` are not consulted). */
    private fun defineData(o: ObjectLike, key: String, v: Any?, c: Context) {
        val d = OwnProps.Desc()
        d.hasValue = true
        d.value = v
        d.writable = true
        d.enumerable = true
        d.configurable = true
        OwnProps.define(o, null, key, d, cc(c))
    }

    /** §22.2.7.3 AdvanceStringIndex. */
    fun advance(s: String, index: Long, unicode: Boolean): Long {
        if (!unicode || index + 1 >= s.length) return index + 1
        val i = index.toInt()
        return if (s[i].isHighSurrogate() && s[i + 1].isLowSurrogate()) index + 2 else index + 1
    }

    /** §7.3.22 SpeciesConstructor. */
    fun speciesConstructor(o: ObjectLike, default: JsCallable, c: Context): JsCallable {
        val ctor = get(o, "constructor", c)
        if (ctor === JsUndefined) return default
        if (ctor !is ObjectLike) throw JsErrorException.typeError("object.constructor is not an object")
        val s = get(ctor, "@@species", c)
        if (s === JsUndefined || s == null) return default
        if (s is JsCallable && s.isConstructable()) return s
        throw JsErrorException.typeError("object.constructor[Symbol.species] is not a constructor")
    }
}
