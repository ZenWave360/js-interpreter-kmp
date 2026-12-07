package com.asyncapi.kmp.jsinterpreter.parser

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NodeTest {

    private val tokens = JsLexer.tokenize("a + b /* c */\n  * d")

    private fun leaf(i: Int) = Node(tokens[i])

    private fun tree(): Node {
        // EXPR(a, PLUS-expr(+, b), STAR-expr(*, d))
        val root = Node(NodeType.EXPR)
        root.add(leaf(0))
        val add = Node(NodeType.MATH_ADD_EXPR)
        add.add(leaf(1))
        add.add(leaf(2))
        root.add(add)
        val mul = Node(NodeType.MATH_MUL_EXPR)
        mul.add(leaf(3))
        mul.add(leaf(4))
        root.add(mul)
        return root
    }

    @Test
    fun `token node`() {
        val n = leaf(0)
        assertTrue(n.isToken)
        assertEquals(NodeType.TOKEN, n.type)
        assertEquals("a", n.text)
        assertEquals("a", n.toString())
        assertSame(n.token, n.firstToken)
        assertSame(n.token, n.lastToken)
        assertEquals(0, n.size)
        assertTrue(n.isEmpty())
        assertTrue(leaf(tokens.size - 1).isEof)
    }

    @Test
    fun `empty inner node`() {
        val n = Node(NodeType.BLOCK)
        assertTrue(n.isEmpty())
        assertSame(Token.EMPTY, n.firstToken)
        assertSame(Token.EMPTY, n.lastToken)
        assertEquals("", n.text)
        assertFailsWith<NoSuchElementException> { n.first() }
        assertFailsWith<NoSuchElementException> { n.last() }
        assertFailsWith<NoSuchElementException> { n.removeFirst() }
        assertFailsWith<IndexOutOfBoundsException> { n[0] }
    }

    @Test
    fun `children, parent, text`() {
        val t = tree()
        assertEquals(3, t.size)
        assertEquals("a", t.first().text)
        assertEquals("*d", t.last().text)
        assertEquals("a+b*d", t.text)
        assertEquals("a", t.firstToken.text)
        assertEquals("d", t.lastToken.text)
        assertSame(t, t[1].parent)
        assertNull(t.parent)
        assertEquals("a + b /* c */\n  * d", t.textIncludingWhitespace)
        assertEquals("[EXPR] a + b /* c */\n  * d", t.toString())
    }

    @Test
    fun `single child text and cache`() {
        val n = Node(NodeType.REF_EXPR)
        n.add(leaf(0))
        assertEquals("a", n.text)
        assertSame(n.text, n.text)
    }

    @Test
    fun `addFirst and removeFirst`() {
        val n = Node(NodeType.EXPR)
        n.add(leaf(2))
        n.addFirst(leaf(0))
        assertEquals("ab", n.text)
        assertEquals("a", n.removeFirst().text)
        assertEquals(1, n.size)
        assertEquals("b", n.first().text)
    }

    @Test
    fun `grows past expected capacity`() {
        val n = Node(NodeType.EXPR) // capacity 1
        repeat(20) { n.add(leaf(0)) }
        assertEquals(20, n.size)
        val tok = Node(NodeType.BLOCK)
        tok.add(leaf(0))
        assertEquals(1, tok.size)
    }

    @Test
    fun `findFirstChild by node type is depth first and excludes self`() {
        val t = tree()
        assertSame(t[1], t.findFirstChild(NodeType.MATH_ADD_EXPR))
        assertNull(t.findFirstChild(NodeType.EXPR))
        assertNull(t.findFirstChild(NodeType.IF_STMT))
        val outer = Node(NodeType.PROGRAM).also { it.add(t) }
        assertSame(t, outer.findFirstChild(NodeType.EXPR))
        assertSame(t[1], outer.findFirstChild(NodeType.MATH_ADD_EXPR))
    }

    @Test
    fun `findFirstChild by token type`() {
        val t = tree()
        assertEquals("+", assertNotNull(t.findFirstChild(TokenType.PLUS)).text)
        assertEquals("a", assertNotNull(t.findFirstChild(TokenType.IDENT)).text)
        assertNull(t.findFirstChild(TokenType.MINUS))
    }

    @Test
    fun `findFirstChild EOF ignores inner nodes (Q204)`() {
        val t = tree()
        assertNull(t.findFirstChild(TokenType.EOF))
        t.add(leaf(tokens.size - 1))
        assertTrue(assertNotNull(t.findFirstChild(TokenType.EOF)).isEof)
    }

    @Test
    fun `findAll and findImmediateChildren`() {
        val outer = Node(NodeType.PROGRAM)
        val a = tree()
        val b = tree()
        outer.add(a)
        outer.add(b)
        assertEquals(2, outer.findAll(NodeType.EXPR).size)
        assertEquals(2, outer.findAll(NodeType.MATH_MUL_EXPR).size)
        assertEquals(2, outer.findImmediateChildren(NodeType.EXPR).size)
        assertEquals(0, outer.findImmediateChildren(NodeType.MATH_MUL_EXPR).size)
        assertEquals(0, outer.findAll(NodeType.FOR_STMT).size)
    }

    @Test
    fun `findChildren by token`() {
        val t = tree()
        assertEquals(listOf("a"), t.findChildren(TokenType.IDENT).take(1).map { it.text })
        assertEquals(3, t.findChildren(TokenType.IDENT).size)
        assertEquals(listOf("+"), t.findChildren(TokenType.PLUS).map { it.text })
    }

    @Test
    fun `findParent`() {
        val outer = Node(NodeType.PROGRAM)
        val t = tree()
        outer.add(t)
        val plus = t[1][0]
        assertSame(t[1], plus.findParent(NodeType.MATH_ADD_EXPR))
        assertSame(t, plus.findParent(NodeType.EXPR))
        assertSame(outer, plus.findParent(NodeType.PROGRAM))
        assertNull(plus.findParent(NodeType.IF_STMT))
    }

    @Test
    fun `toStringError`() {
        val t = tree()
        assertEquals("boom\n    at <eval>:1:1", t.toStringError("boom"))
        assertEquals("boom", Node(NodeType.BLOCK).toStringError("boom"))
        val named = Source("x y", "f.js")
        val n = Node(JsLexer.tokenize(named)[1])
        assertEquals("m\n    at f.js:1:3", n.toStringError("m"))
    }

    @Test
    fun `slot and meta default`() {
        val n = Node(NodeType.PROGRAM)
        assertEquals(-1, n.slot)
        assertNull(n.meta)
        n.meta = "x"
        n.slot = 3
        assertEquals(3, n.slot)
    }

    @Test
    fun `node type expected children`() {
        assertEquals(0, NodeType.TOKEN.expectedChildren)
        assertEquals(1, NodeType.EXPR.expectedChildren)
        assertEquals(9, NodeType.FOR_STMT.expectedChildren)
        assertEquals(4, NodeType.IF_STMT.expectedChildren)
        assertTrue(NodeType.entries.all { it.expectedChildren >= 0 })
    }
}
