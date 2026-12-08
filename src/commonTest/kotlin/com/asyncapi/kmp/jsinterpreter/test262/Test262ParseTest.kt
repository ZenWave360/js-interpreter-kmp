package com.asyncapi.kmp.jsinterpreter.test262

import com.asyncapi.kmp.jsinterpreter.parser.JsParser
import com.asyncapi.kmp.jsinterpreter.parser.ParserException
import com.asyncapi.kmp.jsinterpreter.testing.TestPaths
import com.asyncapi.kmp.jsinterpreter.testing.fileExists
import com.asyncapi.kmp.jsinterpreter.testing.platformName
import com.asyncapi.kmp.jsinterpreter.testing.readTextFile
import com.asyncapi.kmp.jsinterpreter.testing.writeTextFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Parse-only pass over the `test/language` part of the pinned subset (J.004): positive tests must parse,
 * `negative: phase: parse` tests must fail with a [ParserException]; nothing is evaluated and no harness is
 * included. Tests without `onlyStrict`/`noStrict`/`raw` run a second time with a `"use strict"` prologue
 * (counted separately). Opt-in like [Test262Test]:
 * `./gradlew :js-interpreter-kmp:jvmTest -Ptest262 [-Ptest262.filter=test/language/statements] [-Ptest262.strict] --tests '*Test262ParseTest*'`.
 * Report: `js-interpreter-kmp/build/test262/parse-<platform>.txt`. With `-Ptest262.strict` any FAIL fails the build.
 */
class Test262ParseTest {

    private class Row(val path: String, val mode: String, val negative: Boolean, val ok: Boolean, val detail: String)

    @Test
    fun parseOnlySubset() {
        if (!TestPaths.TEST262_ENABLED) {
            println("test262 parse-only skipped (enable with -Ptest262, see Test262ParseTest KDoc)")
            return
        }
        assertTrue(fileExists("${TestPaths.TEST262_DIR}/harness/assert.js"), "test262 missing at ${TestPaths.TEST262_DIR}")
        val subset = Test262Subset.parse(readTextFile(TestPaths.TEST262_SUBSET))
        val runner = Test262Runner(TestPaths.TEST262_DIR, subset, evaluate = {}, errorName = { null })
        val filter = TestPaths.TEST262_FILTER.ifEmpty { "test/language" }
        val rows = ArrayList<Row>()
        var skipped = 0
        for (path in runner.collect(filter)) {
            if (!path.startsWith("test/language")) continue
            val source = readTextFile("${TestPaths.TEST262_DIR}/$path")
            val meta = Test262Metadata.parse(source)
            if (subset.metadataSkip(meta) != null) {
                skipped++
                continue
            }
            val negative = meta.negative?.phase == "parse"
            val bothModes = !meta.raw && !meta.onlyStrict && "noStrict" !in meta.flags
            val primary = if (meta.onlyStrict) STRICT + source else source
            rows += attempt(path, if (meta.onlyStrict) "strict" else "sloppy", negative, primary)
            if (bothModes) rows += attempt(path, "strict", negative, STRICT + source)
        }
        val report = report(rows, skipped)
        writeTextFile("${TestPaths.TEST262_REPORT_DIR}/parse-$platformName.txt", report)
        println(report.lineSequence().takeWhile { !it.startsWith("FAIL ") }.joinToString("\n"))
        println("test262 parse report: ${TestPaths.TEST262_REPORT_DIR}/parse-$platformName.txt")
        if (TestPaths.TEST262_STRICT) assertEquals(0, rows.count { !it.ok }, "parse-only FAILs, see the report")
    }

    private fun attempt(path: String, mode: String, negative: Boolean, script: String): Row = try {
        JsParser(script).parse()
        if (negative) Row(path, mode, true, false, "expected a parse error, parsed") else Row(path, mode, false, true, "")
    } catch (e: ParserException) {
        if (negative) Row(path, mode, true, true, "") else Row(path, mode, false, false, e.message.orEmpty().lineSequence().first())
    } catch (e: Throwable) {
        Row(path, mode, negative, false, "crash ${e::class.simpleName}: ${e.message.orEmpty().lineSequence().first()}")
    }

    private fun report(rows: List<Row>, skipped: Int): String {
        fun line(label: String, rs: List<Row>) = "$label: ${rs.count { it.ok }}/${rs.size} (${rs.count { !it.ok }} fail)"
        val sb = StringBuilder()
        sb.append("test262 parse-only (test/language, skipped by subset=$skipped)\n")
        for (mode in listOf("sloppy", "strict")) {
            val m = rows.filter { it.mode == mode }
            sb.append("  $mode positive ").append(line("", m.filter { !it.negative })).append('\n')
            sb.append("  $mode negative ").append(line("", m.filter { it.negative })).append('\n')
        }
        sb.append("  total ").append(line("", rows)).append('\n')
        rows.groupBy { it.path.split('/').take(4).joinToString("/") }.entries.sortedBy { it.key }.forEach { (dir, rs) ->
            if (rs.any { !it.ok }) sb.append("  $dir: ${rs.count { it.ok }}/${rs.size}\n")
        }
        rows.filter { !it.ok }.forEach {
            sb.append("FAIL ").append(it.path).append(" [").append(it.mode).append(if (it.negative) ", negative" else "")
                .append("] | ").append(it.detail).append('\n')
        }
        return sb.toString()
    }

    private companion object {
        const val STRICT = "\"use strict\";\n"
    }
}
