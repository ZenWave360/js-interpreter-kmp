// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.TimeZone

/**
 * `Date` over a named DST zone on Kotlin/Native (same cases as jvmTest `JsDateZoneTest`): kotlinx-datetime
 * reads the OS zone database (Windows: registry zones mapped to IANA ids; Linux/macOS: /usr/share/zoneinfo).
 */
internal class JsDateZoneNativeTest {

    private fun ev(src: String, zone: String): Any? {
        val engine = Engine()
        engine.dateZone = TimeZone.of(zone)
        return engine.eval(src)
    }

    private fun newYork(src: String): Any? = ev(src, "America/New_York")

    @Test
    fun offsetsFollowDst() {
        assertEquals("Wed Jan 15 2025 08:00:00 GMT-0500", newYork("new Date(Date.UTC(2025, 0, 15, 13)).toString()"))
        assertEquals("Tue Jul 15 2025 09:00:00 GMT-0400", newYork("new Date(Date.UTC(2025, 6, 15, 13)).toString()"))
        assertEquals(300, newYork("new Date(Date.UTC(2025, 0, 15)).getTimezoneOffset()"))
        assertEquals(240, newYork("new Date(Date.UTC(2025, 6, 15)).getTimezoneOffset()"))
        assertEquals("2025-01-15T17:00:00.000Z", newYork("new Date(2025, 0, 15, 12).toISOString()"))
        assertEquals("2025-07-15T16:00:00.000Z", newYork("new Date(2025, 6, 15, 12).toISOString()"))
    }

    @Test
    fun gapAndOverlap() {
        // spring forward gap (2025-03-09 02:30 does not exist): offset before the transition
        assertEquals("2025-03-09T07:30:00.000Z", newYork("new Date(2025, 2, 9, 2, 30).toISOString()"))
        // fall back overlap (2025-11-02 01:30 happens twice): first occurrence
        assertEquals("2025-11-02T05:30:00.000Z", newYork("new Date(2025, 10, 2, 1, 30).toISOString()"))
        // setDate across the DST change keeps the wall clock time
        assertEquals(12, newYork("var d = new Date(2025, 2, 8, 12); d.setDate(10); d.getHours()"))
    }

    @Test
    fun parseRoundTrip() {
        assertEquals(true, newYork("var t = new Date(1609459200000); Date.parse(t.toString()) === t.getTime()"))
        assertEquals(true, ev("var t = new Date(1625097600000); Date.parse(t.toString()) === t.getTime()", "Europe/Madrid"))
    }

    @Test
    fun systemDefaultZoneResolves() {
        // Date without an injected zone uses TimeZone.currentSystemDefault()
        assertEquals(true, Engine().eval("typeof new Date(0).getTimezoneOffset() === 'number' && new Date(0).toString().length > 0"))
    }
}
