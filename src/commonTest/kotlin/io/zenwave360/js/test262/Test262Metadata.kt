// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.test262

/** `negative:` frontmatter: the test must throw [type] in [phase] (`parse`, `resolution`, `runtime`). */
internal class Negative(val phase: String, val type: String)

/**
 * test262 frontmatter (`/*--- ... ---*/`, YAML subset): only the keys the runner needs.
 * Spec: test262 `INTERPRETING.md` § Metadata.
 *
 * Upstream: karate-v2 `karate-js-test262/src/main/java/io/karatelabs/js/test262/Test262Metadata.java`
 */
internal class Test262Metadata(
    val includes: List<String>,
    val flags: List<String>,
    val features: List<String>,
    val negative: Negative?,
) {
    val onlyStrict: Boolean get() = "onlyStrict" in flags
    val raw: Boolean get() = "raw" in flags

    companion object {
        private const val START = "/*---"
        private const val END = "---*/"

        /** Parses the frontmatter of test [source]; empty metadata if there is none. */
        fun parse(source: String): Test262Metadata {
            val start = source.indexOf(START)
            val end = if (start < 0) -1 else source.indexOf(END, start + START.length)
            if (start < 0 || end < 0) return Test262Metadata(emptyList(), emptyList(), emptyList(), null)
            val yaml = source.substring(start + START.length, end).replace("\r\n", "\n").replace('\r', '\n')
            return parseYaml(yaml.split('\n'))
        }

        private fun parseYaml(lines: List<String>): Test262Metadata {
            val lists = mutableMapOf<String, List<String>>()
            var negative: Negative? = null
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                i++
                if (line.isBlank() || line[0].isWhitespace() || line.trimStart().startsWith("#")) continue
                val colon = line.indexOf(':')
                if (colon < 0) continue
                val key = line.substring(0, colon).trim()
                var value = line.substring(colon + 1).trim()
                // Indented continuation lines (block lists, maps, `|`/`>` scalars).
                val block = mutableListOf<String>()
                while (i < lines.size && (lines[i].isBlank() || lines[i][0].isWhitespace())) {
                    if (lines[i].isNotBlank()) block += lines[i].trim()
                    i++
                }
                when (key) {
                    "includes", "flags", "features" -> {
                        if (value.startsWith("[") && !value.endsWith("]")) {
                            value = (listOf(value) + block).joinToString(" ")
                        }
                        lists[key] = if (value.startsWith("[")) flowList(value) else blockList(block)
                    }
                    "negative" -> {
                        val map = block.mapNotNull { entry ->
                            val c = entry.indexOf(':')
                            if (c < 0) null else entry.substring(0, c).trim() to unquote(entry.substring(c + 1).trim())
                        }.toMap()
                        negative = Negative(phase = map["phase"].orEmpty(), type = map["type"].orEmpty())
                    }
                }
            }
            return Test262Metadata(
                includes = lists["includes"].orEmpty(),
                flags = lists["flags"].orEmpty(),
                features = lists["features"].orEmpty(),
                negative = negative,
            )
        }

        private fun flowList(value: String): List<String> =
            value.removePrefix("[").substringBefore("]").split(',').map { unquote(it.trim()) }.filter { it.isNotEmpty() }

        private fun blockList(block: List<String>): List<String> =
            block.filter { it.startsWith("-") }.map { unquote(it.removePrefix("-").trim()) }.filter { it.isNotEmpty() }

        private fun unquote(s: String): String {
            val t = s.substringBefore(" #").trim()
            return if (t.length >= 2 && (t[0] == '"' || t[0] == '\'') && t.last() == t[0]) t.substring(1, t.length - 1) else t
        }
    }
}
