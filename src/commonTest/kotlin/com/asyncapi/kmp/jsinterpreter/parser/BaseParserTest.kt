package com.asyncapi.kmp.jsinterpreter.parser

import com.asyncapi.kmp.jsinterpreter.parser.TokenType.COMMA
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.EOF
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.IDENT
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.L_PAREN
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.PLUS
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.R_PAREN
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.SEMI
import com.asyncapi.kmp.jsinterpreter.parser.TokenType.STAR
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BaseParserTest {

    // --- enter / exit

    @Test
    fun `enter consumes, exit attaches to parent`() {
        val p = TestParser("a b")
        assertTrue(p.doEnter(NodeType.STATEMENT, IDENT))
        assertEquals(1, p.cursor)
        assertTrue(p.doExit())
        assertEquals(1, p.root.size)
        assertEquals(NodeType.STATEMENT, p.root[0].type)
        assertEquals("a", p.root[0].text)
    }

    @Test
    fun `enter returns false without side effects when token differs`() {
        val p = TestParser("a")
        assertFalse(p.doEnter(NodeType.STATEMENT, COMMA))
        assertEquals(0, p.cursor)
        assertFalse(p.doEnter(NodeType.STATEMENT, tokenSetOf(COMMA, SEMI)))
        assertFalse(p.doEnterIf(NodeType.STATEMENT, tokenSetOf(COMMA)))
        assertEquals(0, p.root.size)
        assertSame(p.root, p.root) // root is still the open node
    }

    @Test
    fun `enterIf with null opens without consuming`() {
        val p = TestParser("a")
        assertTrue(p.doEnterIf(NodeType.EXPR, null))
        assertEquals(0, p.cursor)
        p.doConsumeNext()
        assertTrue(p.doExit())
        assertEquals("a", p.root[0].text)
    }

    @Test
    fun `enter with token set`() {
        val p = TestParser("+ a")
        assertTrue(p.doEnter(NodeType.MATH_PRE_EXPR, tokenSetOf(PLUS, TokenType.MINUS)))
        assertTrue(p.doExit())
        assertEquals("+", p.root[0].text)
    }

    @Test
    fun `failed exit rewinds the cursor and drops the node`() {
        val p = TestParser("a b c")
        p.doEnter(NodeType.STATEMENT)
        p.doConsumeNext()
        p.doConsumeNext()
        assertEquals(2, p.cursor)
        assertFalse(p.doExit(false))
        assertEquals(0, p.cursor)
        assertEquals(0, p.root.size)
    }

    @Test
    fun `mandatory failed exit throws expected node type`() {
        val p = TestParser("a")
        p.doEnter(NodeType.IF_STMT)
        val e = assertFailsWith<ParserException> { p.doExit(false, true) }
        assertTrue(e.message!!.startsWith("expected: [IF_STMT]\n1:1 a\nparser state: "), e.message)
    }

    @Test
    fun `exit soft keeps incomplete node`() {
        val p = TestParser("a b", recovery = true)
        p.doEnter(NodeType.STATEMENT)
        p.doConsumeNext()
        assertTrue(p.doExitSoft())
        assertEquals(1, p.root.size)
    }

    @Test
    fun `shift left makes previous sibling the first child`() {
        val p = TestParser("a + b")
        p.doEnter(NodeType.EXPR)
        p.doConsumeNext() // a
        assertTrue(p.doEnter(NodeType.MATH_ADD_EXPR, PLUS))
        p.doConsumeNext() // b
        p.doExitLeft()
        assertTrue(p.doExit())
        val expr = p.root[0]
        assertEquals(1, expr.size)
        val add = expr[0]
        assertEquals(NodeType.MATH_ADD_EXPR, add.type)
        assertEquals(listOf("a", "+", "b"), (0 until add.size).map { add[it].text })
    }

    @Test
    fun `shift right regroups same-typed previous sibling`() {
        // a ** b ** c  ->  a ** (b ** c)
        val p = TestParser("a ** b ** c")
        p.doEnter(NodeType.EXPR)
        p.doConsumeNext() // a
        p.doEnter(NodeType.MATH_EXP_EXPR, TokenType.STAR_STAR)
        p.doConsumeNext() // b
        p.doExitRight() // parent first child (a) -> node(a, **, b)
        p.doEnter(NodeType.MATH_EXP_EXPR, TokenType.STAR_STAR)
        p.doConsumeNext() // c
        p.doExitRight()
        p.doExit()
        val top = p.root[0][0]
        assertEquals(NodeType.MATH_EXP_EXPR, top.type)
        assertEquals("a", top[0].text)
        assertEquals("**", top[1].text)
        val rhs = top[2]
        assertEquals(NodeType.MATH_EXP_EXPR, rhs.type)
        assertEquals("b**c", rhs.text)
    }

    @Test
    fun `shift right with different previous type nests it first`() {
        val p = TestParser("a ** b")
        p.doEnter(NodeType.EXPR)
        p.doConsumeNext()
        p.doEnter(NodeType.MATH_EXP_EXPR, TokenType.STAR_STAR)
        p.doConsumeNext()
        p.doExitRight()
        p.doExit()
        val e = p.root[0][0]
        assertEquals(NodeType.MATH_EXP_EXPR, e.type)
        assertEquals("a**b", e.text)
    }

    @Test
    fun `isCallerType and markerNode`() {
        val p = TestParser("a")
        assertFalse(p.doIsCallerType(NodeType.ROOT))
        p.doEnter(NodeType.PROGRAM)
        assertTrue(p.doIsCallerType(NodeType.ROOT))
        p.doEnter(NodeType.STATEMENT)
        assertTrue(p.doIsCallerType(NodeType.PROGRAM))
        assertEquals(NodeType.STATEMENT, p.root.type)
    }

    @Test
    fun `nesting depth beyond upstream cap works, then too much recursion (Q205)`() {
        val p = TestParser("a")
        repeat(1000) { p.doEnter(NodeType.EXPR) }
        val e = assertFailsWith<ParserException> { repeat(100) { p.doEnter(NodeType.EXPR) } }
        assertEquals("too much recursion", e.message)
    }

    // --- cursor

    @Test
    fun `consume and peek`() {
        val p = TestParser("f(a)")
        assertEquals(IDENT, p.doPeek())
        assertTrue(p.doConsumeIf(IDENT))
        assertFalse(p.doConsumeIf(IDENT))
        p.doConsume(L_PAREN)
        assertTrue(p.doPeekAnyOf(tokenSetOf(IDENT)))
        assertTrue(p.doAnyOf(tokenSetOf(COMMA, IDENT)))
        assertFalse(p.doAnyOf(tokenSetOf(COMMA, IDENT)))
        assertEquals(IDENT, p.doLastConsumed())
        assertEquals("a", p.doLastConsumedText())
        p.doConsume(R_PAREN)
        assertEquals(EOF, p.doPeek())
        p.doConsumeNext() // EOF
        assertEquals(TokenType.EOF, p.doPeek()) // past the end: Token.EMPTY is EOF
    }

    @Test
    fun `consume failure throws with position state`() {
        val p = TestParser("f(a)")
        p.doConsume(IDENT)
        val e = assertFailsWith<ParserException> { p.doConsume(COMMA) }
        assertEquals(
            "expected: [COMMA]\n1:2 (\nparser state: | f >>( a ) _EOF_ |\ncurrent node: [ROOT]",
            e.message,
        )
    }

    @Test
    fun `state display shows enclosing nodes`() {
        val p = TestParser("a b")
        p.doEnter(NodeType.PROGRAM)
        p.doEnter(NodeType.STATEMENT)
        p.doEnter(NodeType.EXPR)
        val e = assertFailsWith<ParserException> { p.doConsume(COMMA) }
        assertTrue(e.message!!.endsWith("current node: PROGRAM >> STATEMENT >> [EXPR]"), e.message)
    }

    // --- line terminators / ASI

    private fun noLt(text: String, consume: Int = 1): Boolean {
        val p = TestParser(text)
        p.doEnter(NodeType.STATEMENT)
        repeat(consume) { p.doConsumeNext() }
        return p.doNoLineTerminatorBefore()
    }

    @Test
    fun `noLineTerminatorBefore`() {
        assertTrue(noLt("return 42"))
        assertFalse(noLt("return\n42"))
        assertFalse(noLt("return\r42"))
        assertFalse(noLt("return\r\n42"))
        assertFalse(noLt("return\u202842"))
        assertFalse(noLt("return\u202942"))
        assertTrue(noLt("return\u000B42")) // vertical tab is not a LineTerminator
        assertFalse(noLt("return /* a\nb */ 42")) // newline inside a block comment terminates
        assertTrue(noLt("return /* ab */ 42"))
        assertFalse(noLt("return // c\n42"))
        assertTrue(noLt("return")) // nothing follows but EOF: EOF is a real token here, same line
    }

    @Test
    fun `noLineTerminatorBefore after a whole expression (postfix)`() {
        val p = TestParser("a.b\n++c")
        p.doEnter(NodeType.EXPR)
        p.doEnter(NodeType.REF_DOT_EXPR)
        p.doConsumeNext(); p.doConsumeNext(); p.doConsumeNext()
        p.doExit()
        // current node EXPR; its last token is `b`
        assertFalse(p.doNoLineTerminatorBefore())
    }

    @Test
    fun `lineTerminatorFollows`() {
        val tokens = JsLexer.tokenize("a\nb c")
        assertTrue(BaseParser.lineTerminatorFollows(tokens[0]))
        assertFalse(BaseParser.lineTerminatorFollows(tokens[1]))
        assertFalse(BaseParser.lineTerminatorFollows(tokens.last())) // EOF has no next
    }

    @Test
    fun `lineTerminatorBetween is independent of line numbers`() {
        // lone CR / U+2028 do not all bump a counter in other implementations; the source scan sees them
        for (nl in listOf("\n", "\r", "\u2028", "\u2029")) {
            val t = JsLexer.tokenize("a${nl}b")
            assertTrue(BaseParser.lineTerminatorBetween(t[0], t[1]))
        }
        val many = JsLexer.tokenize("a" + "\n".repeat(40000) + "b")
        assertTrue(BaseParser.lineTerminatorBetween(many[0], many[1]))
        val same = JsLexer.tokenize("a b")
        assertFalse(BaseParser.lineTerminatorBetween(same[0], same[1]))
    }

    // --- errors, hints

    @Test
    fun `error message carries ASI hint`() {
        val p = TestParser("const a = 1\n[1,2].forEach(function(x){})")
        p.doEnter(NodeType.VAR_STMT)
        p.skip(6) // const a = 1 [ 1  -> cursor on ','
        val e = assertFailsWith<ParserException> { p.doConsume(TokenType.R_BRACKET) }
        assertEquals(
            "expected: [R_BRACKET]\n2:3 ,\n" +
                "parser state: | const a = 1 [ 1 >>, 2 ] . forEach ( function |\n" +
                "current node: ROOT >> [VAR_STMT]\n" +
                "hint: line 2 starts with '[' — without a ';' ending line 1 it continues that statement" +
                " (as an index); add ';' to the end of line 1 if a new statement was intended",
            e.message,
        )
    }

    @Test
    fun `error message carries stray quote hint`() {
        val p = TestParser("const s = '' x;")
        p.skip(3)
        val e = assertFailsWith<ParserException> { p.doConsume(SEMI) }
        assertTrue(
            e.message!!.endsWith(
                "\nhint: line 1 col 11: '' is an empty string followed directly by x — a doubled or stray quote?",
            ),
            e.message,
        )
    }

    @Test
    fun `error expected node types and token types format`() {
        val p = TestParser("a")
        assertEquals(
            "expected: [IF_STMT, BLOCK]\n1:1 a\nparser state: | >>a _EOF_ |\ncurrent node: [ROOT]",
            assertFailsWith<ParserException> { p.doErrorExpected(NodeType.IF_STMT, NodeType.BLOCK) }.message,
        )
        assertTrue(
            assertFailsWith<ParserException> { p.doErrorExpected(PLUS, STAR) }.message!!.startsWith("expected: [PLUS, STAR]"),
        )
    }

    // --- recovery

    @Test
    fun `recovery mode collects errors instead of throwing`() {
        val p = TestParser("a b", recovery = true)
        p.doConsume(COMMA)
        p.doError("custom")
        p.doErrorExpected(NodeType.BLOCK)
        p.doErrorExpected(PLUS)
        assertTrue(p.hasErrors)
        assertEquals(4, p.errors.size)
        assertEquals("[1:1] expected: [COMMA]", p.errors[0].toString())
        assertEquals("custom", p.errors[1].message)
        assertEquals(NodeType.BLOCK, p.errors[2].expected)
        assertEquals(null, p.errors[3].expected)
        assertEquals(1, p.errors[0].line)
        assertEquals(1, p.errors[0].column)
        assertEquals(0, p.errors[0].offset)
        assertSame(p.errors[0].token, p.errors[1].token)
    }

    @Test
    fun `no errors initially`() {
        val p = TestParser("a")
        assertFalse(p.hasErrors)
        assertTrue(p.errors.isEmpty())
    }

    @Test
    fun `consumeSoft`() {
        val rec = TestParser("a ,", recovery = true)
        assertTrue(rec.doConsumeSoft(IDENT))
        assertFalse(rec.hasErrors)
        assertTrue(rec.doConsumeSoft(PLUS)) // missing, recorded, continue
        assertEquals(1, rec.errors.size)
        val strict = TestParser("a")
        assertFailsWith<ParserException> { strict.doConsumeSoft(PLUS) }
    }

    @Test
    fun `recoverTo skips to a recovery token and guarantees progress`() {
        val p = TestParser("a b ; c ; d", recovery = true)
        assertTrue(p.doRecoverTo(SEMI))
        assertEquals(SEMI, p.doPeek())
        assertEquals(2, p.cursor)
        assertTrue(p.doRecoverTo(SEMI)) // already there: first retry is free
        assertEquals(2, p.cursor)
        // a repeat from the position recovered to last time forces one token of progress
        assertTrue(p.doRecoverTo(SEMI))
        assertEquals(4, p.cursor)
        assertTrue(p.doRecoverTo(SEMI))
        // no more `;`: runs to EOF
        assertFalse(p.doRecoverTo(SEMI))
        assertEquals(EOF, p.doPeek())
        assertFalse(p.doRecoverTo(SEMI)) // at EOF: no infinite loop
    }

    @Test
    fun `consumed nodes are tokens in order`() {
        val p = TestParser("a + b")
        p.skip(3)
        assertEquals(listOf("a", "+", "b"), p.consumedTexts())
        assertNotNull(p.root[0].token)
    }
}
