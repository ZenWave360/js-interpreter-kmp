// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.test262

import io.zenwave360.js.testing.isDirectory
import io.zenwave360.js.testing.listFiles
import io.zenwave360.js.testing.readTextFile

internal enum class Outcome { PASS, FAIL, SKIP }

internal class Test262Result(val path: String, val outcome: Outcome, val detail: String = "")

/**
 * Runs the pinned [subset] of the test262 checkout at [root], per `INTERPRETING.md`, with deviations:
 * each test runs once (strict only for `onlyStrict`, like upstream; `noStrict`/default non-strict),
 * negative tests check the error name only (not the phase; parse-phase tests call `$DONOTEVALUATE()`).
 *
 * [evaluate] runs a whole script in a fresh realm; [errorName] maps what it throws to the JS error name.
 *
 * Upstream: karate-v2 `karate-js-test262/src/main/java/io/karatelabs/js/test262/Test262Runner.java`
 */
internal class Test262Runner(
    private val root: String,
    private val subset: Test262Subset,
    private val evaluate: (String) -> Unit,
    private val errorName: (Throwable) -> String?,
) {
    private val harnessCache = mutableMapOf<String, String>()

    /** Test paths (relative to [root]) selected by the subset dirs and path rules, under [filter] (path prefix). */
    fun collect(filter: String = ""): List<String> {
        val out = mutableListOf<String>()
        for (dir in subset.dirs) {
            if (filter.isNotEmpty() && !dir.startsWith(filter) && !filter.startsWith(dir)) continue
            walk(dir, out)
        }
        return out.filter { it.startsWith(filter) && subset.pathSkip(it) == null }
    }

    private fun walk(rel: String, out: MutableList<String>) {
        val abs = "$root/$rel"
        if (!isDirectory(abs)) {
            if (rel.endsWith(".js") && !rel.endsWith("_FIXTURE.js")) out += rel
            return
        }
        for (name in listFiles(abs)) walk("$rel/$name", out)
    }

    fun run(path: String): Test262Result {
        val source = readTextFile("$root/$path")
        val meta = Test262Metadata.parse(source)
        subset.metadataSkip(meta)?.let { return Test262Result(path, Outcome.SKIP, it) }
        val script = buildScript(meta, source, ::harness)
        val negative = meta.negative
        return try {
            evaluate(script)
            if (negative == null) {
                Test262Result(path, Outcome.PASS)
            } else {
                Test262Result(path, Outcome.FAIL, "expected ${negative.type} (${negative.phase}), completed normally")
            }
        } catch (e: NotImplementedError) {
            Test262Result(path, Outcome.FAIL, "engine: ${e.message}")
        } catch (e: Throwable) {
            val name = errorName(e)
            when {
                negative != null && name == negative.type -> Test262Result(path, Outcome.PASS)
                name == null -> Test262Result(path, Outcome.FAIL, "host error: ${e::class.simpleName}: ${e.message}")
                else -> Test262Result(path, Outcome.FAIL, "$name: ${e.message}")
            }
        }
    }

    private fun harness(name: String): String = harnessCache.getOrPut(name) { readTextFile("$root/harness/$name") }

    companion object {
        /** Harness files every non-raw test gets (`INTERPRETING.md` § Test Files). */
        val DEFAULT_INCLUDES = listOf("assert.js", "sta.js")

        /** Script for one test: [`"use strict";`] + harness + `includes` + test source; `raw` = source as is. */
        fun buildScript(meta: Test262Metadata, source: String, harness: (String) -> String): String {
            if (meta.raw) return source
            val sb = StringBuilder()
            if (meta.onlyStrict) sb.append("\"use strict\";\n")
            for (name in (DEFAULT_INCLUDES + meta.includes).distinct()) sb.append(harness(name)).append('\n')
            sb.append(source)
            return sb.toString()
        }

        /** Totals + per-directory table (3 path segments) + one line per FAIL. */
        fun report(results: List<Test262Result>): String {
            val sb = StringBuilder()
            fun counts(rs: List<Test262Result>) = Outcome.entries.joinToString(" ") { o -> "${o.name.lowercase()}=${rs.count { it.outcome == o }}" }
            sb.append("test262: total=${results.size} ").append(counts(results)).append('\n')
            results.groupBy { it.path.split('/').take(3).joinToString("/") }.entries.sortedBy { it.key }.forEach { (dir, rs) ->
                sb.append("  ").append(dir).append(": ").append(counts(rs)).append('\n')
            }
            results.filter { it.outcome == Outcome.FAIL }.forEach { sb.append("FAIL ").append(it.path).append(" | ").append(it.detail).append('\n') }
            return sb.toString()
        }
    }
}
