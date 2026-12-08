// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsStringTest.java.
 * Raw line feeds inside string literals are escapes here (a raw newline is a SyntaxError). Dropped: `testDev` (empty), `testEncoding` / `testDecoding` / `testByteArray*` (TextEncoder /
 * Uint8Array, D38). The regex rows (`testSearch`, `testSplitRegexSeparator`, `testReplace`, `testMatch`,
 * `testReplaceFunctionHonorsGlobalFlag`, `testSplitInterleavesCaptureGroups`) are ported (J.014). Changed expectation (Q516): `'a'.localeCompare('A')` is -1 (lower case
 * first), upstream 0. Added rows for the spec argument coercion / `$` substitution (Q512) and the
 * wrapper object.
 */
internal class JsStringTest : EvalSupport() {

    @Test
    fun stringConcat() {
        assertEquals("foobar", eval("'foo' + 'bar'"))
        assertEquals("abc", eval("'a' + 'b' + 'c'"))
        assertEquals("a1", eval("'a' + 1"))
        assertEquals("1a", eval("1 + 'a'"))
    }

    @Test
    fun stringWithEscapes() {
        assertEquals("foo\nbar", eval("'foo\\nbar'"))
        assertEquals("foo\nbar", eval("\"foo\\nbar\""))
        assertEquals("foo\nbarxxxbaz", eval("var a = 'xxx'; 'foo\\nbar' + a + 'baz'"))
        assertEquals("fooxxxbar", eval("'foo\\nbar'.replaceAll('\\n', 'xxx')"))
        assertEquals("fooxxxbar", eval("'foo\\nbar'.replaceAll(\"\\n\", 'xxx')"))
    }

    @Test
    fun stringConcatExpr() {
        assertEquals("foobar", eval("var a = function(){ return 'bar' }; 'foo' + a()"))
        assertEquals("foobar", eval("var a = ['bar']; b = 'foo' + a[0]; b"))
    }

    @Test
    fun stringAsArray() {
        assertEquals("o", eval("var a = 'foo'; a[1]"))
    }

    @Test
    fun stringTemplate() {
        assertEquals("foobar", eval("var a = 'foo'; `\${a}bar`"))
        assertEquals("\$foobar", eval("var a = 'foo'; `\$\${a}bar`"))
        assertEquals("Cost New: \$100", eval("var a = 100; `Cost New: \$\${a}`"))
        assertEquals("Cost New: \$\$100", eval("var a = 100; `Cost New: \$\$\${a}`"))
        assertEquals("foobar", eval("var a = x => 'foo'; `\${a()}bar`"))
        assertEquals("[1, 2, 3]", eval("`[\${[].map.call([1,2,3], String).join(', ')}]`"))
    }

    @Test
    fun callPrototype() {
        assertEquals(2, eval("''.indexOf.call('hello', 'll')"))
        assertEquals("el", eval("''.slice.call('hello', 1, 3)"))
        assertEquals("aaaaa", eval("''.repeat.call('a', 5)"))
    }

    @Test
    fun stringTemplateException() {
        val e = assertFailsWith<Exception> { eval("`\${foo}`") }
        assertTrue(e.message!!.contains("foo is not defined"), e.message)
    }

    @Test
    fun stringTemplateNested() {
        assertEquals("foofoo", eval("var name = 'foo'; `\${ name + `\${name}` }`"))
        assertEquals("[ xxfooxx ]", eval("var name = 'foo'; `[ \${name ? `xx\${name}xx` : ''} ]`"))
    }

    @Test
    fun stringConstructor() {
        assertEquals("", eval("a = String()"))
        match(get("a"), "''")
        assertEquals("undefined", eval("String(undefined)"))
        assertEquals("null", eval("String(null)"))
        assertEquals("42", eval("String(42)"))
        assertEquals("true", eval("String(true)"))
        assertEquals(true, eval("typeof String() === 'string'"))
        assertEquals("", eval("new String().valueOf()"))
        assertEquals("hello", eval("new String('hello').valueOf()"))
        assertEquals("", eval("new String"))
        assertEquals("", eval("new String()"))
        assertEquals("Symbol(x)", eval("String(Symbol('x'))"))
        assertEquals("TypeError", eval("try { new String(Symbol('x')) } catch (e) { e.name }"))
        assertEquals(true, eval("typeof new String() === 'object'"))
        assertEquals(true, eval("new String('hello') instanceof String"))
    }

    @Test
    fun stringApi() {
        assertEquals(3, eval("a = 'foobar'; a.indexOf('bar')"))
        assertEquals(3, eval("a = 'foo'; a.length"))
        assertEquals(true, eval("a = 'foobar'; a.startsWith('foo')"))
        assertEquals("FOObar", eval("a = 'foobar'; a.replaceAll('foo', 'FOO')"))
        matchEval("a = 'foo bar'; a.split(' ')", "['foo', 'bar']")
        assertEquals(3, eval("a = 'foobar'; a.indexOf('bar', 1)"))
        assertEquals(-1, eval("a = 'foobar'; a.indexOf('bar', 4)"))
        assertEquals(true, eval("a = 'foobar'; a.startsWith('bar', 3)"))
        assertEquals("o", eval("a = 'foobar'; a.charAt(1)"))
        assertEquals("", eval("a = 'foobar'; a.charAt(10)"))
        assertEquals(111, eval("a = 'foobar'; a.charCodeAt(1)"))
        assertEquals(Double.NaN, eval("a = 'foobar'; a.charCodeAt(10)"))
        assertEquals(111, eval("a = 'foobar'; a.codePointAt(1)"))
        assertNull(eval("a = 'foobar'; a.codePointAt(10)"))
        assertEquals("foobarbaz", eval("a = 'foobar'; a.concat('baz')"))
        assertEquals("foobarbazqux", eval("a = 'foobar'; a.concat('baz', 'qux')"))
        assertEquals(true, eval("a = 'foobar'; a.endsWith('bar')"))
        assertEquals(false, eval("a = 'foobar'; a.endsWith('foo')"))
        assertEquals(true, eval("a = 'foobar'; a.endsWith('foo', 3)"))
        assertEquals(true, eval("a = 'foobar'; a.includes('bar')"))
        assertEquals(false, eval("a = 'foobar'; a.includes('baz')"))
        assertEquals(false, eval("a = 'foobar'; a.includes('foo', 3)"))
        assertEquals(3, eval("a = 'foobar'; a.lastIndexOf('bar')"))
        assertEquals(0, eval("a = 'foobar'; a.lastIndexOf('foo')"))
        assertEquals(0, eval("a = 'foobar'; a.lastIndexOf('foo', 0)"))
        assertEquals(3, eval("a = 'foofoobar'; a.lastIndexOf('foo', 4)"))
        assertEquals(0, eval("a = 'foofoobar'; a.lastIndexOf('foo', 2)"))
        assertEquals(-1, eval("a = 'foobar'; a.lastIndexOf('bar', 2)"))
        assertEquals("abc  ", eval("a = 'abc'; a.padEnd(5)"))
        assertEquals("abcxy", eval("a = 'abc'; a.padEnd(5, 'xyz')"))
        assertEquals("abc", eval("a = 'abc'; a.padEnd(3)"))
        assertEquals("  abc", eval("a = 'abc'; a.padStart(5)"))
        assertEquals("xyabc", eval("a = 'abc'; a.padStart(5, 'xyz')"))
        assertEquals("abc", eval("a = 'abc'; a.padStart(3)"))
        assertEquals("abcabcabc", eval("a = 'abc'; a.repeat(3)"))
        assertEquals("", eval("a = 'abc'; a.repeat(0)"))
        assertEquals("fxxbar", eval("a = 'foobar'; a.replace('oo', 'xx')"))
        assertEquals("bar", eval("a = 'foobar'; a.slice(3)"))
        assertEquals("ob", eval("a = 'foobar'; a.slice(2, 4)"))
        assertEquals("ob", eval("a = 'foobar'; a.slice(-4, -2)"))
        assertEquals("bar", eval("a = 'foobar'; a.substring(3)"))
        assertEquals("ob", eval("a = 'foobar'; a.substring(2, 4)"))
        assertEquals("oob", eval("a = 'foobar'; a.substring(4, 1)"))
        assertEquals("bar", eval("a = 'foobar'; a.substr(3)"))
        assertEquals("oba", eval("a = 'foobar'; a.substr(2, 3)"))
        assertEquals("obar", eval("a = 'foobar'; a.substr(-4)"))
        assertEquals("oba", eval("a = 'foobar'; a.substr(-4, 3)"))
        assertEquals("foobar", eval("a = 'foobar'; a.substr(-99)"))
        assertEquals("", eval("a = 'foobar'; a.substr(10)"))
        assertEquals("", eval("a = 'foobar'; a.substr(2, 0)"))
        assertEquals("", eval("a = 'foobar'; a.substr(2, -1)"))
        assertEquals("obar", eval("a = 'foobar'; a.substr(2, 99)"))
        assertEquals("foobar", eval("a = 'FOOBAR'; a.toLowerCase()"))
        assertEquals("FOOBAR", eval("a = 'foobar'; a.toUpperCase()"))
        assertEquals("foo", eval("a = '  foo  '; a.trim()"))
        assertEquals("  foo", eval("a = '  foo  '; a.trimEnd()"))
        assertEquals("foo  ", eval("a = '  foo  '; a.trimStart()"))
        assertEquals("  foo", eval("a = '  foo  '; a.trimRight()"))
        assertEquals("foo  ", eval("a = '  foo  '; a.trimLeft()"))
        assertEquals("foobar", eval("a = 'foobar'; a.valueOf()"))
        assertEquals("ABC", eval("String.fromCharCode(65, 66, 67)"))
        assertEquals("😀", eval("String.fromCodePoint(128512)"))
    }

    @Test
    fun splitLiteralSeparator() {
        matchEval("'|a|b|'.split('|')", "['', 'a', 'b', '']")
        matchEval("'|a|b|c|'.split('|')", "['', 'a', 'b', 'c', '']")
        matchEval("'a.b.c'.split('*')", "['a.b.c']")
        matchEval("'a.b.c'.split('.')", "['a', 'b', 'c']")
        matchEval("'a+b+c'.split('+')", "['a', 'b', 'c']")
        matchEval("'a\$b\$c'.split('\$')", "['a', 'b', 'c']")
        matchEval("'abc'.split('')", "['a', 'b', 'c']")
        matchEval("'abc'.split()", "['abc']")
        matchEval("''.split('')", "[]")
        matchEval("''.split(',')", "['']")
    }

    @Test
    fun splitWithLimit() {
        matchEval("'a,b,c,d'.split(',', 2)", "['a', 'b']")
        matchEval("'a,b,c'.split(',', 0)", "[]")
        matchEval("'a,b'.split(',', -1)", "['a', 'b']")
    }

    @Test
    fun splitResultIsMutable() {
        assertEquals("Chen", eval("'Sarah Chen'.split(' ').pop()"))
        assertEquals("Sarah", eval("'Sarah Chen'.split(' ').shift()"))
        assertEquals(3, eval("var a = 'a,b'.split(','); a.push('c'); a.length"))
    }

    @Test
    fun splitThenPipelineChain() {
        assertEquals(
            "850.00",
            eval(
                "var row = '| EXP-301 | Sarah Chen | Travel | 850.00 | Approved |';" +
                    "var cols = row.split('|').map(function(c){return c.trim();}).filter(function(c){return c!=='';});" +
                    "cols[3]",
            ),
        )
    }

    @Test
    fun replaceStrings() {
        assertEquals("xxFOOxx", eval("a = 'xxfooxx'; a.replace('foo', 'FOO')"))
        assertEquals("a-b-c", eval("'a b c'.replaceAll(' ', '-')"))
    }

    @Test
    fun toStringMethods() {
        assertEquals("1234", eval("a = '1234'; a.toString()"))
        assertEquals("1234", eval("a = 1234; a.toString()"))
        assertEquals("hello", eval("'hello'.toString()"))
    }

    @Test
    fun toLocaleCase() {
        assertEquals("hello", eval("'HELLO'.toLocaleLowerCase()"))
        assertEquals("hello", eval("'Hello'.toLocaleLowerCase('en')"))
        assertEquals("HELLO", eval("'hello'.toLocaleUpperCase()"))
        assertEquals("HELLO", eval("'Hello'.toLocaleUpperCase('en')"))
    }

    @Test
    fun at() {
        assertEquals("h", eval("'hello'.at(0)"))
        assertEquals("o", eval("'hello'.at(-1)"))
        assertEquals("l", eval("'hello'.at(-2)"))
        assertEquals("e", eval("'hello'.at(1)"))
        assertNull(eval("'hello'.at(10)"))
        assertNull(eval("'hello'.at(-10)"))
        assertEquals("h", eval("'hello'.at()"))
    }

    @Test
    fun normalize() {
        assertEquals("é", eval("'\\u0065\\u0301'.normalize()"))
        assertEquals("é", eval("'\\u0065\\u0301'.normalize('NFC')"))
        assertEquals("é", eval("'\\u00e9'.normalize('NFD')"))
        assertEquals("RangeError", eval("try { 'a'.normalize('x') } catch (e) { e.name }"))
    }

    @Test
    fun localeCompare() {
        assertEquals(-1, eval("'a'.localeCompare('b')"))
        assertEquals(1, eval("'b'.localeCompare('a')"))
        assertEquals(-1, eval("'a'.localeCompare('A')"))
        assertEquals(0, eval("'a'.localeCompare('a')"))
        assertEquals(0, eval("'\\u0065\\u0301'.localeCompare('\\u00e9')"))
    }

    @Test
    fun replaceAllEmptySearchWithFunction() {
        assertEquals("-a-b-", eval("'ab'.replaceAll('', function(){ return '-' })"))
        assertEquals("-", eval("''.replaceAll('', function(){ return '-' })"))
    }

    @Test
    fun replaceWithFunctionArguments() {
        assertEquals("a[b,1,abc]c", eval("'abc'.replace('b', function(m, i, s){ return '[' + m + ',' + i + ',' + s + ']' })"))
    }

    @Test
    fun replaceSubstitutionPatterns() {
        assertEquals("a\$c", eval("'abc'.replace('b', '\$\$')"))
        assertEquals("abbc", eval("'abc'.replace('b', '\$&\$&')"))
        assertEquals("aacc", eval("'abc'.replace('b', '\$`\$\\'')"))
        assertEquals("a\$1c", eval("'abc'.replace('b', '\$1')"))
        assertEquals("a<x>c", eval("'abc'.replace('b', '<x>')"))
        assertEquals("aXbXc", eval("'abc'.replaceAll('', 'X').slice(1, 6)"))
    }

    @Test
    fun endsWithOutOfRangePosition() {
        assertEquals(false, eval("'abc'.endsWith('c', -1)"))
        assertEquals(true, eval("'abc'.endsWith('', -1)"))
        assertEquals(true, eval("'abc'.endsWith('a', 1)"))
        assertEquals(true, eval("'abc'.endsWith('c', 10)"))
    }

    @Test
    fun argumentCoercion() {
        assertEquals(1, eval("'abc'.indexOf('b', NaN)"))
        assertEquals(1, eval("'abc'.indexOf('b', -5)"))
        assertEquals(-1, eval("'abc'.indexOf('b', Infinity)"))
        assertEquals(1, eval("'abc'.lastIndexOf('b', NaN)"))
        assertEquals(-1, eval("'abc'.lastIndexOf('b', -Infinity)"))
        assertEquals("", eval("'abc'.slice(Infinity)"))
        assertEquals("abc", eval("'abc'.substring(-Infinity, Infinity)"))
        assertEquals("1,2", eval("'x1,2x'.substring(1, [4])"))
        assertEquals("RangeError", eval("try { 'a'.repeat(Infinity) } catch (e) { e.name }"))
        assertEquals("RangeError", eval("try { 'a'.repeat(-1) } catch (e) { e.name }"))
        assertEquals("", eval("'a'.repeat(0.9)"))
        assertEquals("TypeError", eval("try { 'abc'.startsWith({ '@@match': true }) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { String.prototype.trim.call(null) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { String.prototype.valueOf.call(1) } catch (e) { e.name }"))
        assertEquals("1", eval("String.prototype.trim.call(1)"))
        assertEquals("      xyz", eval("'xyz'.padStart(9, undefined)"))
    }

    @Test
    fun codeUnits() {
        assertEquals(2, eval("'\\uD83D\\uDE00'.length"))
        assertEquals(128512, eval("'\\uD83D\\uDE00'.codePointAt(0)"))
        assertEquals(0xDE00, eval("'\\uD83D\\uDE00'.codePointAt(1)"))
        assertEquals(true, eval("'a\\uD83D\\uDE00'.isWellFormed()"))
        assertEquals(false, eval("'a\\uD83D'.isWellFormed()"))
        assertEquals("a�", eval("'a\\uD83D'.toWellFormed()"))
        assertEquals(1, eval("[...'\\uD83D\\uDE00'].length"))
        assertEquals("RangeError", eval("try { String.fromCodePoint(1.5) } catch (e) { e.name }"))
        assertEquals("RangeError", eval("try { String.fromCodePoint(0x110000) } catch (e) { e.name }"))
        assertEquals("A", eval("String.fromCharCode(65 + 65536)"))
    }

    @Test
    fun trimWhitespace() {
        assertEquals("a", eval("'\\u00A0\\uFEFF\\u2029 a \\u3000\\n'.trim()"))
        assertEquals("᠎a᠎", eval("'\\u180Ea\\u180E'.trim()"))
        assertEquals(true, eval("String.prototype.trimLeft === String.prototype.trimStart"))
        assertEquals("trimEnd", eval("String.prototype.trimRight.name"))
    }

    @Test
    fun raw() {
        assertEquals("a1b2c", eval("String.raw({ raw: ['a', 'b', 'c'] }, 1, 2)"))
        assertEquals("a\\nb", eval("String.raw`a\\nb`"))
        assertEquals("", eval("String.raw({ raw: [] })"))
        assertEquals("ab", eval("String.raw({ raw: 'ab' })"))
    }

    @Test
    fun htmlMethods() {
        assertEquals("<b>x</b>", eval("'x'.bold()"))
        assertEquals("<a name=\"q&quot;\">x</a>", eval("'x'.anchor('q\"')"))
    }

    @Test
    fun wrapperObject() {
        assertEquals(3, eval("new String('abc').length"))
        assertEquals("b", eval("new String('abc')[1]"))
        matchEval("Object.keys(new String('ab'))", "['0', '1']")
        matchEval("Object.getOwnPropertyNames(new String('ab'))", "['0', '1', 'length']")
        assertEquals(false, eval("Object.getOwnPropertyDescriptor(new String('ab'), 'length').writable"))
        assertEquals(true, eval("Object.getOwnPropertyDescriptor(new String('ab'), '0').enumerable"))
        assertEquals("abc", eval("new String('abc') + ''"))
        assertEquals(true, eval("new String('abc') == 'abc'"))
        assertEquals(0, eval("String.prototype.length"))
        assertEquals("", eval("String.prototype.toString()"))
        assertEquals(1, eval("String.length"))
        assertEquals(true, eval("String.prototype.constructor === String"))
        assertEquals(true, eval("'abc'.indexOf === String.prototype.indexOf"))
        assertEquals("[object String]", eval("Object.prototype.toString.call('x')"))
        assertEquals(1, eval("String.prototype.indexOf.length"))
        assertEquals("indexOf", eval("String.prototype.indexOf.name"))
    }

    @Test
    fun regExpPathsDelegateToArgumentMethods() {
        assertEquals("X", eval("'abc'.replace({ '@@replace': function (s, r) { return 'X' } }, 'r')"))
        assertEquals("[b,1]", eval("'abc'.split({ '@@split': function (s, lim) { return '[b,' + lim + ']' } }, 1)"))
        assertEquals("S", eval("'abc'.search({ '@@search': function (s) { return 'S' } })"))
        assertEquals("M", eval("'abc'.match({ '@@match': function (s) { return 'M' } })"))
    }

    @Test
    fun searchRegex() {
        assertEquals(4, eval("'hey JudE'.search(/[A-Z]/)"))
        assertEquals(-1, eval("'abc'.search(/x/)"))
        assertEquals(1, eval("'abc'.search('b')"))
    }

    @Test
    fun splitRegexSeparator() {
        assertEquals(listOf("a", "b", "c"), evalList("'a1b2c'.split(/[0-9]/)"))
        assertEquals(listOf("a", "b"), evalList("'a,b'.split(/,/)"))
    }

    @Test
    fun replaceRegexRows() {
        assertEquals("xxFOOxx", eval("a = 'xxfooxx'; a.replace(/foo/, 'FOO')"))
        assertEquals("xxFOOxx", eval("a = 'xxfooxx'; a.replace(/f../, 'FOO')"))
        assertEquals("the cat is", eval("'the Dog is'.replace(/dog/i, 'cat')"))
        assertEquals("oranges are round, oranges are juicy", eval("'Apples are round, apples are juicy'.replace(/apple/ig, 'orange')"))
        assertEquals("oranges are round, oranges are juicy", eval("'Apples are round, apples are juicy'.replaceAll(/apple/ig, 'orange')"))
    }

    @Test
    fun matchRegexRows() {
        matchEval("a = 'xxfooxx'; a.match('foo')", "['foo']")
        matchEval("'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz'.match(/[A-E]/gi)", "['A','B','C','D','E','a','b','c','d','e']")
    }

    @Test
    fun replaceFunctionHonorsGlobalFlag() {
        assertEquals("a[1]b[2]", eval("'a1b2'.replace(/\\d/g, function(m){ return '[' + m + ']' })"))
        assertEquals("a[1]b2", eval("'a1b2'.replace(/\\d/, function(m){ return '[' + m + ']' })"))
        assertEquals(2, eval("var n = 0; 'a1b2'.replace(/\\d/g, function(){ n++; return '' }); n"))
        assertEquals("a-1-b-2-", eval("'a1b2'.replace(/\\d/g, function(m, off, s){ return '-' + m + '-' })"))
        assertEquals(0, eval("var re = /\\d/g; 'a1b2'.replace(re, function(m){ return m }); re.lastIndex"))
    }

    @Test
    fun splitInterleavesCaptureGroups() {
        assertEquals(listOf("a", "1", "b", "2", "c"), evalList("'a1b2c'.split(/(\\d)/)"))
        assertEquals(listOf("a", "1", "b", "2", "c"), evalList("'a1b2c'.split(/(\\d)/g)"))
        assertEquals(0, eval("var re = /(\\d)/g; 'a1b'.split(re); re.lastIndex"))
        assertEquals(true, eval("'a1b'.split(/(x)|(\\d)/)[1] === undefined"))
        assertEquals(listOf("a", "b"), evalList("'a1b'.split(/\\d/)"))
        assertEquals(listOf("a", "1"), evalList("'a1b2c'.split(/(\\d)/, 2)"))
        assertEquals(listOf("a", "b"), evalList("'ab'.split(/(?:)/)"))
        assertEquals(listOf<Any?>(), evalList("''.split(/(?:)/)"))
        assertEquals(listOf(""), evalList("''.split(/x/)"))
        assertEquals(listOf("", "bab"), evalList("'abab'.split(/^a/)"))
    }
}
