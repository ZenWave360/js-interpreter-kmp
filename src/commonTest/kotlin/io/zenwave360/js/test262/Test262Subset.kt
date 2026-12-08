// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.test262

/**
 * Pinned test262 subset (`test262-subset.txt`, format in its header).
 * Paths are relative to the test262 root, `/`-separated.
 *
 * Upstream: karate-v2 `karate-js-test262/src/main/java/io/karatelabs/js/test262/Expectations.java` (skip rules)
 */
internal class Test262Subset(
    val dirs: List<String>,
    private val skipPaths: List<Pair<Regex, String>>,
    private val skipFeatures: Map<String, String>,
    private val skipFlags: Map<String, String>,
    private val skipIncludes: Map<String, String>,
) {
    /** Reason [path] is out of the subset by its path, or null. */
    fun pathSkip(path: String): String? = skipPaths.firstOrNull { it.first.matches(path) }?.second

    /** Reason a test with [meta] is out of the subset by its frontmatter (flags, features, includes), or null. */
    fun metadataSkip(meta: Test262Metadata): String? =
        meta.flags.firstNotNullOfOrNull { skipFlags[it]?.let { r -> "flag $it: $r" } }
            ?: meta.features.firstNotNullOfOrNull { skipFeatures[it]?.let { r -> "feature $it: $r" } }
            ?: meta.includes.firstNotNullOfOrNull { skipIncludes[it]?.let { r -> "include $it: $r" } }

    companion object {
        fun parse(text: String): Test262Subset {
            val dirs = mutableListOf<String>()
            val paths = mutableListOf<Pair<Regex, String>>()
            val features = mutableMapOf<String, String>()
            val flags = mutableMapOf<String, String>()
            val includes = mutableMapOf<String, String>()
            text.lineSequence().forEachIndexed { index, raw ->
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) return@forEachIndexed
                val rule = line.substringBefore('|').trim()
                val reason = line.substringAfter('|', "").trim()
                val kind = rule.substringBefore(' ')
                val value = rule.substringAfter(' ', "").trim()
                require(value.isNotEmpty()) { "test262 subset line ${index + 1}: missing value: $raw" }
                require(kind == "dir" || reason.isNotEmpty()) { "test262 subset line ${index + 1}: skip without reason: $raw" }
                when (kind) {
                    "dir" -> dirs += value.trimEnd('/')
                    "skip-path" -> paths += globToRegex(value) to reason
                    "skip-feature" -> features[value] = reason
                    "skip-flag" -> flags[value] = reason
                    "skip-include" -> includes[value] = reason
                    else -> throw IllegalArgumentException("test262 subset line ${index + 1}: unknown rule '$kind'")
                }
            }
            return Test262Subset(dirs, paths, features, flags, includes)
        }

        /** `**` = any characters (also `/`), `*` = any characters within one path segment. */
        internal fun globToRegex(glob: String): Regex {
            val sb = StringBuilder()
            var i = 0
            while (i < glob.length) {
                val c = glob[i]
                when {
                    c == '*' && i + 1 < glob.length && glob[i + 1] == '*' -> {
                        sb.append(".*")
                        i++
                    }
                    c == '*' -> sb.append("[^/]*")
                    c.isLetterOrDigit() || c == '/' || c == '_' || c == '-' -> sb.append(c)
                    else -> sb.append('\\').append(c)
                }
                i++
            }
            return Regex(sb.toString())
        }
    }
}
