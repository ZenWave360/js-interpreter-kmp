// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

import io.zenwave360.js.parser.TokenType.AMP
import io.zenwave360.js.parser.TokenType.AMP_AMP
import io.zenwave360.js.parser.TokenType.AMP_AMP_EQ
import io.zenwave360.js.parser.TokenType.AMP_EQ
import io.zenwave360.js.parser.TokenType.BACKTICK
import io.zenwave360.js.parser.TokenType.BIGINT
import io.zenwave360.js.parser.TokenType.B_COMMENT
import io.zenwave360.js.parser.TokenType.CASE
import io.zenwave360.js.parser.TokenType.CATCH
import io.zenwave360.js.parser.TokenType.COLON
import io.zenwave360.js.parser.TokenType.COMMA
import io.zenwave360.js.parser.TokenType.CONST
import io.zenwave360.js.parser.TokenType.CONTINUE
import io.zenwave360.js.parser.TokenType.DEFAULT
import io.zenwave360.js.parser.TokenType.DELETE
import io.zenwave360.js.parser.TokenType.DO
import io.zenwave360.js.parser.TokenType.DOLLAR_L_CURLY
import io.zenwave360.js.parser.TokenType.DOT
import io.zenwave360.js.parser.TokenType.DOT_DOT_DOT
import io.zenwave360.js.parser.TokenType.D_STRING
import io.zenwave360.js.parser.TokenType.ELSE
import io.zenwave360.js.parser.TokenType.EOF
import io.zenwave360.js.parser.TokenType.EQ
import io.zenwave360.js.parser.TokenType.EQ_EQ
import io.zenwave360.js.parser.TokenType.EQ_EQ_EQ
import io.zenwave360.js.parser.TokenType.EQ_GT
import io.zenwave360.js.parser.TokenType.FALSE
import io.zenwave360.js.parser.TokenType.FINALLY
import io.zenwave360.js.parser.TokenType.FOR
import io.zenwave360.js.parser.TokenType.FUNCTION
import io.zenwave360.js.parser.TokenType.GT
import io.zenwave360.js.parser.TokenType.GT_EQ
import io.zenwave360.js.parser.TokenType.GT_GT
import io.zenwave360.js.parser.TokenType.GT_GT_EQ
import io.zenwave360.js.parser.TokenType.GT_GT_GT
import io.zenwave360.js.parser.TokenType.GT_GT_GT_EQ
import io.zenwave360.js.parser.TokenType.IDENT
import io.zenwave360.js.parser.TokenType.IF
import io.zenwave360.js.parser.TokenType.IN
import io.zenwave360.js.parser.TokenType.INSTANCEOF
import io.zenwave360.js.parser.TokenType.LET
import io.zenwave360.js.parser.TokenType.LT
import io.zenwave360.js.parser.TokenType.LT_EQ
import io.zenwave360.js.parser.TokenType.LT_LT
import io.zenwave360.js.parser.TokenType.LT_LT_EQ
import io.zenwave360.js.parser.TokenType.L_BRACKET
import io.zenwave360.js.parser.TokenType.L_COMMENT
import io.zenwave360.js.parser.TokenType.L_CURLY
import io.zenwave360.js.parser.TokenType.L_PAREN
import io.zenwave360.js.parser.TokenType.MINUS
import io.zenwave360.js.parser.TokenType.MINUS_EQ
import io.zenwave360.js.parser.TokenType.MINUS_MINUS
import io.zenwave360.js.parser.TokenType.NEW
import io.zenwave360.js.parser.TokenType.NOT
import io.zenwave360.js.parser.TokenType.NOT_EQ
import io.zenwave360.js.parser.TokenType.NOT_EQ_EQ
import io.zenwave360.js.parser.TokenType.NULL
import io.zenwave360.js.parser.TokenType.NUMBER
import io.zenwave360.js.parser.TokenType.OF
import io.zenwave360.js.parser.TokenType.PIPE
import io.zenwave360.js.parser.TokenType.PIPE_EQ
import io.zenwave360.js.parser.TokenType.PIPE_PIPE
import io.zenwave360.js.parser.TokenType.PIPE_PIPE_EQ
import io.zenwave360.js.parser.TokenType.PLUS
import io.zenwave360.js.parser.TokenType.PLUS_EQ
import io.zenwave360.js.parser.TokenType.PLUS_PLUS
import io.zenwave360.js.parser.TokenType.PRIVATE_NAME
import io.zenwave360.js.parser.TokenType.QUES
import io.zenwave360.js.parser.TokenType.QUES_DOT
import io.zenwave360.js.parser.TokenType.QUES_QUES
import io.zenwave360.js.parser.TokenType.REGEX
import io.zenwave360.js.parser.TokenType.RETURN
import io.zenwave360.js.parser.TokenType.R_BRACKET
import io.zenwave360.js.parser.TokenType.R_CURLY
import io.zenwave360.js.parser.TokenType.R_PAREN
import io.zenwave360.js.parser.TokenType.SEMI
import io.zenwave360.js.parser.TokenType.SLASH
import io.zenwave360.js.parser.TokenType.SLASH_EQ
import io.zenwave360.js.parser.TokenType.STAR
import io.zenwave360.js.parser.TokenType.STAR_EQ
import io.zenwave360.js.parser.TokenType.STAR_STAR
import io.zenwave360.js.parser.TokenType.STAR_STAR_EQ
import io.zenwave360.js.parser.TokenType.SWITCH
import io.zenwave360.js.parser.TokenType.S_STRING
import io.zenwave360.js.parser.TokenType.THROW
import io.zenwave360.js.parser.TokenType.TILDE
import io.zenwave360.js.parser.TokenType.TRUE
import io.zenwave360.js.parser.TokenType.TRY
import io.zenwave360.js.parser.TokenType.TYPEOF
import io.zenwave360.js.parser.TokenType.T_STRING
import io.zenwave360.js.parser.TokenType.VAR
import io.zenwave360.js.parser.TokenType.VOID
import io.zenwave360.js.parser.TokenType.WHILE
import io.zenwave360.js.parser.TokenType.WS
import io.zenwave360.js.parser.TokenType.WS_LF
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Upstream: karate-js/src/test/java/io/karatelabs/parser/JsLexerTest.java (+ ECMAScript edge cases). */
class JsLexerTest {

    private fun tokens(text: String): List<Token> {
        val lexer = JsLexer(text)
        val list = ArrayList<Token>()
        do {
            val t = lexer.nextToken()
            list.add(t)
        } while (t.type != EOF)
        return list
    }

    private fun types(text: String): List<TokenType> = tokens(text).map { it.type }

    private fun texts(text: String): List<String> = tokens(text).map { it.text }

    /** Primary token types only (no whitespace/comments). */
    private fun primary(text: String): List<TokenType> = JsLexer.tokenize(text).map { it.type }

    private fun assertLexError(text: String) {
        assertFailsWith<ParserException>(text) { tokens(text) }
    }

    // ========== upstream: operators ==========

    @Test
    fun `operator longest match`() {
        val cases = listOf(
            "===" to EQ_EQ_EQ, "==" to EQ_EQ, "=" to EQ,
            "!==" to NOT_EQ_EQ, "!=" to NOT_EQ, "!" to NOT,
            ">>>=" to GT_GT_GT_EQ, ">>>" to GT_GT_GT, ">>=" to GT_GT_EQ, ">>" to GT_GT, ">=" to GT_EQ, ">" to GT,
            "<<=" to LT_LT_EQ, "<<" to LT_LT, "<=" to LT_EQ, "<" to LT,
            "**=" to STAR_STAR_EQ, "**" to STAR_STAR, "*=" to STAR_EQ, "*" to STAR,
            "||=" to PIPE_PIPE_EQ, "||" to PIPE_PIPE, "|=" to PIPE_EQ, "|" to PIPE,
            "&&=" to AMP_AMP_EQ, "&&" to AMP_AMP, "&=" to AMP_EQ, "&" to AMP,
            "=>" to EQ_GT,
            "?." to QUES_DOT, "??" to QUES_QUES, "?" to QUES,
            "..." to DOT_DOT_DOT, "." to DOT,
            "++" to PLUS_PLUS, "+=" to PLUS_EQ, "+" to PLUS,
            "--" to MINUS_MINUS, "-=" to MINUS_EQ, "-" to MINUS,
        )
        for ((text, type) in cases) assertEquals(listOf(type, EOF), types(text), text)
    }

    @Test
    fun punctuation() {
        assertEquals(listOf(L_CURLY, R_CURLY, EOF), types("{}"))
        assertEquals(listOf(L_BRACKET, R_BRACKET, EOF), types("[]"))
        assertEquals(listOf(L_PAREN, R_PAREN, EOF), types("()"))
        assertEquals(listOf(COMMA, EOF), types(","))
        assertEquals(listOf(COLON, EOF), types(":"))
        assertEquals(listOf(SEMI, EOF), types(";"))
        assertEquals(listOf(TILDE, EOF), types("~"))
    }

    // ========== upstream: numbers ==========

    @Test
    fun numbers() {
        for (n in listOf(
            "0", "123", "1.5", ".5", "0.123", "1e10", "1E10", "1e+10", "1e-10", "1.5e10",
            "0x0", "0xFF", "0XFF", "0xDEADBEEF", "0b0", "0b10", "0B1101", "0o0", "0o17", "0O77",
        )) {
            assertEquals(listOf(NUMBER, EOF), types(n), n)
        }
        assertEquals(listOf(BIGINT, EOF), types("0b10n"))
        assertEquals(listOf(BIGINT, EOF), types("0o17n"))
    }

    @Test
    fun `number values`() {
        assertEquals("123", texts("123").first())
        assertEquals(".5", texts(".5").first())
        assertEquals("1e-10", texts("1e-10").first())
        assertEquals("0xFF", texts("0xFF").first())
    }

    // ========== upstream: strings ==========

    @Test
    fun strings() {
        assertEquals(listOf(D_STRING, EOF), types("\"hello\""))
        assertEquals(listOf(S_STRING, EOF), types("'hello'"))
        assertEquals(listOf(D_STRING, EOF), types("\"hello\\\"world\""))
        assertEquals(listOf(S_STRING, EOF), types("'hello\\'world'"))
        assertEquals(listOf(D_STRING, EOF), types("\"\""))
        assertEquals(listOf(S_STRING, EOF), types("''"))
    }

    @Test
    fun `string values`() {
        assertEquals("\"hello\"", texts("\"hello\"").first())
        assertEquals("'world'", texts("'world'").first())
    }

    // ========== upstream: comments ==========

    @Test
    fun `line comment`() {
        assertEquals(listOf(L_COMMENT, EOF), types("// comment"))
        assertEquals(listOf(L_COMMENT, WS_LF, IDENT, EOF), types("// comment\ncode"))
    }

    @Test
    fun `block comment`() {
        assertEquals(listOf(B_COMMENT, EOF), types("/* comment */"))
        assertEquals(listOf(B_COMMENT, EOF), types("/* multi\nline */"))
        assertEquals(listOf(B_COMMENT, WS, IDENT, EOF), types("/* comment */ code"))
    }

    // ========== upstream: regex ==========

    @Test
    fun `regex vs division`() {
        assertEquals(listOf(IDENT, WS, EQ, WS, REGEX, EOF), types("a = /test/"))
        assertEquals(listOf(RETURN, WS, REGEX, EOF), types("return /test/"))
        assertEquals(listOf(L_PAREN, REGEX, R_PAREN, EOF), types("(/test/)"))
        assertEquals(listOf(IDENT, WS, SLASH, WS, IDENT, EOF), types("a / b"))
        assertEquals(listOf(NUMBER, SLASH, NUMBER, EOF), types("6/2"))
        assertEquals(listOf(R_PAREN, WS, SLASH, WS, NUMBER, EOF), types(") / 2"))
    }

    @Test
    fun `regex with flags`() {
        val t = tokens("return /test/gi")[2]
        assertEquals(REGEX, t.type)
        assertEquals("/test/gi", t.text)
    }

    @Test
    fun `regex with escapes`() {
        val t = tokens("return /a\\/b/")[2]
        assertEquals(REGEX, t.type)
        assertEquals("/a\\/b/", t.text)
    }

    @Test
    fun `regex with character class`() {
        assertEquals("/[a-z]/", tokens("return /[a-z]/")[2].text)
        // slash inside a character class does not end the regex
        val t = tokens("return /[/]/")[2]
        assertEquals(REGEX, t.type)
        assertEquals("/[/]/", t.text)
    }

    // ========== upstream: templates ==========

    @Test
    fun `template literal`() {
        assertEquals(listOf(BACKTICK, T_STRING, BACKTICK, EOF), types("`hello`"))
    }

    @Test
    fun `template literal empty`() {
        assertEquals(listOf(BACKTICK, BACKTICK, EOF), types("``"))
    }

    @Test
    fun `template literal with placeholder`() {
        assertEquals(
            listOf(BACKTICK, T_STRING, DOLLAR_L_CURLY, IDENT, R_CURLY, T_STRING, BACKTICK, EOF),
            types("`hello \${name}!`"),
        )
    }

    @Test
    fun `template literal nested`() {
        assertEquals(
            listOf(
                BACKTICK, DOLLAR_L_CURLY, IDENT, WS, PLUS, WS,
                BACKTICK, DOLLAR_L_CURLY, IDENT, R_CURLY, BACKTICK,
                R_CURLY, BACKTICK, EOF,
            ),
            types("`\${a + `\${b}`}`"),
        )
    }

    @Test
    fun `template literal with expression`() {
        assertEquals(
            listOf(BACKTICK, T_STRING, DOLLAR_L_CURLY, NUMBER, WS, PLUS, WS, NUMBER, R_CURLY, BACKTICK, EOF),
            types("`result: \${1 + 2}`"),
        )
    }

    // ========== upstream: keywords, identifiers ==========

    @Test
    fun keywords() {
        val cases = mapOf(
            "null" to NULL, "true" to TRUE, "false" to FALSE, "function" to FUNCTION, "return" to RETURN,
            "if" to IF, "else" to ELSE, "for" to FOR, "while" to WHILE, "do" to DO, "switch" to SWITCH,
            "case" to CASE, "default" to DEFAULT, "break" to TokenType.BREAK, "continue" to CONTINUE,
            "var" to VAR, "let" to LET, "const" to CONST, "new" to NEW, "typeof" to TYPEOF,
            "instanceof" to INSTANCEOF, "delete" to DELETE, "try" to TRY, "catch" to CATCH,
            "finally" to FINALLY, "throw" to THROW, "in" to IN, "of" to OF, "void" to VOID,
            "class" to TokenType.CLASS, "extends" to TokenType.EXTENDS, "super" to TokenType.SUPER,
            // `this` is an identifier for the lexer (handled by the parser)
            "this" to IDENT,
        )
        for ((text, type) in cases) assertEquals(listOf(type, EOF), types(text), text)
    }

    @Test
    fun identifiers() {
        for (id in listOf("foo", "_private", "\$jquery", "camelCase", "PascalCase", "snake_case", "x123")) {
            assertEquals(listOf(IDENT, EOF), types(id), id)
        }
    }

    @Test
    fun `unicode identifiers`() {
        assertEquals(listOf(IDENT, EOF), types("αβγ"))
        assertEquals(listOf(IDENT, EOF), types("日本語"))
        assertEquals(listOf(IDENT, EOF), types("_ident123"))
    }

    // ========== upstream: whitespace, positions ==========

    @Test
    fun whitespace() {
        assertEquals(listOf(WS, IDENT, EOF), types("  foo"))
        assertEquals(listOf(IDENT, WS, IDENT, EOF), types("a b"))
        assertEquals(listOf(IDENT, WS, IDENT, EOF), types("a\tb"))
    }

    @Test
    fun newlines() {
        assertEquals(listOf(IDENT, WS_LF, IDENT, EOF), types("a\nb"))
        assertEquals(listOf(IDENT, WS_LF, IDENT, EOF), types("a\r\nb"))
        assertEquals(listOf(IDENT, WS_LF, EOF), types("a\n"))
    }

    @Test
    fun `line tracking`() {
        val t = tokens("a\nb\nc")
        assertEquals(0, t[0].line)
        assertEquals(1, t[2].line)
        assertEquals(2, t[4].line)
    }

    @Test
    fun `column tracking`() {
        val t = tokens("abc def")
        assertEquals(0, t[0].col)
        assertEquals(4, t[2].col)
    }

    // ========== upstream: complex expressions, edge cases ==========

    @Test
    fun `arrow function`() {
        assertEquals(listOf(L_PAREN, IDENT, R_PAREN, WS, EQ_GT, WS, IDENT, EOF), types("(x) => x"))
    }

    @Test
    fun `object literal`() {
        assertEquals(listOf(L_CURLY, WS, IDENT, COLON, WS, NUMBER, WS, R_CURLY, EOF), types("{ a: 1 }"))
    }

    @Test
    fun `array literal`() {
        assertEquals(
            listOf(L_BRACKET, NUMBER, COMMA, WS, NUMBER, COMMA, WS, NUMBER, R_BRACKET, EOF),
            types("[1, 2, 3]"),
        )
    }

    @Test
    fun `function call`() {
        assertEquals(listOf(IDENT, L_PAREN, IDENT, COMMA, WS, IDENT, R_PAREN, EOF), types("foo(a, b)"))
    }

    @Test
    fun `chained optional`() {
        assertEquals(listOf(IDENT, QUES_DOT, IDENT, QUES_DOT, IDENT, EOF), types("a?.b?.c"))
    }

    @Test
    fun `empty input`() {
        assertEquals(listOf(EOF), types(""))
    }

    @Test
    fun `this as ident`() {
        assertEquals(
            listOf(L_CURLY, WS, IDENT, WS, DOT, WS, IDENT, WS, EQ, WS, IDENT, WS, R_CURLY, EOF),
            types("{ this . b = x }"),
        )
    }

    @Test
    fun `only whitespace`() {
        assertEquals(listOf(WS, EOF), types("   "))
        assertEquals(listOf(WS_LF, EOF), types("\n\n"))
    }

    @Test
    fun `consecutive operators`() {
        assertEquals(listOf(IDENT, PLUS_PLUS, PLUS, IDENT, EOF), types("a+++b"))
        assertEquals(listOf(IDENT, MINUS_MINUS, MINUS, IDENT, EOF), types("a---b"))
    }

    @Test
    fun `division after paren`() {
        assertEquals(listOf(L_PAREN, IDENT, PLUS, IDENT, R_PAREN, SLASH, IDENT, EOF), types("(a+b)/c"))
    }

    @Test
    fun `regex after keyword`() {
        assertEquals(REGEX, tokens("if (/test/)")[3].type)
    }

    // ========== upstream TokenCacheTest / SpecPinTest (lexer parts) ==========

    @Test
    fun `repeated getText is stable and memoized`() {
        val token = JsLexer.tokenize("hello world")[0]
        val first = token.text
        assertEquals("hello", first)
        assertSame(first, token.text)
    }

    @Test
    fun `empty token does not accumulate state`() {
        assertEquals("", Token.EMPTY.text)
        assertEquals(emptyList(), Token.EMPTY.comments)
    }

    @Test
    fun `format chars are not identifier parts`() {
        // U+180E (Cf, whitespace in old Unicode) neither joins an identifier nor separates tokens
        assertLexError("var\u180Efoo;")
        // ZWNJ / ZWJ are allowed inside identifiers
        assertEquals(listOf(VAR, IDENT, EOF), primary("var ab\u200Ccd"))
        assertEquals(listOf(VAR, IDENT, EOF), primary("var ab\u200Dcd"))
        assertEquals(listOf(VAR, IDENT, EOF), primary("var café"))
    }

    // ========== regex vs division ==========

    @Test
    fun `regex allowed after operators and keywords`() {
        for (prefix in listOf("x = ", "x += ", "(", "[", "{", ",", ";", "!", "&&", "||", "??", "? ", ": ",
            "typeof ", "void ", "delete ", "in ", "instanceof ", "case ", "throw ", "=> ", "<< ", "...")) {
            val t = JsLexer.tokenize("$prefix/a+/g").first { it.type == REGEX || it.type == SLASH }
            assertEquals(REGEX, t.type, prefix)
            assertEquals("/a+/g", t.text, prefix)
        }
    }

    @Test
    fun `division after operands`() {
        assertEquals(listOf(IDENT, SLASH, IDENT, SLASH, IDENT, EOF), primary("a/b/c"))
        assertEquals(listOf(R_BRACKET, SLASH, NUMBER, EOF), primary("]/2"))
        assertEquals(listOf(D_STRING, SLASH, NUMBER, EOF), primary("\"a\"/2"))
        assertEquals(listOf(TRUE, SLASH, NUMBER, EOF), primary("true/2"))
        assertEquals(listOf(IDENT, SLASH_EQ, NUMBER, EOF), primary("x /= 2"))
        // a regex literal is an operand
        assertEquals(listOf(REGEX, SLASH, NUMBER, EOF), primary("x = /a/g / 2").drop(2))
        // a closed template is an operand (QUIRK Q201)
        assertEquals(listOf(IDENT, EQ, BACKTICK, T_STRING, BACKTICK, SLASH, NUMBER, EOF), primary("x = `a` / 2"))
    }

    @Test
    fun `regex body edge cases`() {
        assertEquals("/[/\\]]/", JsLexer.tokenize("x = /[/\\]]/")[2].text)
        assertEquals("/=/", JsLexer.tokenize("x = /=/")[2].text)
        assertEquals("/a/gimsuy", JsLexer.tokenize("(/a/gimsuy)")[1].text)
        assertLexError("x = /abc")
        assertLexError("x = /a\nb/")
        assertLexError("x = /a\u2028b/")
        assertLexError("x = /a\\\n/")
    }

    @Test
    fun `regex in template placeholder`() {
        assertEquals(
            listOf(BACKTICK, DOLLAR_L_CURLY, REGEX, DOT, IDENT, R_CURLY, BACKTICK, EOF),
            primary("`\${/a/.source}`"),
        )
    }

    /** Kind of the first `/`-started token of [src]: [REGEX], [SLASH] or [SLASH_EQ]. */
    private fun slashKind(src: String): TokenType =
        JsLexer.tokenize(src).first { it.type == REGEX || it.type == SLASH || it.type == SLASH_EQ }.type

    @Test
    fun `slash after closing brace depends on the brace (Q524)`() {
        // object literal / function or class expression / placeholder: division
        for (src in listOf(
            "x = {} / 2", "({}) / 2", "x = {a: 1} / 2", "f({} / 2)", "[{} / 2]", "x = a ? {} / 2 : 1",
            "x = a ? b : {} / 2", "x = {a: {b: 1} / 2}", "a = function(){} / 2", "a = function f(){ if (x) {} } / 2",
            "a = (function(){}) / 2", "x = class {} / 2", "return {} / 2", "x = {} /= 2", "o = {f() {}} / 2",
            "x = {a: function(){}} / 2",
        )) assertTrue(slashKind(src) != REGEX, src)
        // block / function or class declaration / statement head: regex
        for (src in listOf(
            "{} /re/.test(s)", "if (x) {} /re/.test(s)", "if (x) {} else {} /re/", "function f(){}\n/a/.test(s)",
            "function f(){ return {} } /a/", "while (x) {} /a/", "for (;;) {} /a/", "try {} finally {} /a/",
            "l: {} /a/", "switch (x) { case 1: {} /a/ }", "x = () => { {} /a/ }", "do {} while (x) /a/",
            "if (x) /re/.test(s)", "while (x) /a/", "class A {}\n/a/", "return\n{} /a/", "var f = 1; {} /a/",
            "x = function(){ {} /a/ }",
        )) assertEquals(REGEX, slashKind(src), src)
    }

    @Test
    fun `template placeholder brace and keyword property names (Q524)`() {
        // `}` closing `${` resumes template text: `/b/` is text
        assertEquals(listOf(BACKTICK, DOLLAR_L_CURLY, IDENT, R_CURLY, T_STRING, BACKTICK, EOF), primary("`\${a}/b/`"))
        assertEquals(SLASH, slashKind("x = `\${ {a: 1}.a }` / 2"))
        assertEquals(REGEX, slashKind("x = `\${ (() => { {} /a/ })() }`"))
        // a keyword after `.` is a property name: an operand
        assertEquals(SLASH, slashKind("a.return / 2"))
        assertEquals(SLASH, slashKind("a?.default /2"))
        assertEquals(SLASH, slashKind("a.if(x) / 2"))
        assertEquals(SLASH, slashKind("x = a.function / 2"))
        // `)` of a grouping / call stays division
        assertEquals(SLASH, slashKind("(a) / 2"))
        assertEquals(SLASH, slashKind("f(x) / 2"))
        assertEquals(SLASH, slashKind("if ((a) / 2) {}"))
    }

    // ========== templates ==========

    @Test
    fun `template with object literal and function body in placeholder`() {
        assertEquals(
            listOf(
                BACKTICK, T_STRING, DOLLAR_L_CURLY, L_CURLY, IDENT, COLON, NUMBER, R_CURLY, DOT, IDENT, R_CURLY,
                T_STRING, BACKTICK, EOF,
            ),
            primary("`a\${ {b: 1}.b }c`"),
        )
        val fn = primary("`\${(function () { return { x: `\${1}` }; })()}`")
        assertEquals(BACKTICK, fn.first())
        assertEquals(listOf(R_CURLY, BACKTICK, EOF), fn.takeLast(3))
    }

    @Test
    fun `template text keeps escapes and newlines raw`() {
        val t = JsLexer.tokenize("`a\\`b\\\${c}\nd`")
        assertEquals(listOf(BACKTICK, T_STRING, BACKTICK, EOF), t.map { it.type })
        assertEquals("a\\`b\\\${c}\nd", t[1].text)
        assertEquals(1, t[2].line)
    }

    @Test
    fun `template dollar without brace is text`() {
        assertEquals(listOf(BACKTICK, T_STRING, BACKTICK, EOF), primary("`\$a \$ {b}`"))
    }

    @Test
    fun `unterminated template is an error`() {
        assertLexError("`abc")
        assertLexError("`a\${b}")
    }

    @Test
    fun `template cooked and raw values`() {
        assertEquals("a\nb\tc", JsLexer.cookTemplate("a\\nb\\tc"))
        assertEquals("\uD83D\uDE00", JsLexer.cookTemplate("\\u{1F600}"))
        assertEquals("\u0000", JsLexer.cookTemplate("\\0"))
        assertEquals("ab", JsLexer.cookTemplate("a\\\nb"))
        assertEquals("a\nb\nc", JsLexer.cookTemplate("a\r\nb\rc"))
        // invalid in templates: cooked value is undefined (tagged) / SyntaxError (untagged)
        for (bad in listOf("\\01", "\\1", "\\8", "\\xG0", "\\u12", "\\u{110000}", "\\u{}")) {
            assertNull(JsLexer.cookTemplate(bad), bad)
        }
        assertEquals("a\nb\nc", JsLexer.rawTemplate("a\r\nb\rc"))
        assertEquals("\\n", JsLexer.rawTemplate("\\n"))
    }

    // ========== numbers ==========

    @Test
    fun `numeric literal forms`() {
        for (n in listOf(
            "1_000_000", "0xff","0xff_ff", "0b1_0", "0o7_7", "1e1_0", "1.5_5", ".5_5",
            "1.", "1.e3", "0.0", "0", "0e0", "017", "089", "08.5", "09e1",
        )) {
            assertEquals(listOf(NUMBER, EOF), types(n), n)
            assertEquals(n, texts(n).first(), n)
        }
        for (n in listOf("0n", "123n", "1_0n", "0xffn", "0b1n", "0o7n")) assertEquals(listOf(BIGINT, EOF), types(n), n)
    }

    @Test
    fun `member access on numbers`() {
        assertEquals(listOf(NUMBER, DOT, IDENT, L_PAREN, R_PAREN, EOF), primary("1..toString()"))
        assertEquals(listOf(NUMBER, DOT, IDENT, EOF), primary("1 .x"))
        assertEquals(listOf(NUMBER, DOT, IDENT, EOF), primary("017.x"))
        // `?.` followed by a digit is a conditional
        assertEquals(listOf(NUMBER, QUES, NUMBER, COLON, NUMBER, EOF), primary("1?.5:0"))
    }

    @Test
    fun `invalid numeric literals`() {
        for (bad in listOf(
            "1_", "1__0", "1_e1","1e", "1e+", "1e_1", "0x", "0x_1", "0xG", "0b", "0b2", "0b12", "0o8",
            "0_1", "01_1", "08_1", "1._5", "3in []", "1.5n", "1e3n", "017n", "08n", ".5n", "5.toString()",
            "0b1_", "0x1__2", "1\\u0061",
        )) {
            assertLexError(bad)
        }
    }

    // ========== strings ==========

    @Test
    fun `string literal errors`() {
        assertLexError("'abc")
        assertLexError("\"a\nb\"")
        assertLexError("'a\rb'")
        assertLexError("'\\x4'")
        assertLexError("'\\xZZ'")
        assertLexError("'\\u12'")
        assertLexError("'\\u{110000}'")
        assertLexError("'\\u{}'")
    }

    @Test
    fun `string literal line separators and continuations`() {
        // LS / PS are allowed in string literals (ES2019)
        assertEquals(listOf(S_STRING, EOF), primary("'a\u2028b\u2029c'"))
        val t = JsLexer.tokenize("'a\\\r\nb' x")
        assertEquals(listOf(S_STRING, IDENT, EOF), t.map { it.type })
        assertEquals(1, t[1].line)
    }

    @Test
    fun `string literal values`() {
        fun value(body: String) = JsLexer.unescapeStringLiteral(body)
        assertEquals("a\nb", value("a\\nb"))
        assertEquals("it's", value("it\\'s"))
        assertEquals("a", value("\\a")) // NonEscapeCharacter (QUIRK Q203)
        assertEquals("A", value("\\x41"))
        assertEquals("A", value("\\u0041"))
        assertEquals("\uD83D\uDE00", value("\\u{1F600}"))
        assertEquals("\uD83D\uDE00", value("\\uD83D\\uDE00"))
        assertEquals("ab", value("a\\\nb"))
        assertEquals("ab", value("a\\\r\nb"))
        assertEquals("ab", value("a\\\u2028b"))
        assertEquals("\u0000", value("\\0"))
        assertEquals("\u0000" + "8", value("\\08"))
        assertEquals("A", value("\\101"))
        assertEquals("\u00FF", value("\\377"))
        assertEquals("\u001F" + "8", value("\\378"))
        assertEquals("'", value("\\47"))
        assertEquals("89", value("\\8\\9"))
        assertEquals("\b\u000C\u000B\t\r", value("\\b\\f\\v\\t\\r"))
    }

    // ========== identifiers ==========

    @Test
    fun `unicode escapes in identifiers`() {
        val t = JsLexer.tokenize("var \\u0061b\\u{63} = 1")
        assertEquals(listOf(VAR, IDENT, EQ, NUMBER, EOF), t.map { it.type })
        assertEquals("abc", t[1].text)
        assertEquals("\\u0061b\\u{63}", t[1].rawText)
        assertTrue(t[1].hasEscape)
        assertFalse(JsLexer.tokenize("abc")[0].hasEscape)
        // astral identifier via escape
        assertEquals("\uD835\uDC00", JsLexer.tokenize("\\u{1D400}")[0].text)
        // an escaped keyword is an IDENT whose text is the keyword (parser rejects it as a keyword)
        val kw = JsLexer.tokenize("v\\u0061r")[0]
        assertEquals(IDENT, kw.type)
        assertEquals("var", kw.text)
        assertTrue(kw.text in JsLexer.RESERVED_WORDS)
    }

    @Test
    fun `invalid identifier escapes`() {
        assertLexError("\\u0030abc") // `0` is not IdentifierStart
        assertLexError("a\\u0020b") // space is not IdentifierPart
        assertLexError("a\\x41")
        assertLexError("a\\u{110000}")
        assertLexError("a\\u12")
        assertLexError("\\uD835\\uDC00") // a surrogate escape is not a code point
        assertLexError("a\\")
    }

    @Test
    fun `astral and other_id identifiers`() {
        assertEquals(listOf(IDENT, EOF), types("\uD835\uDC00x")) // U+1D400 MATHEMATICAL BOLD CAPITAL A
        assertEquals(listOf(IDENT, EOF), types("a\u0300")) // combining mark: ID_Continue
        assertEquals(listOf(IDENT, EOF), types("\u2118")) // Other_ID_Start
        assertEquals(listOf(IDENT, EOF), types("a\u00B7")) // Other_ID_Continue
        assertLexError("\u2E2F") // VERTICAL TILDE: Pattern_Syntax, not ID_Start
        assertLexError("\u20AC") // currency symbols are Java identifier chars, not JS
        assertLexError("\uD83D\uDE00") // emoji
    }

    @Test
    fun `unicode 17 identifiers`() {
        assertEquals("17.0", UnicodeId.VERSION)
        assertEquals(listOf(VAR, IDENT, EOF), primary("var \u088F")) // ID_Start new in Unicode 17
        assertEquals(listOf(VAR, IDENT, EOF), primary("var \uD802\uDD40")) // U+10940, Unicode 17
    }

    @Test
    fun `private names`() {
        val t = JsLexer.tokenize("this.#x + #\\u0079 + #if")
        assertEquals(listOf(IDENT, DOT, PRIVATE_NAME, PLUS, PRIVATE_NAME, PLUS, PRIVATE_NAME, EOF), t.map { it.type })
        assertEquals("#x", t[2].text)
        assertEquals("#y", t[4].text)
        assertEquals("#if", t[6].text)
        assertLexError("# x")
        assertLexError("a#")
    }

    @Test
    fun `hashbang only at start`() {
        assertEquals(listOf(L_COMMENT, WS_LF, IDENT, EOF), types("#!/usr/bin/env node\nx"))
        assertLexError(" #!x")
    }

    @Test
    fun `unexpected characters`() {
        for (bad in listOf("@", "a @ b", "\\", "\u0001", "x\u200By")) assertLexError(bad)
    }

    // ========== whitespace, line terminators, ASI-relevant flags ==========

    @Test
    fun `spec whitespace`() {
        for (ws in listOf("\t", "\u000B", "\u000C", " ", "\u00A0", "\uFEFF", "\u1680", "\u2000", "\u200A", "\u202F",
            "\u205F", "\u3000")) {
            assertEquals(listOf(IDENT, WS, IDENT, EOF), types("a${ws}b"), ws[0].code.toString(16))
        }
    }

    @Test
    fun `line terminators set the newline flag`() {
        for (lt in listOf("\n", "\r", "\r\n", "\u2028", "\u2029")) {
            val t = tokens("a${lt}b")
            assertEquals(listOf(IDENT, WS_LF, IDENT, EOF), t.map { it.type }, lt[0].code.toString(16))
            assertEquals(1, t[2].line, lt[0].code.toString(16)) // QUIRK Q202: CR, LS, PS count as lines
            assertEquals(0, t[2].col)
        }
        // vertical tab is whitespace, not a line terminator
        assertEquals(listOf(IDENT, WS, IDENT, EOF), types("a\u000Bb"))
    }

    @Test
    fun `line comment ends at any line terminator`() {
        for (lt in listOf("\n", "\r", "\u2028", "\u2029")) {
            assertEquals(listOf(L_COMMENT, WS_LF, IDENT, EOF), types("// c${lt}x"), lt[0].code.toString(16))
        }
    }

    @Test
    fun `block comment with newline`() {
        val t = tokens("a /* x\n y */ b")
        assertEquals(listOf(IDENT, WS, B_COMMENT, WS, IDENT, EOF), t.map { it.type })
        assertEquals(1, t[4].line)
        assertLexError("/* never closed")
    }

    @Test
    fun `comments attach to next primary token`() {
        val t = JsLexer.tokenize("// one\n/* two */ a b")
        assertEquals(listOf(IDENT, IDENT, EOF), t.map { it.type })
        assertEquals(listOf("// one", "/* two */"), t[0].comments.map { it.text })
        assertEquals(emptyList(), t[1].comments)
    }

    @Test
    fun `token navigation`() {
        val t = JsLexer.tokenize("a /* c */ b")
        val a = t[0]
        assertEquals(WS, a.next!!.type)
        assertSame(t[1], a.nextPrimary)
        assertSame(a, t[1].prev!!.prev!!.prev!!.prev)
        assertNull(a.prev)
        assertEquals(EOF, t[1].nextPrimary!!.type)
        assertEquals("1:11", t[1].positionDisplay)
    }

    @Test
    fun `source lines`() {
        val source = Source("a\r\nb\rc\u2028d\ne")
        assertEquals(5, source.lineCount)
        assertEquals(listOf("a", "b", "c", "d", "e"), (0 until 5).map { source.line(it) })
        assertEquals("", source.line(5))
        val t = JsLexer.tokenize(source)
        assertEquals(listOf(0, 1, 2, 3, 4), t.dropLast(1).map { it.line })
        assertEquals("d", t[3].lineText)
    }

    @Test
    fun `positions past 32767 lines do not wrap`() {
        val t = JsLexer.tokenize("a" + "\n".repeat(70_000) + "b")
        assertEquals(70_000, t[1].line)
    }

    @Test
    fun `error messages carry position`() {
        val e = assertFailsWith<ParserException> { tokens("x = 1\ny = 'abc") }
        assertEquals("unterminated string literal at 2:5", e.message)
    }
}
