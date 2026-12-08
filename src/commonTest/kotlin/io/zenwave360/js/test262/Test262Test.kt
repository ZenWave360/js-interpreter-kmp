package io.zenwave360.js.test262

import io.zenwave360.js.JsEngine
import io.zenwave360.js.JsException
import io.zenwave360.js.testing.TestPaths
import io.zenwave360.js.testing.fileExists
import io.zenwave360.js.testing.platformName
import io.zenwave360.js.testing.readTextFile
import io.zenwave360.js.testing.writeTextFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pinned test262 subset (D38). Off by default until J.018:
 * `./gradlew :jvmTest -Ptest262 [-Ptest262.filter=test/built-ins/JSON] [-Ptest262.strict] --tests '*Test262Test*'`
 * (`jsNodeTest` for JS). Needs `sh tools/fetch-upstream.sh` (or `UPSTREAM_DIR=<checkout>/.upstream`).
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
            // a runaway test (infinite loop) fails instead of hanging the run
            evaluate = { JsEngine().apply { timeoutMillis = 10_000 }.eval(it) },
            errorName = { (it as? JsException)?.jsErrorName },
        )
        val results = runner.collect(TestPaths.TEST262_FILTER).map(runner::run)
        val report = Test262Runner.report(results)
        val reportFile = "${TestPaths.TEST262_REPORT_DIR}/results-$platformName.txt"
        writeTextFile(reportFile, report)
        println(report.lineSequence().takeWhile { !it.startsWith("FAIL ") }.joinToString("\n"))
        println("test262 report: $reportFile")
        if (TestPaths.TEST262_STRICT) assertEquals(0, results.count { it.outcome == Outcome.FAIL }, "test262 FAILs, see $reportFile")
    }
}
