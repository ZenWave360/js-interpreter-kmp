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
    private val unsupported: List<Pair<String, String>> = emptyList(),
    private val knownFails: List<Pair<Regex, String>> = emptyList(),
    private val missingGlobals: Map<String, String> = emptyMap(),
    /** `known-fail@<platform>`: (glob, platform, reason). */
    private val platformKnownFails: List<Triple<Regex, String, String>> = emptyList(),
    private val slowPaths: List<Regex> = emptyList(),
    /** `skip-path@<platform>`: (glob, platform, reason). */
    private val platformSkipPaths: List<Triple<Regex, String, String>> = emptyList(),
) {
    /** Reason [path] is out of the subset by its path (on [platform]), or null. */
    fun pathSkip(path: String, platform: String = ""): String? =
        skipPaths.firstOrNull { it.first.matches(path) }?.second
            ?: platformSkipPaths.firstOrNull { it.second == platform && it.first.matches(path) }?.third

    /** Reason a test with [meta] is out of the subset by its frontmatter (flags, features, includes), or null. */
    fun metadataSkip(meta: Test262Metadata): String? =
        meta.flags.firstNotNullOfOrNull { skipFlags[it]?.let { r -> "flag $it: $r" } }
            ?: meta.features.firstNotNullOfOrNull { skipFeatures[it]?.let { r -> "feature $it: $r" } }
            ?: meta.includes.firstNotNullOfOrNull { skipIncludes[it]?.let { r -> "include $it: $r" } }

    /**
     * Reason a SyntaxError with [message] means the test uses syntax the engine rejects by design
     * (`skip-unsupported`, D38), or null.
     */
    fun unsupportedSkip(message: String): String? = unsupported.firstOrNull { message.contains(it.first) }?.second

    /**
     * Reason a ReferenceError with [message] (`<name> is not defined`) means the test needs an out-of-scope
     * global (`skip-missing-global`, D38) without declaring its feature, or null.
     */
    fun missingGlobalSkip(message: String): String? =
        missingGlobals[message.substringBefore(" is not defined", "").trim()]

    /** Reason [path] is an expected failure (`known-fail`), or null. */
    fun knownFail(path: String, platform: String = ""): String? =
        knownFails.firstOrNull { it.first.matches(path) }?.second
            ?: platformKnownFails.firstOrNull { it.second == platform && it.first.matches(path) }?.third

    /** True if [path] is listed `slow` (runs with the larger per-test time budget). */
    fun isSlow(path: String): Boolean = slowPaths.any { it.matches(path) }

    companion object {
        fun parse(text: String): Test262Subset {
            val dirs = mutableListOf<String>()
            val paths = mutableListOf<Pair<Regex, String>>()
            val features = mutableMapOf<String, String>()
            val flags = mutableMapOf<String, String>()
            val includes = mutableMapOf<String, String>()
            val unsupported = mutableListOf<Pair<String, String>>()
            val known = mutableListOf<Pair<Regex, String>>()
            val globals = mutableMapOf<String, String>()
            val platformKnown = mutableListOf<Triple<Regex, String, String>>()
            val slow = mutableListOf<Regex>()
            val platformSkip = mutableListOf<Triple<Regex, String, String>>()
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
                    "skip-unsupported" -> unsupported += value to reason
                    "known-fail" -> known += globToRegex(value) to reason
                    "skip-missing-global" -> globals[value] = reason
                    "slow" -> slow += globToRegex(value)
                    else -> if (kind.startsWith("known-fail@")) {
                        platformKnown += Triple(globToRegex(value), kind.substringAfter('@'), reason)
                    } else if (kind.startsWith("skip-path@")) {
                        platformSkip += Triple(globToRegex(value), kind.substringAfter('@'), reason)
                    } else { throw IllegalArgumentException("test262 subset line ${index + 1}: unknown rule '$kind'")
                    }
                }
            }
            return Test262Subset(dirs, paths, features, flags, includes, unsupported, known, globals, platformKnown, slow, platformSkip)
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
