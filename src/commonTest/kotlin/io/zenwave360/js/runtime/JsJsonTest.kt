// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsJsonTest.java. Parse results are engine objects
 * (compared with [matchEval]). Deferred to J.015 (no `Date` yet): `testStringifyJsDate`,
 * `testStringifyDateRoutesThroughToJSON`. `class C { toJSON() }` row rewritten on a function prototype
 * (class syntax is out, D38). New rows (Q519, Q521): spec ordering of toJSON / replacer, wrappers,
 * `space` clamping, well-formed strings, `-0`, holes, proxy-free property lists, reviver mutations.
 */
internal class JsJsonTest : EvalSupport() {

    @Test
    fun stringifyBasic() {
        assertEquals("{\"a\":\"b\"}", eval("JSON.stringify({a:'b'})"))
    }

    @Test
    fun stringifyWithReplacerArray() {
        assertEquals("{\"a\":\"b\"}", eval("JSON.stringify({a:'b',c:'d'}, ['a'])"))
    }

    @Test
    fun stringifyWithNullReplacerAndSpace() {
        assertEquals("{\n  \"a\": \"b\",\n  \"c\": \"d\"\n}", eval("JSON.stringify({a:'b',c:'d'}, null, 2)"))
    }

    @Test
    fun stringifyWithSpaceString() {
        assertEquals("{\n  \"a\": \"b\"\n}", eval("JSON.stringify({a:'b'}, null, '  ')"))
    }

    @Test
    fun stringifyWithSpaceNumber() {
        assertEquals(
            "{\n    \"a\": \"b\",\n    \"c\": {\n        \"d\": \"e\"\n    }\n}",
            eval("JSON.stringify({a:'b',c:{d:'e'}}, null, 4)"),
        )
    }

    @Test
    fun stringifyNestedObject() {
        assertEquals(
            "{\n  \"a\": {\n    \"b\": {\n      \"c\": \"d\"\n    }\n  }\n}",
            eval("JSON.stringify({a:{b:{c:'d'}}}, null, 2)"),
        )
    }

    @Test
    fun stringifyWithArray() {
        assertEquals("{\n  \"a\": [\n    1,\n    2,\n    3\n  ]\n}", eval("JSON.stringify({a:[1,2,3]}, null, 2)"))
    }

    @Test
    fun parse() {
        matchEval("JSON.parse('{\"a\":\"b\"}')", "{a:'b'}")
    }

    @Test
    fun parseComplex() {
        val r = eval("JSON.parse('{\"a\":\"b\",\"c\":{\"d\":\"e\"}}')") as JsObject
        assertEquals("b", r.getMember("a"))
        assertEquals("e", (r.getMember("c") as JsObject).getMember("d"))
    }

    @Test
    fun parseProducesPlainMutableObjects() {
        assertEquals(true, eval("Object.getPrototypeOf(JSON.parse('{}')) === Object.prototype"))
        assertEquals(true, eval("Array.isArray(JSON.parse('[]')) && Object.getPrototypeOf(JSON.parse('[]')) === Array.prototype"))
        assertEquals(3, eval("var o = JSON.parse('{\"a\":1}'); o.b = 2; o.a + o.b"))
        assertEquals(2, eval("var a = JSON.parse('[1]'); a.push(2); a.length"))
        assertEquals(true, eval("JSON.parse('{\"__proto__\":1}').hasOwnProperty('__proto__')"))
        assertEquals(true, eval("Object.getPrototypeOf(JSON.parse('{\"__proto__\":null}')) === Object.prototype"))
    }

    @Test
    fun parseNumbers() {
        assertEquals(1, eval("JSON.parse('1.0')"))
        assertEquals(1.5, eval("JSON.parse('1.5')"))
        assertEquals(100, eval("JSON.parse('1e2')"))
        assertEquals(true, eval("Object.is(JSON.parse('-0'), -0)")) // Q519
        assertEquals(true, eval("Object.is(JSON.parse('[-0]')[0], -0)"))
        assertEquals(9223372036854775807.0, eval("JSON.parse('9223372036854775807')"))
        assertEquals(1e20, eval("JSON.parse('100000000000000000000')"))
        assertEquals(2147483648.0, eval("JSON.parse('2147483648')"))
    }

    @Test
    fun parseErrorsAreSyntaxErrors() {
        assertEquals("SyntaxError", eval("var n; try { JSON.parse('{a:1}') } catch (e) { n = e.name } n"))
        assertEquals("SyntaxError", eval("var n; try { JSON.parse() } catch (e) { n = e.name } n"))
        assertEquals("SyntaxError", eval("var n; try { JSON.parse(undefined) } catch (e) { n = e.name } n"))
        assertEquals("SyntaxError", eval("var n; try { JSON.parse('') } catch (e) { n = e.name } n"))
        // the argument is ToString-ed
        assertEquals(null, eval("JSON.parse(null)"))
        assertEquals(12, eval("JSON.parse(12)"))
        assertEquals(true, eval("JSON.parse({toString(){ return 'true' }})"))
    }

    @Test
    fun stringifyWithFunctionReplacerFilterKeys() {
        assertEquals(
            "{\"username\":\"john\",\"email\":\"john@example.com\"}",
            eval(
                """
                var obj = {username: 'john', password: 'secret', email: 'john@example.com'};
                JSON.stringify(obj, function(key, value) {
                    if (key === 'password') return undefined;
                    return value;
                })
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun stringifyWithFunctionReplacerTransformValues() {
        assertEquals(
            "{\"name\":\"ALICE\",\"city\":\"PARIS\"}",
            eval(
                """
                var obj = {name: 'alice', city: 'paris'};
                JSON.stringify(obj, function(key, value) {
                    if (typeof value === 'string') return value.toUpperCase();
                    return value;
                })
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun stringifyWithFunctionReplacerOnNestedObject() {
        assertEquals(
            "{\"a\":10,\"b\":{\"c\":20,\"d\":30}}",
            eval(
                """
                var obj = {a: 1, b: {c: 2, d: 3}};
                JSON.stringify(obj, function(key, value) {
                    if (typeof value === 'number') return value * 10;
                    return value;
                })
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun stringifyWithFunctionReplacerAndSpace() {
        assertEquals(
            "{\n  \"keep\": \"yes\"\n}",
            eval(
                """
                var obj = {keep: 'yes', remove: 'no'};
                JSON.stringify(obj, function(key, value) {
                    if (key === 'remove') return undefined;
                    return value;
                }, 2)
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun stringifyUndefinedInArray() {
        assertEquals("[1,null,3]", eval("JSON.stringify([1, undefined, 3])"))
    }

    @Test
    fun stringifyWrappers() {
        assertEquals("[42]", eval("JSON.stringify([new Number(42)])"))
        assertEquals("[\"hello\"]", eval("JSON.stringify([new String('hello')])"))
        assertEquals("[true]", eval("JSON.stringify([new Boolean(true)])"))
        assertEquals(
            "[1,\"two\",false,null]",
            eval("var arr = [new Number(1), new String('two'), new Boolean(false), undefined]; JSON.stringify(arr)"),
        )
        // wrappers go through ToNumber / ToString (valueOf / toString overrides)
        assertEquals("7", eval("var n = new Number(1); n.valueOf = function() { return 7 }; JSON.stringify(n)"))
        assertEquals("\"x\"", eval("var s = new String('a'); s.toString = function() { return 'x' }; JSON.stringify(s)"))
    }

    @Test
    fun stringifyObjectWithUndefinedValue() {
        assertEquals("{\"a\":1,\"c\":3}", eval("JSON.stringify({a: 1, b: undefined, c: 3})"))
    }

    @Test
    fun stringifyNumberUsesSpecForm() {
        assertEquals("{\"a\":1e+21}", eval("JSON.stringify({a:1e21})"))
        assertEquals("{\"a\":1e-7}", eval("JSON.stringify({a:1e-7})"))
        assertEquals("{\"a\":0}", eval("JSON.stringify({a:-0})"))
        assertEquals("[1,1.5]", eval("JSON.stringify([1, 1.5])"))
    }

    @Test
    fun stringifyCircularThrowsTypeError() {
        assertEquals("TypeError", eval("var a = {}; a.self = a; var n; try { JSON.stringify(a) } catch (e) { n = e.name } n"))
        assertEquals("TypeError", eval("var a = []; a.push(a); var n; try { JSON.stringify(a) } catch (e) { n = e.name } n"))
        // repeated (non-circular) references are not cycles
        assertEquals("{\"x\":{\"v\":1},\"y\":{\"v\":1}}", eval("var s = {v:1}; JSON.stringify({x:s, y:s})"))
        // the stack unwinds after a failed branch
        assertEquals("[{\"v\":1},{\"v\":1}]", eval("var s = {v:1}; var r; try { var c = {}; c.c = c; JSON.stringify(c) } catch (e) {} JSON.stringify([s, s])"))
    }

    @Test
    fun stringifyReplacerArrayWithNonStringEntries() {
        assertEquals("{\"1\":\"x\"}", eval("JSON.stringify({1:'x',b:'y'}, [1])"))
        assertEquals("{\"a\":\"b\"}", eval("JSON.stringify({a:'b',c:'d'}, ['a', null, true, 2])"))
        assertEquals("{\"b\":2,\"a\":1}", eval("JSON.stringify({a:1,b:2,c:3}, ['b', 'a', 'b'])"))
        assertEquals("{\"a\":1}", eval("JSON.stringify({a:1,b:2}, [new String('a')])"))
        assertEquals("{\"1\":1}", eval("JSON.stringify({1:1,2:2}, [new Number(1)])"))
    }

    @Test
    fun stringifyReplacerFunctionCycles() {
        assertEquals("{}", eval("var a = {}; a.self = a; JSON.stringify(a, function(k, v) { return k === 'self' ? undefined : v })"))
        assertEquals(
            "TypeError",
            eval("var a = {}; a.self = a; var n; try { JSON.stringify(a, function(k, v) { return v }) } catch (e) { n = e.name } n"),
        )
        assertEquals("{\"x\":{\"v\":1},\"y\":{\"v\":1}}", eval("var s = {v:1}; JSON.stringify({x:s, y:s}, function(k, v) { return v })"))
    }

    @Test
    fun stringifyReplacerFunctionThrowPropagates() {
        assertEquals(
            "true|boom",
            eval(
                "var r; try { JSON.stringify({a:1}, function() { throw new TypeError('boom') }) }" +
                    " catch (e) { r = (e instanceof TypeError) + '|' + e.message } r",
            ),
        )
    }

    @Test
    fun stringifyReplacerFunctionSeesHolderAsThis() {
        assertEquals(
            ":{\"\":{\"a\":{\"b\":1}}} | a:{\"a\":{\"b\":1}} | b:{\"b\":1}",
            eval(
                """
                var seen = [];
                JSON.stringify({a: {b: 1}}, function(k, v) {
                    seen.push(k + ':' + JSON.stringify(this));
                    return v;
                });
                seen.join(' | ')
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun stringifyReplacerArrayFiltersNestedObjects() {
        assertEquals("{\"a\":{\"a\":1}}", eval("JSON.stringify({a:{a:1,b:2},b:9}, ['a'])"))
        assertEquals("{\"a\":[{\"a\":1},{\"a\":2}]}", eval("JSON.stringify({a:[{a:1,b:2},{a:2,b:3}]}, ['a'])"))
    }

    @Test
    fun stringifyCallsToJSON() {
        assertEquals("\"X\"", eval("JSON.stringify({toJSON: function() { return 'X' }})"))
        assertEquals("{\"a\":\"X\"}", eval("JSON.stringify({a: {toJSON: function() { return 'X' }}})"))
        assertEquals("{\"a\":{\"z\":1}}", eval("JSON.stringify({a: {toJSON: function() { return {z:1} }}})"))
        assertEquals("[7]", eval("JSON.stringify([{toJSON: function() { return 7 }}])"))
    }

    @Test
    fun stringifyToJSONReceivesKeyAndThis() {
        assertEquals("{\"p\":\"p=1\"}", eval("var o = {v: 1, toJSON: function(k) { return k + '=' + this.v }}; JSON.stringify({p: o})"))
        assertEquals("\"[]\"", eval("JSON.stringify({toJSON: function(k) { return '[' + k + ']' }})"))
        assertEquals("[\"0\",\"1\"]", eval("var t = {toJSON: function(k) { return k }}; JSON.stringify([t, t])"))
    }

    @Test
    fun stringifyToJSONFromPrototype() {
        assertEquals(
            "\"proto\"",
            eval("function C() {} C.prototype.toJSON = function() { return 'proto' }; JSON.stringify(new C())"),
        )
    }

    @Test
    fun stringifyToJSONRunsBeforeReplacer() {
        assertEquals(
            "{\"a\":\"X!\"}",
            eval("JSON.stringify({a: {toJSON: function() { return 'X' }}}, function(k, v) { return k === 'a' ? v + '!' : v })"),
        )
    }

    @Test
    fun stringifyStringValueIsQuoted() {
        assertEquals("\"abc\"", eval("JSON.stringify('abc')"))
        assertEquals(true, eval("JSON.stringify('alpha') === '\"alpha\"'"))
        assertEquals("\"a\\\"b\"", eval("JSON.stringify('a\"b')"))
        assertEquals("\"{\\\"a\\\":1}\"", eval("JSON.stringify('{\"a\":1}')"))
    }

    @Test
    fun stringifyWellFormed() {
        assertEquals("\"\\ud800\"", eval("JSON.stringify('\\uD800')"))
        assertEquals("\"\\udc00\"", eval("JSON.stringify('\\uDC00')"))
        assertEquals("\"\\ud800a\"", eval("JSON.stringify('\\uD800a')"))
        assertEquals("\"\uD83D\uDE00\"", eval("JSON.stringify('\\uD83D\\uDE00')"))
        assertEquals("\"\\u0000\\u001f\\b\\f\\n\\r\\t\"", eval("JSON.stringify('\\u0000\\u001F\\b\\f\\n\\r\\t')"))
        assertEquals("\"\\\\ /\"", eval("JSON.stringify('\\\\ /')"))
    }

    @Test
    fun stringifySparseArrayHole() {
        assertEquals("[1,null,3]", eval("JSON.stringify([1,,3])"))
    }

    @Test
    fun stringifyNonFiniteNumberIsNull() {
        assertEquals("null", eval("JSON.stringify(NaN)"))
        assertEquals("null", eval("JSON.stringify(Infinity)"))
        assertEquals("null", eval("JSON.stringify(-Infinity)"))
        assertEquals("{\"a\":null}", eval("JSON.stringify({a: NaN})"))
        assertEquals("[null,null]", eval("JSON.stringify([NaN, Infinity])"))
        assertEquals("{\"a\":null}", eval("JSON.stringify({a: 1/0})"))
        assertEquals("NaN", eval("String(NaN)"))
        assertEquals("Infinity", eval("String(Infinity)"))
    }

    @Test
    fun stringifyUnrepresentableRootsAreUndefined() {
        assertEquals(null, eval("JSON.stringify(undefined)"))
        assertEquals(null, eval("JSON.stringify()"))
        assertEquals(null, eval("JSON.stringify(function() {})"))
        assertEquals(null, eval("JSON.stringify(Symbol('x'))"))
        assertEquals("[null,null]", eval("JSON.stringify([function() {}, Symbol('x')])"))
        assertEquals("{}", eval("JSON.stringify({f: function() {}, s: Symbol('x')})"))
        assertEquals("null", eval("JSON.stringify(null)"))
        assertEquals("true", eval("JSON.stringify(true)"))
    }

    @Test
    fun stringifyKeepsUserKeysThatLookLikeSymbols() {
        assertEquals("{\"@@id\":7}", eval("JSON.stringify({'@@id': 7})"))
        assertEquals("{\"@@type\":1,\"a\":2}", eval("JSON.stringify(JSON.parse('{\"@@type\":1,\"a\":2}'))"))
        assertEquals("{\"@@\":1}", eval("JSON.stringify({'@@': 1})"))
        assertEquals("{\"@@sym\":1}", eval("JSON.stringify({'@@sym': 1})"))
        assertEquals("{\"@@iterator2\":1}", eval("JSON.stringify({'@@iterator2': 1})"))
        assertEquals("{\"@@sym:1:x\":7}", eval("JSON.stringify({'@@sym:1:x': 7})"))
        assertEquals("{\"@@sym:1:x\":7}", eval("JSON.stringify(JSON.parse('{\"@@sym:1:x\":7}'))"))
    }

    @Test
    fun stringifySkipsSymbolKeyedProperties() {
        assertEquals("{}", eval("var o = {}; o[Symbol('k')] = 1; JSON.stringify(o)"))
        assertEquals("{\"a\":1}", eval("var o = {a: 1}; o[Symbol('k')] = 2; JSON.stringify(o)"))
        assertEquals("{}", eval("JSON.stringify({[Symbol('k')]: 1})"))
    }

    @Test
    fun stringifySpaceClamping() {
        assertEquals("[\n 1\n]", eval("JSON.stringify([1], null, 1)"))
        assertEquals("[1]", eval("JSON.stringify([1], null, 0)"))
        assertEquals("[1]", eval("JSON.stringify([1], null, -3)"))
        assertEquals("[\n          1\n]", eval("JSON.stringify([1], null, 100)"))
        assertEquals("[\n  1\n]", eval("JSON.stringify([1], null, 2.9)"))
        assertEquals("[\n--1\n]", eval("JSON.stringify([1], null, '--')"))
        assertEquals("[\n01234567891\n]", eval("JSON.stringify([1], null, '0123456789ABC')"))
        assertEquals("[1]", eval("JSON.stringify([1], null, '')"))
        assertEquals("[\n  1\n]", eval("JSON.stringify([1], null, new Number(2))"))
        assertEquals("[\n--1\n]", eval("JSON.stringify([1], null, new String('--'))"))
        assertEquals("[1]", eval("JSON.stringify([1], null, true)"))
        assertEquals("{}", eval("JSON.stringify({}, null, 2)"))
        assertEquals("[]", eval("JSON.stringify([], null, 2)"))
        assertEquals("{\n  \"a\": [],\n  \"b\": {}\n}", eval("JSON.stringify({a: [], b: {}}, null, 2)"))
    }

    @Test
    fun stringifyReadsAccessorsAndInheritedKeys() {
        assertEquals("{\"a\":5}", eval("JSON.stringify({get a() { return 5 }})"))
        assertEquals("{\"p\":1}", eval("var o = Object.create({p: 1}); JSON.stringify(o, ['p'])"))
        assertEquals("{}", eval("JSON.stringify(Object.create({p: 1}))"))
        assertEquals("{\"a\":1}", eval("var o = {a: 1}; Object.defineProperty(o, 'h', {value: 2, enumerable: false}); JSON.stringify(o)"))
    }

    @Test
    fun stringifyHostValues() {
        assertEquals("{\"a\":[1,\"x\",null],\"b\":true}", eval("JSON.stringify(h)", mapOf("h" to mapOf("a" to listOf(1, "x", null), "b" to true))))
        val cyclic = LinkedHashMap<String, Any?>()
        cyclic["self"] = cyclic
        assertEquals("TypeError", eval("var n; try { JSON.stringify(h) } catch (e) { n = e.name } n", mapOf("h" to cyclic)))
    }

    @Test
    fun parseWithReviverTransformsValues() {
        assertEquals(10, eval("JSON.parse('{\"n\":1}', function(k, v) { return typeof v === 'number' ? v * 10 : v }).n"))
        assertEquals(
            "[2,4,6]",
            eval("JSON.stringify(JSON.parse('[1,2,3]', function(k, v) { return typeof v === 'number' ? v * 2 : v }))"),
        )
    }

    @Test
    fun parseWithReviverDropsUndefined() {
        assertEquals("{\"a\":1}", eval("JSON.stringify(JSON.parse('{\"a\":1,\"b\":2}', function(k, v) { return k === 'b' ? undefined : v }))"))
        // a dropped array element leaves a hole, which serializes as null
        assertEquals("[null,2]", eval("JSON.stringify(JSON.parse('[1,2]', function(k, v) { return k === '0' ? undefined : v }))"))
    }

    @Test
    fun parseWithReviverIsBottomUp() {
        assertEquals(
            "b,a,",
            eval("var seen = []; JSON.parse('{\"a\":{\"b\":1}}', function(k, v) { seen.push(k); return v }); seen.join(',')"),
        )
        assertEquals(
            "0,1,a,",
            eval("var seen = []; JSON.parse('{\"a\":[1,2]}', function(k, v) { seen.push(k); return v }); seen.join(',')"),
        )
    }

    @Test
    fun parseWithReviverSeesHolderAsThis() {
        assertEquals(
            "b@{\"b\":1} | a@{\"a\":{\"b\":1}} | @{\"\":{\"a\":{\"b\":1}}}",
            eval(
                """
                var seen = [];
                JSON.parse('{"a":{"b":1}}', function(k, v) {
                    seen.push(k + '@' + JSON.stringify(this));
                    return v;
                });
                seen.join(' | ')
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun parseWithReviverOnRootValue() {
        assertEquals(2, eval("JSON.parse('1', function(k, v) { return v + 1 })"))
        assertEquals("", eval("var r = JSON.parse('1', function(k) { return k }); r"))
    }

    @Test
    fun parseWithReviverObservesItsOwnMutations() {
        // spec 25.5.1.1: a reviver that edits a later sibling sees the edit
        assertEquals(
            "[1,\"x\"]",
            eval("JSON.stringify(JSON.parse('[1,2]', function(k, v) { if (k === '0') this[1] = 'x'; return v }))"),
        )
        assertEquals("TypeError", eval("var n; try { JSON.parse('[1]', function() { throw new TypeError('t') }) } catch (e) { n = e.name } n"))
    }

    @Test
    fun parseWithoutReviverUnaffected() {
        matchEval("JSON.parse('{\"a\":\"b\"}', null)", "{a:'b'}")
        matchEval("JSON.parse('{\"a\":\"b\"}', 'not a function')", "{a:'b'}")
    }

    @Test
    fun jsonObjectShape() {
        assertEquals("[object JSON]", eval("Object.prototype.toString.call(JSON)"))
        assertEquals("object", eval("typeof JSON"))
        assertEquals(true, eval("JSON.stringify.length === 3 && JSON.parse.length === 2"))
        assertEquals(true, eval("JSON.stringify.name === 'stringify' && JSON.parse.name === 'parse'"))
        assertEquals(
            true,
            eval("var d = Object.getOwnPropertyDescriptor(JSON, 'parse'); d.writable && !d.enumerable && d.configurable"),
        )
        assertEquals("", eval("Object.keys(JSON).join()"))
    }
}
