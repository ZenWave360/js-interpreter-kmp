package com.asyncapi.kmp.jsinterpreter.test262

import com.asyncapi.kmp.jsinterpreter.JsEngine
import com.asyncapi.kmp.jsinterpreter.testing.TestPaths
import com.asyncapi.kmp.jsinterpreter.testing.fileExists
import com.asyncapi.kmp.jsinterpreter.testing.platformName
import com.asyncapi.kmp.jsinterpreter.testing.readTextFile
import com.asyncapi.kmp.jsinterpreter.testing.writeTextFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pinned test262 subset (D38). Off by default until J.008:
 * `./gradlew :js-interpreter-kmp:jvmTest -Ptest262 [-Ptest262.filter=test/built-ins/JSON] [-Ptest262.strict] --tests '*Test262Test*'`
 * (`jsNodeTest` for JS). Needs `sh porting/tools/fetch-upstream.sh` (or `UPSTREAM_DIR=<checkout>/.upstream`).
 * Report: `js-interpreter-kmp/build/test262/results-<platform>.txt`.
 */
class Test262Test {
    @Test
    fun test262Subset() {
        if (!TestPaths.TEST262_ENABLED) {
            println("test262 subset skipped (enable with -Ptest262, see Test262Test KDoc)")
            return
        }
        assertTrue(fileExists("${TestPaths.TEST262_DIR}/harness/assert.js"), "test262 missing at ${TestPaths.TEST262_DIR}: run sh porting/tools/fetch-upstream.sh")
        val subset = Test262Subset.parse(readTextFile(TestPaths.TEST262_SUBSET))
        val runner = Test262Runner(
            root = TestPaths.TEST262_DIR,
            subset = subset,
            evaluate = { JsEngine().eval(it) },
            errorName = JsEngine::errorName,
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
