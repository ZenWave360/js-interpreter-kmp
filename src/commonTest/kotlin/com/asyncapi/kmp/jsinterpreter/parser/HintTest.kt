package com.asyncapi.kmp.jsinterpreter.parser

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Hints of upstream `ParserExceptionTest`, driven at token level (the full parse errors need `JsParser`, J.004). */
class HintTest {

    /** Index of the first token with [text] at or after [from]. */
    private fun index(tokens: List<Token>, text: String, from: Int = 0): Int =
        tokens.indexOfFirst { it.index >= from && it.text == text }.also { assertTrue(it >= 0, text) }

    private fun asi(text: String, failAt: String, occurrence: Int = 0): String? {
        val tokens = JsLexer.tokenize(text)
        var i = -1
        repeat(occurrence + 1) { i = tokens.indexOfFirst { t -> t.text == failAt && tokens.indexOf(t) > i } }
        return AsiHint.forFailure(tokens, i)
    }

    private fun stray(text: String, failAt: String): String? {
        val tokens = JsLexer.tokenize(text)
        return StrayQuoteHint.forFailure(tokens, tokens.indexOfFirst { it.text == failAt })
    }

    // --- AsiHint

    @Test
    fun `missing semicolon before bracket line hints at ASI`() {
        assertEquals(
            "hint: line 2 starts with '[' — without a ';' ending line 1 it continues that statement" +
                " (as an index); add ';' to the end of line 1 if a new statement was intended",
            asi("const a = 1\n[1,2].forEach(function(x){})", ","),
        )
    }

    @Test
    fun `missing semicolon before paren line hints at a call`() {
        assertEquals(
            "hint: line 2 starts with '(' — without a ';' ending line 1 it continues that statement" +
                " (as a call); add ';' to the end of line 1 if a new statement was intended",
            asi("const a = b\n(1 + 2)", "+"),
        )
    }

    @Test
    fun `ASI hint does not fire on unrelated parse errors`() {
        assertNull(asi("var x = ;", ";"))
        assertNull(asi("function foo( { }", "{"))
        // the previous line already ended with a ';'
        assertNull(asi("const c = 1;\n[1,2].forEach(function(x){", ","))
        // a genuine continuation: the previous line ends with an operator
        assertNull(asi("const d =\n[1,2].forEach(function(x){}", ","))
        // an `if` head never wanted a ';' after it
        assertNull(asi("if (true)\n(1 +)", "+"))
    }

    @Test
    fun `ASI hint after control heads other than if`() {
        for (head in listOf("while (x)", "for (;;)", "switch (x)", "try {} catch (e)")) {
            assertNull(asi("$head\n(1 +)", "+"), head)
        }
        // a call `)` that is not a control head still hints
        assertNotNull(asi("f(x)\n(1 +)", "+"))
    }

    @Test
    fun `ASI hint recognises all line terminators and comments`() {
        for (nl in listOf("\n", "\r", "\r\n", "\u2028", "\u2029", " /* \n */ ", " // c\n")) {
            assertNotNull(asi("a = b${nl}[1, 2", ","), "terminator: ${nl.replace("\n", "\\n")}")
        }
        // same line: no hint
        assertNull(asi("a = b [1, 2", ","))
        assertNull(asi("a = b /* no newline */ [1, 2", ","))
    }

    @Test
    fun `forOpener rejects non openers and null`() {
        assertNull(AsiHint.forOpener(null))
        val tokens = JsLexer.tokenize("a\n{")
        assertNull(AsiHint.forOpener(tokens[1]))
        assertNull(AsiHint.forOpener(JsLexer.tokenize("[1]")[0])) // no previous token
    }

    // --- StrayQuoteHint

    // The Kotlin lexer rejects the unterminated literal of `''x'` (Q203), so upstream's doubled-quote
    // inputs cannot reach the parser; the hint still fires for balanced neighbours.
    @Test
    fun `empty string followed by identifier hints at stray quote`() {
        val doubled = " is an empty string followed directly by "
        val tail = " \u2014 a doubled or stray quote?"
        assertEquals("hint: line 1 col 11: ''" + doubled + "x" + tail, stray("const s = '' x;", "x"))
        assertEquals(
            "hint: line 2 col 44: ''" + doubled + "standard_user" + tail,
            stray(
                "bot.act('#a', 'input', 'x');\nbot.act('[data-test=\"username\"]', 'input', '' standard_user);",
                "standard_user",
            ),
        )
        assertEquals("hint: line 1 col 9: ''" + doubled + "b" + tail, stray("x = {a: '' b}", "b"))
        assertEquals("hint: line 1 col 7: ''" + doubled + "x" + tail, stray("f(a + '' x)", "x"))
        assertEquals(
            "hint: line 1 col 3: \"a\" is a string followed directly by \"b\" \u2014 a stray quote, or a missing ',' or '+'?",
            stray("f(\"a\" \"b\")", "\"b\""),
        )
    }

    @Test
    fun `same line token after a statement hints`() {
        assertEquals(
            "hint: line 1 col 9: 'a' is a string followed directly by b — a stray quote, or a missing ',' or '+'?",
            stray("var x = 'a' b;", "b"),
        )
    }

    @Test
    fun `stray quote hint does not fire on valid neighbours`() {
        assertNull(stray("f('a' + b, )x", "x"))
        assertNull(stray("f(`a\${b}` c)", "c"))
        assertNull(stray("var s = 'a'\nfoo(;", ";"))
        assertNull(stray("var o = {'a': b, 'c' in d +};", "+"))
    }

    @Test
    fun `long literals are clipped`() {
        val long = "'" + "x".repeat(60) + "'"
        val hint = assertNotNull(stray("$long y", "y"))
        assertTrue(hint.contains("'" + "x".repeat(39) + "... is a string followed directly by y"), hint)
    }
}
