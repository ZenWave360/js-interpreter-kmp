// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * `Date.prototype` (§21.4.4): getters / setters (local and UTC), string conversions, `toJSON`,
 * `@@toPrimitive` (string-keyed stand-in) and Annex B `getYear` / `setYear` / `toGMTString`.
 * Spec order for setters: `thisTimeValue` first, then ToNumber of each argument (user code may run and
 * mutate the Date), then, if the time value read first was `NaN`, the result is `NaN` and the Date is untouched.
 *
 * `toLocale*String` are locale independent (en-US shape in the local zone, arguments ignored): the engine
 * carries no locale data (D38).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsDatePrototype.java.
 * QUIRK Q527 (fixed): upstream setters / getters read the fields through `java.time` in the JVM zone and returned
 * `Long`; `getTimezoneOffset` and LocalTime truncated the zone offset to whole minutes, `toGMTString` was a
 * distinct function from `toUTCString`, `toLocale*String` followed the JVM locale (`FormatStyle`), `@@toPrimitive`
 * was an unattributed method; here every method follows the spec algorithms over the engine's zone (J.015).
 */
internal object JsDatePrototype : Prototype(JsObjectPrototype) {

    init {
        install("getTime", 0, JsCallable { c, _ -> Terms.narrow(thisTime(c)) })
        install("valueOf", 0, JsCallable { c, _ -> Terms.narrow(thisTime(c)) })
        install("toString", 0, JsCallable { c, _ -> JsDateFormat.toDisplayString(thisTime(c)) })
        install("toDateString", 0, JsCallable { c, _ -> text(c, JsDateFormat::toDateString) })
        install("toTimeString", 0, JsCallable { c, _ -> text(c, JsDateFormat::toTimeString) })
        install("toUTCString", 0, JsCallable { c, _ -> text(c, JsDateFormat::toUtcString) })
        installAlias("toGMTString", "toUTCString")
        install("toLocaleString", 0, JsCallable { c, _ -> text(c, JsDateFormat::toLocaleString) })
        install("toLocaleDateString", 0, JsCallable { c, _ -> text(c, JsDateFormat::toLocaleDateString) })
        install("toLocaleTimeString", 0, JsCallable { c, _ -> text(c, JsDateFormat::toLocaleTimeString) })
        install("toISOString", 0, JsCallable { c, _ ->
            val t = thisTime(c)
            if (t.isNaN()) throw JsErrorException.rangeError("Invalid time value")
            JsDateFormat.toIsoString(t)
        })
        install("toJSON", 1, JsCallable { c, _ -> guard { toJson(c) } })
        install("@@toPrimitive", "[Symbol.toPrimitive]", 1, JsCallable { c, a -> guard { toPrimitive(c, a) } })
        install("getTimezoneOffset", 0, JsCallable { c, _ ->
            val t = thisTime(c)
            if (t.isNaN()) Double.NaN else Terms.narrow((t - DateZone.localTime(t)) / JsDateMath.MS_PER_MINUTE)
        })
        getter("getFullYear", true, JsDateMath.YEAR)
        getter("getMonth", true, JsDateMath.MONTH)
        getter("getDate", true, JsDateMath.DATE)
        getter("getDay", true, JsDateMath.WEEKDAY)
        getter("getHours", true, JsDateMath.HOURS)
        getter("getMinutes", true, JsDateMath.MINUTES)
        getter("getSeconds", true, JsDateMath.SECONDS)
        getter("getMilliseconds", true, JsDateMath.MS)
        getter("getUTCFullYear", false, JsDateMath.YEAR)
        getter("getUTCMonth", false, JsDateMath.MONTH)
        getter("getUTCDate", false, JsDateMath.DATE)
        getter("getUTCDay", false, JsDateMath.WEEKDAY)
        getter("getUTCHours", false, JsDateMath.HOURS)
        getter("getUTCMinutes", false, JsDateMath.MINUTES)
        getter("getUTCSeconds", false, JsDateMath.SECONDS)
        getter("getUTCMilliseconds", false, JsDateMath.MS)
        install("getYear", 0, JsCallable { c, _ ->
            val t = thisTime(c)
            if (t.isNaN()) Double.NaN else JsDateMath.fields(DateZone.localTime(t))[JsDateMath.YEAR] - 1900
        })
        install("setTime", 1, JsCallable { c, a ->
            guard {
                val d = thisDate(c)
                val v = JsDateConstructor.toNum(ArrayOps.arg(a, 0), c as? CoreContext)
                d.timeValue = JsDateMath.timeClip(v)
                Terms.narrow(d.timeValue)
            }
        })
        timeSetter("setHours", 4, false, 0, 4)
        timeSetter("setMinutes", 3, false, 1, 3)
        timeSetter("setSeconds", 2, false, 2, 2)
        timeSetter("setMilliseconds", 1, false, 3, 1)
        timeSetter("setUTCHours", 4, true, 0, 4)
        timeSetter("setUTCMinutes", 3, true, 1, 3)
        timeSetter("setUTCSeconds", 2, true, 2, 2)
        timeSetter("setUTCMilliseconds", 1, true, 3, 1)
        dateSetter("setFullYear", 3, false, 0, 3)
        dateSetter("setMonth", 2, false, 1, 2)
        dateSetter("setDate", 1, false, 2, 1)
        dateSetter("setUTCFullYear", 3, true, 0, 3)
        dateSetter("setUTCMonth", 2, true, 1, 2)
        dateSetter("setUTCDate", 1, true, 2, 1)
        install("setYear", 1, JsCallable { c, a -> guard { setYear(c, a) } })
        installConstructor("Date")
    }

    override fun toString(): String = "Date.prototype"

    /** `Date.prototype[@@toPrimitive]` is non-writable, configurable (§21.4.4.45). */
    override fun defaultAttrs(name: String): Int =
        if (name == "@@toPrimitive") Attrs.CONFIGURABLE else super.defaultAttrs(name)

    private inline fun guard(body: () -> Any?): Any? = try {
        body()
    } catch (_: Pending) {
        JsUndefined
    }

    private fun thisDate(c: Context): JsDate =
        c.thisObject as? JsDate ?: throw JsErrorException.typeError("this is not a Date object")

    private fun thisTime(c: Context): Double = thisDate(c).timeValue

    private fun text(c: Context, format: (Double) -> String): String {
        val t = thisTime(c)
        return if (t.isNaN()) "Invalid Date" else format(t)
    }

    private fun num(v: Any?, c: Context): Double = JsDateConstructor.toNum(v, c as? CoreContext)

    private fun getter(name: String, local: Boolean, field: Int) {
        install(name, 0, JsCallable { c, _ ->
            val t = thisTime(c)
            if (t.isNaN()) Double.NaN else JsDateMath.fields(if (local) DateZone.localTime(t) else t)[field]
        })
    }

    /**
     * `setHours` / `setMinutes` / `setSeconds` / `setMilliseconds` (+ UTC): the time components `[h, m, s, ms]`
     * from index [first] on take the [maxArgs] arguments (at least one, absent = `undefined` = NaN).
     */
    private fun timeSetter(name: String, length: Int, utc: Boolean, first: Int, maxArgs: Int) {
        install(name, length, JsCallable { c, a ->
            guard {
                val d = thisDate(c)
                val t = d.timeValue
                val n = maxOf(1, minOf(a.size, maxArgs))
                val vals = DoubleArray(n) { num(ArrayOps.arg(a, it), c) }
                if (t.isNaN()) return@guard Double.NaN
                val lt = if (utc) t else DateZone.localTime(t)
                val f = JsDateMath.fields(lt)
                val comps = doubleArrayOf(
                    f[JsDateMath.HOURS].toDouble(), f[JsDateMath.MINUTES].toDouble(),
                    f[JsDateMath.SECONDS].toDouble(), f[JsDateMath.MS].toDouble(),
                )
                for (i in 0 until n) comps[first + i] = vals[i]
                val date = JsDateMath.makeDate(JsDateMath.day(lt), JsDateMath.makeTime(comps[0], comps[1], comps[2], comps[3]))
                store(d, if (utc) date else DateZone.utc(date))
            }
        })
    }

    /** `setFullYear` / `setMonth` / `setDate` (+ UTC): date components `[year, month, date]` from [first] on. */
    private fun dateSetter(name: String, length: Int, utc: Boolean, first: Int, maxArgs: Int) {
        install(name, length, JsCallable { c, a ->
            guard {
                val d = thisDate(c)
                val t = d.timeValue
                val n = maxOf(1, minOf(a.size, maxArgs))
                val vals = DoubleArray(n) { num(ArrayOps.arg(a, it), c) }
                val lt: Double
                if (t.isNaN()) {
                    if (first != 0) return@guard Double.NaN
                    lt = 0.0
                } else {
                    lt = if (utc) t else DateZone.localTime(t)
                }
                val f = JsDateMath.fields(lt)
                val comps = doubleArrayOf(f[JsDateMath.YEAR].toDouble(), f[JsDateMath.MONTH].toDouble(), f[JsDateMath.DATE].toDouble())
                for (i in 0 until n) comps[first + i] = vals[i]
                val date = JsDateMath.makeDate(JsDateMath.makeDay(comps[0], comps[1], comps[2]), JsDateMath.timeWithinDay(lt))
                store(d, if (utc) date else DateZone.utc(date))
            }
        })
    }

    private fun store(d: JsDate, v: Double): Any? {
        d.timeValue = JsDateMath.timeClip(v)
        return Terms.narrow(d.timeValue)
    }

    /** Annex B.2.3.2 `setYear`. */
    private fun setYear(c: Context, a: Array<Any?>): Any? {
        val d = thisDate(c)
        val t = d.timeValue
        val y = num(ArrayOps.arg(a, 0), c)
        if (y.isNaN()) {
            d.timeValue = Double.NaN
            return Double.NaN
        }
        val lt = if (t.isNaN()) 0.0 else DateZone.localTime(t)
        val yi = JsDateMath.trunc(y)
        val yyyy = if (yi in 0.0..99.0) yi + 1900 else y
        val f = JsDateMath.fields(lt)
        val date = JsDateMath.makeDate(
            JsDateMath.makeDay(yyyy, f[JsDateMath.MONTH].toDouble(), f[JsDateMath.DATE].toDouble()),
            JsDateMath.timeWithinDay(lt),
        )
        return store(d, DateZone.utc(date))
    }

    /** §21.4.4.37: generic over any object with a callable `toISOString`. */
    private fun toJson(c: Context): Any? {
        val cc = c as? CoreContext
        val o = c.thisObject
        if (o == null || o === JsUndefined) throw JsErrorException.typeError("Cannot convert null or undefined to object")
        val ol = Terms.toObjectLike(o) ?: throw JsErrorException.typeError("Date.prototype.toJSON called on incompatible receiver")
        val tv = Terms.toPrimitive(ol, "number", cc)
        ArrayOps.ck(cc)
        if (tv is Number && !tv.toDouble().isFinite()) return null
        val iso = ArrayOps.getProp(ol, "toISOString", cc)
        if (iso !is JsCallable) throw JsErrorException.typeError("toISOString is not a function")
        return ArrayOps.call(iso, c, ol)
    }

    /** §21.4.4.45: `"string"` / `"default"` -> OrdinaryToPrimitive(string), `"number"` -> number order, else TypeError. */
    private fun toPrimitive(c: Context, a: Array<Any?>): Any? {
        val ol = c.thisObject as? ObjectLike ?: throw JsErrorException.typeError("Date.prototype[Symbol.toPrimitive] called on non-object")
        val hint = when (ArrayOps.arg(a, 0)) {
            "string", "default" -> "string"
            "number" -> "number"
            else -> throw JsErrorException.typeError("Invalid hint")
        }
        val cc = c as? CoreContext ?: throw JsErrorException.typeError("Date.prototype[Symbol.toPrimitive] needs an execution context")
        val r = Terms.ordinaryToPrimitive(ol, hint, cc)
        ArrayOps.ck(cc)
        return r
    }
}
