// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt

/**
 * A `Date` instance: [timeValue] is the spec `[[DateValue]]` (ms since the epoch as a `Double`,
 * integral, or `NaN` for "Invalid Date"). [jsValue] is the time value, so numeric coercion without
 * a context reads it.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsDate.java (+ `JsDateValue`, folded in:
 * [JsValue] is sealed here). Dropped: `javaSource` round trip and the `java.util.Date` / `java.time`
 * constructors (D38: no host date types; hosts see epoch milliseconds, see `HostBridge.toHost`).
 */
internal class JsDate(timeValue: Double) : JsObject(null, JsDatePrototype), JsValue {

    var timeValue: Double = timeValue

    override val jsValue: Any? get() = timeValue

    /** Host view: epoch milliseconds as `Long`, `null` for an Invalid Date. */
    fun toHostValue(): Any? = if (timeValue.isNaN()) null else timeValue.toLong()

    override fun toString(): String = JsDateFormat.toDisplayString(timeValue)
}

/** Spec date arithmetic (§21.4.1); pure functions over time values and the proleptic Gregorian calendar. */
internal object JsDateMath {
    const val MS_PER_DAY = 86_400_000.0
    const val MS_PER_HOUR = 3_600_000.0
    const val MS_PER_MINUTE = 60_000.0
    const val MS_PER_SECOND = 1000.0
    const val MAX_TIME = 8.64e15

    /** Years beyond this can never yield a valid time value (MakeDay is NaN, avoiding overflow). */
    private const val MAX_YEAR = 1_000_000.0

    const val YEAR = 0
    const val MONTH = 1
    const val DATE = 2
    const val WEEKDAY = 3
    const val HOURS = 4
    const val MINUTES = 5
    const val SECONDS = 6
    const val MS = 7

    fun trunc(v: Double): Double = if (v < 0) ceil(v) else floor(v)

    fun day(t: Double): Double = floor(t / MS_PER_DAY)

    fun timeWithinDay(t: Double): Double {
        val r = t % MS_PER_DAY
        return if (r < 0) r + MS_PER_DAY else r
    }

    /** §21.4.1.31 TimeClip. */
    fun timeClip(v: Double): Double {
        if (!v.isFinite() || abs(v) > MAX_TIME) return Double.NaN
        return trunc(v) + 0.0 // +0.0 turns -0 into +0
    }

    /** §21.4.1.27 MakeTime. */
    fun makeTime(h: Double, m: Double, s: Double, ms: Double): Double {
        if (!h.isFinite() || !m.isFinite() || !s.isFinite() || !ms.isFinite()) return Double.NaN
        return trunc(h) * MS_PER_HOUR + trunc(m) * MS_PER_MINUTE + trunc(s) * MS_PER_SECOND + trunc(ms)
    }

    /** §21.4.1.28 MakeDay: days since the epoch of year / month / date (all may overflow their ranges). */
    fun makeDay(year: Double, month: Double, date: Double): Double {
        if (!year.isFinite() || !month.isFinite() || !date.isFinite()) return Double.NaN
        val y = trunc(year)
        val m = trunc(month)
        val dt = trunc(date)
        val ym = y + floor(m / 12)
        if (!ym.isFinite() || abs(ym) > MAX_YEAR) return Double.NaN
        val mn = (((m % 12) + 12) % 12).toInt()
        return daysFromCivil(ym.toLong(), mn + 1, 1).toDouble() + dt - 1
    }

    /** §21.4.1.29 MakeDate. */
    fun makeDate(day: Double, time: Double): Double {
        if (!day.isFinite() || !time.isFinite()) return Double.NaN
        val tv = day * MS_PER_DAY + time
        return if (tv.isFinite()) tv else Double.NaN
    }

    /** Year, month (0-11), date, weekday (0 = Sunday), hours, minutes, seconds, ms of a finite time value. */
    fun fields(t: Double): IntArray {
        val days = floor(t / MS_PER_DAY).toLong()
        val civil = civilFromDays(days)
        var tod = timeWithinDay(t).toLong()
        val h = (tod / 3_600_000).toInt()
        tod %= 3_600_000
        val mi = (tod / 60_000).toInt()
        tod %= 60_000
        return intArrayOf(
            civil[0].toInt(), civil[1].toInt() - 1, civil[2].toInt(), (days + 4).mod(7L).toInt(),
            h, mi, (tod / 1000).toInt(), (tod % 1000).toInt(),
        )
    }

    fun isLeap(y: Long): Boolean = (y % 4 == 0L && y % 100 != 0L) || y % 400 == 0L

    fun daysInMonth(y: Long, m: Int): Int = when (m) {
        2 -> if (isLeap(y)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    /** Days since 1970-01-01 of civil date [y0]-[m] (1-12)-[d] (H. Hinnant's algorithm). */
    fun daysFromCivil(y0: Long, m: Int, d: Int): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = y.floorDiv(400L)
        val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    /** `[year, month (1-12), day]` of [z0] days since the epoch. */
    private fun civilFromDays(z0: Long): LongArray {
        val z = z0 + 719468
        val era = z.floorDiv(146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + (if (m <= 2) 1 else 0)
        return longArrayOf(y, m, d)
    }
}

/**
 * Local time zone and clock. The zone / clock come from the current [Engine] (`dateZone`, `dateNow`:
 * injectable for tests), else the system default zone / system clock. Offsets keep the zone's second
 * precision (spec LocalTZA is in ms).
 */
internal object DateZone {

    private fun zone(): TimeZone = Engine.current?.dateZone ?: TimeZone.currentSystemDefault()

    /** LocalTZA(t, true): offset in ms of the local zone at UTC time value [t] (finite). */
    fun offsetAtUtc(t: Double): Double =
        zone().offsetAt(Instant.fromEpochMilliseconds(t.toLong())).totalSeconds * 1000.0

    /** LocalTime(t); `NaN` stays `NaN`. */
    fun localTime(t: Double): Double = if (t.isFinite()) t + offsetAtUtc(t) else Double.NaN

    /**
     * UTC(t): local time value to UTC. A gap (spring forward) uses the offset before the transition,
     * an overlap (fall back) the first occurrence (§21.4.1.26 note).
     */
    fun utc(local: Double): Double {
        if (!local.isFinite()) return Double.NaN
        val o0 = offsetAtUtc(local)
        val u1 = local - o0
        val o1 = offsetAtUtc(u1)
        if (o1 == o0) return u1
        val u2 = local - o1
        if (offsetAtUtc(u2) == o1) return u2
        return u1
    }

    fun now(): Double = Engine.current?.dateNow?.invoke() ?: Clock.System.now().toEpochMilliseconds().toDouble()
}

/** `Date` string formats (§21.4.4): `toString`, `toDateString`, `toTimeString`, `toUTCString`, ISO, locale stand-ins. */
internal object JsDateFormat {
    private val DAYS = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    private val MONTHS = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun dayIndex(name: String): Int = DAYS.indexOfFirst { it.equals(name, true) }

    fun monthIndex(name: String): Int = MONTHS.indexOfFirst { it.equals(name, true) }

    private fun pad(v: Int, n: Int): String = v.toString().padStart(n, '0')

    /** Year padded to 4 digits, `-` prefix for negative years. */
    private fun year4(y: Int): String = (if (y < 0) "-" else "") + pad(abs(y), 4)

    private fun yearIso(y: Int): String = if (y in 0..9999) pad(y, 4) else (if (y < 0) "-" else "+") + pad(abs(y), 6)

    private fun date(f: IntArray): String =
        "${DAYS[f[JsDateMath.WEEKDAY]]} ${MONTHS[f[JsDateMath.MONTH]]} ${pad(f[JsDateMath.DATE], 2)} ${year4(f[JsDateMath.YEAR])}"

    private fun time(f: IntArray): String =
        "${pad(f[JsDateMath.HOURS], 2)}:${pad(f[JsDateMath.MINUTES], 2)}:${pad(f[JsDateMath.SECONDS], 2)}"

    /** `GMT+hhmm` of the local offset at [t]. */
    private fun gmtOffset(t: Double): String {
        val minutes = (DateZone.offsetAtUtc(t) / JsDateMath.MS_PER_MINUTE).toLong()
        val a = abs(minutes)
        return "GMT" + (if (minutes < 0) "-" else "+") + pad((a / 60).toInt(), 2) + pad((a % 60).toInt(), 2)
    }

    fun toDisplayString(t: Double): String =
        if (t.isNaN()) "Invalid Date" else toDateString(t) + " " + toTimeString(t)

    fun toDateString(t: Double): String = date(JsDateMath.fields(DateZone.localTime(t)))

    fun toTimeString(t: Double): String = time(JsDateMath.fields(DateZone.localTime(t))) + " " + gmtOffset(t)

    fun toUtcString(t: Double): String {
        val f = JsDateMath.fields(t)
        return "${DAYS[f[JsDateMath.WEEKDAY]]}, ${pad(f[JsDateMath.DATE], 2)} ${MONTHS[f[JsDateMath.MONTH]]} " +
            "${year4(f[JsDateMath.YEAR])} ${time(f)} GMT"
    }

    fun toIsoString(t: Double): String {
        val f = JsDateMath.fields(t)
        return yearIso(f[JsDateMath.YEAR]) + "-" + pad(f[JsDateMath.MONTH] + 1, 2) + "-" + pad(f[JsDateMath.DATE], 2) +
            "T" + time(f) + "." + pad(f[JsDateMath.MS], 3) + "Z"
    }

    private fun localeDate(f: IntArray): String = "${f[JsDateMath.MONTH] + 1}/${f[JsDateMath.DATE]}/${f[JsDateMath.YEAR]}"

    private fun localeTime(f: IntArray): String {
        val h = f[JsDateMath.HOURS]
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "$h12:${pad(f[JsDateMath.MINUTES], 2)}:${pad(f[JsDateMath.SECONDS], 2)} ${if (h < 12) "AM" else "PM"}"
    }

    /** Locale-independent stand-ins (en-US shape, local time zone): arguments are ignored. */
    fun toLocaleDateString(t: Double): String = localeDate(JsDateMath.fields(DateZone.localTime(t)))

    fun toLocaleTimeString(t: Double): String = localeTime(JsDateMath.fields(DateZone.localTime(t)))

    fun toLocaleString(t: Double): String {
        val f = JsDateMath.fields(DateZone.localTime(t))
        return localeDate(f) + ", " + localeTime(f)
    }
}

/**
 * `Date.parse` (§21.4.3.2): the ISO "Date Time String Format" (§21.4.1.32), plus the `toString` /
 * `toDateString` / `toUTCString` shapes (and `Mon dd yyyy`, `dd Mon yyyy` variants). Anything else is `NaN`.
 *
 * QUIRK Q525 (fixed): upstream parsed with `java.time` formatters (`Instant.parse`, `LocalDateTime.parse`,
 * locale-based names): `+-HH:mm` offsets on a date-time were rejected, `24:00` and out-of-range fields were
 * decided by the JVM parser, and `toString` output with a zone name did not round-trip; here the spec
 * grammar is parsed by hand (identical on JVM and JS) and an out-of-range field is `NaN`.
 */
internal object JsDateParser {

    fun parse(input: String): Double {
        val s = input.trim()
        if (s.isEmpty()) return Double.NaN
        val iso = iso(s)
        if (iso != null) return JsDateMath.timeClip(iso)
        return JsDateMath.timeClip(legacy(s))
    }

    private fun isDigit(c: Char) = c in '0'..'9'

    /** Reads exactly [n] digits at [from]; -1 when not all digits. */
    private fun digits(s: String, from: Int, n: Int): Int {
        if (from + n > s.length) return -1
        var v = 0
        for (i in from until from + n) {
            if (!isDigit(s[i])) return -1
            v = v * 10 + (s[i] - '0')
        }
        return v
    }

    /** The ISO format: `null` = not shaped like ISO (try the other formats), `NaN` = ISO shape with invalid values. */
    private fun iso(s: String): Double? {
        var i: Int
        val year: Int
        if (s[0] == '+' || s[0] == '-') {
            val y = digits(s, 1, 6)
            if (y < 0) return null
            if (s[0] == '-' && y == 0) return Double.NaN
            year = if (s[0] == '-') -y else y
            i = 7
        } else {
            year = digits(s, 0, 4)
            if (year < 0) return null
            i = 4
        }
        var month = 1
        var dayOfMonth = 1
        if (i < s.length && s[i] == '-') {
            month = digits(s, i + 1, 2)
            if (month < 0) return null
            i += 3
            if (i < s.length && s[i] == '-') {
                dayOfMonth = digits(s, i + 1, 2)
                if (dayOfMonth < 0) return null
                i += 3
            }
        }
        var h = 0
        var mi = 0
        var sec = 0
        var ms = 0
        var hasTime = false
        var offsetMs = 0.0
        var hasOffset = false
        var offsetInvalid = false
        if (i < s.length && s[i] == 'T') {
            hasTime = true
            h = digits(s, i + 1, 2)
            if (h < 0 || i + 3 >= s.length || s[i + 3] != ':') return null
            mi = digits(s, i + 4, 2)
            if (mi < 0) return null
            i += 6
            if (i < s.length && s[i] == ':') {
                sec = digits(s, i + 1, 2)
                if (sec < 0) return null
                i += 3
                if (i < s.length && s[i] == '.') {
                    var j = i + 1
                    var scale = 100
                    while (j < s.length && isDigit(s[j])) {
                        ms += (s[j] - '0') * scale
                        scale /= 10
                        j++
                    }
                    if (j == i + 1) return null
                    i = j
                }
            }
            if (i < s.length) {
                val z = s[i]
                if (z == 'Z') {
                    hasOffset = true
                    i++
                } else if (z == '+' || z == '-') {
                    val oh = digits(s, i + 1, 2)
                    if (oh < 0 || i + 3 >= s.length || s[i + 3] != ':') return null
                    val om = digits(s, i + 4, 2)
                    if (om < 0) return null
                    if (oh > 23 || om > 59) offsetInvalid = true
                    offsetMs = (oh * 60 + om) * JsDateMath.MS_PER_MINUTE * (if (z == '-') -1 else 1)
                    hasOffset = true
                    i += 6
                }
            }
        }
        if (i != s.length) return null
        if (offsetInvalid) return Double.NaN
        if (month !in 1..12 || dayOfMonth < 1 || dayOfMonth > JsDateMath.daysInMonth(year.toLong(), month)) return Double.NaN
        if (h > 24 || mi > 59 || sec > 59 || (h == 24 && (mi != 0 || sec != 0 || ms != 0))) return Double.NaN
        val day = JsDateMath.makeDay(year.toDouble(), (month - 1).toDouble(), dayOfMonth.toDouble())
        val tv = JsDateMath.makeDate(day, JsDateMath.makeTime(h.toDouble(), mi.toDouble(), sec.toDouble(), ms.toDouble()))
        return if (!hasTime || hasOffset) tv - offsetMs else DateZone.utc(tv)
    }

    /** `Www Mon dd yyyy [HH:mm:ss] [GMT+hhmm] [(zone name)]` and `Www, dd Mon yyyy HH:mm:ss GMT`. */
    private fun legacy(input: String): Double {
        val cut = input.indexOf('(')
        val s = if (cut >= 0) input.substring(0, cut) else input
        val tokens = ArrayList<String>()
        var start = -1
        for (i in 0..s.length) {
            val sep = i == s.length || s[i] == ' ' || s[i] == ',' || s[i] == '\t'
            if (sep) {
                if (start >= 0) tokens.add(s.substring(start, i))
                start = -1
            } else if (start < 0) {
                start = i
            }
        }
        var k = 0
        if (k < tokens.size && isWord(tokens[k]) && JsDateFormat.dayIndex(tokens[k].substring(0, 3)) >= 0) k++
        if (tokens.size < k + 3) return Double.NaN
        val month: Int
        val day: Int
        val a = tokens[k]
        val b = tokens[k + 1]
        if (isWord(a)) {
            month = JsDateFormat.monthIndex(a.substring(0, 3))
            day = b.toIntOrNull() ?: return Double.NaN
        } else {
            day = a.toIntOrNull() ?: return Double.NaN
            if (!isWord(b)) return Double.NaN
            month = JsDateFormat.monthIndex(b.substring(0, 3))
        }
        if (month < 0) return Double.NaN
        val year = parseYear(tokens[k + 2]) ?: return Double.NaN
        k += 3
        if (day < 1 || day > JsDateMath.daysInMonth(year.toLong(), month + 1)) return Double.NaN
        var h = 0
        var mi = 0
        var sec = 0
        if (k < tokens.size && tokens[k].contains(':')) {
            val p = tokens[k].split(':')
            if (p.size !in 2..3) return Double.NaN
            h = p[0].toIntOrNull() ?: return Double.NaN
            mi = p[1].toIntOrNull() ?: return Double.NaN
            sec = if (p.size == 3) (p[2].toIntOrNull() ?: return Double.NaN) else 0
            if (h !in 0..23 || mi !in 0..59 || sec !in 0..59) return Double.NaN
            k++
        }
        var offsetMs = 0.0
        var hasZone = false
        if (k < tokens.size) {
            val z = tokens[k]
            val rest = when {
                z.startsWith("GMT", true) || z.startsWith("UTC", true) -> z.substring(3)
                z.equals("Z", true) -> ""
                z.startsWith("+") || z.startsWith("-") -> z
                else -> return Double.NaN
            }
            hasZone = true
            if (rest.isNotEmpty()) {
                val sign = when (rest[0]) {
                    '-' -> -1
                    '+' -> 1
                    else -> return Double.NaN
                }
                val body = rest.substring(1).replace(":", "")
                if (body.length != 4 || !body.all { isDigit(it) }) return Double.NaN
                offsetMs = sign * (body.substring(0, 2).toInt() * 60 + body.substring(2).toInt()) * JsDateMath.MS_PER_MINUTE
            }
            k++
        }
        if (k != tokens.size) return Double.NaN
        val tv = JsDateMath.makeDate(
            JsDateMath.makeDay(year.toDouble(), month.toDouble(), day.toDouble()),
            JsDateMath.makeTime(h.toDouble(), mi.toDouble(), sec.toDouble(), 0.0),
        )
        return if (hasZone) tv - offsetMs else DateZone.utc(tv)
    }

    private fun isWord(t: String): Boolean = t.length >= 3 && t.all { it.isLetter() }

    private fun parseYear(t: String): Int? {
        val neg = t.startsWith("-")
        val body = if (neg || t.startsWith("+")) t.substring(1) else t
        if (body.isEmpty() || body.length > 6 || !body.all { isDigit(it) }) return null
        val v = body.toInt()
        return if (neg) -v else v
    }
}
