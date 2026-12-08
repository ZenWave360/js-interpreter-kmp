// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.FixedOffsetTimeZone
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsDateTest.java (all rows except `testDev` (empty) and
 * the `java.util.Date` helper `JsDate.parse`, replaced by ISO literals). Upstream forces the JVM zone to UTC;
 * here the zone is injected per engine ([Engine.dateZone]): UTC for the ported rows, a fixed `+05:30` offset
 * and (JVM only: kotlinx-datetime on JS has no named-zone data without `@js-joda/timezone`) `America/New_York` in `JsDateZoneTest`. `toLocale*String` rows
 * assert the locale-independent en-US shape (see `JsDatePrototype`). New rows pin the spec algorithms:
 * MakeDay / TimeClip limits, setters, parse formats, `@@toPrimitive`, `toJSON`, JSON, host conversion.
 */
internal class JsDateTest : EvalSupport() {

    private fun ev(src: String, zone: TimeZone = TimeZone.UTC): Any? {
        engine = Engine().also { it.dateZone = zone }
        return engine.eval(src)
    }

    private fun num(src: String, zone: TimeZone = TimeZone.UTC): Double = (ev(src, zone) as Number).toDouble()

    private fun errorName(src: String, zone: TimeZone = TimeZone.UTC): Any? =
        ev("try { $src; 'no error' } catch (e) { e.name }", zone)

    private val plus0530 = FixedOffsetTimeZone(UtcOffset(hours = 5, minutes = 30))

    // ---- ported rows (UTC) ----

    @Test
    fun dateCopyConstructor() {
        assertEquals(true, ev("var o = new Date('2024-01-01'); var c = new Date(o); o.getTime() === c.getTime()"))
    }

    @Test
    fun dateCopyImmutability() {
        ev(
            "var original = new Date('2024-01-01'); var copy = new Date(original); copy.setMonth(copy.getMonth() + 10);" +
                "var originalMonth = original.getMonth(); var originalYear = original.getFullYear();" +
                "var originalIso = original.toISOString(); var copyMonth = copy.getMonth(); var copyYear = copy.getFullYear();",
        )
        assertEquals(0, get("originalMonth"))
        assertEquals(2024, get("originalYear"))
        assertTrue((get("originalIso") as String).startsWith("2024-01-01"))
        assertEquals(10, get("copyMonth"))
        assertEquals(2024, get("copyYear"))
    }

    @Test
    fun dateConstructor() {
        assertEquals(num("Date.parse('2025-03-15')"), num("new Date(2025, 2, 15).getTime()"))
    }

    @Test
    fun dateCreation() {
        ev("var date = new Date(2025, 2, 15); var month = date.getMonth(); var day = date.getDate(); var year = date.getFullYear();")
        assertEquals(2, get("month"))
        assertEquals(15, get("day"))
        assertEquals(2025, get("year"))
        ev(
            "var d = new Date(2025, 2, 15, 13, 45, 30, 500); var hours = d.getHours(); var minutes = d.getMinutes();" +
                "var seconds = d.getSeconds(); var ms = d.getMilliseconds()",
        )
        assertEquals(13, get("hours"))
        assertEquals(45, get("minutes"))
        assertEquals(30, get("seconds"))
        assertEquals(500, get("ms"))
    }

    @Test
    fun dateManipulation() {
        assertEquals(1741996800000.0, num("new Date(2025, 2, 15).getTime()"))
        val expected = num("Date.parse('2025-03-25')")
        ev("var date = new Date(2025, 2, 15); var setResult = date.setDate(date.getDate() + 10); var finalTime = date.getTime();")
        assertEquals(1742860800000.0, (get("setResult") as Number).toDouble())
        assertEquals(expected, (get("finalTime") as Number).toDouble())
        assertEquals(25, ev("var date = new Date(2025, 2, 15); date.setDate(date.getDate() + 10); date.getDate()"))
    }

    @Test
    fun dateSetters() {
        ev(
            "var date = new Date(2025, 2, 15); date.setDate(date.getDate() + 10); var newDay = date.getDate();" +
                "date.setMonth(date.getMonth() + 1); var newMonth = date.getMonth(); date.setHours(23, 59, 59, 999);" +
                "var h = date.getHours(); var m = date.getMinutes(); var s = date.getSeconds(); var ms = date.getMilliseconds();",
        )
        assertEquals(25, get("newDay"))
        assertEquals(3, get("newMonth"))
        assertEquals(23, get("h"))
        assertEquals(59, get("m"))
        assertEquals(59, get("s"))
        assertEquals(999, get("ms"))
    }

    @Test
    fun dateComparison() {
        assertEquals(true, ev("new Date(2025, 0, 2) > new Date(2025, 0, 1)"))
        assertEquals(true, ev("new Date(2025, 0, 1, 17, 0, 0) > new Date(2025, 0, 1, 9, 0, 0)"))
    }

    @Test
    fun dateOverflowHandling() {
        assertEquals("1/1", ev("var d = new Date(2025, 0, 31); d.setDate(32); d.getMonth() + '/' + d.getDate()"))
        assertEquals("1/28", ev("var d = new Date(2025, 2, 1); d.setDate(0); d.getMonth() + '/' + d.getDate()"))
        assertEquals("2026/0", ev("var d = new Date(2025, 11, 15); d.setMonth(12); d.getFullYear() + '/' + d.getMonth()"))
        assertEquals("1/1", ev("var d = new Date(2025, 0, 31, 23, 0, 0); d.setHours(25); d.getDate() + '/' + d.getHours()"))
    }

    @Test
    fun dateArithmeticUsingTimestamp() {
        assertEquals("1/1", ev("var n = new Date(new Date(2025, 0, 31).getTime() + 86400000); n.getMonth() + '/' + n.getDate()"))
        assertEquals("2/3", ev("var n = new Date(new Date(2025, 1, 28).getTime() + 3 * 86400000); n.getMonth() + '/' + n.getDate()"))
    }

    @Test
    fun dateLoopIteration() {
        assertEquals(
            "26,27,28,1,2",
            ev("var s = new Date(2025, 1, 26); var a = []; for (var i = 0; i < 5; i++) a.push(new Date(s.getTime() + i * 86400000).getDate()); a.join(',')"),
        )
    }

    @Test
    fun dateObject() {
        assertEquals(true, ev("new Date() instanceof Date"))
        assertEquals(1609459200000.0, num("new Date(1609459200000).getTime()"))
        assertTrue(num("Date.now()") > 0)
        assertEquals(1609459200000.0, num("Date.parse('2021-01-01T00:00:00Z')"))
        ev(
            "var f = new Date(1609459200000); var year = f.getFullYear(); var month = f.getMonth(); var date = f.getDate();" +
                "var day = f.getDay(); var iso = f.toISOString();",
        )
        assertEquals(2021, get("year"))
        assertEquals(0, get("month"))
        assertEquals(1, get("date"))
        assertEquals(5, get("day"))
        assertEquals("2021-01-01T00:00:00.000Z", get("iso"))
        assertEquals(2022, ev("var o = new Date(2020, 0, 1); o.setTime(new Date(2022, 0, 1).getTime()); o.getFullYear()"))
        val s = ev("Date()") as String
        assertTrue(s.contains("GMT+0000"), s)
        assertEquals("Fri Jan 01 2021 00:00:00 GMT+0000", ev("new Date(1609459200000).toString()"))
        assertEquals(1609459200000.0, num("function g(t) { return t && t.getTime ? t.getTime() : t }; g(new Date(1609459200000))"))
        assertEquals(1609459200000.0, num("function g(t) { return new Date(t) }; g(1609459200000).getTime()"))
    }

    @Test
    fun toLocaleStrings() {
        assertEquals("1/15/2025", ev("new Date(2025, 0, 15).toLocaleDateString()"))
        assertEquals("1/15/2025", ev("new Date(2025, 0, 15).toLocaleDateString('en-US')"))
        assertEquals(3, ev("new Date(2025, 0, 15).toLocaleDateString('en-NZ').split('/').length"))
        assertEquals("1:45:30 PM", ev("new Date(2025, 0, 15, 13, 45, 30).toLocaleTimeString()"))
        assertEquals("12:05:00 AM", ev("new Date(2025, 0, 15, 0, 5, 0).toLocaleTimeString()"))
        assertEquals("1/15/2025, 1:45:30 PM", ev("new Date(2025, 0, 15, 13, 45, 30).toLocaleString()"))
        assertEquals("Invalid Date", ev("new Date(NaN).toLocaleString()"))
    }

    @Test
    fun toDateAndTimeString() {
        assertEquals("Wed Jan 15 2025", ev("new Date(2025, 0, 15).toDateString()"))
        assertEquals("13:45:30 GMT+0000", ev("new Date(2025, 0, 15, 13, 45, 30).toTimeString()"))
        assertEquals("Wed, 15 Jan 2025 13:45:30 GMT", ev("new Date(2025, 0, 15, 13, 45, 30).toUTCString()"))
        assertEquals(true, ev("Date.prototype.toGMTString === Date.prototype.toUTCString"))
    }

    @Test
    fun toJson() {
        assertEquals("2025-01-15T00:00:00.000Z", ev("new Date(Date.UTC(2025, 0, 15)).toJSON()"))
        assertEquals(true, ev("var d3 = new Date(1609459200000); d3.toISOString() === d3.toJSON()"))
        assertNull(ev("new Date(NaN).toJSON()"))
        assertEquals("x", ev("Date.prototype.toJSON.call({ valueOf() { return 1 }, toISOString() { return 'x' } })"))
        assertNull(ev("Date.prototype.toJSON.call({ valueOf() { return Infinity }, toISOString() { return 'x' } })"))
        assertEquals("TypeError", errorName("Date.prototype.toJSON.call({ valueOf() { return 1 } })"))
    }

    @Test
    fun jsonStringify() {
        assertEquals("\"1970-01-01T00:00:00.000Z\"", ev("JSON.stringify(new Date(0))"))
        assertEquals("{\"d\":\"1970-01-01T00:00:00.000Z\"}", ev("JSON.stringify({d: new Date(0)})"))
        assertEquals("[\"1970-01-01T00:00:00.000Z\"]", ev("JSON.stringify([new Date(0)])"))
        assertEquals("null", ev("JSON.stringify(new Date(NaN))"))
        assertEquals("{\"d\":null}", ev("JSON.stringify({d: new Date(NaN)})"))
        assertEquals("{\"date\":\"1970-01-01T00:00:00.000Z\"}", ev("var obj = { date: new Date(0) }; JSON.stringify(obj)"))
    }

    @Test
    fun timezoneOffset() {
        assertEquals(0, ev("new Date().getTimezoneOffset()"))
        assertEquals("2025-01-15T00:00:00.000Z", ev("var d2 = new Date(Date.UTC(2025, 0, 15)); new Date(d2.getTime() - d2.getTimezoneOffset() * 60000).toISOString()"))
        assertEquals(-330, ev("new Date(0).getTimezoneOffset()", plus0530))
    }

    @Test
    fun utcGetters() {
        ev(
            "var u = new Date(Date.UTC(2025, 0, 15, 13, 45, 30, 123));" +
                "var r = [u.getUTCFullYear(), u.getUTCMonth(), u.getUTCDate(), u.getUTCDay(), u.getUTCHours(), u.getUTCMinutes(), u.getUTCSeconds(), u.getUTCMilliseconds()].join(',')",
        )
        assertEquals("2025,0,15,3,13,45,30,123", get("r"))
    }

    @Test
    fun invalidDate() {
        ev("var d = new Date(NaN); var t = d.getTime(); var y = d.getFullYear(); var s = d.toString();")
        assertTrue((get("t") as Double).isNaN())
        assertTrue((get("y") as Double).isNaN())
        assertEquals("Invalid Date", get("s"))
        assertEquals("RangeError", errorName("new Date(NaN).toISOString()"))
        assertEquals("Invalid Date", ev("new Date(NaN).toUTCString()"))
        assertEquals("Invalid Date", ev("new Date('garbage') + ''"))
    }

    @Test
    fun constructorForms() {
        assertEquals(1467331200000.0, num("new Date(2016, 6).getTime()"))
        assertEquals(6, ev("new Date(2016, 6).getMonth()"))
        assertEquals(1999, ev("new Date(99, 0).getFullYear()"))
        assertEquals(1900, ev("new Date(0, 0).getFullYear()"))
        assertEquals(2099, ev("new Date(2099, 0).getFullYear()"))
        assertEquals(7, ev("Date.length"))
        assertEquals("Date", ev("Date.name"))
    }

    @Test
    fun builtinMethodLengthAndName() {
        // JsFunctionTest.testBuiltinMethodLengthAndName / testNewOnNonConstructorThrows (deferred from J.009)
        assertEquals(0, ev("Date.now.length"))
        assertEquals(1, ev("Date.parse.length"))
        assertEquals(7, ev("Date.UTC.length"))
        assertEquals(0, ev("Date.prototype.getTime.length"))
        assertEquals(4, ev("Date.prototype.setHours.length"))
        assertEquals("now", ev("Date.now.name"))
        assertEquals("getTime", ev("Date.prototype.getTime.name"))
        assertEquals("[Symbol.toPrimitive]", ev("Date.prototype[Symbol.toPrimitive].name"))
    }

    @Test
    fun setterValueOfDispatch() {
        ev("var d = new Date(2016, 6); var calls = 0; var arg = { valueOf: function() { calls++; return 2; } }; d.setHours(arg); var hour = d.getHours();")
        assertEquals(1, get("calls"))
        assertEquals(2, get("hour"))
    }

    @Test
    fun setterReadsTimeValueBeforeArgCoercion() {
        ev("var d = new Date(NaN); var arg = { valueOf: function() { d.setTime(0); return 1; } }; var r = d.setHours(arg); var t = d.getTime();")
        assertTrue((get("r") as Double).isNaN())
        assertEquals(0, get("t"))
    }

    @Test
    fun ownProperties() {
        assertEquals(true, ev("Date.prototype.hasOwnProperty('toString')"))
        assertEquals(true, ev("Date.prototype.hasOwnProperty('getTime')"))
        assertEquals(true, ev("Date.prototype.hasOwnProperty('constructor')"))
        assertEquals(true, ev("Date.hasOwnProperty('now') && Date.hasOwnProperty('parse') && Date.hasOwnProperty('UTC') && Date.hasOwnProperty('prototype')"))
        assertEquals(true, ev("Date.prototype.constructor === Date"))
    }

    @Test
    fun objectPrototypeToStringTag() {
        assertEquals("[object Date]", ev("Object.prototype.toString.call(new Date())"))
        assertEquals("[object Array]", ev("Object.prototype.toString.call([])"))
        assertEquals("[object Object]", ev("Object.prototype.toString.call({})"))
    }

    @Test
    fun nonDateThisThrowsTypeError() {
        assertEquals("TypeError", errorName("Date.prototype.getTime.call({})"))
        assertEquals("TypeError", errorName("Date.prototype.setHours.call({}, 1)"))
        assertEquals("TypeError", errorName("new Date.now()"))
    }

    @Test
    fun parseRoundTrip() {
        assertEquals(0.0, num("Date.parse(new Date(0).toString())"))
        assertEquals(0.0, num("Date.parse(new Date(0).toUTCString())"))
        assertEquals(0.0, num("Date.parse(new Date(0).toISOString())"))
        assertEquals(0.0, num("Date.parse(new Date(0).toString())", plus0530))
    }

    @Test
    fun isoExtendedYear() {
        assertEquals("+010000-01-01T00:00:00.000Z", ev("new Date(Date.UTC(10000, 0, 1)).toISOString()"))
        assertEquals("-000001-07-01T00:00:00.000Z", ev("new Date('-000001-07-01T00:00Z').toISOString()"))
    }

    @Test
    fun negativeYearToString() {
        assertTrue((ev("new Date('-000001-07-01T00:00Z').toString()") as String).contains("-0001"))
    }

    // ---- new rows ----

    @Test
    fun timeClipLimits() {
        assertEquals(8.64e15, num("new Date(8.64e15).getTime()"))
        assertEquals(true, ev("isNaN(new Date(8.64e15 + 1).getTime())"))
        assertEquals("+275760-09-13T00:00:00.000Z", ev("new Date(8.64e15).toISOString()"))
        assertEquals("-271821-04-20T00:00:00.000Z", ev("new Date(-8.64e15).toISOString()"))
        assertEquals(true, ev("Object.is(new Date(-0.9).getTime(), 0)"))
        assertEquals(true, ev("isNaN(new Date(275760, 8, 13, 0, 0, 0, 1).getTime())"))
        assertEquals(true, ev("isNaN(Date.UTC(NaN)) && isNaN(Date.UTC()) && isNaN(Date.UTC(Infinity, 0))"))
        assertEquals(0.0, num("Date.UTC(1970)"))
        assertEquals(951782400000.0, num("Date.UTC(2000, 1, 29)"))
        assertEquals(7, ev("Date.UTC.length"))
    }

    @Test
    fun parseIsoFormats() {
        assertEquals(0.0, num("Date.parse('1970')"))
        assertEquals(2678400000.0, num("Date.parse('1970-02')"))
        assertEquals(86400000.0, num("Date.parse('1970-01-02')"))
        assertEquals(60000.0, num("Date.parse('1970-01-01T00:01Z')"))
        assertEquals(1500.0, num("Date.parse('1970-01-01T00:00:01.5Z')"))
        assertEquals(3600000.0 * -5, num("Date.parse('1970-01-01T00:00:00+05:00')"))
        assertEquals(0.0, num("Date.parse('1970-01-01T05:30:00+05:30')"))
        assertEquals(86400000.0, num("Date.parse('1970-01-01T24:00:00Z')"))
        assertEquals(true, ev("isNaN(Date.parse('1970-01-01T24:00:01Z'))"))
        assertEquals(true, ev("isNaN(Date.parse('2025-02-30'))"))
        assertEquals(true, ev("isNaN(Date.parse('2025-13-01'))"))
        assertEquals(true, ev("isNaN(Date.parse('-000000-01-01T00:00:00Z'))"))
        assertEquals(true, ev("isNaN(Date.parse(''))"))
        assertEquals(true, ev("isNaN(Date.parse('1970-01-01T'))"))
        assertEquals(true, ev("isNaN(Date.parse('2025-01-01T00:00:00Zjunk'))"))
        assertEquals(-62198755200000.0, num("Date.parse('-000001-01-01T00:00:00Z')"))
        // date-only is UTC, date-time without offset is local
        assertEquals(0.0, num("Date.parse('1970-01-01')", plus0530))
        assertEquals(-19800000.0, num("Date.parse('1970-01-01T00:00:00')", plus0530))
    }

    @Test
    fun parseLegacyFormats() {
        assertEquals(1609459200000.0, num("Date.parse('Fri Jan 01 2021 00:00:00 GMT+0000')"))
        assertEquals(1609459200000.0 - 3600000, num("Date.parse('Fri Jan 01 2021 00:00:00 GMT+0100 (Central European Standard Time)')"))
        assertEquals(1609459200000.0, num("Date.parse('Fri, 01 Jan 2021 00:00:00 GMT')"))
        assertEquals(1609459200000.0, num("Date.parse('Jan 01 2021 00:00:00 GMT')"))
        assertEquals(1609459200000.0, num("Date.parse('Fri Jan 01 2021')"))
        assertEquals(-19800000.0 + 1609459200000.0, num("Date.parse('Fri Jan 01 2021')", plus0530))
        assertEquals(true, ev("isNaN(Date.parse('01/02/2021'))"))
        assertEquals(true, ev("isNaN(Date.parse('Foo Bar 01 2021'))"))
        assertEquals(true, ev("isNaN(Date.parse('Fri Feb 30 2021'))"))
    }

    @Test
    fun spec_makeDayLimits() {
        assertEquals("2000-02-29", ev("new Date(Date.UTC(2000, 1, 29)).toISOString().slice(0, 10)"))
        assertEquals("1900-03-01", ev("new Date(Date.UTC(1900, 1, 29)).toISOString().slice(0, 10)"))
        assertEquals("1999-12-31", ev("new Date(Date.UTC(2000, 0, 0)).toISOString().slice(0, 10)"))
        assertEquals("2001-01-01", ev("new Date(Date.UTC(2000, 12)).toISOString().slice(0, 10)"))
        assertEquals("1999-12-01", ev("new Date(Date.UTC(2000, -1)).toISOString().slice(0, 10)"))
        assertEquals("1969-12-31T23:59:59.999Z", ev("new Date(-1).toISOString()"))
        assertEquals(3, ev("new Date(-1).getUTCDay()"))
        assertEquals(0, ev("new Date(NaN).setUTCFullYear(2000) > 0 ? 0 : 1"))
    }

    @Test
    fun settersSpec() {
        assertEquals("2020-03-01T00:00:00.000Z", ev("var d = new Date(Date.UTC(2020, 1, 15)); d.setUTCDate(30); d.toISOString()"))
        assertEquals(true, ev("var d = new Date(NaN); isNaN(d.setMonth(1)) && isNaN(d.getTime())"))
        assertEquals(true, ev("var d = new Date(NaN); d.setFullYear(2000); d.getFullYear() === 2000 && d.getMonth() === 0 && d.getDate() === 1"))
        assertEquals(true, ev("var d = new Date(0); isNaN(d.setHours()) && isNaN(d.getTime())"))
        assertEquals(true, ev("var d = new Date(0); isNaN(d.setTime()) "))
        assertEquals("1970-01-01T01:02:03.004Z", ev("var d = new Date(0); d.setUTCHours(1, 2, 3, 4); d.toISOString()"))
        assertEquals("1970-01-01T00:02:03.000Z", ev("var d = new Date(0); d.setUTCMinutes(2, 3); d.toISOString()"))
        assertEquals(5, ev("new Date(0).setMilliseconds(5)"))
        assertEquals(100, ev("var d = new Date(0); d.setYear(100); d.getFullYear()"))
        assertEquals(1999, ev("var d = new Date(0); d.setYear(99); d.getFullYear()"))
        assertEquals(70, ev("new Date(0).getYear()"))
        assertEquals(3, ev("Date.prototype.setFullYear.length"))
        assertEquals(4, ev("Date.prototype.setHours.length"))
        assertEquals(1, ev("Date.prototype.toJSON.length"))
    }

    @Test
    fun toPrimitiveAndOperators() {
        assertEquals("Thu Jan 01 1970 00:00:00 GMT+0000" + "x", ev("new Date(0) + 'x'"))
        assertEquals(5.0, num("+new Date(5)"))
        assertEquals("Thu Jan 01 1970 00:00:00 GMT+00003", ev("new Date(0) + 3"))
        assertEquals(10.0, num("new Date(10) - 0"))
        assertEquals("Thu Jan 01 1970 00:00:00 GMT+0000", ev("new Date(0)[Symbol.toPrimitive]('default')"))
        assertEquals(0.0, num("new Date(0)[Symbol.toPrimitive]('number')"))
        assertEquals("TypeError", errorName("new Date(0)[Symbol.toPrimitive]('bad')"))
        assertEquals(true, ev("new Date(0) == new Date(0).toString()"))
        assertEquals(true, ev("new Date(5) <= new Date(5) && new Date(4) < new Date(5)"))
    }

    @Test
    fun constructorFromPrimitives() {
        assertEquals(1000.0, num("new Date(new Number(1000)).getTime()"))
        assertEquals(0.0, num("new Date(new Date(0)).getTime()"))
        assertEquals(7.0, num("new Date({ valueOf() { return 7 } }).getTime()"))
        assertEquals(0.0, num("new Date({ toString() { return '1970-01-01T00:00:00Z' }, valueOf() { return {} } }).getTime()"))
        assertEquals(true, ev("isNaN(new Date(undefined).getTime())"))
        assertEquals(0.0, num("new Date(null).getTime()"))
        assertEquals(1.0, num("new Date(true).getTime()"))
        assertEquals("TypeError", errorName("new Date(Symbol())"))
        assertEquals(true, ev("typeof Date() === 'string' && typeof Date.now() === 'number'"))
    }

    @Test
    fun hostConversion() {
        // OQ104: a Date reaches the host as epoch ms (Long); an Invalid Date as null
        assertEquals(86400000L, ev("new Date(86400000)").let { (it as Number).toLong() })
        assertNull(ev("new Date(NaN)"))
    }

    // ---- time zones ----

    @Test
    fun fixedOffsetZone() {
        assertEquals("Thu Jan 01 1970 05:30:00 GMT+0530", ev("new Date(0).toString()", plus0530))
        assertEquals("05:30:00 GMT+0530", ev("new Date(0).toTimeString()", plus0530))
        assertEquals(5, ev("new Date(0).getHours()", plus0530))
        assertEquals(30, ev("new Date(0).getMinutes()", plus0530))
        assertEquals(0, ev("new Date(0).getUTCHours()", plus0530))
        assertEquals(-19800000.0, num("new Date(1970, 0, 1).getTime()", plus0530))
        assertEquals(num("Date.UTC(2020, 5, 15, 12) - 19800000", plus0530), num("new Date(2020, 5, 15, 12).getTime()", plus0530))
        assertEquals("1/1/1970, 5:30:00 AM", ev("new Date(0).toLocaleString()", plus0530))
        assertEquals("1970-01-01T00:00:00.000Z", ev("new Date(0).toISOString()", plus0530))
    }

    @Test
    fun systemDefaultZone() {
        // no injected zone: the platform's zone (any), but internally consistent
        engine = Engine()
        assertEquals(true, engine.eval("var d = new Date(2020, 5, 15, 12, 30); d.getHours() === 12 && d.getMinutes() === 30 && d.getDate() === 15"))
        assertEquals(true, engine.eval("var t = new Date(2020, 5, 15); t.getTimezoneOffset() === (t.getTime() - Date.UTC(2020, 5, 15)) / 60000"))
        assertEquals(true, engine.eval("/^[A-Z][a-z]{2} [A-Z][a-z]{2} [0-9]{2} [0-9]{4} [0-9]{2}:[0-9]{2}:[0-9]{2} GMT[+-][0-9]{4}\$/.test(new Date(0).toString())"))
    }

    @Test
    fun injectedClock() {
        engine = Engine().also { it.dateZone = TimeZone.UTC; it.dateNow = { 86400000.0 } }
        assertEquals("1970-01-02T00:00:00.000Z", engine.eval("new Date().toISOString()"))
        assertEquals(86400000.0, (engine.eval("Date.now()") as Number).toDouble())
        assertEquals("Fri Jan 02 1970 00:00:00 GMT+0000", engine.eval("Date()"))
    }

    @Test
    fun mathHelpers() {
        assertEquals(-719528.0, JsDateMath.daysFromCivil(0, 1, 1).toDouble())
        assertEquals(0.0, JsDateMath.daysFromCivil(1970, 1, 1).toDouble())
        assertEquals(listOf(2000, 1, 29, 2, 0, 0, 0, 0), JsDateMath.fields(951782400000.0).toList())
        assertEquals(listOf(1969, 11, 31, 3, 23, 59, 59, 999), JsDateMath.fields(-1.0).toList())
    }
}
