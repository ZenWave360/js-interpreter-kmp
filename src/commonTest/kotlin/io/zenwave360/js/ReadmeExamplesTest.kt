// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

import kotlin.test.Test
import kotlin.test.assertEquals

/** J.021: the Kotlin snippet of README.md. */
class ReadmeExamplesTest {
    @Test
    fun kotlinUsage() {
        val engine = JsEngine()
        engine.maxSteps = 100_000
        engine.timeoutMillis = 2_000
        val lines = ArrayList<String>()
        engine.logger = JsLogger { lines.add(it) }
        val model = mapOf("name" to "Order", "items" to listOf("a", "b"))
        engine.put("model", model)
        engine.put("twice", JsHostFunction { args -> (args[0] as Number).toInt() * 2 })
        assertEquals(10, engine.eval("model.items.length + twice(4)"))
        engine.eval("function cap(s, options) { return s.toUpperCase() + options.hash.suffix; }", "helpers.js")
        assertEquals(listOf("cap"), engine.functionNames())
        assertEquals("AB!", engine.callHelper("cap", "ab", mapOf("hash" to mapOf("suffix" to "!"))))
        assertEquals("AB?", engine.call("cap", "ab", mapOf("hash" to mapOf("suffix" to "?"))))
        assertEquals(model, engine.get("model"))
        engine.eval("console.log('x')")
        assertEquals(listOf("x"), lines)

        val options = mapOf("hash" to emptyMap<String, Any?>())
        engine.eval("function fullName(options) { return this.first + ' ' + this.last; }")
        assertEquals("Ada Lovelace", engine.callHelperWithThis("fullName", mapOf("first" to "Ada", "last" to "Lovelace"), options))
        engine.eval("function rows() { return [{ id: 1 }, { id: 2 }]; }")
        assertEquals(listOf(mapOf("id" to 1), mapOf("id" to 2)), engine.callRaw("rows"))
    }
}
