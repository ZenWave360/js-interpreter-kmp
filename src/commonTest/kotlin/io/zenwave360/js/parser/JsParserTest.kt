// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/parser/JsParserTest.java.
 * Dropped: `testLeadingFunctionExpressionForms` generator case (generators out of scope). Changed: async
 * function cases now expect the "not supported" SyntaxError; template placeholders `\${}` expect an error
 * (Q206).
 */
class JsParserTest {

    private fun equals(text: String, json: String, type: NodeType?) {
        val node = JsParser(text).parse()
        val child = if (type == null) node else node.findFirstChild(type)!!.first()
        NodeUtils.assertEquals(text, child, json)
    }

    private fun firstNumber(text: String): Token {
        val root = JsParser(text).parse()
        return root.findFirstChild(TokenType.NUMBER)!!.token
    }

    private fun expr(text: String, json: String) = equals(text, json, NodeType.STATEMENT)

    // a leading anonymous function parses only in the mode that reads it as an expression
    private fun fnExpr(text: String, json: String) {
        val node = JsParser(text).leadingFunctionExpression().parse()
        NodeUtils.assertEquals(text, node.findFirstChild(NodeType.STATEMENT)!!.first(), json)
    }

    private fun error(text: String) {
        assertFailsWith<ParserException>("expected a ParserException for: $text") { JsParser(text).parse() }
    }

    private fun errorContaining(text: String, message: String) {
        val e = assertFailsWith<ParserException>("expected a ParserException for: $text") { JsParser(text).parse() }
        assertTrue(message in e.message.orEmpty(), "'$message' not in: ${e.message}")
    }

    private fun parses(text: String) {
        JsParser(text).parse()
    }

    private fun program(text: String, json: String) = equals(text, json, null)

    private fun leadingParse(text: String): Node = JsParser(text).leadingFunctionExpression().parse()

    @Test
    fun testFunctionDeclarationAsi() {
        // ASI: consecutive function declarations without semicolons - valid ES6
        program("function A() {} function B() {}", "{PROGRAM:[[function,\$A,['(',')'],['{','}']],[function,\$B,['(',')'],['{','}']],EOF]}")
    }

    @Test
    fun testAnonymousFunctionDeclaration() {
        error("function(){}")
        error("function*(){}")
        error("async function(){}")
        error("var a = 1; function(){}")
        error("{ function(){} }")
        error("if (a) function(){}")
        error("function(){}()")
        parses("(function(){})")
        parses("x = function(){}")
        parses("function f(){}")
        // Karate's convention: a source that opens with an anonymous function is that function
        leadingParse("// c\nfunction(a){ return a };")
        assertFailsWith<ParserException> { leadingParse("1; function(){}") }
    }

    @Test
    fun testLeadingFunctionExpressionForms() {
        assertFailsWith<ParserException> { leadingParse("async function(){}") }
        leadingParse("/* c */\n// d\n\uFEFF  function(){};")
    }

    @Test
    fun testLeadingFunctionExpressionNotPastPositionZero() {
        var e = assertFailsWith<ParserException> { leadingParse("var x = 1;\nfunction(){}") }
        assertTrue(e.message.orEmpty().startsWith("a function declaration requires a name\n2:1 "), e.message)
        e = assertFailsWith<ParserException> { JsParser("function(){}").parse() }
        assertTrue(e.message.orEmpty().startsWith("a function declaration requires a name\n1:1 "), e.message)
    }

    @Test
    fun testBlock() {
        expr("{ a }", "['{',\$a,'}']")
        expr("{ 1; 2 }", "['{',[1,';'],2,'}']")
        expr("{ 1; 2; }", "['{',[1,';'],[2,';'],'}']")
        expr("{ 1; 2; };", "['{',[1,';'],[2,';'],'}']")
        expr("{ 1;; 2; }", "['{',[1,';'],';',[2,';'],'}']")
    }

    @Test
    fun testProgram() {
        program(";", "{PROGRAM:[';', EOF]}")
        program(";;", "{PROGRAM:[';',';',EOF]}")
        program("1;2", "{PROGRAM:[[1,';'],2,EOF]}")
        program("1\n2", "{PROGRAM:[1,2,EOF]}")
        program("1 \n 2", "{PROGRAM:[1,2,EOF]}")
        program("1 \n 2 ", "{PROGRAM:[1,2,EOF]}")
        program("1;2;", "{PROGRAM:[[1,';'],[2,';'],EOF]}")
        program("1 ;2", "{PROGRAM:[[1,';'],2,EOF]}")
        program("1;2 ", "{PROGRAM:[[1,';'],2,EOF]}")
        program("1;2; ", "{PROGRAM:[[1,';'],[2,';'],EOF]}")
    }

    @Test
    fun testAddExpr() {
        expr("1 + 2", "[1,'+',2]")
        expr("2 - 1", "[2,'-',1]")
        expr("1 + 2 + 3", "[[1,'+',2],'+',3]")
        expr("1 - 2 + 3", "[[1,'-',2],'+',3]")
    }

    @Test
    fun testMulExpr() {
        expr("2 * 3", "[2,'*',3]")
        expr("6 / 2", "[6,'/',2]")
    }

    @Test
    fun testAddMul() {
        expr("1 * 2 + 3", "[[1,'*',2],'+',3]")
        expr("1 + 2 * 3", "[1,'+',[2,'*',3]]")
    }

    @Test
    fun testExp() {
        expr("2 ** 3", "[2, '**', 3]")
        expr("1 ** 2 ** 3", "[1,'**',[2,'**',3]]")
        expr("(2 ** 3) ** 2", "[[2,'**',3],'**',2]")
    }

    @Test
    fun testPostExpr() {
        expr("a++", "[\$a,'++']")
        expr("b--", "[\$b,'--']")
        expr("a = b++", "[\$a,'=',[\$b,'++']]")
    }

    @Test
    fun testPreExpr() {
        expr("++a", "['++',\$a]")
        expr("--b", "['--',\$b]")
        expr("a = --b", "[\$a,'=',['--',\$b]]")
    }

    @Test
    fun testBitwise() {
        expr("1 | 2", "[1,'|',2]")
        expr("5 | 1 | 2", "[[5,'|',1],'|',2]")
    }

    @Test
    fun testPrimitives() {
        expr("1", "1")
        expr("null", "null")
    }

    @Test
    fun testParen() {
        expr("(1)", "1")
        expr("(1 + 3) * 2", "[[1,'+',3],'*',2]]")
        expr("2 * (1 + 3)", "[2,'*',[1,'+',3]]")
    }

    @Test
    fun testStrings() {
        expr("'foo'", "foo")
        expr("\"foo\"", "foo")
        expr("\"\\\"foo\\\"\"", "\\\"foo\\\"")
        expr("'\\'foo\\''", "\\'foo\\'")
        expr("read('fooRbar')", "[\$read,'(','fooRbar',')']")
    }

    @Test
    fun testRegex() {
        expr("/foo/", "/foo/")
        expr("(/a\\/b/)", "/a\\/b/")
        expr("/foo/i", "/foo/i")
        expr("var re1 = /test/", "[var,[\$re1,'=','/test/']]")
    }

    @Test
    fun testPathExpr() {
        expr("a", "\$a")
        expr("a.b", "[\$a,'.',\$b]")
        expr("a.b.c", "[[\$a,'.',\$b],'.',\$c]")
        expr("a.b.c.d", "[[[\$a,'.',\$b],'.',\$c],'.',\$d]")
        expr("a.b[c]", "[[\$a,'.',\$b],'[',\$c,']']")
        expr("a.b[c].d", "[[[\$a,'.',\$b],'[',\$c,']'],'.',\$d]")
        expr("a[b].c[d]", "[[[\$a,'[',\$b,']'],'.',\$c],'[',\$d,']']")
        expr("a[b].c", "[[\$a,'[',\$b,']'],'.',\$c]")
        expr("a['b']", "[\$a,'[',b,']']")
        expr("a[b]", "[\$a,'[',\$b,']']")
        expr("a['b']['c']", "[[\$a,'[',b,']'],'[',c,']']")
        expr("a[b][c]", "[[\$a,'[',\$b,']'],'[',\$c,']']")
    }

    @Test
    fun testPathExprReservedWords() {
        expr("a.null", "[\$a,'.',null]")
    }

    // The optional-chaining AST must stay FLAT — successive postfix ops (`.x`,
    // `[k]`, `(args)`) chain at the same level as the `?.` step rather than
    // nesting inside it. The previous (recursive `expr_rhs(12)`) parsing
    // produced nested REF_DOT_EXPRs that the interpreter couldn't traverse
    // uniformly. Asserting the flat shape locks in the contract.
    @Test
    fun testPathExprOptionalChain() {
        // basic optional dot
        expr("a?.b", "[\$a,'?.',\$b]")
        // optional bracket — `?.[k]` keeps QUES_DOT inside the REF_BRACKET_EXPR
        expr("a?.[0]", "[\$a,['?.','[',0,']']]")
        // optional call — `?.()` keeps QUES_DOT inside the FN_CALL_EXPR
        expr("a?.()", "[\$a,['?.','(',[],')']]")
        // chaining after `?.x` flattens left-recursively — same shape as `a.b.c`
        expr("a?.b.c", "[[\$a,'?.',\$b],'.',\$c]")
        expr("a?.b.c.d", "[[[\$a,'?.',\$b],'.',\$c],'.',\$d]")
        // chaining after `?.[k]` and `?.(args)` also flattens
        expr("a?.[0].c", "[[\$a,['?.','[',0,']']],'.',\$c]")
        expr("a.b?.()", "[[\$a,'.',\$b],['?.','(',[],')']]")
        expr("a.b?.().c", "[[[\$a,'.',\$b],['?.','(',[],')']],'.',\$c]")
    }

    @Test
    fun testPathMix() {
        expr("(a)", "\$a")
        expr("(a).b", "[\$a,'.',\$b]")
        expr("a[(b)]", "[\$a,'[',\$b,']']")
        expr("a[b + 'c']", "[\$a,'[',[\$b,'+',c],']']")
    }

    @Test
    fun testObject() {
        // At statement position, { } is a block per ES6 spec.
        // Object literals at statement position must be wrapped in parens.
        expr("({})", "['{','}']")
        expr("({ a: 1 })", "['{',[\$a:,1],'}']")
        expr("({ a: 'b' })", "['{',[\$a:,b],'}']")
    }

    @Test
    fun testArray() {
        expr("[]", "['[',']']")
        expr("[1]", "['[',1,']']")
        expr("[1,]", "['[',1,']']")
        expr("[a]", "['[',\$a,']']")
        expr("['a']", "['[',a,']']")
        expr("[1,2]", "['[',1,2,']']")
        expr("[1,2,3]", "['[',1,2,3,']']")
    }

    @Test
    fun testFnExpr() {
        fnExpr("function(){}", "[function,['(',')'],['{','}']]")
        fnExpr("function(){ return true }", "[function,['(',')'],['{',['return',true],'}']]")
        fnExpr("function(a){ return a }", "[function,['(',\$a,')'],['{',['return',\$a],'}']]")
        fnExpr("function(a){ return { a } }", "[function,['(',\$a,')'],['{',['return',['{',\$a,'}']],'}']]")
        fnExpr("function(a){ return { a, b } }", "[function,['(',\$a,')'],['{',['return',['{',\$a,\$b,'}']],'}']]")
    }

    @Test
    fun testFnExprDefaultParams() {
        fnExpr("function(a = 1){ return a }", "[function,['(',[\$a,'=',1],')'],['{',['return',\$a],'}']]")
    }

    @Test
    fun testFnCall() {
        expr("a.b()", "[[\$a,'.',\$b],'(',[],')']")
        expr("foo()", "[\$foo,'(',[],')']")
        expr("foo.bar()", "[[\$foo,'.','\$bar'],'(',[],')']")
    }

    @Test
    fun testFnExprArrow() {
        expr("() => true", "[['(',')'],'=>',true]")
        expr("() => {}", "[['(',')'],'=>',['{','}']]")
        expr("a => true", "[\$a,'=>',true]")
        expr("(a) => true", "[['(',\$a,')'],'=>',true]")
        expr("(a, b) => true", "[['(',[\$a,','],\$b,')'],'=>',true]")
        expr("a => { return true }", "[\$a,'=>',['{',['return',true],'}']]")
        // arrow function with regex body - regex must be recognized after =>
        expr("s => /test/.test(s)", "[\$s,'=>',[['/test/','.',\$test],'(',\$s,')']]")
        expr("s => /^1.*/.test(s)", "[\$s,'=>',[['/^1.*/','.',\$test],'(',\$s,')']]")
    }

    @Test
    fun testVarStatement() {
        expr("var foo", "[var,\$foo]")
        expr("var foo, bar", "[var,\$foo,',',\$bar]")
        expr("var foo = 1", "[var,[\$foo,'=',1]]")
        expr("var foo = 1, bar = 2", "[var,[\$foo,'=',1],',',[\$bar,'=',2]]")
        expr("var a = 1 + 2, b = 3", "[var,[\$a,'=',[1,'+',2]],',',[\$b,'=',3]]")
    }

    @Test
    fun testConstMissingInitializer() {
        error("const a")
    }

    @Test
    fun testAssignStatement() {
        expr("a = 1", "[\$a,'=',1]")
        expr("a.b = 1", "[[\$a,'.',\$b],'=',1]")
        expr("a.b.c = 1", "[[[\$a,'.',\$b],'.',\$c],'=',1]")
        expr("a = 1 + 2", "[\$a,'=',[1,'+',2]]")
        expr("a = 2 * 3", "[\$a,'=',[2,'*',3]]")
        expr("a = function(){ return true }", "[\$a,'=',[function,['(',')'],['{',['return',true],'}']]]")
    }

    @Test
    fun testCommaExpression() {
        expr("a, b, c", "[\$a,',',\$b,','\$c]")
    }

    @Test
    fun testAssignBitShift() {
        expr("n >>>= 0", "[\$n,'>>>=',0]")
        expr("n >>= 0", "[\$n,'>>=',0]")
    }

    @Test
    fun testIfStatement() {
        expr("if (true) a = 1", "['if','(',true,')',[\$a,'=',1]]")
        expr("if (true) a = 1; else a = 2", "['if','(',true,')',[[\$a,'=',1]';'],'else',[\$a,'=',2]]")
    }

    @Test
    fun testForStatement() {
        expr("for(;;){}", "['for','(',';',';',')',['{','}']]")
    }

    @Test
    fun testUnary() {
        expr("!foo || bar", "[['!','\$foo'], '||', '\$bar']")
    }

    @Test
    fun testTernary() {
        expr("true ? 'foo' : bar", "[true,'?','foo',':',\$bar]")
        expr("0 && 1 ? 'foo' : bar", "[[0,'&&',1],'?','foo',':',\$bar]")
    }

    @Test
    fun testLogicalExpr() {
        expr("a < b", "[\$a,'<',\$b]")
        expr("x = a >= b", "[\$x,'=',[\$a,'>=',\$b]]")
    }

    @Test
    fun testTryStmt() {
        expr("try {} catch (e) {}", "['try',['{','}'],'catch','(',\$e,')',['{','}']]")
        expr("try {} finally {}", "['try',['{','}'],'finally',['{','}']]")
        expr("try {} catch (e) {} finally {}", "['try',['{','}'],'catch','(',\$e,')',['{','}'],'finally',['{','}']]")
        expr("try {} catch {}", "['try',['{','}'],'catch',['{','}']]")
        expr("try {} catch {} finally {}", "['try',['{','}'],'catch',['{','}'],'finally',['{','}']]")
    }

    @Test
    fun testTypeOf() {
        expr("typeof 'foo' === 'string'", "[['typeof','foo'],'===','string']")
    }

    @Test
    fun testDelete() {
        // UnaryExpression, same precedence tier as typeof / void — legal anywhere an
        // expression is, not only at statement position
        expr("delete o.a", "['delete',[\$o,'.',\$a]]")
        expr("var d = delete o.a", "[var,[\$d,'=',['delete',[\$o,'.',\$a]]]]")
        expr("if (delete o.a) {}", "[if,'(',['delete',[\$o,'.',\$a]],')',['{','}']]")
        expr("(delete o.a) === true", "[['delete',[\$o,'.',\$a]],'===',true]")
        expr("[delete o.a]", "['[',['delete',[\$o,'.',\$a]],']']")
        expr("() => delete o.a", "[['(',')'],'=>',['delete',[\$o,'.',\$a]]]")
        expr("delete o.a === true", "[['delete',[\$o,'.',\$a]],'===',true]")
    }

    @Test
    fun testSwitchDefaultNotLast() {
        expr("switch (x) { default: a; case 1: b }",
                "[switch,'(',\$x,')','{',[default,':',[\$a,';']],[case,1,':',\$b],'}']")
        error("switch (x) { default: a; default: b }")
    }

    @Test
    fun testDuplicateProtoSetter() {
        // B.3.1: at most one `__proto__: value` proto-setter per object literal,
        // in either spelling
        error("({__proto__: a, __proto__: b})")
        error("({__proto__: a, '__proto__': b})")
        // every other spelling is an ordinary property and may repeat freely
        parses("({__proto__: a, ['__proto__']: b})")
        parses("({__proto__: a, __proto__() {}})")
        parses("({__proto__, __proto__: b})")
        parses("({__proto__: a, get __proto__() {}})")
        // the cover grammar drops the rule for destructuring patterns
        parses("({__proto__: a, __proto__: b} = {})")
    }


    @Test
    fun testHashbang() {
        program("#!/usr/bin/env node\n1", "{PROGRAM:[1,EOF]}")
        // only at the very first character — everywhere else `#` starts a private name
        error("\n#!/usr/bin/env node")
        error("1 #! 2")
        error("var a = 1; #!x")
    }

    @Test
    fun testTrailingDotNumber() {
        expr("1.", "1.0")
        expr("1.e3", "1000.0")
        // only ONE dot belongs to the literal — the second is member access
        expr("1..toString()", "[[1.0,'.',\$toString],'(',[],')']")
        expr("1.5.toString()", "[[1.5,'.',\$toString],'(',[],')']")
        // `1.toString()` has no dot left for the member access — a SyntaxError, as per spec
        error("1.toString()")
    }

    @Test
    fun testAsiAcrossComments() {
        // a comment between the newline and the next token must not hide the line break
        program("var a = 1\n/* c */ var b = 2", "{PROGRAM:[[var,[\$a,'=',1]],[var,[\$b,'=',2]],EOF]}")
        program("var a = 1\n// c\nvar b = 2", "{PROGRAM:[[var,[\$a,'=',1]],[var,[\$b,'=',2]],EOF]}")
        // a LineTerminator INSIDE a block comment counts as a line break for ASI
        program("var a = 1 /* multi\n*/ var b = 2", "{PROGRAM:[[var,[\$a,'=',1]],[var,[\$b,'=',2]],EOF]}")
        // no line break anywhere — still an error
        error("var a = 1 /* c */ var b = 2")
    }

    @Test
    fun testPostfixAfterLineTerminatorIsPrefix() {
        // ES 13.4: no LineTerminator between the operand and a postfix `++`/`--`
        program("a\n++b", "{PROGRAM:[\$a,['++',\$b],EOF]}")
        program("a\n--b", "{PROGRAM:[\$a,['--',\$b],EOF]}")
        program("a /*\n*/ ++b", "{PROGRAM:[\$a,['++',\$b],EOF]}")
        program("a /* c */ ++", "{PROGRAM:[[\$a,'++'],EOF]}")
        expr("a++", "[\$a,'++']")
        // `a\n++` alone leaves the prefix `++` without an operand
        error("a\n++")
    }

    @Test
    fun testRestParamPattern() {
        expr("function f(...[a, b]) {}",
                "[function,\$f,['(',['...',['[',\$a,\$b,']']],')'],['{','}']]")
        expr("function f(...{length}) {}",
                "[function,\$f,['(',['...',['{',\$length,'}']],')'],['{','}']]")
        error("function f(...[a], b) {}")
    }

    @Test
    fun testInstanceOf() {
        expr("foo instanceof Foo", "[\$foo, 'instanceof', \$Foo]")
    }

    @Test
    fun testNewExprPrecedence() {
        // new binds to constructor call only
        expr("new Foo()", "[new,[\$Foo,'(',[],')']]]")
        // .bar is OUTSIDE the new expression
        expr("new Foo().bar", "[[new,[\$Foo,'(',[],')']],'.',\$bar]")
        // .bar() call is OUTSIDE the new expression
        expr("new Foo().bar()", "[[[new,[\$Foo,'(',[],')']],'.',\$bar],'(',[],')']")
        // chained member access
        expr("new Foo().bar.baz", "[[[new,[\$Foo,'(',[],')']],'.',\$bar],'.',\$baz]")
        // new without parens followed by member
        expr("new Foo.bar()", "[new,[[\$Foo,'.',\$bar],'(',[],')']]]")
    }

    @Test
    fun testSyntaxError() {
        error("function")
    }

    @Test
    fun testTemplate() {
        expr("``", "['`','`']")
        expr("`foo`", "['`','foo','`']")
        // QUIRK Q206 (fixed): upstream accepted an empty placeholder and only a single AssignmentExpression
        error("`\${}`")
        error("`[\${}]`")
        expr("`\${a, b}`", "['`','\${',[\$a,',',\$b],'}','`']")
        expr("`\${foo}`", "['`','\${', '\$foo', '}','`']")
        expr("`\${1 + 2}`", "['`','\${',[1,'+',2],'}','`']")
        expr("`[\${1}]`", "['`','[','\${',1,'}',']','`']")
    }

    @Test
    fun testWhiteSpaceCounting() {
        var token = firstNumber("/* */  1")
        assertEquals(0, token.line)
        assertEquals(7, token.col)
        assertEquals(7, token.pos)
        token = firstNumber("/* \n* \n*/\n 1")
        assertEquals(3, token.line)
        assertEquals(1, token.col)
        assertEquals(11, token.pos)
        token = firstNumber("// foo \n // bar \n1")
        assertEquals(2, token.line)
        assertEquals(0, token.col)
        token = firstNumber("\n  \n  1")
        assertEquals(2, token.line)
        assertEquals(2, token.col)
        assertEquals(6, token.pos)
    }

    @Test
    fun testBacktickEdgeCases() {
        error("`")
    }

    @Test
    fun testRegexEofEdgeCases() {
        error("<x>x</")
        error("<foo>foo</foo>\n")
    }

    // ========== Error Recovery Tests ==========

    @Test
    fun testErrorRecoveryEnabled() {
        val parser = JsParser("let x = 1", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertFalse(parser.hasErrors)
        assertNotNull(parser.ast)
    }

    @Test
    fun testIncompleteExpression() {
        // User is typing: let x = 1 +
        val parser = JsParser("let x = 1 +", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
        val errors = parser.errors
        assertFalse(errors.isEmpty())
        // Should have partial AST
        val varStmt = ast.findFirstChild(NodeType.VAR_STMT)
        assertNotNull(varStmt)
    }

    @Test
    fun testIncompleteBlock() {
        // Unclosed block
        val parser = JsParser("function foo() { let x = 1", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
        // Should have partial AST
        val fnExpr = ast.findFirstChild(NodeType.FN_EXPR)
        assertNotNull(fnExpr)
    }

    @Test
    fun testIncompleteIfStatement() {
        // Missing closing paren
        val parser = JsParser("if (true { x = 1 }", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
        val ifStmt = ast.findFirstChild(NodeType.IF_STMT)
        assertNotNull(ifStmt)
    }

    @Test
    fun testIncompleteForLoop() {
        // Incomplete for loop
        val parser = JsParser("for (let i = 0; i < 10", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
        val forStmt = ast.findFirstChild(NodeType.FOR_STMT)
        assertNotNull(forStmt)
    }

    @Test
    fun testIncompleteFunctionCall() {
        // Unclosed function call
        val parser = JsParser("foo(1, 2", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
        // FN_CALL_EXPR modifies REF_EXPR, so we check for FN_CALL_ARGS which is inside it
        val fnCallArgs = ast.findFirstChild(NodeType.FN_CALL_ARGS)
        assertNotNull(fnCallArgs)
    }

    @Test
    fun testIncompleteArray() {
        // Unclosed array
        val parser = JsParser("[1, 2, 3", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
        val arr = ast.findFirstChild(NodeType.LIT_ARRAY)
        assertNotNull(arr)
    }

    @Test
    fun testIncompleteTemplate() {
        // Unclosed template literal
        val parser = JsParser("`hello \${name", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
        val template = ast.findFirstChild(NodeType.LIT_TEMPLATE)
        assertNotNull(template)
    }

    @Test
    fun testMultipleStatements() {
        // First statement incomplete, second complete
        val parser = JsParser("let x = 1 +\nlet y = 2", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
        // Should still parse both statements
        val varStmts = ast.findAll(NodeType.VAR_STMT)
        assertEquals(2, varStmts.size)
    }

    @Test
    fun testGetAstReturnsCorrectNode() {
        val parser = JsParser("let x = 1", true)
        parser.parse()
        val ast = parser.ast
        assertNotNull(ast)
        assertEquals(NodeType.PROGRAM, ast.type)
    }

    @Test
    fun testErrorRecoveryPreservesAstStructure() {
        // Complete code should have same structure with or without error recovery
        val code = "let x = 1 + 2"
        val parser1 = JsParser(code, false)
        val parser2 = JsParser(code, true)
        val ast1 = parser1.parse()
        val ast2 = parser2.parse()
        assertFalse(parser2.hasErrors)
        // Structure should be equivalent
        assertEquals(ast1.size, ast2.size)
    }

    @Test
    fun testErrorPositionTracking() {
        val parser = JsParser("let x = ", true)
        parser.parse()
        assertTrue(parser.hasErrors)
        val error = parser.errors[0]
        assertNotNull(error)
        assertTrue(error.line > 0)
        assertTrue(error.column > 0)
    }

    @Test
    fun testIncompleteTernary() {
        // Missing colon branch
        val parser = JsParser("x ? y", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
    }

    @Test
    fun testDotPropertyAccessIncomplete() {
        // Missing property after dot
        val parser = JsParser("foo.", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
    }

    @Test
    fun testIncompleteSwitchStatement() {
        // Unclosed switch
        val parser = JsParser("switch (x) { case 1: a = 1", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors)
        val switchStmt = ast.findFirstChild(NodeType.SWITCH_STMT)
        assertNotNull(switchStmt)
    }

    @Test
    fun testIncompleteObjectProperty() {
        // Identifier without colon followed by another property
        val code = "const x = {\n    f\n    bar: 1\n}"
        val parser = JsParser(code, true)
        val ast = parser.parse()
        assertTrue(parser.hasErrors)
        assertNotNull(ast)
    }

    @Test
    fun testIncompleteArrayElement() {
        // Array with malformed element (identifier without comma)
        val code = "[1, a b, 3]"
        val parser = JsParser(code, true)
        val ast = parser.parse()
        assertTrue(parser.hasErrors)
        assertNotNull(ast)
        val arr = ast.findFirstChild(NodeType.LIT_ARRAY)
        assertNotNull(arr)
    }

    @Test
    fun testIncompleteFunctionCallArg() {
        // Function call with malformed argument
        val code = "foo(1, a b, 3)"
        val parser = JsParser(code, true)
        val ast = parser.parse()
        assertTrue(parser.hasErrors)
        assertNotNull(ast)
    }

    @Test
    fun testIncompleteFunctionDeclArg() {
        // Function declaration with malformed parameter
        val code = "function foo(a, b c, d) { return 1 }"
        val parser = JsParser(code, true)
        val ast = parser.parse()
        assertTrue(parser.hasErrors)
        assertNotNull(ast)
        val fn = ast.findFirstChild(NodeType.FN_EXPR)
        assertNotNull(fn)
    }

    @Test
    fun testIncompleteSwitchCase() {
        // Switch where case_block loop might get stuck - invalid token after case content
        // Using 'else' which can't start a statement in this context
        val code = "switch (x) { case 1: a; else case 2: b }"
        val parser = JsParser(code, true)
        val ast = parser.parse()
        // Should recover and parse, key is it doesn't hang
        assertNotNull(ast)
        val switchStmt = ast.findFirstChild(NodeType.SWITCH_STMT)
        assertNotNull(switchStmt)
    }

    @Test
    fun testIncompleteSwitchDefault() {
        // Switch where default_block loop might get stuck
        val code = "switch (x) { default: a; else }"
        val parser = JsParser(code, true)
        val ast = parser.parse()
        // Should recover and parse, key is it doesn't hang
        assertNotNull(ast)
        val switchStmt = ast.findFirstChild(NodeType.SWITCH_STMT)
        assertNotNull(switchStmt)
    }

    @Test
    fun testMultipleBareIdentifiersInObject() {
        // Multiple identifiers without punctuation (e.g., uncommented comment)
        val code = "const x = {\n    Base rates for coverages\n    bar: 1\n}"
        val parser = JsParser(code, true)
        val ast = parser.parse()
        assertTrue(parser.hasErrors)
        assertNotNull(ast)
    }

    @Test
    fun testBlockWithExpressionStatementNoError() {
        // Block containing expression statement should not be flagged as error
        // { console.log() } is valid JS - a block with an expression statement
        val parser = JsParser("{ console.log() }", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertFalse(parser.hasErrors, "Expected no errors for valid block statement, but got: " + parser.errors)
        // Should have a BLOCK node, not LIT_OBJECT
        val block = ast.findFirstChild(NodeType.BLOCK)
        assertNotNull(block, "Expected BLOCK node but didn't find one")
    }

    @Test
    fun testBlockWithMultipleStatements() {
        // Block with multiple statements
        val parser = JsParser("{ let x = 1; console.log(x) }", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertFalse(parser.hasErrors, "Expected no errors for valid block, but got: " + parser.errors)
        val block = ast.findFirstChild(NodeType.BLOCK)
        assertNotNull(block, "Expected BLOCK node but didn't find one")
    }

    @Test
    fun testObjectLiteralStillWorks() {
        // Valid object literal should still work
        val parser = JsParser("let x = { a: 1, b: 2 }", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertFalse(parser.hasErrors, "Expected no errors for valid object, but got: " + parser.errors)
        val obj = ast.findFirstChild(NodeType.LIT_OBJECT)
        assertNotNull(obj, "Expected LIT_OBJECT node but didn't find one")
    }

    @Test
    fun testObjectWithInvalidSecondElement() {
        // Object where second element is invalid should still error
        val parser = JsParser("let x = { a: 1, b c }", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors, "Expected error for invalid object element")
    }

    @Test
    fun testParenthesizedExpressionNoError() {
        // Parenthesized expression should not be flagged as error
        // (places + 5) is valid JS - not arrow function params
        val parser = JsParser("(places + 5)", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertFalse(parser.hasErrors, "Expected no errors for valid paren expression, but got: " + parser.errors)
        val paren = ast.findFirstChild(NodeType.PAREN_EXPR)
        assertNotNull(paren, "Expected PAREN_EXPR node but didn't find one")
    }

    @Test
    fun testArrowFunctionStillWorks() {
        // Valid arrow function should still work
        val parser = JsParser("(a, b) => a + b", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertFalse(parser.hasErrors, "Expected no errors for valid arrow fn, but got: " + parser.errors)
        val arrow = ast.findFirstChild(NodeType.FN_ARROW_EXPR)
        assertNotNull(arrow, "Expected FN_ARROW_EXPR node but didn't find one")
    }

    @Test
    fun testArrowFunctionWithInvalidSecondParam() {
        // Arrow function where second param is invalid should still error
        val parser = JsParser("(a, b c) => a + b", true)
        val ast = parser.parse()
        assertNotNull(ast)
        assertTrue(parser.hasErrors, "Expected error for invalid function parameter")
    }

    @Test
    fun testCommaOperatorInParens() {
        val parser = JsParser("(1, 2, 3)")
        val ast = parser.parse()
        val paren = ast.findFirstChild(NodeType.PAREN_EXPR)
        assertNotNull(paren)
        val exprList = paren[1]
        assertEquals(NodeType.EXPR_LIST, exprList.type)
        assertEquals(3, exprList.findImmediateChildren(NodeType.EXPR).size)
    }

    @Test
    fun testIndirectEvalPattern() {
        val parser = JsParser("(0, eval)('x')")
        val ast = parser.parse()
        assertFalse(parser.hasErrors, "Expected no errors, got: " + parser.errors)
        val paren = ast.findFirstChild(NodeType.PAREN_EXPR)
        assertNotNull(paren)
        val exprList = paren[1]
        assertEquals(NodeType.EXPR_LIST, exprList.type)
        assertEquals(2, exprList.findImmediateChildren(NodeType.EXPR).size)
    }

    @Test
    fun testCommaOperatorInReturn() {
        val parser = JsParser("function f() { return 1, 2, 3; }")
        val ast = parser.parse()
        assertFalse(parser.hasErrors)
        val ret = ast.findFirstChild(NodeType.RETURN_STMT)
        assertNotNull(ret)
        val exprList = ret[1]
        assertEquals(NodeType.EXPR_LIST, exprList.type)
        assertEquals(3, exprList.findImmediateChildren(NodeType.EXPR).size)
    }

    @Test
    fun testCommaOperatorInForSlots() {
        val parser = JsParser("for (i = 0, j = 0; i < 3; i++, j++) { }")
        val ast = parser.parse()
        assertFalse(parser.hasErrors)
        val forNode = ast.findFirstChild(NodeType.FOR_STMT)
        assertNotNull(forNode)
        // init slot (idx 2), cond slot (idx 4), update slot (idx 6)
        assertEquals(NodeType.EXPR_LIST, forNode[2].type)
        assertEquals(2, forNode[2].findImmediateChildren(NodeType.EXPR).size)
        assertEquals(NodeType.EXPR_LIST, forNode[4].type)
        assertEquals(NodeType.EXPR_LIST, forNode[6].type)
        assertEquals(2, forNode[6].findImmediateChildren(NodeType.EXPR).size)
    }

    @Test
    fun testCommaOperatorInIfWhileThrow() {
        val parser = JsParser("if (a, b) { while (x, y) throw 1, 2; }")
        val ast = parser.parse()
        assertFalse(parser.hasErrors)
        val ifNode = ast.findFirstChild(NodeType.IF_STMT)
        assertNotNull(ifNode)
        assertEquals(NodeType.EXPR_LIST, ifNode[2].type)
        val whileNode = ast.findFirstChild(NodeType.WHILE_STMT)
        assertNotNull(whileNode)
        assertEquals(NodeType.EXPR_LIST, whileNode[2].type)
        val throwNode = ast.findFirstChild(NodeType.THROW_STMT)
        assertNotNull(throwNode)
        assertEquals(NodeType.EXPR_LIST, throwNode[1].type)
    }

    @Test
    fun testObjectGetterSetter() {
        val parser = JsParser("var o = { get foo() { return 1; }, set bar(v) { this._v = v; } };")
        val ast = parser.parse()
        assertFalse(parser.hasErrors)
        val obj = ast.findFirstChild(NodeType.LIT_OBJECT)
        assertNotNull(obj)
        val elems = obj.findImmediateChildren(NodeType.OBJECT_ELEM)
        assertEquals(2, elems.size)
        // Each accessor element: [IDENT('get'/'set'), IDENT(name), FN_EXPR] (+ trailing COMMA).
        for (elem in elems) {
            val first = elem.first().text
            assertTrue("get".equals(first) || "set".equals(first))
            assertEquals(NodeType.FN_EXPR, elem[2].type)
        }
    }

    @Test
    fun testObjectComputedKey() {
        val parser = JsParser("var o = { [k]: 1, ['a' + 'b']: 2 };")
        val ast = parser.parse()
        assertFalse(parser.hasErrors)
        val obj = ast.findFirstChild(NodeType.LIT_OBJECT)
        assertNotNull(obj)
        val elems = obj.findImmediateChildren(NodeType.OBJECT_ELEM)
        assertEquals(2, elems.size)
        // Each computed-key element: [L_BRACKET, EXPR, R_BRACKET, COLON, EXPR]
        // (plus optional COMMA at end).
        for (elem in elems) {
            assertEquals("[", elem.first().text)
            assertEquals(NodeType.EXPR, elem[1].type)
            assertEquals("]", elem[2].text)
            assertEquals(":", elem[3].text)
            assertEquals(NodeType.EXPR, elem[4].type)
        }
    }

    @Test
    fun testObjectShorthandMethod() {
        val parser = JsParser("var o = { foo() { return 1; }, bar(a, b) { return a + b; } };")
        val ast = parser.parse()
        assertFalse(parser.hasErrors)
        val obj = ast.findFirstChild(NodeType.LIT_OBJECT)
        assertNotNull(obj)
        val elems = obj.findImmediateChildren(NodeType.OBJECT_ELEM)
        assertEquals(2, elems.size)
        // Each element's second child is the synthetic FN_EXPR (with or without
        // a trailing COMMA in position 2).
        for (elem in elems) {
            assertEquals(NodeType.FN_EXPR, elem[1].type)
            // The synthetic FN_EXPR has [FN_DECL_ARGS, BLOCK] (no leading `function` keyword).
            assertEquals(NodeType.FN_DECL_ARGS, elem[1].first().type)
            assertEquals(NodeType.BLOCK, elem[1].last().type)
        }
    }

    @Test
    fun `regex or division after closing brace and paren (Q524)`() {
        for (src in listOf(
            "x = {} / 2", "({}) / 2", "a = function(){} / 2", "x = `\${a}/b/`", "if (x) {} /re/.test(s)",
            "{}\n/re/.test(s)", "function f(){}\n/a/.test(s)", "if (x) /re/.test(s)", "x = a ? {} / 2 : {a: 1} / 2",
            "x = {a: {b: 1} / 2}", "a.return / 2",
        )) parses(src)
        error("x = {} /re/")
        error("a = function(){} /re/")
    }
}
