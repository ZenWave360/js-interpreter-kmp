// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.JsLexer
import io.zenwave360.js.parser.JsParser
import io.zenwave360.js.parser.NodeType
import io.zenwave360.js.parser.TokenType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/main/java/io/karatelabs/js/PropertyAccess.java has no unit test of its own
 * (covered by script tests). Value-level access (`getByName`/`getByIndex`/`setByName`/`setByIndex`,
 * slot helpers) is tested directly here; the node-driven entry points (`get`, `getCallable`, `set`,
 * `assign`, `compound`, `logicalCompound`, `pre/postIncDec`, `delete`) evaluate sub-expressions through
 * `Interpreter.eval` and are deferred to J.008 (script tests): optional chaining incl. `?.()`, slot
 * fast paths and TDZ, evaluation order of `a[k()] = v()`, compound/logical assignment, `++`/`--` on
 * names/properties/indices, `delete`.
 */
class PropertyAccessTest {

    private val ctx = CoreContext()

    private fun get(o: Any?, name: String, optional: Boolean = false) = PropertyAccess.getByName(o, name, optional, ctx, false)

    private fun idx(o: Any?, i: Any?, optional: Boolean = false) = PropertyAccess.getByIndex(o, i, optional, ctx, false)

    private fun set(o: Any?, name: String, v: Any?, strict: Boolean = false) {
        val c = CoreContext()
        c.strict = strict
        PropertyAccess.setByName(o, name, v, c)
    }

    private fun obj(vararg entries: Pair<String, Any?>, proto: ObjectLike? = JsObjectPrototype) = JsObject(linkedMapOf(*entries), proto)

    // ---- by name ----------------------------------------------------------------------------

    @Test
    fun `reads own and inherited data properties`() {
        val parent = obj("p" to 1)
        val child = obj("c" to 2, proto = parent)
        assertEquals(2, get(child, "c"))
        assertEquals(1, get(child, "p"))
        assertSame(Terms.UNDEFINED, get(child, "missing"))
    }

    @Test
    fun `an own null stays null, an inherited null reads as undefined`() {
        assertNull(get(obj("n" to null), "n"))
        assertSame(Terms.UNDEFINED, get(obj(proto = obj("n" to null)), "n"))
    }

    @Test
    fun `accessor getter runs with the receiver as this`() {
        val parent = JsObject()
        parent.defineOwnAccessor("self", JsCallable { c, _ -> (c as CoreContext).thisObject }, null, Attrs.DEFAULT)
        val child = JsObject(proto = parent)
        assertSame(child, get(child, "self"))
        assertSame(parent, get(parent, "self"))
    }

    @Test
    fun `reading a property of null or undefined throws unless optional`() {
        val e = assertFailsWith<JsErrorException> { get(null, "x") }
        assertEquals("TypeError", e.errorName)
        assertTrue(e.message!!.contains("null") && e.message!!.contains("'x'"))
        assertFailsWith<JsErrorException> { get(Terms.UNDEFINED, "x") }
        assertSame(Terms.UNDEFINED, get(null, "x", optional = true))
        assertSame(Terms.UNDEFINED, get(Terms.UNDEFINED, "x", optional = true))
    }

    @Test
    fun `host maps are read live`() {
        val m = mutableMapOf<String, Any?>("a" to 1, "n" to null)
        assertEquals(1, get(m, "a"))
        assertNull(get(m, "n"))
        assertSame(Terms.UNDEFINED, get(m, "missing"))
        m["late"] = 5
        assertEquals(5, get(m, "late"))
    }

    @Test
    fun `host lists and strings expose intrinsics through their object view`() {
        // `length` of a host list is a J.011 built-in; the stub JsArray exposes it
        assertEquals(2, get(JsArray(mutableListOf(1, 2)), "length"))
        assertEquals(1, get(JsArray(mutableListOf(1, 2)), "0"))
        assertSame(Terms.UNDEFINED, get(JsArray(mutableListOf(1, 2)), "5"))
    }

    @Test
    fun `primitive receivers are viewed as objects`() {
        assertSame(Terms.UNDEFINED, get("abc", "nope"))
        assertSame(Terms.UNDEFINED, get(5, "nope"))
        assertSame(Terms.UNDEFINED, get(true, "nope"))
    }

    @Test
    fun `callables resolve names through a function wrapper`() {
        val fn = JsCallable { _, _ -> 1 }
        assertSame(Terms.UNDEFINED, get(fn, "nope"))
    }

    // ---- by index ---------------------------------------------------------------------------

    @Test
    fun `dense integer index on lists, arrays and strings`() {
        val list = listOf(10, 20, null)
        assertEquals(20, idx(list, 1))
        assertEquals(20, idx(list, 1.0))
        assertNull(idx(list, 2))
        assertSame(Terms.UNDEFINED, idx(list, 3))
        assertEquals(10, idx(list, -0.0), "-0 is index 0")
        assertEquals(20, idx(JsArray(mutableListOf(10, 20)), 1))
        assertEquals("b", idx("abc", 1))
        assertSame(Terms.UNDEFINED, idx("abc", 3))
        assertEquals(20, idx(list, "1"), "string keys go through the name path")
    }

    @Test
    fun `holes read as undefined`() {
        val arr = JsArray(mutableListOf(1, JsArray.HOLE, 3))
        assertSame(Terms.UNDEFINED, idx(arr, 1))
        assertSame(Terms.UNDEFINED, idx(arr.list, 1))
    }

    @Test
    fun `non-dense numeric keys are ordinary property keys`() {
        val o = JsObject(linkedMapOf("-1" to "neg", "1.5" to "frac", "4294967294" to "big", "NaN" to "nan"))
        assertEquals("neg", idx(o, -1))
        assertEquals("frac", idx(o, 1.5))
        assertEquals("big", idx(o, 4294967294.0))
        assertEquals("nan", idx(o, Double.NaN))
        assertSame(Terms.UNDEFINED, idx(listOf(1), -1))
        assertSame(Terms.UNDEFINED, idx(listOf(1), 1.5))
    }

    @Test
    fun `indexing null and undefined`() {
        assertFailsWith<JsErrorException> { idx(null, 0) }
        assertFailsWith<JsErrorException> { idx(Terms.UNDEFINED, "a") }
        assertSame(Terms.UNDEFINED, idx(null, 0, optional = true))
        assertSame(Terms.UNDEFINED, idx(Terms.UNDEFINED, "a", optional = true))
    }

    @Test
    fun `integer index on number or boolean primitives reads undefined (Q238)`() {
        assertSame(Terms.UNDEFINED, idx(5, 0))
        assertSame(Terms.UNDEFINED, idx(true, 1))
    }

    @Test
    fun `object keys are coerced with ToPropertyKey`() {
        val o = JsObject(linkedMapOf("true" to 1, "null" to 2, "undefined" to 3, "1" to 4))
        assertEquals(1, idx(o, true))
        assertEquals(2, idx(o, null))
        assertEquals(3, idx(o, Terms.UNDEFINED))
        assertEquals(4, idx(o, "1"))
    }

    @Test
    fun `symbol keys address the symbol store`() {
        val sym = JsSymbol("s")
        val o = JsObject()
        o.defineOwnSymbol(sym, 7, Attrs.DEFAULT)
        assertEquals(7, idx(o, sym))
        assertSame(Terms.UNDEFINED, idx(o, JsSymbol("other")))
        assertSame(Terms.UNDEFINED, idx("str", sym))
        PropertyAccess.setByIndex(o, sym, 8, ctx)
        assertEquals(8, idx(o, sym))
    }

    // ---- writes -----------------------------------------------------------------------------

    @Test
    fun `writes data properties and host maps`() {
        val o = JsObject()
        set(o, "a", 1)
        assertEquals(1, get(o, "a"))
        val m = mutableMapOf<String, Any?>()
        set(m, "k", 2)
        assertEquals(2, m["k"])
    }

    @Test
    fun `an inherited setter runs instead of creating an own property`() {
        val seen = ArrayList<Any?>()
        val parent = JsObject()
        parent.defineOwnAccessor("x", null, JsCallable { c, args ->
            seen.add((c as CoreContext).thisObject)
            seen.add(args[0])
            null
        }, Attrs.DEFAULT)
        val child = JsObject(proto = parent)
        set(child, "x", 9)
        assertEquals(listOf<Any?>(child, 9), seen)
        assertFalse(child.isOwnProperty("x"))
    }

    @Test
    fun `get-only accessor drops the write (sloppy) or throws (strict)`() {
        val o = JsObject()
        o.defineOwnAccessor("x", JsCallable { _, _ -> 1 }, null, Attrs.DEFAULT)
        set(o, "x", 2)
        assertEquals(1, get(o, "x"))
        assertFailsWith<JsErrorException> { set(o, "x", 2, strict = true) }
    }

    @Test
    fun `an own data slot stops the accessor search`() {
        val parent = JsObject()
        parent.defineOwnAccessor("x", null, JsCallable { _, _ -> error("must not run") }, Attrs.DEFAULT)
        val child = JsObject(proto = parent)
        child.defineOwn("x", 1, Attrs.DEFAULT)
        set(child, "x", 2)
        assertEquals(2, get(child, "x"))
    }

    @Test
    fun `read-only data property rejects writes in strict mode only`() {
        val o = JsObject()
        o.defineOwn("x", 1, Attrs.ENUMERABLE)
        set(o, "x", 2)
        assertEquals(1, get(o, "x"))
        assertFailsWith<JsErrorException> { set(o, "x", 2, strict = true) }
    }

    @Test
    fun `setting on null or undefined throws instead of touching scope (Q238)`() {
        assertFailsWith<JsErrorException> { set(null, "x", 1) }
        assertFailsWith<JsErrorException> { set(Terms.UNDEFINED, "x", 1) }
    }

    @Test
    fun `setting on a primitive is a no-op sloppy and a TypeError strict (Q238)`() {
        set("abc", "x", 1)
        set(5, "x", 1)
        assertFailsWith<JsErrorException> { set("abc", "x", 1, strict = true) }
        assertFailsWith<JsErrorException> { set(true, "x", 1, strict = true) }
    }

    @Test
    fun `index writes extend lists`() {
        val list = mutableListOf<Any?>(1)
        PropertyAccess.setByIndex(list, 0, 9, ctx)
        PropertyAccess.setByIndex(list, 3, 7, ctx)
        assertEquals(listOf<Any?>(9, Terms.UNDEFINED, Terms.UNDEFINED, 7), list, "host lists pad with undefined")
        val arr = JsArray(mutableListOf(1))
        PropertyAccess.setByIndex(arr, 2, 5, ctx)
        assertEquals(listOf<Any?>(1, JsArray.HOLE, 5), arr.list, "arrays pad with holes")
        assertEquals(3, arr.size)
    }

    @Test
    fun `index writes with non-dense keys go to named properties`() {
        val o = JsObject()
        PropertyAccess.setByIndex(o, 1, "a", ctx)
        PropertyAccess.setByIndex(o, -1, "b", ctx)
        PropertyAccess.setByIndex(o, 1.5, "c", ctx)
        PropertyAccess.setByIndex(o, true, "d", ctx)
        assertEquals(listOf("1", "-1", "1.5", "true"), o.ownKeys())
        val m = mutableMapOf<String, Any?>()
        PropertyAccess.setByIndex(m, 2, "x", ctx)
        assertEquals("x", m["2"])
    }

    // ---- helpers ----------------------------------------------------------------------------

    @Test
    fun `slot helpers`() {
        val parent = JsObject(linkedMapOf("p" to 1))
        val child = JsObject(linkedMapOf("c" to 1), parent)
        assertNotNull(PropertyAccess.ownSlot(child, "c"))
        assertNull(PropertyAccess.ownSlot(child, "p"))
        assertNull(PropertyAccess.ownSlot(mapOf("a" to 1), "a"))
        assertNull(PropertyAccess.ownSlot(null, "a"))
        assertTrue(PropertyAccess.chainHasSlot(child, "p"))
        assertTrue(PropertyAccess.chainHasSlot(child, "c"))
        assertFalse(PropertyAccess.chainHasSlot(child, "z"))
        assertFalse(PropertyAccess.chainHasSlot(null, "z"))
        parent.put("nullish", null)
        assertTrue(PropertyAccess.chainHasSlot(child, "nullish"), "a slot holding null is still a slot")
    }

    @Test
    fun `chain root detection`() {
        val root = JsParser("a?.b.c(d.e)[f]").parse()
        val dots = root.findAll(NodeType.REF_DOT_EXPR)
        val brackets = root.findAll(NodeType.REF_BRACKET_EXPR)
        // outermost step of each chain is a root, steps that are first child of a chain step are not
        val roots = (dots + brackets).filter { PropertyAccess.isChainRoot(it) }
        val inner = (dots + brackets).filter { !PropertyAccess.isChainRoot(it) }
        assertTrue(roots.isNotEmpty() && inner.isNotEmpty())
        for (n in inner) {
            val parent = n.parent!!
            assertSame(n, parent.first())
        }
        assertTrue(PropertyAccess.isChainRoot(root))
    }

    @Test
    fun `short circuit sentinel is distinct from undefined`() {
        assertFalse(PropertyAccess.SHORT_CIRCUITED === Terms.UNDEFINED)
        assertEquals("<<short-circuited>>", PropertyAccess.SHORT_CIRCUITED.toString())
    }

    // ---- literal values (Terms.literalValue) -------------------------------------------------

    private fun firstOf(text: String, type: TokenType) = JsLexer.tokenize(text).first { it.type == type }

    @Test
    fun `literal values are memoized and unescaped`() {
        val n = firstOf("0x1F", TokenType.NUMBER)
        assertEquals(31, Terms.literalValue(n))
        assertSame(Terms.literalValue(n), Terms.literalValue(n))
        assertEquals(15, Terms.literalValue(firstOf("017", TokenType.NUMBER)))
        assertEquals(1000, Terms.literalValue(firstOf("1_000", TokenType.NUMBER)))
        assertEquals(0.5, Terms.literalValue(firstOf("0.5", TokenType.NUMBER)))
        assertEquals("a\nb", Terms.literalValue(firstOf("'a\\nb'", TokenType.S_STRING)), "Q234")
        assertEquals("a\"b", Terms.literalValue(firstOf("\"a\\\"b\"", TokenType.D_STRING)))
        assertEquals("A", Terms.literalValue(firstOf("'\\u0041'", TokenType.S_STRING)))
        assertEquals("", Terms.literalValue(firstOf("''", TokenType.S_STRING)))
        assertEquals(true, Terms.literalValue(firstOf("true", TokenType.TRUE)))
        assertEquals(false, Terms.literalValue(firstOf("false", TokenType.FALSE)))
        assertNull(Terms.literalValue(firstOf("null", TokenType.NULL)))
        assertFailsWith<JsErrorException> { Terms.literalValue(firstOf("1n", TokenType.BIGINT)) }
    }
}
