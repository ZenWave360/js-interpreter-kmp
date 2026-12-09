// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsEngine
import io.zenwave360.js.JsHostFunction
import io.zenwave360.js.JsLogger
import io.zenwave360.js.parser.Node
import kotlin.concurrent.Volatile

/**
 * Runs the engine once over the built-ins and the host paths when the first [Engine] of the process is
 * created, on a shallow stack. On the JVM a class first initialized during a stack overflow fails its
 * static init and stays unusable for the whole JVM (`NoClassDefFoundError` on every later use); warming up
 * makes a later real overflow a plain `RangeError` (OQ112). JVM only ([classInitCanFailOnOverflow]); costs
 * ~1 s once per JVM (class loading of the whole runtime, paid lazily otherwise). Best effort: a warm-up
 * failure never breaks engine creation.
 */
internal object RuntimeWarmup {

    @Volatile
    private var done = false

    fun ensure() {
        if (done || !classInitCanFailOnOverflow) return
        done = true // before run(): the warm-up engines must not recurse into it
        try {
            run()
        } catch (_: Throwable) {
            // best effort
        }
    }

    /** Exercises the runtime; throws if the warm-up script fails (tested). */
    fun run() {
        val range = JsErrorException.rangeError("warmup")
        isStackOverflow(range)
        EngineException.at(range.message ?: "", range, range.errorName, range.jsMessage, null as Node?)
        JsErrorException.uninitialized("warmup").errorName
        JsErrorException.wrap(IllegalStateException("warmup")).jsMessage

        val e = JsEngine()
        e.logger = JsLogger { }
        e.maxSteps = 1_000_000
        e.put("model", mapOf("name" to "Order", "items" to listOf(1, 2.5, "x", null, true), "nested" to mapOf("a" to listOf(mapOf("b" to 1)))))
        e.put("host", JsHostFunction { args -> args.size })
        e.eval(SCRIPT, "warmup.js")
        e.functionNames()
        e.call("helper", "a", mapOf("hash" to mapOf("k" to 1)))
        e.callHelper("helper", "b", mapOf("hash" to emptyMap<String, Any?>()))
        e.get("model")
        e.get("out")
        for (bad in BAD) {
            try {
                e.eval(bad)
            } catch (_: Throwable) {
                // expected
            }
        }
        val budget = JsEngine()
        budget.maxSteps = 10
        try {
            budget.eval("while (true) {}")
        } catch (_: Throwable) {
            // expected
        }
    }

    private val BAD = listOf("null.x", "undefinedVar", "throw new Error('x')", "(", "function deep() { deep() } deep()", "throw 1")

    private const val SCRIPT = """
'use strict';
var out = [];
function helper(s, options) { return s + JSON.stringify(options.hash); }
var o = { a: 1, b: [1, 2, { c: 'x' }], get g() { return this.a; }, set g(v) { this.a = v; }, toString() { return 'o'; } };
o.g = 2;
var { a, b: [b0, ...bs], ...rest } = o;
var arr = [3, 1, 2].concat([4]).map(x => x * 2).filter(x => x > 2).sort((p, q) => q - p);
arr.forEach(function (x, i) { out.push(x + i); });
out.push(arr.reduce((s, x) => s + x, 0), arr.indexOf(4), arr.includes(6), arr.slice(1).join('-'), arr.some(x => x), arr.every(x => x),
  arr.find(x => x > 1), arr.findIndex(x => x > 1), arr.flat(), arr.flatMap(x => [x]), Array.from('ab'), Array.of(1), Array.isArray(arr),
  [...arr].reverse(), arr.keys().next(), arr.entries().next(), arr.at(-1), arr.lastIndexOf(1), arr.reduceRight((s, x) => s + x, 0));
var s = `t${'$'}{a}`;
out.push(s.toUpperCase(), s.toLowerCase(), s.padStart(4), s.padEnd(4), s.trim(), s.split(''), s.replace(/t/g, m => m), s.replaceAll('t', 'u'),
  s.charAt(0), s.charCodeAt(0), s.codePointAt(0), s.startsWith('t'), s.endsWith('1'), s.includes('t'), s.repeat(2), s.substring(1),
  s.slice(-1), s.indexOf('1'), s.localeCompare('a'), s.normalize(), String.fromCharCode(65), String.raw`a${'$'}{1}`, s.at(0), [...s]);
var re = /(?<w>\w+)\s(\d)?/gi;
out.push(re.exec('ab 1'), 'ab 1'.match(re), [...'ab 1 cd 2'.matchAll(re)], re.test('x'), 'a,b'.split(/,/), re.source, re.flags, /a/y.sticky,
  'aBc'.search(/b/i), 'x-y'.replace(/(\w)-(\w)/, '$2-$1'), new RegExp('a+', 'm').exec('caa').index);
out.push(Math.max(1, 2), Math.floor(1.5), Math.round(2.5), Math.abs(-1), Math.pow(2, 3), Math.sqrt(4), Math.sin(0), Math.random() < 1,
  Math.trunc(1.5), Math.sign(-2), Math.log(1), Math.hypot(3, 4), Math.fround(1.1), Math.clz32(1), Math.imul(2, 3), Math.min(), Math.ceil(0.5));
out.push(Number('1.5'), parseInt('10', 16), parseFloat('1e3'), (1234.5678).toFixed(2), (0.000001).toExponential(1), (5).toPrecision(3),
  (255).toString(16), Number.isInteger(1), Number.isNaN(NaN), isFinite(1), 1 / 3, 2 ** 10, 7 % 3, -0, 0.1 + 0.2, 1e21, Number.MAX_SAFE_INTEGER,
  (1234567.891).toLocaleString(), String(123.456e-10));
out.push(JSON.parse('{"a":[1,2,{"b":null}],"c":1.5e3}'), JSON.stringify({ a: [1, 'x', null, true], d: new Date(0) }, null, 2),
  JSON.stringify(model), JSON.stringify({ toJSON() { return 1; } }), JSON.parse('[1]', (k, v) => v), JSON.stringify(o, ['a']));
var d = new Date(2020, 1, 29, 12, 30);
out.push(d.toISOString(), d.toString(), d.toUTCString(), d.toDateString(), d.toLocaleDateString(), d.toLocaleString(), d.getTime(),
  d.getDay(), d.getTimezoneOffset(), Date.UTC(2020, 0), Date.parse('2020-01-01T00:00:00Z'), Date.now() > 0, new Date('2020-01-01').getFullYear(),
  d.toJSON(), d.valueOf(), d.getUTCHours(), new Date(NaN).getTime());
d.setMonth(3); d.setHours(1); d.setUTCDate(2); d.setTime(0);
var m = new Map([[1, 'a'], ['k', { v: 1 }]]); m.set(o, 2);
var st = new Set([1, 2, 2]); st.add(3);
out.push(m.get(1), m.has('k'), m.size, [...m.keys()], [...m.values()], [...m.entries()], st.has(2), [...st], st.union(new Set([9])).size,
  Map.groupBy([1, 2, 3], x => x % 2).size, Object.groupBy([1, 2], x => x), m, st);
m.forEach(function (v, k) { out.push(k); }); m.delete(1); st.delete(1); st.forEach(x => x);
var sym = Symbol('s'), so = {}; so[sym] = 1;
out.push(so[sym], Symbol.iterator in Array.prototype, typeof sym);
out.push(Object.keys(o), Object.values(o), Object.entries(o), Object.assign({}, o), Object.freeze({ f: 1 }), Object.fromEntries([['a', 1]]),
  Object.getOwnPropertyNames(o), Object.getOwnPropertyDescriptor(o, 'a'), Object.create(null), Object.getPrototypeOf(o) === Object.prototype,
  Object.defineProperty({}, 'x', { value: 1, enumerable: false }), Object.is(NaN, NaN), o.hasOwnProperty('a'), Object.hasOwn(o, 'a'),
  Object.isFrozen(o), Object.entries(model), model.items.length, model.nested.a[0].b, Object.keys(model), model.items.map(x => x),
  model.name.toUpperCase(), Object.seal({}), Object.getOwnPropertySymbols(so), o.propertyIsEnumerable('a'), Object.prototype.toString.call([]));
out.push(encodeURIComponent('a b&'), decodeURIComponent('%20'), encodeURI('http://x/a b'), decodeURI('a%20b'), isNaN('x'));
for (var k in o) out.push(k);
for (var v of [1, 2]) { if (v > 1) break; else continue; }
outer: for (let i = 0; i < 2; i++) { for (const j of [1]) { if (i) break outer; } }
switch (a) { case 1: out.push('one'); break; default: out.push('other'); }
var i = 0; do { i++; } while (i < 2); while (i < 4) i++;
try { null.x; } catch (e) { out.push(e instanceof TypeError, e.name, e.message, e.stack); } finally { out.push('f'); }
try { undefinedName; } catch (e) { out.push(e instanceof ReferenceError); }
try { throw new RangeError('r', { cause: 1 }); } catch (e) { out.push(e.cause, String(e)); }
for (var E of [Error, TypeError, RangeError, SyntaxError, ReferenceError, URIError]) out.push(new E('m').toString());
try { decodeURIComponent('%'); } catch (e) { out.push(e.name); }
try { (function f() { f(); })(); } catch (e) { out.push(e.name); }
try { tdz; let tdz = 1; } catch (e) { out.push(e.name); }
try { JSON.parse('{'); } catch (e) { out.push(e.name); }
try { model.name = 'x'; } catch (e) { out.push(e.name); }
try { new RegExp('('); } catch (e) { out.push(e.name); }
var fn = function (x, y = 2, ...zs) { return arguments.length + x + y + zs.length; };
out.push(fn(1), fn.call(null, 1, 2, 3), fn.apply(null, [1]), fn.bind(null, 1)(), fn.length, fn.name, typeof fn, (() => this)(),
  o?.b?.[2]?.c, o.missing ?? 'dflt', void 0, delete o.a, 'b' in o, !!o && !o, a > 0 ? 1 : 0, a & 1 | 2 ^ 3, ~a, a << 2 >> 1 >>> 0,
  a++, --a, a += 1, a ||= 2, a &&= 3, a ??= 4, typeof undefined, [1, 2] + '', host(1, 2), console.log('w', 1), console.error('w'),
  globalThis.Math === Math, Boolean(0), new Boolean(true).valueOf(), new String('s').length, new Number(1).valueOf(), Array(3).length,
  new Array(1, 2), [1, [2, [3]]].flat(Infinity), cyclic(), (function () { return this; }).call(1), fn.toString());
function cyclic() { var c = { n: 1 }; c.self = c; try { JSON.stringify(c); } catch (e) { return e.name; } }
out.length;
"""
}
