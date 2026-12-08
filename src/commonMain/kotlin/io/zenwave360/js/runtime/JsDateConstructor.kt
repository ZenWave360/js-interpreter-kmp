// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * The `Date` constructor (§21.4.2) and statics `now`, `parse`, `UTC`; one instance per engine.
 * Called as a function it returns the current time as a string, arguments ignored.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsDateConstructor.java.
 * QUIRK Q526 (fixed): upstream returned `Long` time values (`Date.now()` / `Date.UTC` / `getTime()`), skipped
 * ToNumber for primitive wrappers, and `Date.parse` stringified with the host `toString`; here spec ToPrimitive /
 * ToNumber / TimeClip / MakeDay run for every argument (J.015).
 */
internal class JsDateConstructor : JsFunction() {

    init {
        name = "Date"
        length = 7
        val methodAttrs = Attrs.WRITABLE or Attrs.CONFIGURABLE or Attrs.INTRINSIC
        defineOwn("now", JsBuiltinMethod("now", 0, JsCallable { _, _ -> Terms.narrow(DateZone.now()) }), methodAttrs)
        defineOwn("parse", JsBuiltinMethod("parse", 1, JsCallable { c, a -> guard { parse(c, a) } }), methodAttrs)
        defineOwn("UTC", JsBuiltinMethod("UTC", 7, JsCallable { c, a -> guard { utc(c, a) } }), methodAttrs)
        defineOwn("prototype", JsDatePrototype, Attrs.INTRINSIC)
    }

    override fun isConstructable(): Boolean = true

    override fun call(context: Context, args: Array<Any?>): Any? {
        if (context.callInfo?.constructor != true) return JsDateFormat.toDisplayString(DateZone.now())
        return guard { construct(context, args) }
    }

    private fun construct(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val tv: Double = when (args.size) {
            0 -> DateZone.now()
            1 -> {
                val v = args[0]
                if (v is JsDate) {
                    v.timeValue
                } else {
                    val prim = Terms.toPrimitive(v, "default", cc)
                    ArrayOps.ck(cc)
                    if (prim is String) JsDateParser.parse(prim) else toNum(prim, cc)
                }
            }
            else -> JsDateMath.timeClip(DateZone.utc(fromParts(args, cc)))
        }
        return JsDate(JsDateMath.timeClip(tv))
    }

    private fun parse(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        val s = Terms.toStringCoerce(ArrayOps.arg(args, 0), cc)
        ArrayOps.ck(cc)
        return Terms.narrow(JsDateParser.parse(s))
    }

    private fun utc(context: Context, args: Array<Any?>): Any? {
        val cc = context as? CoreContext
        return Terms.narrow(JsDateMath.timeClip(fromParts(args, cc)))
    }

    override fun toString(): String = "function Date() { [native code] }"

    companion object {
        private inline fun guard(body: () -> Any?): Any? = try {
            body()
        } catch (_: Pending) {
            JsUndefined
        }

        fun toNum(v: Any?, cc: CoreContext?): Double {
            val n = Terms.toNumberCoerce(v, cc).toDouble()
            ArrayOps.ck(cc)
            return n
        }

        /** Local-time (constructor) or UTC (`Date.UTC`: the caller skips [DateZone.utc]) MakeDate of year, month, ... arguments. */
        private fun fromParts(args: Array<Any?>, cc: CoreContext?): Double {
            val n = minOf(args.size, 7)
            val parts = DoubleArray(7)
            parts[2] = 1.0
            for (i in 0 until n) parts[i] = toNum(args[i], cc)
            if (args.isEmpty()) parts[0] = Double.NaN
            var year = parts[0]
            if (!year.isNaN()) {
                val yi = JsDateMath.trunc(year)
                if (yi in 0.0..99.0) year = 1900 + yi
            }
            val day = JsDateMath.makeDay(year, parts[1], parts[2])
            return JsDateMath.makeDate(day, JsDateMath.makeTime(parts[3], parts[4], parts[5], parts[6]))
        }
    }
}
