package io.zenwave360.js.test262

import io.zenwave360.js.JsEngine
import io.zenwave360.js.JsException
import io.zenwave360.js.testing.TestPaths
import io.zenwave360.js.testing.fileExists
import io.zenwave360.js.testing.platformName
import kotlinx.datetime.TimeZone
import io.zenwave360.js.testing.readTextFile
import io.zenwave360.js.testing.writeTextFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pinned test262 subset (D38), opt-in (not part of `build`):
 * `./gradlew jvmTest -Ptest262 [-Ptest262.filter=test/built-ins/JSON] [-Ptest262.strict=false] --tests io.zenwave360.js.test262.Test262Test`
 * (`jsNodeTest` for JS). Strict by default: any FAIL or XPASS (stale `known-fail`) fails the test.
 * Needs `sh tools/fetch-upstream.sh` (or `UPSTREAM_DIR=<checkout>/.upstream`).
 * Report: `build/test262/results-<platform>.txt`.
 */
class Test262Test {
    @Test
    fun test262Subset() {
        if (!TestPaths.TEST262_ENABLED) {
            println("test262 subset skipped (enable with -Ptest262, see Test262Test KDoc)")
            return
        }
        assertTrue(fileExists("${TestPaths.TEST262_DIR}/harness/assert.js"), "test262 missing at ${TestPaths.TEST262_DIR}: run sh tools/fetch-upstream.sh")
        val subset = Test262Subset.parse(readTextFile(TestPaths.TEST262_SUBSET))
        val runner = Test262Runner(
            root = TestPaths.TEST262_DIR,
            subset = subset,
            // a runaway test fails instead of hanging the run; `slow` tests (exhaustive loops) get 120 s.
            // Local time zone fixed to UTC: Date tests assume a constant offset (host zones with LMT break them).
            evaluate = { src, slow ->
                JsEngine().apply {
                    timeoutMillis = if (slow) 120_000 else 10_000
                    engine.dateZone = TimeZone.UTC
                }.eval(src)
            },
            errorName = { (it as? JsException)?.jsErrorName },
            errorMessage = { (it as? JsException)?.jsMessage ?: it.message },
            platform = platformName,
        )
        val results = runner.collect(TestPaths.TEST262_FILTER).map(runner::run)
        val report = Test262Runner.report(results)
        val reportFile = "${TestPaths.TEST262_REPORT_DIR}/results-$platformName.txt"
        writeTextFile(reportFile, report)
        println(report.lineSequence().takeWhile { !it.startsWith("FAIL ") && !it.startsWith("XPASS ") && !it.startsWith("KNOWN ") }.joinToString("\n"))
        println("test262 report: $reportFile")
        // strict: no FAIL outside the known-fail list, no stale known-fail entry (XPASS)
        if (TestPaths.TEST262_STRICT) {
            assertEquals(0, results.count { it.outcome == Outcome.FAIL || it.outcome == Outcome.XPASS }, "test262 FAIL / XPASS, see $reportFile")
        }
    }
}
