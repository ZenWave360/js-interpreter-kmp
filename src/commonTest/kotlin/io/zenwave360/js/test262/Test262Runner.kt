// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.test262

import io.zenwave360.js.testing.isDirectory
import io.zenwave360.js.testing.listFiles
import io.zenwave360.js.testing.readTextFile

/** KNOWN = a FAIL listed as `known-fail`; XPASS = a PASS listed as `known-fail` (the entry is stale). */
internal enum class Outcome { PASS, FAIL, SKIP, KNOWN, XPASS }

internal class Test262Result(val path: String, val outcome: Outcome, val detail: String = "")

/**
 * Runs the pinned [subset] of the test262 checkout at [root], per `INTERPRETING.md`, with deviations:
 * each test runs once (strict only for `onlyStrict`, like upstream; `noStrict`/default non-strict),
 * negative tests check the error name only (not the phase; parse-phase tests call `$DONOTEVALUATE()`).
 *
 * [evaluate] runs a whole script in a fresh realm (second argument: the test is listed `slow`); [errorName] maps what it throws to the JS error name.
 *
 * Upstream: karate-v2 `karate-js-test262/src/main/java/io/karatelabs/js/test262/Test262Runner.java`
 */
internal class Test262Runner(
    private val root: String,
    private val subset: Test262Subset,
    private val evaluate: (String, Boolean) -> Unit,
    private val errorName: (Throwable) -> String?,
    private val errorMessage: (Throwable) -> String? = { it.message },
    /** Platform for `known-fail@<platform>` rules (`jvm`, `js`). */
    private val platform: String = "",
) {
    private val harnessCache = mutableMapOf<String, String>()

    /** Test paths (relative to [root]) selected by the subset dirs and path rules, under [filter] (path prefix). */
    fun collect(filter: String = ""): List<String> {
        val out = mutableListOf<String>()
        for (dir in subset.dirs) {
            if (filter.isNotEmpty() && !dir.startsWith(filter) && !filter.startsWith(dir)) continue
            walk(dir, out)
        }
        return out.filter { it.startsWith(filter) && subset.pathSkip(it, platform) == null }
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
        val r = runOne(path)
        val known = subset.knownFail(path, platform) ?: return r
        return when (r.outcome) {
            Outcome.FAIL -> Test262Result(path, Outcome.KNOWN, "$known: ${r.detail}")
            Outcome.PASS -> Test262Result(path, Outcome.XPASS, "listed as known-fail ($known) but passes: remove the entry")
            else -> r
        }
    }

    private fun runOne(path: String): Test262Result {
        val source = readTextFile("$root/$path")
        val meta = Test262Metadata.parse(source)
        subset.metadataSkip(meta)?.let { return Test262Result(path, Outcome.SKIP, it) }
        val script = buildScript(meta, source, ::harness)
        val negative = meta.negative
        return try {
            evaluate(script, subset.isSlow(path))
            if (negative == null) {
                Test262Result(path, Outcome.PASS)
            } else {
                Test262Result(path, Outcome.FAIL, "expected ${negative.type} (${negative.phase}), completed normally")
            }
        } catch (e: NotImplementedError) {
            Test262Result(path, Outcome.FAIL, "engine: ${e.message}")
        } catch (e: Throwable) {
            val name = errorName(e)
            val message = oneLine(errorMessage(e) ?: e.message ?: "")
            val unsupported = when (name) {
                "SyntaxError" -> subset.unsupportedSkip(message)?.let { "unsupported syntax: $it" }
                "ReferenceError" -> subset.missingGlobalSkip(message)?.let { "missing global: $it" }
                else -> null
            }
            when {
                negative != null && name == negative.type -> Test262Result(path, Outcome.PASS)
                unsupported != null -> Test262Result(path, Outcome.SKIP, unsupported)
                name == null -> Test262Result(path, Outcome.FAIL, "host error: ${e::class.simpleName}: ${oneLine(e.message ?: "")}")
                else -> Test262Result(path, Outcome.FAIL, "$name: $message")
            }
        }
    }

    private fun harness(name: String): String = harnessCache.getOrPut(name) { readTextFile("$root/harness/$name") }

    companion object {
        private fun oneLine(s: String): String = s.replace(Regex("\\s+"), " ").trim().take(300)

        /**
         * Host-defined `$262` (`INTERPRETING.md` § Host-Defined Functions), the part a single-realm sandboxed
         * engine can offer: `global`, `evalScript` (as an indirect eval). No `createRealm`, `detachArrayBuffer`,
         * `gc`, `agent` (their tests are skipped by feature).
         */
        const val HOST_262 = "Object.defineProperty(this, '\$262', { configurable: true, writable: true, value: " +
            "{ global: this, evalScript: function (src) { return (0, eval)(src); } } });"

        /** Host-defined `print` (async tests report through it; a no-op here). */
        const val HOST_PRINT = "Object.defineProperty(this, 'print', { configurable: true, writable: true, value: function () {} });"

        /** Harness files every non-raw test gets (`INTERPRETING.md` § Test Files). */
        val DEFAULT_INCLUDES = listOf("assert.js", "sta.js")

        /** Script for one test: [`"use strict";`] + harness + `includes` + test source; `raw` = source as is. */
        fun buildScript(meta: Test262Metadata, source: String, harness: (String) -> String): String {
            if (meta.raw) return source
            val sb = StringBuilder()
            if (meta.onlyStrict) sb.append("\"use strict\";\n")
            for (name in (DEFAULT_INCLUDES + meta.includes).distinct()) sb.append(harness(name)).append('\n')
            if (source.contains("\$262")) sb.append(HOST_262).append('\n')
            if (source.contains("print")) sb.append(HOST_PRINT).append('\n')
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
