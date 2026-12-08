// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.regex.RegexFlags
import kotlin.math.max
import kotlin.math.min

/**
 * `RegExp.prototype` (§22.2.6): `exec`, `test`, `toString`, the flag accessors, and the well-known
 * symbol methods (`@@match`, `@@matchAll`, `@@replace`, `@@search`, `@@split`; string-keyed stand-ins)
 * that `String.prototype` delegates to. Spec algorithms over a generic receiver (observable `exec`,
 * `flags`, `lastIndex`, species).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsRegexPrototype.java.
 * QUIRK Q523 (fixed): upstream `replace` / `split` / `match` were host-regex loops (no `lastIndex`
 * protocol, no `exec` override, no species, no empty-match advance by code point), `$<name>` /
 * `$n` handled ad hoc; here the spec algorithms run (RegExpExec, AdvanceStringIndex, GetSubstitution).
 * Not supported: `compile` (Annex B), legacy static properties (`RegExp.$1`), flags `d` and `v`.
 */
internal object JsRegexPrototype : Prototype(JsObjectPrototype) {

    init {
        def("exec", 1) { c, a ->
            val r = c.thisObject as? JsRegex ?: throw JsErrorException.typeError("RegExp.prototype.exec requires that 'this' be a RegExp object")
            RegExpOps.builtinExec(r, RegExpOps.str(ArrayOps.arg(a, 0), c), c)
        }
        def("test", 1) { c, a ->
            val r = thisObj(c, "test")
            RegExpOps.regExpExec(r, RegExpOps.str(ArrayOps.arg(a, 0), c), c) != null
        }
        def("toString", 0) { c, _ ->
            val r = thisObj(c, "toString")
            "/" + RegExpOps.str(RegExpOps.get(r, "source", c), c) + "/" + RegExpOps.str(RegExpOps.get(r, "flags", c), c)
        }
        flag("hasIndices") { false }
        flag("global") { it.global }
        flag("ignoreCase") { it.ignoreCase }
        flag("multiline") { it.multiline }
        flag("dotAll") { it.dotAll }
        flag("unicode") { it.unicode }
        flag("unicodeSets") { false }
        flag("sticky") { it.sticky }
        installAccessor("flags", getter("flags") { c, _ -> guard { flagsOf(thisObj(c, "flags"), c) } }, null, Attrs.CONFIGURABLE)
        installAccessor("source", getter("source") { c, _ ->
            when (val t = c.thisObject) {
                is JsRegex -> RegExpOps.escapeSource(t.originalSource)
                JsRegexPrototype -> "(?:)"
                else -> throw JsErrorException.typeError("RegExp.prototype.source getter called on non-RegExp object")
            }
        }, null, Attrs.CONFIGURABLE)
        defSymbol("@@match", "[Symbol.match]", 1, ::symbolMatch)
        defSymbol("@@matchAll", "[Symbol.matchAll]", 1, ::symbolMatchAll)
        defSymbol("@@replace", "[Symbol.replace]", 2, ::symbolReplace)
        defSymbol("@@search", "[Symbol.search]", 1, ::symbolSearch)
        defSymbol("@@split", "[Symbol.split]", 2, ::symbolSplit)
        installConstructor("RegExp")
    }

    override fun toString(): String = "RegExp.prototype"

    private fun def(name: String, length: Int, body: (Context, Array<Any?>) -> Any?) =
        install(name, length, JsCallable { c, a -> guard { body(c, a) } })

    private fun defSymbol(key: String, name: String, length: Int, body: (Context, Array<Any?>) -> Any?) =
        install(key, name, length, JsCallable { c, a -> guard { body(c, a) } })

    private inline fun guard(body: () -> Any?): Any? = try {
        body()
    } catch (_: Pending) {
        JsUndefined
    }

    private fun getter(name: String, body: JsCallable): JsBuiltinMethod = JsBuiltinMethod("get $name", 0, body)

    private fun flag(name: String, pick: (RegexFlags) -> Boolean) {
        installAccessor(name, getter(name) { c, _ ->
            when (val t = c.thisObject) {
                is JsRegex -> pick(t.program.flags)
                JsRegexPrototype -> JsUndefined
                else -> throw JsErrorException.typeError("RegExp.prototype.$name getter called on non-RegExp object")
            }
        }, null, Attrs.CONFIGURABLE)
    }

    private fun thisObj(c: Context, method: String): ObjectLike =
        c.thisObject as? ObjectLike ?: throw JsErrorException.typeError("RegExp.prototype.$method called on incompatible receiver")

    /** §22.2.6.4 `flags`: the single letters of the observable flag properties, in `dgimsuvy` order. */
    private fun flagsOf(r: ObjectLike, c: Context): String {
        val sb = StringBuilder()
        for ((prop, ch) in FLAG_PROPS) if (Terms.isTruthy(RegExpOps.get(r, prop, c))) sb.append(ch)
        return sb.toString()
    }

    private val FLAG_PROPS = listOf(
        "hasIndices" to 'd', "global" to 'g', "ignoreCase" to 'i', "multiline" to 'm',
        "dotAll" to 's', "unicode" to 'u', "unicodeSets" to 'v', "sticky" to 'y',
    )

    private fun isUnicode(flags: String): Boolean = flags.contains('u') || flags.contains('v')

    // ---- @@match

    private fun symbolMatch(c: Context, args: Array<Any?>): Any? {
        val rx = thisObj(c, "[Symbol.match]")
        val s = RegExpOps.str(ArrayOps.arg(args, 0), c)
        val flags = RegExpOps.str(RegExpOps.get(rx, "flags", c), c)
        if (!flags.contains('g')) return RegExpOps.regExpExec(rx, s, c)
        val fullUnicode = isUnicode(flags)
        RegExpOps.set(rx, "lastIndex", 0, c)
        val out = ArrayList<Any?>()
        while (true) {
            val result = RegExpOps.regExpExec(rx, s, c) as ObjectLike? ?: return if (out.isEmpty()) null else JsArray(out)
            val matchStr = RegExpOps.str(RegExpOps.get(result, "0", c), c)
            out.add(matchStr)
            if (matchStr.isEmpty()) bump(rx, s, fullUnicode, c)
        }
    }

    private fun bump(rx: ObjectLike, s: String, fullUnicode: Boolean, c: Context) {
        val thisIndex = RegExpOps.toLength(RegExpOps.get(rx, "lastIndex", c), c)
        RegExpOps.setLastIndex(rx, RegExpOps.advance(s, thisIndex, fullUnicode), c)
    }

    // ---- @@matchAll

    private fun symbolMatchAll(c: Context, args: Array<Any?>): Any? {
        val r = thisObj(c, "[Symbol.matchAll]")
        val s = RegExpOps.str(ArrayOps.arg(args, 0), c)
        val default = c.engine.builtinConstructor("RegExp")!!
        val ctor = RegExpOps.speciesConstructor(r, default, c)
        val flags = RegExpOps.str(RegExpOps.get(r, "flags", c), c)
        val matcher = ArrayOps.construct(ctor, arrayOf(r, flags), c) as? ObjectLike
            ?: throw JsErrorException.typeError("RegExp species constructor did not return an object")
        val lastIndex = RegExpOps.toLength(RegExpOps.get(r, "lastIndex", c), c)
        RegExpOps.setLastIndex(matcher, lastIndex, c)
        return JsRegexStringIterator(matcher, s, flags.contains('g'), isUnicode(flags))
    }

    // ---- @@replace

    private fun symbolReplace(c: Context, args: Array<Any?>): Any? {
        val rx = thisObj(c, "[Symbol.replace]")
        val s = RegExpOps.str(ArrayOps.arg(args, 0), c)
        var replaceValue = ArrayOps.arg(args, 1)
        val functional = replaceValue is JsCallable
        if (!functional) replaceValue = RegExpOps.str(replaceValue, c)
        val flags = RegExpOps.str(RegExpOps.get(rx, "flags", c), c)
        val global = flags.contains('g')
        var fullUnicode = false
        if (global) {
            fullUnicode = isUnicode(flags)
            RegExpOps.set(rx, "lastIndex", 0, c)
        }
        val results = ArrayList<ObjectLike>()
        while (true) {
            val result = RegExpOps.regExpExec(rx, s, c) as ObjectLike? ?: break
            results.add(result)
            if (!global) break
            val matchStr = RegExpOps.str(RegExpOps.get(result, "0", c), c)
            if (matchStr.isEmpty()) bump(rx, s, fullUnicode, c)
        }
        val sb = StringBuilder()
        var nextSource = 0
        for (result in results) {
            val resultLength = RegExpOps.toLength(RegExpOps.get(result, "length", c), c)
            val nCaptures = max(resultLength - 1, 0)
            val matched = RegExpOps.str(RegExpOps.get(result, "0", c), c)
            val position = max(min(ArrayOps.toInteger(RegExpOps.get(result, "index", c), RegExpOps.cc(c)), s.length.toDouble()), 0.0).toInt()
            val captures = ArrayList<Any?>()
            var n = 1L
            while (n <= nCaptures) {
                var cap = RegExpOps.get(result, n.toString(), c)
                if (cap !== JsUndefined) cap = RegExpOps.str(cap, c)
                captures.add(cap)
                n++
            }
            var namedCaptures = RegExpOps.get(result, "groups", c)
            val replacement: String
            if (functional) {
                val callArgs = ArrayList<Any?>()
                callArgs.add(matched)
                callArgs.addAll(captures)
                callArgs.add(position)
                callArgs.add(s)
                if (namedCaptures !== JsUndefined) callArgs.add(namedCaptures)
                replacement = RegExpOps.str(ArrayOps.call(replaceValue as JsCallable, c, JsUndefined, *callArgs.toTypedArray()), c)
            } else {
                if (namedCaptures !== JsUndefined) namedCaptures = ArrayOps.toObj(namedCaptures)
                replacement = JsStringPrototype.getSubstitution(matched, s, position, captures, namedCaptures, replaceValue as String, c)
            }
            if (position >= nextSource) {
                sb.append(s, nextSource, position).append(replacement)
                nextSource = position + matched.length
            }
        }
        if (nextSource < s.length) sb.append(s, nextSource, s.length)
        return sb.toString()
    }

    // ---- @@search

    private fun symbolSearch(c: Context, args: Array<Any?>): Any? {
        val rx = thisObj(c, "[Symbol.search]")
        val s = RegExpOps.str(ArrayOps.arg(args, 0), c)
        val previous = RegExpOps.get(rx, "lastIndex", c)
        if (!Terms.sameValue(previous, 0)) RegExpOps.set(rx, "lastIndex", 0, c)
        val result = RegExpOps.regExpExec(rx, s, c)
        val current = RegExpOps.get(rx, "lastIndex", c)
        if (!Terms.sameValue(current, previous)) RegExpOps.set(rx, "lastIndex", previous, c)
        return if (result == null) -1 else RegExpOps.get(result as ObjectLike, "index", c)
    }

    // ---- @@split

    private fun symbolSplit(c: Context, args: Array<Any?>): Any? {
        val rx = thisObj(c, "[Symbol.split]")
        val s = RegExpOps.str(ArrayOps.arg(args, 0), c)
        val limit = ArrayOps.arg(args, 1)
        val default = c.engine.builtinConstructor("RegExp")!!
        val ctor = RegExpOps.speciesConstructor(rx, default, c)
        val flags = RegExpOps.str(RegExpOps.get(rx, "flags", c), c)
        val unicodeMatching = isUnicode(flags)
        val newFlags = if (flags.contains('y')) flags else flags + "y"
        val splitter = ArrayOps.construct(ctor, arrayOf(rx, newFlags), c) as? ObjectLike
            ?: throw JsErrorException.typeError("RegExp species constructor did not return an object")
        val out = ArrayList<Any?>()
        val lim = if (limit === JsUndefined) 4294967295L else {
            val n = Terms.toNumberCoerce(limit, RegExpOps.cc(c))
            ArrayOps.ck(RegExpOps.cc(c))
            Terms.toUint32(n)
        }
        if (lim == 0L) return JsArray(out)
        if (s.isEmpty()) {
            if (RegExpOps.regExpExec(splitter, s, c) != null) return JsArray(out)
            out.add(s)
            return JsArray(out)
        }
        val size = s.length.toLong()
        var p = 0L
        var q = p
        while (q < size) {
            RegExpOps.setLastIndex(splitter, q, c)
            val z = RegExpOps.regExpExec(splitter, s, c) as ObjectLike?
            if (z == null) {
                q = RegExpOps.advance(s, q, unicodeMatching)
                continue
            }
            val e = min(RegExpOps.toLength(RegExpOps.get(splitter, "lastIndex", c), c), size)
            if (e == p) {
                q = RegExpOps.advance(s, q, unicodeMatching)
                continue
            }
            out.add(s.substring(p.toInt(), q.toInt()))
            if (out.size.toLong() == lim) return JsArray(out)
            p = e
            val captures = max(RegExpOps.toLength(RegExpOps.get(z, "length", c), c) - 1, 0)
            var i = 1L
            while (i <= captures) {
                out.add(RegExpOps.get(z, i.toString(), c))
                if (out.size.toLong() == lim) return JsArray(out)
                i++
            }
            q = p
        }
        out.add(s.substring(p.toInt()))
        return JsArray(out)
    }
}

/** §22.2.9 `%RegExpStringIterator%`: the iterator `String.prototype.matchAll` / `@@matchAll` returns. */
internal class JsRegexStringIterator(
    val matcher: ObjectLike,
    val input: String,
    val global: Boolean,
    val unicode: Boolean,
) : JsObject(null, JsRegexStringIteratorPrototype) {
    var done = false
}

internal object JsRegexStringIteratorPrototype : Prototype(JsObjectPrototype) {

    init {
        install("next", 0, JsCallable { c, _ ->
            try {
                next(c)
            } catch (_: Pending) {
                JsUndefined
            }
        })
        install("@@iterator", "[Symbol.iterator]", 0, JsCallable { c, _ -> c.thisObject })
        install("@@toStringTag", "RegExp String Iterator")
    }

    override fun toString(): String = "RegExp String Iterator.prototype"

    override fun defaultAttrs(name: String): Int =
        if (name == "@@toStringTag") Attrs.CONFIGURABLE else super.defaultAttrs(name)

    private fun result(value: Any?, done: Boolean): JsObject {
        val o = JsObject()
        o.putMember("value", value)
        o.putMember("done", done)
        return o
    }

    private fun next(c: Context): Any? {
        val it = c.thisObject as? JsRegexStringIterator
            ?: throw JsErrorException.typeError("%RegExpStringIterator%.next called on incompatible receiver")
        if (it.done) return result(JsUndefined, true)
        val match = RegExpOps.regExpExec(it.matcher, it.input, c) as ObjectLike?
        if (match == null) {
            it.done = true
            return result(JsUndefined, true)
        }
        if (!it.global) {
            it.done = true
            return result(match, false)
        }
        val matchStr = RegExpOps.str(RegExpOps.get(match, "0", c), c)
        if (matchStr.isEmpty()) {
            val thisIndex = RegExpOps.toLength(RegExpOps.get(it.matcher, "lastIndex", c), c)
            RegExpOps.setLastIndex(it.matcher, RegExpOps.advance(it.input, thisIndex, it.unicode), c)
        }
        return result(match, false)
    }
}
