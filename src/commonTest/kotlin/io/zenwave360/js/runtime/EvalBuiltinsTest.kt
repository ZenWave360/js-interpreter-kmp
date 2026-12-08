// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import io.zenwave360.js.parser.ParserException
import kotlin.test.assertTrue

/** Rows of upstream EvalTest.java enabled by J.010; the rest stay deferred in EvalTest. */
internal class EvalBuiltinsTest : EvalSupport() {

    /** A strict early error aborts at parse phase, before any evaluation. */
    private fun assertParseError(src: String) {
        assertFailsWith<ParserException> { Engine().eval(src) }
    }

    /** `.name` of the error [body] throws under `"use strict"`, or `"no-throw"`. */
    private fun strictErrName(body: String): Any? = eval("'use strict'; try { $body; 'no-throw'; } catch (e) { e.name; }")

    /** Evaluates with slot frames on and off; both results must be equal. */
    private fun evalBothSlotModes(src: String): Any? {
        val prev = SlotTable.enabled
        try {
            SlotTable.enabled = true
            val on = eval(src)
            SlotTable.enabled = false
            val off = eval(src)
            assertEquals(off, on, "slot frames on vs off differ for:\n$src")
            return on
        } finally {
            SlotTable.enabled = prev
        }
    }


    @Test
    fun symbolToStringTag() {
        // @@toStringTag (string) overrides the host-class-derived tag
        assertEquals("[object Foo]", eval(
                "var o = { [Symbol.toStringTag]: 'Foo' };" +
                        "Object.prototype.toString.call(o)"));
        // Non-string @@toStringTag is ignored — falls through to builtinTag
        assertEquals("[object Object]", eval(
                "var o = { [Symbol.toStringTag]: 42 };" +
                        "Object.prototype.toString.call(o)"));
        // Built-in tags still work when @@toStringTag is absent
        assertEquals("[object Array]", eval("Object.prototype.toString.call([])"));
        assertEquals("[object Object]", eval("Object.prototype.toString.call({})"));
        // @@toStringTag inherited via prototype chain — set on parent, read on child
        assertEquals("[object Bar]", eval(
                "var parent = { [Symbol.toStringTag]: 'Bar' };" +
                        "var child = Object.create(parent);" +
                        "Object.prototype.toString.call(child)"));
    }

    @Test
    fun restParamDestructuring() {
        assertEquals(3, eval("function f(...[a, b]) { return a + b } f(1, 2)"))
        assertEquals(2, eval("function f(...{length}) { return length } f(1, 2)"))
        assertEquals(6, eval("function f(x, ...[a, b]) { return x + a + b } f(1, 2, 3)"))
        assertEquals(3, eval("var f = (...[a, b]) => a + b; f(1, 2)"))
        assertEquals("2-3", eval("function f(...[a, ...r]) { return r.join('-') } f(1, 2, 3)"))
        assertEquals(9, eval("function f(...[a = 9]) { return a } f()"))
        assertNull(eval("function f(...[a, b]) { return b } f(1)"))
    }

    @Test
    fun whileLoop() {
        eval("var i = 0; var a = []; while (i < 3) { a.push(i); i++ }")
        match(get("a"), "[0, 1, 2]")
        eval("var i = 0; var a = []; while (i < 3) { if (i == 1) break; a.push(i); i++ }")
        match(get("a"), "[0]")
        eval("var i = 0; var a = []; while (i < 3) { if (i == 1) { i++; continue }; a.push(i); i++ }")
        match(get("a"), "[0, 2]")
        // ensure extra semicolons in blocks are ignored
        eval("var i = 0; var a = []; while (i < 3) { if (i == 1) { i++;; continue;; };; a.push(i);; i++;; };;")
        match(get("a"), "[0, 2]")
    }

    @Test
    fun inOperatorInsideForInitParensResetNoIn() {
        // Parens reset the no-in restriction — inside `for ( ... )` an `in`
        // wrapped in further parens IS a relational operator. Without noIn
        // reset, this would parse as a for-in header and choke.
        eval("""
                var o = {target: 99};
                var x;
                for (x = ('target' in o ? 1 : 0); x < 3; x++) { /* no body */ }
                """)
        assertEquals(3, get("x"))
        // Mixed: relational `in` inside ternary inside the init expression's
        // grouping, paired with a real for-loop test/update.
        eval("""
                var o = {found: true};
                var collected = [];
                for (var i = (('found' in o) ? 0 : 99); i < 3; i++) collected.push(i)
                """)
        match(get("collected"), "[0, 1, 2]")
    }

    @Test
    fun inOperator() {
        // Plain object — own properties
        assertEquals(true, eval("'foo' in {foo: 1, bar: 2}"))
        assertEquals(true, eval("'bar' in {foo: 1, bar: 2}"))
        assertEquals(false, eval("'baz' in {foo: 1, bar: 2}"))
        // Property set to undefined still counts as present (spec — own key)
        assertEquals(true, eval("'foo' in {foo: undefined}"))
        // Numeric key — coerced to string per ToPropertyKey
        assertEquals(true, eval("0 in [10, 20, 30]"))
        assertEquals(true, eval("2 in [10, 20, 30]"))
        assertEquals(false, eval("5 in [10, 20, 30]"))
        assertEquals(true, eval("'0' in [10, 20, 30]"))
        // Inherited property (Array.prototype.length is own; push is inherited)
        assertEquals(true, eval("'length' in []"))
        assertEquals(true, eval("'push' in []"))
        // String literal length is own-on-prototype
        assertEquals(true, eval("'foo' in {foo: null}"))
        // Empty object — no own keys, but inherited from Object.prototype
        assertEquals(false, eval("'foo' in {}"))
        assertEquals(true, eval("'toString' in {}"))
    }

    @Test
    fun forLoop() {
        eval("var a = []; for (var i = 0; i < 3; i++) a.push(i)")
        match(get("a"), "[0, 1, 2]")
        eval("var a = []; for (var i = 0; i < 3; i++) { if (i == 1) break; a.push(i) }")
        match(get("a"), "[0]")
        eval("var a = []; for (var i = 0; i < 3; i++) { if (i == 1) continue; a.push(i) }")
        match(get("a"), "[0, 2]")
    }

    @Test
    fun varObjectDestructuring() {
        eval("let { a: x, b: y } = { a: 1, b: 2 }")
        assertEquals(1, get("x"))
        assertEquals(2, get("y"))
        eval("let { a, b } = { a: 1, b: 2 }")
        assertEquals(1, get("a"))
        assertEquals(2, get("b"))
        eval("let {a = 5} = {}")
        assertEquals(5, get("a"))
        eval("let {a, ...rest} = {a: 1, b: 2, c: 3}")
        assertEquals(1, get("a"))
        match(get("rest"), "{b: 2, c: 3}")
        eval("let {a, ...rest} = {a: 1}")
        assertEquals(1, get("a"))
        match(get("rest"), "{}")
        eval("var res = []; var list = [{ a: 1 }, { a: 2 }]; for (const {a: x} of list) { res.push(x) }")
        match(get("res"), "[1, 2]")
    }

    @Test
    fun varArrayDestructuring() {
        eval("var [a, b] = [1, 2]")
        assertEquals(1, get("a"))
        assertEquals(2, get("b"))
        eval("let [a, , c] = [1, 2, 3]")
        assertEquals(1, get("a"))
        assertEquals(3, get("c"))
        eval("let [a = 5] = []")
        assertEquals(5, get("a"))
        eval("let [a = 5] = [undefined]")
        assertEquals(5, get("a"))
        eval("let [a = 5] = [null]")
        assertNull(get("a"))
        eval("let [a, ...rest] = [1, 2, 3]")
        assertEquals(1, get("a"))
        match(get("rest"), "[2, 3]")
        eval("let [a, ...rest] = [1]")
        assertEquals(1, get("a"))
        match(get("rest"), "[]")
        eval("var res = []; var o = { a: 1, b: 2 }; for (const [k, v] of Object.entries(o)) { res.push(k + v) }")
        match(get("res"), "['a1', 'b2']")
    }

    @Test
    fun labelledContinue() {
        eval("""
                var cnt = 0
                loop2: for (var a = 0; a < 3; a++) {
                    for (var b = 0; b < 3; b++) {
                        if (b === 1) continue loop2
                        cnt++
                    }
                }
                """)
        assertEquals(3, get("cnt"))
        // continue naming the innermost loop behaves like an unlabelled continue
        eval("var a = []; me: for (var i = 0; i < 3; i++) { if (i === 1) continue me; a.push(i) }")
        match(get("a"), "[0, 2]")
        // while / do-while / for-of / for-in
        eval("var i = 0, n = 0; w: while (i < 4) { i++; if (i === 2) continue w; n++ }")
        assertEquals(3, get("n"))
        eval("var i = 0, n = 0; d: do { i++; if (i === 2) continue d; n++ } while (i < 4)")
        assertEquals(3, get("n"))
        eval("var a = []; o: for (var x of [1,2,3]) { if (x === 2) continue o; a.push(x) }")
        match(get("a"), "[1, 3]")
        eval("var a = []; p: for (var k in {x:1,y:2}) { if (k === 'x') continue p; a.push(k) }")
        match(get("a"), "['y']")
        // continue targeting an outer loop across a nested loop of each kind
        eval("var t = ''; o: for (var a of [0,1,2]) { for (var b of [0,1,2]) { if (b === 1) continue o; t += a + '' + b } }")
        assertEquals("001020", get("t"))
        eval("var t = ''; var a = 0; o: while (a < 3) { a++; var b = 0; while (b < 3) { b++; if (b === 2) continue o; t += b } }")
        assertEquals("111", get("t"))
        eval("var t = ''; var a = 0; o: do { a++; var b = 0; do { b++; if (b === 2) continue o; t += b } while (b < 3) } while (a < 3)")
        assertEquals("111", get("t"))
        // continue targeting an outer loop from inside a switch and a labelled block
        eval("var n = 0; up: for (var i = 0; i < 3; i++) { switch (i) { case 1: continue up } n++ }")
        assertEquals(2, get("n"))
        eval("var n = 0; up: for (var i = 0; i < 3; i++) { blk: { if (i === 1) continue up } n++ }")
        assertEquals(2, get("n"))
        // let-bound loop variable takes the per-iteration path — labels must work there too
        eval("var n = 0; up: for (let i = 0; i < 4; i++) { if (i % 2 === 0) continue up; n += i }")
        assertEquals(4, get("n"))
    }

    @Test
    fun forInStillWorksAfterInOperator() {
        // The originally-failing pattern from EngineTest.testForLoopIterationTracking —
        // for-in must still consume IN at the for-statement level, not eat it as a
        // relational operator in expression land. The noIn flag handles this.
        eval("""
                var a = {a: 1, b: 2, c: 3};
                var keys = [];
                for (x in a) keys.push(x)
                """)
        match(get("keys"), "['a', 'b', 'c']")
        // for-in with `var` declaration
        eval("""
                var b = {x: 10, y: 20};
                var ks = [];
                for (var k in b) ks.push(k)
                """)
        match(get("ks"), "['x', 'y']")
    }

    @Test
    fun doWhileLoop() {
        eval("var i = 0; var a = []; do { a.push(i); i++ } while (i < 3)")
        match(get("a"), "[0, 1, 2]")
        eval("var i = 0; var a = []; do { if (i == 1) break; a.push(i); i++ } while (i < 3)")
        match(get("a"), "[0]")
        eval("var i = 0; var a = []; do { if (i == 1) { i++; continue }; a.push(i); i++ } while (i < 3)")
        match(get("a"), "[0, 2]")
    }

    @Test
    fun forLoopScope() {
        matchEval("var funcs = []; for (let i = 0; i < 3; i++) { funcs.push(() => i) }; funcs.map(f => f())", "[0, 1, 2]")
        matchEval("var funcs = []; for (var i = 0; i < 3; i++) { funcs.push(() => i) }; funcs.map(f => f())", "[3, 3, 3]")
        matchEval("var funcs = []; for (let x of [10, 20, 30]) { funcs.push(() => x) }; funcs.map(f => f())", "[10, 20, 30]")
        matchEval("var funcs = []; for (var x of [10, 20, 30]) { funcs.push(() => x) }; funcs.map(f => f())", "[30, 30, 30]")
        matchEval("var funcs = []; var obj = {a: 1, b: 2, c: 3}; for (let k in obj) { funcs.push(() => k) }; funcs.map(f => f())", "[a, b, c]")
        matchEval("var funcs = []; var obj = {a: 1, b: 2, c: 3}; for (var k in obj) { funcs.push(() => k) }; funcs.map(f => f())", "[c, c, c]")
    }

    @Test
    fun forInLoop() {
        eval("var a = []; for (var x in {a: 1, b: 2, c: 3}) a.push(x)")
        match(get("a"), "['a', 'b', 'c']")
        eval("var a = []; for (var x in {a: 1, b: 2, c: 3}) { if (x == 'b') break; a.push(x) }")
        match(get("a"), "['a']")
        eval("var a = []; for (var x in {a: 1, b: 2, c: 3}) { if (x == 'b') continue; a.push(x) }")
        match(get("a"), "['a', 'c']")
        eval("var a = []; for (var x in [1, 2, 3]) a.push(x)")
        match(get("a"), "['0', '1', '2']")
        eval("var a = []; for (var x in [1, 2, 3]) { if (x == '1') break; a.push(x) }")
        match(get("a"), "['0']")
        eval("var a = []; for (var x in [1, 2, 3]) { if (x == '1') continue; a.push(x) }")
        match(get("a"), "['0', '2']")
    }

    @Test
    fun multiDeclaratorLet() {
        eval("let a = 1, b = 2")
        assertEquals(1, get("a"))
        assertEquals(2, get("b"))
        // let per-iteration isolation with multiple loop vars — each closure snapshots (i, j)
        eval("var captured = [];\n" +
             "for (let i = 0, j = 10; i < 3; i++, j--) {\n" +
             "  captured.push(function() { return i + '/' + j; });\n" +
             "}\n" +
             "var out = captured.map(function (f) { return f(); }).join(',')")
        assertEquals("0/10,1/9,2/8", get("out"))
    }

    // ---- enabled by J.012 (String / Number / Boolean)

    @Test
    fun boxedPrimitives() {
        assertEquals("number", eval("typeof Number(5)"))
        assertEquals("object", eval("typeof new Number(5)"))
        assertEquals(true, eval("new Number(5) == 5"))
        assertEquals(false, eval("new Number(5) === 5"))
        assertEquals(true, eval("new Number(5) instanceof Number"))
        assertEquals(false, eval("(5) instanceof Number"))
        assertEquals(6, eval("new Number(5) + 1"))
        assertEquals(5, eval("new Number(5).valueOf()"))
        assertEquals("string", eval("typeof String('x')"))
        assertEquals("object", eval("typeof new String('x')"))
        assertEquals(true, eval("new String('hello') == 'hello'"))
        assertEquals(false, eval("new String('hello') === 'hello'"))
        assertEquals(true, eval("new String('x') instanceof String"))
        assertEquals(false, eval("'x' instanceof String"))
        assertEquals("boolean", eval("typeof Boolean(true)"))
        assertEquals("object", eval("typeof new Boolean(true)"))
        assertEquals(true, eval("!!new Boolean(false)"))
        assertEquals(true, eval("new Boolean(false) instanceof Boolean"))
        assertEquals(false, eval("false instanceof Boolean"))
    }

    @Test
    fun typeofCallable() {
        assertEquals("function", eval("typeof parseInt"))
        assertEquals("function", eval("typeof parseFloat"))
        assertEquals("function", eval("typeof isNaN"))
        assertEquals("function", eval("typeof isFinite"))
        assertEquals("function", eval("typeof eval"))
        assertEquals("function", eval("typeof encodeURIComponent"))
        assertEquals("function", eval("typeof decodeURIComponent"))
        assertEquals("function", eval("typeof String"))
        assertEquals(
            "MyErr",
            eval("function MyErr(m) { this.message = m; } try { throw new MyErr('oops'); } catch (e) { e.constructor.name }"),
        )
    }

    @Test
    fun newExpressionChaining() {
        assertEquals("hello", eval("new String('hello').valueOf()"))
        assertEquals(5, eval("new Number(5).valueOf()"))
        assertEquals("HELLO", eval("new String('hello').toUpperCase()"))
        assertEquals(5, eval("new String('hello').length"))
    }

    @Test
    fun forOfLoop() {
        eval("var a = []; var x; for (x of [1, 2, 3]) a.push(x)")
        match(get("a"), "[1, 2, 3]")
        eval("var a = []; var x; for (x of [1, 2, 3]) { if (x == 2) break; a.push(x) }")
        match(get("a"), "[1]")
        eval("var a = []; var x; for (x of [1, 2, 3]) { if (x == 2) continue; a.push(x) }")
        match(get("a"), "[1, 3]")
        eval("var a = []; for (const x of [1, 2, 3]) a.push(x)")
        match(get("a"), "[1, 2, 3]")
        eval("var a = []; for (const c of 'abc') a.push(c)")
        match(get("a"), "['a', 'b', 'c']")
    }

    @Test
    fun trailingDotNumbers() {
        assertEquals(1, eval("var a = 1.; a"))
        assertEquals(1000, eval("1.e3"))
        assertEquals("1", eval("1..toString()"))
        assertEquals("1.5", eval("1.5.toString()"))
    }

    @Test
    fun labelledBreak() {
        eval(
            "var trace = ''\n" +
                "outer:\n" +
                "for (var a = 0; a < 3; a++) {\n" +
                "    for (var b = 0; b < 3; b++) {\n" +
                "        if (b === 1) break outer\n" +
                "        trace += a + '' + b\n" +
                "    }\n" +
                "}\n",
        )
        assertEquals("00", get("trace"))
        eval("var t = ''; o: for (let a = 0; a < 3; a++) { for (let b = 0; b < 3; b++) { if (b === 1) break o; t += a + '' + b } }")
        assertEquals("00", get("t"))
        eval("var t = ''; o: for (var a of [0,1,2]) { for (var b of [0,1,2]) { if (b === 1) break o; t += a + '' + b } }")
        assertEquals("00", get("t"))
        eval("var t = ''; o: for (var a in [0,1,2]) { for (var b in [0,1,2]) { if (b === '1') break o; t += a + '' + b } }")
        assertEquals("00", get("t"))
        eval("var t = ''; o: while (t.length < 6) { while (true) { t += 'x'; break o } }")
        assertEquals("x", get("t"))
        eval("var t = ''; o: do { do { t += 'x'; break o } while (true) } while (t.length < 6)")
        assertEquals("x", get("t"))
        eval(
            "var hits = 0\n" +
                "outer: for (var a = 0; a < 3; a++) {\n" +
                "    inner: for (var b = 0; b < 3; b++) {\n" +
                "        if (b === 1) break inner\n" +
                "        hits++\n" +
                "    }\n" +
                "}\n",
        )
        assertEquals(3, get("hits"))
        eval("var i = 0; w: while (true) { i++; if (i === 2) break w }")
        assertEquals(2, get("i"))
        eval("var i = 0; d: do { i++; if (i === 2) break d } while (i < 9)")
        assertEquals(2, get("i"))
        eval("var b; s: switch (1) { case 1: b = 1; break s; }")
        assertEquals(1, get("b"))
        eval("var steps = ''; foo: { steps += 'a'; break foo; steps += 'b' } steps += 'c'")
        assertEquals("ac", get("steps"))
        eval("var n = 0; a: b: for (var i = 0; i < 5; i++) { n++; if (i === 2) break a }")
        assertEquals(3, get("n"))
        eval("var n = 0; a: b: for (var i = 0; i < 5; i++) { n++; if (i === 2) break b }")
        assertEquals(3, get("n"))
    }
}
