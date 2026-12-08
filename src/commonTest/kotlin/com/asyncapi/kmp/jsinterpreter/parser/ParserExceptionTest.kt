package com.asyncapi.kmp.jsinterpreter.parser

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * End-to-end parse failures of upstream `ParserExceptionTest` (hints are covered at token level in
 * [HintTest]). The upstream `Engine.eval` assertions are parse-only here: what ran (`var a = 1\nvar b = 2\na + b`
 * == 3, ...) needs the interpreter (J.008/J.009). Changed: class/generator/async parts of
 * `testEscapedAndAstralIdentifiers` and `testLabelledDeclarationIsParseError` expect the "not supported"
 * SyntaxError (out of scope, D38).
 */
class ParserExceptionTest {

    private fun parse(script: String): Node = JsParser(script).parse()

    private fun fails(script: String): ParserException = assertFailsWith<ParserException>(script) { parse(script) }

    @Test
    fun testParseFailureSurfacesAsParserException() {
        // malformed: var declaration with no initializer expression
        fails("var x = ;")
        fails("function foo( { }")
    }

    @Test
    fun testMissingSemicolonBeforeBracketLineHintsAtAsi() {
        val pe = fails("const a = 1\n[1,2].forEach(function(x){})")
        assertEquals(
            "expected: [R_BRACKET]\n" +
                "2:3 ,\n" +
                "parser state: | const a = 1 [ 1 >>, 2 ] . forEach ( function |\n" +
                "current node: VAR_DECL >> EXPR >> [REF_BRACKET_EXPR]\n" +
                "hint: line 2 starts with '[' — without a ';' ending line 1 it continues that" +
                " statement (as an index); add ';' to the end of line 1 if a new statement was intended",
            pe.message,
        )
    }

    @Test
    fun testAsiHintDoesNotFireOnUnrelatedParseErrors() {
        // nothing line-initial anywhere near the failure
        assertNoHint("var x = ;")
        assertNoHint("function foo( { }")
        // the previous line already ended with a ';'
        assertNoHint("const c = 1;\n[1,2].forEach(function(x){")
        // a genuine continuation - the previous line ends with an operator
        assertNoHint("const d =\n[1,2].forEach(function(x){}")
        // an `if` head never wanted a ';' after it
        assertNoHint("if (true)\n(1 +)")
    }

    @Test
    fun testDoubledQuoteHintsAtStrayQuote() {
        val pe = fails("bot.act('#a', 'input', 'x');\nbot.act('[data-test=\"username\"]', 'input', '' standard_user);")
        assertTrue(
            pe.message.orEmpty().endsWith(
                "\nhint: line 2 col 44: '' is an empty string followed directly by standard_user — a doubled or stray quote?",
            ),
            pe.message,
        )
        // the failure lands on the statement start, the object value, or the operand before it
        assertHint("const s = '' x;", "hint: line 1 col 11: '' is an empty string followed directly by x")
        assertHint("x = {a: '' b}", "hint: line 1 col 9: '' is an empty string followed directly by b")
        assertHint("f(a + '' x)", "hint: line 1 col 7: '' is an empty string followed directly by x")
        assertHint(
            "f(\"a\" \"b\")",
            "hint: line 1 col 3: \"a\" is a string followed directly by \"b\" — a stray quote, or a missing ',' or '+'?",
        )
    }

    @Test
    fun testStrayQuoteHintDoesNotFireOnValidNeighbours() {
        assertNoHint("f('a' + b, )x")
        assertNoHint("f(`a\${b}` c)")
        assertNoHint("var s = 'a'\nfoo(;")
        assertNoHint("var o = {'a': b, 'c' in d +};")
    }

    @Test
    fun testSameLineTokenAfterStatementIsParseError() {
        for (script in listOf(
            "var x = 'a' b;", "x = 1 y = 2", "let a = b c", "const c = 1 d", "var e = 1, f = 2 g",
            "function h() { return x y }", "throw x y", "l: for (;;) { break l z }",
            "l: for (;;) { continue l z }", "a = 1 'b'", "f() g()",
        )) {
            fails(script)
        }
        assertHint("var x = 'a' b;", "hint: line 1 col 9: 'a' is a string followed directly by b")
    }

    @Test
    fun testAsiStillInsertedWhereSpecAllows() {
        // upstream also evaluates these (3, 7, 2, ...); here they only have to parse
        for (script in listOf(
            "var a = 1\nvar b = 2\na + b",
            "function f() { return 7 } f()",
            "var c = 1, d = 1\nc\n++d\nd",
            "function r() { return\n42 } r()",
            "var i = 0; do i++; while (i < 3) i",
            "var k = 0; if (true) { k = 5 } k",
        )) {
            parse(script)
        }
        // ASI makes `c ++d` two statements: `c; ++d`
        assertEquals(4, parse("var c = 1, d = 1\nc\n++d\nd").findAll(NodeType.STATEMENT).count { it.parent?.type == NodeType.PROGRAM })
    }

    @Test
    fun testRuntimeErrorIsNotParserException() {
        parse("throw new Error('runtime')")
    }

    @Test
    fun testEscapedAndAstralIdentifiers() {
        parse("var \\u0062 = 1; b")
        parse("var a\\u{62}c = 2; abc")
        parse("var \uD800\uDC00x = 3; \uD800\uDC00x")
        fails("var \\u0063ase = 1")
        parse("({ \\u0069f: 4 }).i\\u{66}")
        fails("var \\u0030x = 1")
        fails("var a\\u00 = 1")
        fails("a \\ b")
        // an escaped contextual keyword is only ever an identifier, and only where that word may be one
        parse("var st\\u0061tic = 5; static")
        fails("'use strict'; var st\\u0061tic = 1")
        // out of scope: generators, async functions
        assertTrue("generator" in fails("function* g() { var yi\\u0065ld; }").message.orEmpty())
        assertTrue("async" in fails("async function f() { \\u0061wait: 1 }").message.orEmpty())
        fails("({ g\\u0065t m() { return 1 } })")
    }

    @Test
    fun testOptionalChainAssignmentIsParseError() {
        // `OptionalExpression` is not a valid simple-assignment target.
        fails("var obj = {}; obj?.a = 1;")
        fails("var obj = {}; obj?.a += 1;")
        fails("var obj = {}; obj?.a.b = 1;")
        fails("var obj = {}; obj?.[k] = 1;")
    }

    @Test
    fun testOptionalChainUpdateIsParseError() {
        fails("var obj = {}; ++obj?.a;")
        fails("var obj = {}; --obj?.a;")
        fails("var obj = {}; obj?.a++;")
        fails("var obj = {}; obj?.a--;")
    }

    @Test
    fun testOptionalChainTaggedTemplateIsParseError() {
        fails("var a = {fn(){}}; a?.fn`hello`;")
        fails("var a = {fn(){}}; a?.fn`x\${1}y`;")
    }

    @Test
    fun testUndefinedLabelIsParseError() {
        fails("for (var i = 0; i < 1; i++) { break nope }")
        fails("for (var i = 0; i < 1; i++) { continue nope }")
        fails("a: for (var i = 0; i < 1; i++) { break b }")
        // labels do not cross a function boundary
        fails("a: for (var i = 0; i < 1; i++) { function f() { break a } }")
        fails("a: for (var i = 0; i < 1; i++) { var f = () => { continue a } }")
    }

    @Test
    fun testDuplicateLabelIsParseError() {
        fails("a: a: for (var i = 0; i < 1; i++) {}")
        fails("a: { b: { a: ; } }")
    }

    @Test
    fun testContinueToNonIterationLabelIsParseError() {
        // the label names a block, not a loop
        fails("a: { for (var i = 0; i < 1; i++) { continue a } }")
        fails("a: { continue a }")
        // the label names a switch
        fails("a: switch (1) { case 1: for (var i = 0; i < 1; i++) { continue a } }")
    }

    @Test
    fun testLabelledDeclarationIsParseError() {
        // LabelledItem is a Statement; a declaration is not one (the Annex B.3.1 sloppy function form is rejected too)
        fails("a: function f() {}")
        fails("a: let x = 1")
        assertTrue("class" in fails("a: class C {}").message.orEmpty())
    }

    @Test
    fun testTemplateEscapes() {
        // untagged: an escape without a cooked value is a SyntaxError; tagged templates allow it
        fails("`\\u{`")
        fails("`\\01`")
        fails("`\\xZ`")
        parse("tag`\\u{`")
        parse("tag`\\01\${1}\\xZ`")
        parse("`\\n\\u{41}`")
    }

    @Test
    fun testOutOfScopeSyntaxMessages() {
        for ((script, word) in listOf(
            "class A {}" to "class",
            "x = class {}" to "class",
            "class A extends B {}" to "class",
            "async function f() {}" to "async",
            "x = async () => 1" to "async",
            "x = async y => y" to "async",
            "({ async m() {} })" to "async",
            "function* g() {}" to "generator",
            "({ *g() {} })" to "generator",
            "yield 1" to "yield",
            "await x" to "await",
            "for await (x of y) {}" to "for await",
            "import x from 'y'" to "import",
            "export var a" to "export",
            "x = import('y')" to "import",
            "x = #p" to "private",
            "x = 1n" to "BigInt",
            "function f() { new.target }" to "new.target",
            "x = { m() { super.x } }" to "super",
        )) {
            val msg = fails(script).message.orEmpty()
            assertTrue(word in msg && "not supported" in msg, "$script: $msg")
        }
        // contextual words stay identifiers
        for (script in listOf(
            "var async = 1; async\nfunction f() {}", "({async: 1, await: 2, yield: 3}); a.async; a.await", "var await = 5; await;",
            "async(1)", "async\nx => x", "f(await)", "await\n1",
        )) {
            parse(script)
        }
    }

    private fun assertHint(script: String, hint: String) {
        val message = fails(script).message.orEmpty()
        assertTrue("\n$hint" in message, message)
    }

    private fun assertNoHint(script: String) {
        assertFalse("hint:" in fails(script).message.orEmpty(), script)
    }
}
