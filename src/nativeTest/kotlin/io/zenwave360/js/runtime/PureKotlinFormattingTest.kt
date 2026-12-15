// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.testing.TestPaths
import io.zenwave360.js.testing.readTextFile
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The pure Kotlin [ShortestDouble] and [UnicodeNormalizer] (Kotlin/Native actuals) on every platform,
 * against ECMAScript / UAX #15 expected values.
 */
class PureKotlinFormattingTest {
    private val entry = Regex("\"bits\": \"([0-9a-f]+)\",\\s*\"string\": \"([^\"]*)\"")

    @Test
    fun shortestMatchesNodeForEveryRecordedBitPattern() {
        val text = readTextFile("${TestPaths.MODULE_DIR}/src/commonTest/resources/numbers.json")
        val cases = entry.findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList()
        val failures = cases.mapNotNull { (bits, expected) ->
            val got = ShortestDouble.toJsString(Double.fromBits(bits.toULong(16).toLong()))
            if (got == expected) null else "bits=$bits expected $expected got $got"
        }
        assertEquals(emptyList(), failures.take(20), "${failures.size} failures of ${cases.size}")
    }

    @Test
    fun shortestTrickyDoubles() {
        val cases = listOf(
            0.0 to "0", -0.0 to "0", 1.0 to "1", -1.5 to "-1.5", 0.1 to "0.1", 0.1 + 0.2 to "0.30000000000000004",
            1e21 to "1e+21", 1e20 to "100000000000000000000", 123456789012345680000.0 to "123456789012345680000",
            9.999999999999999e20 to "999999999999999900000", 1e-6 to "0.000001", 1e-7 to "1e-7", 1.5e-7 to "1.5e-7",
            123e-20 to "1.23e-18", -1e-7 to "-1e-7", 4.35 to "4.35", 5e-324 to "5e-324", 1e-323 to "1e-323",
            2.2250738585072014e-308 to "2.2250738585072014e-308", 2.225073858507201e-308 to "2.225073858507201e-308",
            1.7976931348623157e308 to "1.7976931348623157e+308", 9007199254740993.0 to "9007199254740992",
            9007199254740994.0 to "9007199254740994", 18014398509481984.0 to "18014398509481984",
            1e23 to "1e+23", 8.41e21 to "8.41e+21", 5.684341886080802e-14 to "5.684341886080802e-14",
            2.0e-3 to "0.002", 1.0 / 3 to "0.3333333333333333", 2.0 / 3 to "0.6666666666666666", 1e16 to "10000000000000000",
            Double.NaN to "NaN", Double.POSITIVE_INFINITY to "Infinity", Double.NEGATIVE_INFINITY to "-Infinity",
            123456.789 to "123456.789", 1e300 to "1e+300", 4.9406564584124654e-324 to "5e-324",
            Double.fromBits(0x7FEFFFFFFFFFFFFEL) to "1.7976931348623155e+308", 0.000001234 to "0.000001234",
        )
        for ((d, s) in cases) assertEquals(s, ShortestDouble.toJsString(d), "for $s")
    }

    @Test
    fun shortestPowersOfTwoAndTen() {
        // powers of two have an asymmetric rounding interval; powers of ten are exact digit boundaries
        var p = 1.0
        for (i in 0..1023) {
            assertEquals(p, ShortestDouble.toJsString(p).toDouble(), "2^$i")
            p *= 2
        }
        for (i in -300..300) {
            val d = "1e$i".toDouble()
            val expected = if (i in 0..20) "1" + "0".repeat(i) else if (i in -6..-1) "0." + "0".repeat(-i - 1) + "1" else "1e" + (if (i < 0) "-" else "+") + kotlin.math.abs(i)
            assertEquals(expected, ShortestDouble.toJsString(d), "1e$i")
        }
    }

    private fun nfc(s: String) = UnicodeNormalizer.normalize(s, "NFC")
    private fun nfd(s: String) = UnicodeNormalizer.normalize(s, "NFD")
    private fun nfkc(s: String) = UnicodeNormalizer.normalize(s, "NFKC")
    private fun nfkd(s: String) = UnicodeNormalizer.normalize(s, "NFKD")

    @Test
    fun normalizeBasics() {
        assertEquals("\u00e9", nfc("e\u0301"))
        assertEquals("e\u0301", nfd("\u00e9"))
        assertEquals("abc", nfc("abc"))
        // canonical ordering: dot below (220) before dot above (230)
        assertEquals("q\u0323\u0307", nfd("q\u0307\u0323"))
        assertEquals("\u1e0d\u0307", nfc("d\u0307\u0323"))
        // singleton / composition exclusions
        assertEquals("\u212b".let { "A\u030a" }, nfd("\u212b"))
        assertEquals("\u00c5", nfc("\u212b"))
        assertEquals("\u2126".let { "\u03a9" }, nfc("\u2126"))
        assertEquals("\u0915\u093c", nfc("\u0958")) // excluded composite stays decomposed
        // compatibility
        assertEquals("fi", nfkc("\ufb01"))
        assertEquals("2", nfkd("\u00b2"))
        assertEquals("\u00b2", nfc("\u00b2"))
        assertEquals(" \u0308", nfkd("\u00a8"))
        assertEquals("\u1e9b\u0323".let { "\u1e69" }, nfkc("\u1e9b\u0323"))
        assertEquals("\u1e9b\u0323", nfc("\u1e9b\u0323"))
        assertEquals("\u017f\u0323\u0307", nfd("\u1e9b\u0323"))
    }

    @Test
    fun normalizeHangulAndSupplementary() {
        assertEquals("\u1100\u1161\u11a8", nfd("\uac01"))
        assertEquals("\uac01", nfc("\u1100\u1161\u11a8"))
        assertEquals("\uac00\u11a8".let { "\uac01" }, nfc("\uac00\u11a8"))
        assertEquals("\u1100\u1161", nfd("\uac00"))
        // U+1D15E MUSICAL SYMBOL HALF NOTE = 1D157 1D165 (excluded from composition)
        assertEquals("\ud834\udd57\ud834\udd65", nfc("\ud834\udd5e"))
        // U+2F800 CJK compatibility ideograph -> U+4E3D
        assertEquals("\u4e3d", nfc("\ud87e\udc00"))
        // lone surrogates pass through
        assertEquals("a\ud800b\udc00", nfc("a\ud800b\udc00"))
        assertEquals("", nfkc(""))
    }

    @Test
    fun normalizeLeadingNonStarterAndBlocking() {
        assertEquals("\u0301e", nfc("\u0301e"))
        // a\u0328\u0301 : ogonek (202) then acute (230) -> a-ogonek composes, acute stays
        assertEquals("\u0105\u0301", nfc("a\u0301\u0328"))
        // blocked by an intervening mark of the same class
        assertEquals("a\u0301\u0301", nfd("a\u0301\u0301"))
        assertEquals("\u00e1\u0301", nfc("a\u0301\u0301"))
    }
}
