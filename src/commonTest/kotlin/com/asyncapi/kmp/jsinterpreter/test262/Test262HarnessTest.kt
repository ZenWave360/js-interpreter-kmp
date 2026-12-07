package com.asyncapi.kmp.jsinterpreter.test262

import com.asyncapi.kmp.jsinterpreter.testing.TestPaths
import com.asyncapi.kmp.jsinterpreter.testing.readTextFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runner plumbing (no test262 checkout needed). */
class Test262HarnessTest {
    @Test
    fun `parses flow lists and negative`() {
        val meta = Test262Metadata.parse(
            """
            // Copyright
            /*---
            esid: sec-x
            description: >
              multi line: with colon
            info: |
              flags: [ignored]
            includes: [compareArray.js, propertyHelper.js]
            flags: [onlyStrict]
            features: [Symbol, "class"]
            negative:
              phase: parse
              type: SyntaxError
            ---*/
            ${'$'}DONOTEVALUATE();
            """.trimIndent(),
        )
        assertEquals(listOf("compareArray.js", "propertyHelper.js"), meta.includes)
        assertEquals(listOf("onlyStrict"), meta.flags)
        assertEquals(listOf("Symbol", "class"), meta.features)
        assertEquals("parse", meta.negative?.phase)
        assertEquals("SyntaxError", meta.negative?.type)
        assertTrue(meta.onlyStrict)
    }

    @Test
    fun `parses block lists and missing frontmatter`() {
        val meta = Test262Metadata.parse("/*---\nincludes:\n  - a.js\n  - 'b.js'\nflags: [raw]\n---*/\n")
        assertEquals(listOf("a.js", "b.js"), meta.includes)
        assertTrue(meta.raw)
        assertNull(meta.negative)
        assertEquals(emptyList(), Test262Metadata.parse("var x;").flags)
    }

    @Test
    fun `builds script with strict prefix, harness and includes`() {
        val harness = { name: String -> "/*$name*/" }
        val strict = Test262Metadata.parse("/*---\nflags: [onlyStrict]\nincludes: [x.js]\n---*/")
        assertEquals("\"use strict\";\n/*assert.js*/\n/*sta.js*/\n/*x.js*/\nT", Test262Runner.buildScript(strict, "T", harness))
        val raw = Test262Metadata.parse("/*---\nflags: [raw]\n---*/")
        assertEquals("T", Test262Runner.buildScript(raw, "T", harness))
    }

    @Test
    fun `subset rules`() {
        val subset = Test262Subset.parse(
            """
            # comment
            dir test/language/expressions/
            skip-path test/language/**/class/** | r1
            skip-path test/language/expressions/async-*/** | r2
            skip-feature generators | r3
            skip-flag module | r4
            skip-include asyncHelpers.js | r5
            """.trimIndent(),
        )
        assertEquals(listOf("test/language/expressions"), subset.dirs)
        assertEquals("r1", subset.pathSkip("test/language/expressions/class/a.js"))
        assertEquals("r2", subset.pathSkip("test/language/expressions/async-arrow-function/b/c.js"))
        assertNull(subset.pathSkip("test/language/expressions/classic.js"))
        assertNull(subset.pathSkip("test/language/expressions/async.js"))
        val meta = Test262Metadata.parse("/*---\nfeatures: [generators]\n---*/")
        assertEquals("feature generators: r3", subset.metadataSkip(meta))
        assertNull(subset.metadataSkip(Test262Metadata.parse("/*---\nfeatures: [let]\n---*/")))
        assertFailsWith<IllegalArgumentException> { Test262Subset.parse("skip-feature x") }
    }

    @Test
    fun `pinned subset file parses`() {
        val subset = Test262Subset.parse(readTextFile(TestPaths.TEST262_SUBSET))
        assertTrue(subset.dirs.isNotEmpty())
        assertTrue(subset.dirs.all { it.startsWith("test/") })
    }
}
