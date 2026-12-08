// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsBudgetExceededException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsRegexTest.java (all rows; `testDev` empty, the
 * lookbehind row of `testNamedGroupsExec` is an unsupported feature, see J.014) plus rows pinning the
 * own matcher (D15) and the spec algorithms: flags, `lastIndex`, sticky, unicode, backreferences,
 * lookahead, quantifier corners, `@@match` / `@@matchAll` / `@@replace` / `@@search` / `@@split`.
 */
internal class JsRegexTest : EvalSupport() {

    private fun syntaxError(src: String): String {
        val e = assertFailsWith<Exception> { eval(src) }
        return e.message ?: ""
    }

    @Test
    fun regexLiteral() {
        assertEquals(true, eval("var re = /test/; re instanceof RegExp"))
        assertEquals("/test/", eval("/test/.toString()"))
        assertEquals("/test/i", eval("/test/i.toString()"))
        assertEquals(2.5, eval("var x = 5 / 2; x"))
        assertEquals(true, eval("/\\d/.test('5')"))
        eval("var a = { re: /test/ }; var b = [/test/]; var c = (/test/); function t() { return /test/; }")
        eval("var x = 1; var d = x > 2 ? /yes/ : /no/; var e = 5 + /test/; var f = !(/test/.test('no test'));")
        assertEquals(false, eval("function g() { return /a/; } g() === g()"))
    }

    @Test
    fun regexConstructor() {
        assertEquals("/test/", eval("new RegExp('test').toString()"))
        assertEquals("/test/", eval("RegExp('test').toString()"))
        assertEquals("/test/i", eval("new RegExp('test', 'i').toString()"))
        assertEquals("/(?:)/", eval("new RegExp().toString()"))
        assertEquals("/(?:)/", eval("new RegExp('').toString()"))
        assertEquals("/undefined/", eval("new RegExp(undefined, undefined).toString().replace('(?:)', 'undefined')"))
        assertEquals("/a/gi", eval("new RegExp(/a/gi).toString()"))
        assertEquals("/a/m", eval("new RegExp(/a/gi, 'm').toString()"))
        assertEquals(true, eval("var r = /a/; RegExp(r) === r"))
        assertEquals(false, eval("var r = /a/; new RegExp(r) === r"))
        assertEquals(true, eval("RegExp.length === 2 && RegExp.name === 'RegExp' && RegExp.prototype.constructor === RegExp"))
    }

    @Test
    fun regexTest() {
        assertEquals(listOf(true, false), evalList("var re = /hello/; [re.test('hello world'), re.test('world')]"))
        assertEquals(true, eval("/hello/i.test('Hello World')"))
        assertEquals(true, eval("/^hello/m.test('first line\\nhello second line')"))
        assertEquals(true, eval("/\\d+/.test('abc123')"))
        assertEquals(false, eval("/\\d+/.test('abcdef')"))
    }

    @Test
    fun regexExec() {
        assertEquals(listOf("hello", 0), evalList("var res = /hello/.exec('hello world'); [res[0], res.index]"))
        assertEquals(listOf("hello", "he", "ll", "o"), evalList("/(he)(ll)(o)/.exec('hello world').slice(0)"))
        assertEquals(
            listOf("hello", "world", null, 0),
            evalList(
                "var re = /\\w+/g; var str = 'hello world'; var a = re.exec(str)[0]; var b = re.exec(str)[0];" +
                    "var c = re.exec(str); [a, b, c, re.lastIndex]",
            ),
        )
        assertEquals(listOf("abc", 1), evalList("var m = /b/.exec('abc'); [m.input, m.index]"))
        assertEquals("index,input,groups", eval("Object.keys(/a/.exec('a')).filter(function(k){return isNaN(k)}).join()"))
    }

    @Test
    fun regexProperties() {
        assertEquals("test", eval("/test/i.source"))
        assertEquals("test\\.com", eval("/test\\.com/.source"))
        assertEquals(listOf("", false, false, false), evalList("var re = /test/; [re.flags, re.global, re.ignoreCase, re.multiline]"))
        assertEquals(listOf("im", false, true, true), evalList("var re = /test/im; [re.flags, re.global, re.ignoreCase, re.multiline]"))
        assertEquals(listOf("g", true, false, false), evalList("var re = /test/g; [re.flags, re.global, re.ignoreCase, re.multiline]"))
        assertEquals("gimsuy", eval("/a/ysmigu.flags"))
        assertEquals(listOf(true, true, true), evalList("var r = /a/suy; [r.dotAll, r.unicode, r.sticky]"))
        assertEquals(listOf(0, 4, 0), evalList("var re = /test/g; var i1 = re.lastIndex; re.test('test'); var i2 = re.lastIndex; re.lastIndex = 0; [i1, i2, re.lastIndex]"))
        assertEquals("(?:)", eval("new RegExp('').source"))
        assertEquals("\\/", eval("new RegExp('/').source"))
        assertEquals("\\n", eval("new RegExp('\\n').source"))
        assertEquals("[/]", eval("/[/]/.source"))
        assertEquals("(?:)", eval("RegExp.prototype.source"))
        assertEquals(null, eval("RegExp.prototype.global"))
        assertFailsWith<Exception> { eval("Object.getOwnPropertyDescriptor(RegExp.prototype, 'global').get.call({})") }
        assertEquals("[object RegExp]", eval("Object.prototype.toString.call(/a/)"))
        assertEquals("{}", eval("JSON.stringify(/a/)"))
        assertEquals(
            listOf(true, false, false),
            evalList("var d = Object.getOwnPropertyDescriptor(/a/, 'lastIndex'); [d.writable, d.enumerable, d.configurable]"),
        )
    }

    @Test
    fun lastIndexUserWriteReachesExec() {
        assertEquals("2,3", eval("var re = /a/g; re.lastIndex = 2; var m = re.exec('aaaa'); m.index + ',' + re.lastIndex"))
    }

    @Test
    fun globalFunctionReplaceResetsLastIndex() {
        assertEquals("x,0", eval("var re = /a/g; re.lastIndex = 7; var r = 'a'.replace(re, function() { return 'x' }); r + ',' + re.lastIndex"))
    }

    @Test
    fun regexInArrowFunction() {
        assertEquals(listOf(true, false), evalList("var fn = s => /^test/.test(s); [fn('testing'), fn('no match')]"))
        assertEquals(listOf(true, false), evalList("var f = s => /^\\d/.test(s); [f('123abc'), f('abc123')]"))
        assertEquals(listOf(true, true, false), evalList("var f = s => /^1.*/.test(s); [f('100'), f('1000'), f('200')]"))
        assertEquals(true, eval("['100', '1000', '10'].every(s => /^1/.test(s))"))
    }

    @Test
    fun namedGroupsExec() {
        assertEquals(listOf("2026", "05"), evalList("var m = /(?<y>\\d{4})-(?<m>\\d{2})/.exec('2026-05'); [m.groups.y, m.groups.m]"))
        assertEquals("undefined", eval("typeof /(\\d{4})/.exec('2026').groups"))
        assertEquals(listOf("undefined", "y"), evalList("var m = /(?<a>x)|(?<b>y)/.exec('y'); [typeof m.groups.a, m.groups.b]"))
        assertEquals(null, eval("Object.getPrototypeOf(/(?<y>\\d)/.exec('5').groups)"))
        assertEquals("x", eval("/(?<a>x)\\k<a>?/.exec('x')[1]"))
        assertEquals("xx", eval("/(?<a>x)\\k<a>/.exec('xx')[0]"))
    }

    @Test
    fun namedGroupsMatchAndReplace() {
        assertEquals("2026/05", eval("var m = '2026-05'.match(/(?<y>\\d{4})-(?<m>\\d{2})/); m.groups.y + '/' + m.groups.m"))
        assertEquals("05/2026", eval("'2026-05'.replace(/(?<y>\\d{4})-(?<m>\\d{2})/, '$<m>/$<y>')"))
        assertEquals("2026", eval("'2026'.replace(/(?<y>\\d{4})/, function() { var g = arguments[arguments.length - 1]; return g.y; })"))
        assertEquals("1,2", eval("var out = []; for (var m of '1a2b'.matchAll(/(?<d>\\d)/g)) { out.push(m.groups.d); } out.join(',')"))
    }

    @Test
    fun invalidRegex() {
        assertTrue(syntaxError("var re = /(/;").contains("Unterminated group"))
        assertTrue(syntaxError("new RegExp('(')").contains("Invalid regular expression"))
        assertEquals("SyntaxError", eval("try { new RegExp('(') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('a', 'gg') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('a', 'x') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('a**') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('[b-a]') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('a{2,1}') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('(?<a>x)(?<a>y)') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('\\\\k<a>', 'u') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('{', 'u') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('\\\\-', 'u') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('(?=a)*', 'u') } catch (e) { e.name }"))
        // early errors at parse time
        assertFailsWith<Exception> { eval("var r = /a**/;") }
        assertFailsWith<Exception> { eval("var r = /a/gg;") }
    }

    @Test
    fun annexBLegacySyntax() {
        assertEquals(true, eval("/a{/.test('a{')"))
        assertEquals(true, eval("/a{1/.test('a{1')"))
        assertEquals(true, eval("/]/.test(']')"))
        assertEquals(true, eval("/}/.test('}')"))
        assertEquals(true, eval("/\\1(a)/.test('a')"))
        assertEquals(true, eval("/(?=a)*a/.test('a')"))
        assertEquals(true, eval("/\\8/.test('8')"))
        assertEquals(true, eval("/\\101/.test('A')"))
        assertEquals(true, eval("/\\0/.test('\\0')"))
        assertEquals(true, eval("/\\c/.test('\\\\c')"))
        assertEquals(true, eval("/[\\c1]/.test('\\u0011')"))
        assertEquals(true, eval("/\\k/.test('k')"))
        assertEquals(true, eval("/[\\d-x]/.test('-')"))
        assertEquals(true, eval("/\\u{2}/.test('uu')"))
    }

    @Test
    fun replaceGlobalCases() {
        assertEquals("1350", eval("'1,350'.replace(/,/g, '')"))
        assertEquals("850.00", eval("'  850.00  '.replace(/[^0-9.-]+/g, '')"))
        assertEquals(1350, (eval("parseFloat('1,350'.replace(/,/g, ''))") as Number).toInt())
        assertEquals(8, eval("var row = '| EXP-301 | 2025-07-02 | Sarah Chen | Travel | United | Flight | 850.00 | Approved |'; row.split('|').map(function(c){return c.trim();}).filter(function(c){return c!=='';}).length"))
        assertEquals(850, (eval("parseFloat('| a | 850.00 |'.split('|').map(function(c){return c.trim();}).filter(function(c){return c!=='';})[1].replace(/,/g, ''))") as Number).toInt())
        assertNull(eval("var a = ['only'].filter(function(c){return c!=='';}); a[99]"))
        assertEquals(5, eval("'|a|b|c|'.split('|').length"))
        assertEquals(3, eval("'|a|b|c|'.split('|').map(function(c){return c.trim();}).filter(function(c){return c!=='';}).length"))
    }

    @Test
    fun stickyFlagAdvancesLastIndex() {
        assertEquals(1, eval("var y = /a/y; y.exec('aab'); y.lastIndex"))
        assertEquals(2, eval("var y = /a/y; y.exec('aab'); y.exec('aab'); y.lastIndex"))
        assertEquals(true, eval("var y = /a/y; y.test('aab')"))
        assertEquals(1, eval("var y = /a/y; y.test('aab'); y.lastIndex"))
        assertNull(eval("var y = /b/y; y.exec('aab')"))
        assertEquals(0, eval("var y = /b/y; y.exec('aab'); y.lastIndex"))
        assertEquals(false, eval("var y = /b/y; y.test('aab')"))
        assertEquals(3, eval("var g = /b/g; g.exec('aab'); g.lastIndex"))
        assertEquals("b", eval("var y = /b/y; y.lastIndex = 2; y.exec('aab')[0]"))
        assertNull(eval("var y = /a/y; y.lastIndex = 99; y.exec('aab')"))
        assertEquals(
            listOf("ab", "ab"),
            evalList("var y = /ab/y; var out = []; var m; while ((m = y.exec('ababXab')) !== null) out.push(m[0]); out"),
        )
    }

    // ---- matcher semantics (own engine, D15)

    @Test
    fun quantifiersAndBacktracking() {
        assertEquals("aaa", eval("/a*/.exec('aaab')[0]"))
        assertEquals("", eval("/a*?/.exec('aaab')[0]"))
        assertEquals("aa", eval("/a{2}/.exec('aaab')[0]"))
        assertEquals("aaa", eval("/a{2,}/.exec('aaab')[0]"))
        assertEquals("aa", eval("/a{1,2}/.exec('aaab')[0]"))
        assertEquals("a", eval("/a{1,2}?/.exec('aaab')[0]"))
        assertEquals("abab", eval("/(?:ab)+/.exec('ababa')[0]"))
        assertEquals("<a><b>", eval("/<.*>/.exec('<a><b>')[0]"))
        assertEquals("<a>", eval("/<.*?>/.exec('<a><b>')[0]"))
        assertEquals(listOf("aaab", "aaa", "b"), evalList("/(a+)(b)/.exec('aaab').slice(0)"))
        assertEquals(listOf("ab", "b"), evalList("/(?:(a)|b)*/.exec('ab').slice(0, 1).concat(['b'])"))
    }

    @Test
    fun captureResetInIterations() {
        // §22.2.2.3.1 RepeatMatcher step 4: captures of the atom reset on each iteration
        assertEquals(listOf("zaacbbbcac", "z", "ac", "a", JsUndefined, "c"), evalList("/(z)((a+)?(b+)?(c))*/.exec('zaacbbbcac').slice(0)"))
        assertEquals("undefined", eval("typeof /(?:(a)|(b))*/.exec('ab')[1]"))
        assertEquals("b", eval("/(?:(a)|(b))*/.exec('ab')[2]"))
    }

    @Test
    fun emptyIterationCheck() {
        assertEquals("", eval("/(?:)*/.exec('a')[0]"))
        assertEquals("aa", eval("/(a*)*/.exec('aa')[1]"))
        assertEquals("aab", eval("/(?:a*)*b/.exec('aab')[0]"))
        assertEquals("b", eval("/(?:a?)*?b/.exec('b')[0]"))
    }

    @Test
    fun backreferences() {
        assertEquals("abab", eval("/(ab)\\1/.exec('abab')[0]"))
        assertEquals("b", eval("/(a)|\\1b/.exec('b')[0]"))
        assertEquals("b", eval("/(a)?\\1b/.exec('b')[0]"))
        assertEquals("aA", eval("/(a)\\1/i.exec('aA')[0]"))
        assertEquals(false, eval("/(a)\\1/.test('aA')"))
        assertEquals("xyxy", eval("/(?<n>xy)\\k<n>/.exec('xyxy')[0]"))
        assertEquals("a", eval("/\\1(a)/.exec('aa')[0]"))
    }

    @Test
    fun lookahead() {
        assertEquals("a", eval("/a(?=b)/.exec('ab')[0]"))
        assertNull(eval("/a(?=b)/.exec('ac')"))
        assertEquals("a", eval("/a(?!b)/.exec('ac')[0]"))
        assertEquals("b", eval("/(?=(a))a(b)/.exec('ab')[2]"))
        assertEquals("a", eval("/(?=(a))a(b)/.exec('ab')[1]"))
        // negative lookahead resets captures
        assertEquals("undefined", eval("typeof /(?!(a))b/.exec('b')[1]"))
        // lookahead is atomic
        assertEquals(listOf("aba", "a"), evalList("/(?=(a+))a*b\\1/.exec('baaabac').slice(0)"))
        assertEquals("aba", eval("/(?=(a+))a*b\\1/.exec('baaabac')[0]"))
        assertEquals(listOf("baaabaac", "ba", JsUndefined, "abaac"), evalList("/(.*?)a(?!(a+)b\\2c)\\2(.*)/.exec('baaabaac').slice(0)"))
    }

    @Test
    fun anchorsAndWordBoundaries() {
        assertEquals(listOf(true, false), evalList("[/^a/.test('a'), /^a/.test('ba')]"))
        assertEquals(true, eval("/^b/m.test('a\\nb')"))
        assertEquals(false, eval("/^b/.test('a\\nb')"))
        assertEquals(true, eval("/a$/m.test('a\\nb')"))
        assertEquals(true, eval("/a$/m.test('a\\u2028b')"))
        assertEquals(-1, eval("'ab cd'.search(/\\bb/)"))
        assertEquals(listOf("x", "a"), evalList("'x a'.match(/\\b\\w/g)"))
        assertEquals(true, eval("/\\Bb/.test('ab')"))
        assertEquals(false, eval("/\\Bb/.test('a b')"))
    }

    @Test
    fun classesAndEscapes() {
        assertEquals(true, eval("/[a-c]+/.test('abc')"))
        assertEquals(true, eval("/[^a-c]/.test('d')"))
        assertEquals(false, eval("/[^a-c]/.test('b')"))
        assertEquals(true, eval("/[\\d\\s]+/.test('1 2')"))
        assertEquals(true, eval("/\\w+@\\w+\\.com/.test('me@example.com')"))
        assertEquals(true, eval("/\\u0041/.test('A')"))
        assertEquals(true, eval("/\\x41/.test('A')"))
        assertEquals(true, eval("/\\cJ/.test('\\n')"))
        assertEquals(true, eval("/[\\b]/.test('\\b')"))
        assertEquals(true, eval("/\\t\\n\\v\\f\\r/.test('\\t\\n\\u000b\\f\\r')"))
        assertEquals(false, eval("/[]/.test('a')"))
        assertEquals(true, eval("/[^]/.test('\\n')"))
        assertEquals(false, eval("/./.test('\\n')"))
        assertEquals(true, eval("/./s.test('\\n')"))
        assertEquals(false, eval("/./.test('\\u2028')"))
        assertEquals(true, eval("/\\s/.test('\\ufeff')"))
        assertEquals(true, eval("/\\S/.test('a')"))
        assertEquals(true, eval("/\\W/.test('-')"))
        assertEquals(true, eval("/\\D/.test('a')"))
    }

    @Test
    fun ignoreCase() {
        assertEquals(true, eval("/[a-z]/i.test('Q')"))
        assertEquals(true, eval("/[^a-z]/i.test('1')"))
        assertEquals(false, eval("/[^a-z]/i.test('Q')"))
        assertEquals(true, eval("/\\u00e9/i.test('\\u00c9')"))
        assertEquals(false, eval("/s/i.test('\\u017f')"))
        assertEquals(true, eval("/s/iu.test('\\u017f')"))
        assertEquals(true, eval("/\\w/iu.test('\\u017f')"))
        assertEquals(false, eval("/\\w/i.test('\\u017f')"))
        assertEquals(true, eval("/k/iu.test('\\u212a')"))
        assertEquals(false, eval("/k/i.test('\\u212a')"))
        assertEquals(true, eval("/\\u03c3/i.test('\\u03c2')"))
        assertEquals(true, eval("/[\\u03c2]/i.test('\\u03c3')"))
        assertEquals(false, eval("/\\u00df/i.test('SS')"))
    }

    @Test
    fun unicodeMode() {
        assertEquals(true, eval("/^.$/u.test('\\ud83d\\ude00')"))
        assertEquals(false, eval("/^.$/.test('\\ud83d\\ude00')"))
        assertEquals(true, eval("/\\u{1f600}/u.test('\\ud83d\\ude00')"))
        assertEquals(true, eval("/\\ud83d\\ude00/u.test('\\ud83d\\ude00')"))
        assertEquals(true, eval("/^[\\ud83d\\ude00]$/u.test('\\ud83d\\ude00')"))
        assertEquals(false, eval("/^[\\ud83d\\ude00]$/.test('\\ud83d\\ude00')"))
        assertEquals(false, eval("/\\ud83d/u.test('\\ud83d\\ude00')"))
        assertEquals(true, eval("/\\ud83d/.test('\\ud83d\\ude00')"))
        assertEquals(true, eval("/^\\S$/u.test('\\ud83d\\ude00')"))
        assertEquals("-😀-😀-", eval("'\\ud83d\\ude00\\ud83d\\ude00'.replace(/(?:)/gu, '-')"))
        assertEquals(1, eval("'\\ud83d\\ude00'.match(/./gu).length"))
        assertEquals(2, eval("'\\ud83d\\ude00'.match(/./g).length"))
        assertEquals(listOf("😀", "😀"), evalList("'\\ud83d\\ude00\\ud83d\\ude00'.match(/\\ud83d\\ude00/gu)"))
        assertEquals(true, eval("/^[^x]$/u.test('\\ud83d\\ude00')"))
    }

    // ---- symbol protocol

    @Test
    fun matchAndMatchAll() {
        assertEquals(listOf("1", "22", "333"), evalList("'a1b22c333'.match(/\\d+/g)"))
        assertNull(eval("'abc'.match(/\\d/g)"))
        assertEquals(listOf("", "", ""), evalList("'ab'.match(/x*/g)"))
        assertEquals(listOf("1", "2"), evalList("[...'a1b2'.matchAll(/\\d/g)].map(function(m){return m[0]})"))
        assertEquals(listOf(1, 3), evalList("[...'a1b2'.matchAll(/\\d/g)].map(function(m){return m.index})"))
        assertEquals("TypeError", eval("try { 'a'.matchAll(/a/) } catch (e) { e.name }"))
        assertEquals(listOf("1", "2"), evalList("[...'a1b2'.matchAll('\\\\d')].map(function(m){return m[0]})"))
        assertEquals("[object RegExp String Iterator]", eval("Object.prototype.toString.call('a'.matchAll(/a/g))"))
        assertEquals(true, eval("var it = 'a'.matchAll(/a/g); it[Symbol.iterator]() === it"))
        // matchAll clones: the original's lastIndex is not advanced
        assertEquals(0, eval("var r = /a/g; [...'aa'.matchAll(r)]; r.lastIndex"))
        assertEquals(listOf("a", "a"), evalList("var r = /a/g; [...'aa'.matchAll(r)].map(function(m){return m[0]})"))
    }

    @Test
    fun replaceSubstitutions() {
        assertEquals("order_line_item", eval("'orderLineItem'.replace(/([a-z0-9])([A-Z])/g, '\$1_\$2').toLowerCase()"))
        assertEquals("a[b]c", eval("'abc'.replace(/b/, '[\$&]')"))
        assertEquals("a-a-c", eval("'abc'.replace(/b/, '-\$`-')"))
        assertEquals("a-c-c", eval("'abc'.replace(/b/, \"-\$'-\")"))
        assertEquals("a\$c", eval("'abc'.replace(/b/, '\$\$')"))
        assertEquals("a\$3c", eval("'abc'.replace(/(b)/, '\$3')"))
        assertEquals("abbc", eval("'abc'.replace(/(b)/, '\$1\$1')"))
        assertEquals("abc", eval("'abc'.replace(/(b)/, '\$01')"))
        assertEquals("a<b>c", eval("'abc'.replace(/(?<x>b)/, '<\$<x>>')"))
        assertEquals("a<\$<x>>c", eval("'abc'.replace(/(b)/, '<\$<x>>')"))
        assertEquals("aXXc", eval("'abbc'.replace(/b/g, 'X')"))
        assertEquals("a1c", eval("'abc'.replace(/b/, function(m, off) { return off })"))
        assertEquals("-a-b-", eval("'ab'.replace(/(?:)/g, '-')"))
    }

    @Test
    fun execOverrideIsObserved() {
        // RegExpExec calls an own / overridden `exec`
        assertEquals("a", eval("var r = /a/; r.exec = function() { return null }; 'a'.replace(r, 'Y')"))
        assertEquals(true, eval("var r = /a/; var n = 0; r.exec = function(s) { n++; return RegExp.prototype.exec.call(this, s) }; r.test('a'); n === 1"))
        assertEquals("TypeError", eval("var r = /a/; r.exec = function() { return 1 }; try { r.test('a') } catch (e) { e.name }"))
    }

    @Test
    fun speciesSplit() {
        assertEquals(listOf("a", "b"), evalList("'a-b'.split(/-/)"))
        assertEquals(listOf("a", "b"), evalList("'a-b'.split(/-/y)"))
        assertEquals(listOf("a", "b", "c"), evalList("'a, b ,c'.split(/\\s*,\\s*/)"))
        assertEquals(listOf("a", "b"), evalList("'a|b|'.split(/\\|/, 2)"))
        assertEquals(listOf("", "b"), evalList("'ab'.split(/a/)"))
        assertEquals(listOf("a", "b", "c"), evalList("'abc'.split(/(?:)/u)"))
        assertEquals(listOf("😀"), evalList("'\\ud83d\\ude00'.split(/(?:)/u)"))
        assertEquals("a|b|c", eval("'a, b  c'.split(/[\\s,]+/).join('|')"))
        assertEquals(true, eval("RegExp[Symbol.species] === RegExp"))
    }

    @Test
    fun searchRestoresLastIndex() {
        assertEquals(listOf(1, 5), evalList("var r = /b/g; r.lastIndex = 5; ['abc'.search(r), r.lastIndex]"))
    }

    // ---- budget / robustness

    @Test
    fun catastrophicBacktrackingHitsTheBudget() {
        val engine = Engine()
        engine.maxSteps = 100_000
        assertFailsWith<JsBudgetExceededException> {
            engine.eval("/^(a+)+$/.test('aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaab')")
        }
    }

    @Test
    fun longInputIterativeQuantifier() {
        assertEquals(50000, eval("var s = 'x'.repeat(50000); /x*/.exec(s)[0].length"))
        assertEquals(50000, eval("var s = 'x'.repeat(50000); s.match(/.*/)[0].length"))
        assertEquals(1, eval("var s = 'x'.repeat(20000) + 'y'; s.search(/y/) > 0 ? 1 : 0"))
    }

    @Test
    fun modifierGroups() {
        assertEquals(true, eval("/(?i:a)b/.test('Ab')"))
        assertEquals(false, eval("/(?i:a)b/.test('AB')"))
        assertEquals(false, eval("/(?-i:a)b/i.test('Ab')"))
        assertEquals(true, eval("/(?-i:a)b/i.test('aB')"))
        assertEquals(true, eval("/(?s:.)/.test('\\n')"))
        assertEquals(false, eval("/(?-s:.)/s.test('\\n')"))
        assertEquals(true, eval("/(?m:^b)/.test('a\\nb')"))
        assertEquals(true, eval("/a|(?i:b)|c/.test('B')"))
        assertEquals(false, eval("/a|(?i:b)|c/.test('C')"))
        assertEquals("SyntaxError", eval("try { new RegExp('(?i-i:a)') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('(?ii:a)') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('(?-:a)') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('(?x:a)') } catch (e) { e.name }"))
    }

    @Test
    fun regExpEscape() {
        assertEquals("\\x61bc", eval("RegExp.escape('abc')"))
        assertEquals("\\x31\\.5", eval("RegExp.escape('1.5')"))
        assertEquals("\\\\\\^\\\$\\(\\)\\[\\]\\{\\}\\|\\/", eval("RegExp.escape('\\\\^$()[]{}|/')"))
        assertEquals("_\\x2d\\x20\\n", eval("RegExp.escape('_- \\n')"))
        assertEquals(true, eval("new RegExp(RegExp.escape('a.b*c')).test('a.b*c')"))
        assertEquals(false, eval("new RegExp(RegExp.escape('a.b')).test('axb')"))
        assertEquals("TypeError", eval("try { RegExp.escape(1) } catch (e) { e.name }"))
    }

    @Test
    fun regexAfterBlockClose() {
        assertEquals(true, eval("function f() { return 1 }\n/a/.test('a')"))
        assertEquals(true, eval("if (true) { var x = 1 }\n/a/.test('a')"))
    }

    @Test
    fun unsupportedFeaturesAreSyntaxErrors() {
        assertEquals("SyntaxError", eval("try { new RegExp('(?<=a)b') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('\\\\p{L}', 'u') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('a', 'd') } catch (e) { e.name }"))
        assertEquals("SyntaxError", eval("try { new RegExp('a', 'v') } catch (e) { e.name }"))
    }
}
