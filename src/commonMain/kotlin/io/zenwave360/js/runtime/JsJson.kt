// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.math.min
import kotlin.math.truncate

/**
 * The `JSON` global (ES 25.5), one instance per engine ([ContextRoot]): `parse` (own [JsonParser],
 * reviver per 25.5.1.1) and `stringify` ([JsonStringifier], 25.5.2). Methods are writable +
 * configurable, non-enumerable.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsJson.java.
 * QUIRK Q521 (fixed): upstream rendered through a generic host formatter (wrapper `space` ignored,
 * wrappers read as host values, lone surrogates not escaped), `JSON.parse(undefined)` was a
 * `ClassCastException`, `JSON.stringify()` threw a host exception, and the reviver walked a host copy.
 * Now the spec algorithms over engine objects (the reviver sees its own earlier edits).
 */
internal class JsJson : JsObject() {

    init {
        val attrs = Attrs.WRITABLE or Attrs.CONFIGURABLE or Attrs.INTRINSIC
        defineOwn("stringify", JsBuiltinMethod("stringify", 3, guarded(::stringify)), attrs)
        defineOwn("parse", JsBuiltinMethod("parse", 2, guarded(::parse)), attrs)
        defineOwn("@@toStringTag", "JSON", Attrs.CONFIGURABLE or Attrs.INTRINSIC)
    }

    override fun toString(): String = "[object JSON]"

    private fun guarded(body: (Context, Array<Any?>) -> Any?) = JsCallable { c, a ->
        try {
            body(c, a)
        } catch (_: Pending) {
            JsUndefined
        }
    }

    private fun stringify(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val value = ArrayOps.arg(args, 0)
        val replacer = ArrayOps.arg(args, 1)
        var space = ArrayOps.arg(args, 2)

        var replacerFn: JsCallable? = null
        var propertyList: List<String>? = null
        if (replacer is JsCallable) {
            replacerFn = replacer
        } else if (ArrayOps.isArray(replacer)) {
            propertyList = propertyList(Terms.toObjectLike(replacer)!!, cc)
        }
        // 25.5.2 steps 5-6: wrappers are unwrapped before the type test
        if (space is JsNumber) space = Terms.toNumberCoerce(space, cc).also { ArrayOps.ck(cc) }
        else if (space is JsString) space = Terms.toStringCoerce(space, cc).also { ArrayOps.ck(cc) }
        val gap = when (space) {
            is Number -> {
                val d = space.toDouble()
                val n = if (d.isNaN()) 0 else min(10.0, truncate(d)).toInt()
                if (n >= 1) " ".repeat(n) else ""
            }
            is String -> space.take(10)
            else -> ""
        }
        val s = JsonStringifier(context, replacerFn, propertyList, gap, null)
        // 25.5.2 step 12: the root is the "" property of a synthetic wrapper (the replacer's `this`)
        val holder = JsObject(mapOf("" to value))
        return s.serialize(holder, "", value) ?: JsUndefined
    }

    /** PropertyList (25.5.2 step 4): String / Number entries (and their wrappers) name a key; duplicates collapse. */
    private fun propertyList(replacer: ObjectLike, cc: CoreContext?): List<String> {
        val keys = ArrayList<String>()
        val len = ArrayOps.lengthOf(replacer, cc)
        var k = 0L
        while (k < len) {
            val v = ArrayOps.getIdx(replacer, k, cc)
            val item = when (v) {
                is String -> v
                is Number -> Terms.numberToString(v)
                is JsString, is JsNumber -> Terms.toStringCoerce(v, cc).also { ArrayOps.ck(cc) }
                else -> null
            }
            if (item != null && item !in keys) keys.add(item)
            k++
        }
        return keys
    }

    private fun parse(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val text = Terms.toStringCoerce(ArrayOps.arg(args, 0), cc)
        ArrayOps.ck(cc)
        val result = toJs(JsonParser.parse(text))
        val reviver = ArrayOps.arg(args, 1)
        if (reviver !is JsCallable) return result
        // 25.5.1 step 7: the parsed root is revived as the "" property of a synthetic holder
        val root = JsObject(mapOf("" to result))
        return internalize(context, root, "", reviver)
    }

    /** The parsed host tree as engine objects: plain objects / arrays, numbers narrowed (`Int` or `Double`). */
    private fun toJs(v: Any?): Any? = when (v) {
        is Map<*, *> -> JsObject().also { o -> for ((k, e) in v) o.defineOwn(k as String, toJs(e), Attrs.DEFAULT) }
        is List<*> -> JsArray(v.mapTo(ArrayList(v.size)) { toJs(it) })
        is Long -> Terms.narrow(v.toDouble())
        is Double -> Terms.narrow(v)
        else -> v
    }

    /** 25.5.1.1 InternalizeJSONProperty: bottom-up; an `undefined` result deletes the property. */
    private fun internalize(context: Context, holder: ObjectLike, name: String, reviver: JsCallable): Any? {
        val cc = context as? CoreContext
        val value = ArrayOps.getProp(holder, name, cc)
        val ol = if (value is ObjectLike || value is Map<*, *> || value is List<*>) Terms.toObjectLike(value) else null
        if (ol != null) {
            val keys = if (ArrayOps.isArray(value)) {
                (0 until ArrayOps.lengthOf(ol, cc)).map { it.toString() }
            } else {
                JsonStringifier.enumerableKeys(ol)
            }
            for (key in keys) {
                val revived = internalize(context, ol, key, reviver)
                if (revived === JsUndefined) {
                    ol.removeMember(key)
                } else {
                    val d = OwnProps.Desc()
                    d.hasValue = true
                    d.value = revived
                    d.writable = true
                    d.enumerable = true
                    d.configurable = true
                    // CreateDataProperty (not ...OrThrow): a non-configurable property refuses silently
                    try {
                        OwnProps.define(ol, null, key, d, cc)
                    } catch (e: JsErrorException) {
                        if (e.errorName != "TypeError") throw e
                    }
                }
            }
        }
        return ArrayOps.call(reviver, context, holder, name, value)
    }
}

/**
 * SerializeJSONProperty and friends (25.5.2.2-25.5.2.5) over engine values and host `Map` / `List` views.
 * Cycles are tracked on an identity stack (never hash-based). With a null [context] (host formatting,
 * [StringUtils.formatJson]) `toJSON` and the replacer do not run and a cycle renders as the
 * [circularMarker] string instead of a `TypeError`.
 */
internal class JsonStringifier(
    private val context: Context?,
    private val replacerFn: JsCallable?,
    private val propertyList: List<String>?,
    private val gap: String,
    private val circularMarker: String?,
) {
    private val cc = context as? CoreContext
    private val stack = ArrayList<Any>()
    private var indent = ""

    /** The JSON text of [value] under [holder]`[key]`, or `null` for `undefined` (unrepresentable). */
    fun serialize(holder: Any?, key: String, value0: Any?): String? {
        var value = value0
        if (context != null) {
            if (isObject(value)) {
                val toJson = ArrayOps.getProp(Terms.toObjectLike(value)!!, "toJSON", cc)
                if (toJson is JsCallable) value = ArrayOps.call(toJson, context, value, key)
            }
            if (replacerFn != null) value = ArrayOps.call(replacerFn, context, holder, key, value)
        }
        when (value) {
            is JsNumber -> value = if (cc != null) Terms.toNumberCoerce(value, cc).also { ArrayOps.ck(cc) } else value.value
            is JsString -> value = if (cc != null) Terms.toStringCoerce(value, cc).also { ArrayOps.ck(cc) } else value.jsValue
            is JsBoolean -> value = value.value
            else -> {}
        }
        return when {
            value == null -> "null"
            value == true -> "true"
            value == false -> "false"
            value is String -> quote(value)
            value is Number -> {
                val d = value.toDouble()
                if (d.isNaN() || d.isInfinite()) "null" else Terms.numberToString(value)
            }
            value === JsUndefined || value is JsSymbol || value is JsCallable -> null
            isObject(value) -> serializeContainer(value!!)
            else -> null
        }
    }

    private fun isObject(v: Any?): Boolean = v is ObjectLike || v is Map<*, *> || v is List<*>

    private fun serializeContainer(value: Any): String {
        if (stack.any { it === value }) {
            if (circularMarker != null) return quote(circularMarker)
            throw JsErrorException.typeError("Converting circular structure to JSON")
        }
        stack.add(value)
        val stepback = indent
        indent += gap
        try {
            val ol = Terms.toObjectLike(value)!!
            val parts = ArrayList<String>()
            if (ArrayOps.isArray(value)) {
                val len = ArrayOps.lengthOf(ol, cc)
                var i = 0L
                while (i < len) {
                    val key = i.toString()
                    parts.add(serialize(value, key, ArrayOps.getIdx(ol, i, cc)) ?: "null")
                    i++
                }
                return wrap('[', ']', parts, stepback)
            }
            val sep = if (gap.isEmpty()) ":" else ": "
            for (key in propertyList ?: enumerableKeys(ol)) {
                val v = if (cc == null) ol.getMember(key) else ArrayOps.getProp(ol, key, cc)
                val s = serialize(value, key, v) ?: continue
                parts.add(quote(key) + sep + s)
            }
            return wrap('{', '}', parts, stepback)
        } finally {
            indent = stepback
            stack.removeAt(stack.size - 1)
        }
    }

    private fun wrap(open: Char, close: Char, parts: List<String>, stepback: String): String = when {
        parts.isEmpty() -> "$open$close"
        gap.isEmpty() -> parts.joinToString(",", open.toString(), close.toString())
        else -> parts.joinToString(",\n$indent", "$open\n$indent", "\n$stepback$close")
    }

    companion object {
        /** Own enumerable string keys in spec order (symbols are never keys here). */
        fun enumerableKeys(ol: ObjectLike): List<String> = when (ol) {
            is JsObject -> ol.jsEntries(null).map { it.key }.toList()
            else -> ol.toMap().keys.toList()
        }

        /** 25.5.2.3 QuoteJSONString: well-formed (lone surrogates are `\\udxxx` escapes). */
        fun quote(s: String): String {
            val sb = StringBuilder(s.length + 2)
            sb.append('"')
            var i = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '"' -> sb.append("\\\"")
                    c == '\\' -> sb.append("\\\\")
                    c == '\b' -> sb.append("\\b")
                    c == '\u000C' -> sb.append("\\f")
                    c == '\n' -> sb.append("\\n")
                    c == '\r' -> sb.append("\\r")
                    c == '\t' -> sb.append("\\t")
                    c < ' ' -> appendEscape(sb, c)
                    c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> {
                        sb.append(c).append(s[i + 1])
                        i++
                    }
                    c.isSurrogate() -> appendEscape(sb, c)
                    else -> sb.append(c)
                }
                i++
            }
            return sb.append('"').toString()
        }

        private fun appendEscape(sb: StringBuilder, c: Char) {
            sb.append("\\u")
            val hex = c.code.toString(16)
            repeat(4 - hex.length) { sb.append('0') }
            sb.append(hex)
        }
    }
}
