// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import io.zenwave360.js.parser.ParserException
import kotlin.test.assertTrue

/** Rows of upstream EvalTest.java enabled by J.010; the rest stay deferred in EvalTest. */
internal class EvalBuiltinsTest : EvalSupport() {

    /** A strict early error aborts at parse phase, before any evaluation. */
    private fun assertParseError(src: String) {
        assertFailsWith<ParserException> { Engine().eval(src) }
    }

    /** `.name` of the error [body] throws under `"use strict"`, or `"no-throw"`. */
    private fun strictErrName(body: String): Any? = eval("'use strict'; try { $body; 'no-throw'; } catch (e) { e.name; }")

    /** Evaluates with slot frames on and off; both results must be equal. */
    private fun evalBothSlotModes(src: String): Any? {
        val prev = SlotTable.enabled
        try {
            SlotTable.enabled = true
            val on = eval(src)
            SlotTable.enabled = false
            val off = eval(src)
            assertEquals(off, on, "slot frames on vs off differ for:\n$src")
            return on
        } finally {
            SlotTable.enabled = prev
        }
    }


    @Test
    fun symbolToStringTag() {
        // @@toStringTag (string) overrides the host-class-derived tag
        assertEquals("[object Foo]", eval(
                "var o = { [Symbol.toStringTag]: 'Foo' };" +
                        "Object.prototype.toString.call(o)"));
        // Non-string @@toStringTag is ignored — falls through to builtinTag
        assertEquals("[object Object]", eval(
                "var o = { [Symbol.toStringTag]: 42 };" +
                        "Object.prototype.toString.call(o)"));
        // Built-in tags still work when @@toStringTag is absent
        assertEquals("[object Array]", eval("Object.prototype.toString.call([])"));
        assertEquals("[object Object]", eval("Object.prototype.toString.call({})"));
        // @@toStringTag inherited via prototype chain — set on parent, read on child
        assertEquals("[object Bar]", eval(
                "var parent = { [Symbol.toStringTag]: 'Bar' };" +
                        "var child = Object.create(parent);" +
                        "Object.prototype.toString.call(child)"));
    }
}
