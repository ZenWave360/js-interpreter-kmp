// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * Boxed `String` (`new String(s)`, or the temporary wrapper of a primitive property read): an exotic
 * object exposing `length` and the UTF-16 code units as non-writable own index properties (§10.4.3).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsString.java.
 */
internal class JsString(val value: String) : JsObject(null, JsStringPrototype), JsPrimitive {
    override val jsValue: Any? get() = value

    override fun toString(): String = value

    private fun indexOf(name: String): Int {
        val i = parseArrayIndex(name)
        return if (i >= 0 && i < value.length) i.toInt() else -1
    }

    override fun resolveOwnIntrinsic(name: String): Any? {
        if (name == "length") return value.length
        val i = indexOf(name)
        return if (i >= 0) value[i].toString() else null
    }

    override fun ownIntrinsicNames(): Iterable<String> = List(value.length) { it.toString() } + "length"

    /** `length` and indices: non-writable, non-configurable; indices enumerable. */
    override fun getOwnAttrs(name: String): Int = when {
        name == "length" -> 0
        indexOf(name) >= 0 -> Attrs.ENUMERABLE
        else -> super.getOwnAttrs(name)
    }

    /** The characters by index, then the enumerable own properties. */
    override fun jsEntries(ctx: CoreContext?): Iterable<KeyValue> {
        val own = super.jsEntries(ctx)
        return Iterable {
            val chars = value.indices.map { KeyValue(this, it, it.toString(), value[it].toString()) }.iterator()
            val rest = own.iterator()
            var offset = value.length
            object : Iterator<KeyValue> {
                override fun hasNext(): Boolean = chars.hasNext() || rest.hasNext()

                override fun next(): KeyValue {
                    if (chars.hasNext()) return chars.next()
                    val kv = rest.next()
                    return KeyValue(kv.parent, offset++, kv.key, kv.value)
                }
            }
        }
    }
}

/**
 * The `String` constructor (§22.1.1) and statics `fromCharCode` / `fromCodePoint` / `raw`, one instance per
 * engine ([ContextRoot.builtinConstructor]).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsStringConstructor.java (+ `JsString.getObject`).
 * QUIRK Q517 (fixed): `fromCharCode` / `fromCodePoint` skipped non-number arguments and truncated with
 * `intValue()` (no ToNumber coercion, no ToUint16 wrap, fractional / NaN code points accepted); `raw`
 * is now the spec walk over `ToObject(template).raw`.
 */
internal class JsStringConstructor : JsFunction() {

    init {
        name = "String"
        length = 1
        method("fromCharCode", 1, ::fromCharCode)
        method("fromCodePoint", 1, ::fromCodePoint)
        method("raw", 1, ::raw)
        defineOwn("prototype", JsStringPrototype, Attrs.INTRINSIC)
    }

    private fun method(name: String, length: Int, body: (Context, Array<Any?>) -> Any?) {
        val fn = JsBuiltinMethod(name, length, JsCallable { c, a ->
            try {
                body(c, a)
            } catch (_: Pending) {
                JsUndefined
            }
        })
        defineOwn(name, fn, Attrs.WRITABLE or Attrs.CONFIGURABLE or Attrs.INTRINSIC)
    }

    override fun isConstructable(): Boolean = true

    /** §22.1.1.1: `String()` is `""`, `String(sym)` the descriptive string, else ToString; boxed under `new`. */
    override fun call(context: Context, args: Array<Any?>): Any? {
        val text = if (args.isEmpty()) {
            ""
        } else {
            val v = args[0]
            if (v is JsSymbol && context.callInfo?.constructor != true) {
                descriptive(v)
            } else {
                val cc = context as? CoreContext
                val s = Terms.toStringCoerce(v, cc)
                if (cc != null && cc.isError()) return JsUndefined
                s
            }
        }
        return if (context.callInfo?.constructor == true) JsString(text) else text
    }

    override fun toString(): String = "function String() { [native code] }"

    private fun descriptive(sym: JsSymbol): String =
        if (sym.wellKnownKey != null) "Symbol(Symbol.${sym.wellKnownKey.removePrefix("@@")})" else sym.toString()

    private fun fromCharCode(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val sb = StringBuilder(args.size)
        for (a in args) {
            val n = Terms.toNumberCoerce(a, cc)
            ArrayOps.ck(cc)
            sb.append((Terms.toInt32(n) and 0xFFFF).toChar())
        }
        return sb.toString()
    }

    private fun fromCodePoint(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val sb = StringBuilder(args.size)
        for (a in args) {
            val n = Terms.toNumberCoerce(a, cc).toDouble()
            ArrayOps.ck(cc)
            if (n.isNaN() || n < 0 || n > 0x10FFFF || n != kotlin.math.floor(n)) {
                throw JsErrorException.rangeError("Invalid code point ${Terms.numberToString(n)}")
            }
            appendCodePoint(sb, n.toInt())
        }
        return sb.toString()
    }

    /** §22.1.2.4: `String.raw(template, ...substitutions)`. */
    private fun raw(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val cooked = ArrayOps.toObj(ArrayOps.arg(args, 0))
        val rawValue = ArrayOps.getProp(cooked, "raw", cc)
        val raw = ArrayOps.toObj(rawValue)
        val literalCount = ArrayOps.lengthOf(raw, cc)
        val sb = StringBuilder()
        var i = 0L
        while (i < literalCount) {
            sb.append(toStr(ArrayOps.getIdx(raw, i, cc), cc))
            if (i + 1 == literalCount) break
            if (i + 1 < args.size) sb.append(toStr(args[(i + 1).toInt()], cc))
            i++
        }
        return sb.toString()
    }

    private fun toStr(v: Any?, cc: CoreContext?): String {
        val s = Terms.toStringCoerce(v, cc)
        ArrayOps.ck(cc)
        return s
    }

    companion object {
        /** Appends the UTF-16 encoding of [cp] (0..0x10FFFF). */
        fun appendCodePoint(sb: StringBuilder, cp: Int) {
            if (cp < 0x10000) {
                sb.append(cp.toChar())
            } else {
                val v = cp - 0x10000
                sb.append((0xD800 + (v shr 10)).toChar())
                sb.append((0xDC00 + (v and 0x3FF)).toChar())
            }
        }
    }
}
