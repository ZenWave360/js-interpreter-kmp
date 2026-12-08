// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsArrayTest.java.
 * Dropped: `testDev` (empty), `testJavaNativeArrayMethods` / `testUint8ArrayLength` (Java arrays,
 * binary, J.017/D38), the `group()` rows (non-standard, not ported), rows needing `JSON` /
 * `Math` (J.013: JSON rows of `testArrayKeyEnumerationUnaffectedByToMapView`, `Math.pow` rows).
 * Changed expectations (fixed upstream bugs): huge indices are array indices (Q507), `with` out of
 * range throws RangeError (Q509), `keys` / `entries` return iterators (Q509).
 */
internal class JsArrayTest : EvalSupport() {

    @Test
    fun functionHoistingWithPrototypeAssignmentBeforeDeclaration() {
        matchEval("foo.prototype = [1, 2, 3];\nfunction foo() {}\nvar f = new foo();\nf.reduce(function (a, b) { return a + b; })", "6")
        matchEval("function foo() {}\nfoo.prototype = [10, 20];\nvar f = new foo();\nf.length", "2")
    }

    @Test
    fun builtinPrototypeExtensionVisibleToInstances() {
        matchEval("Array.prototype.first = function () { return this[0]; };\n[10, 20, 30].first()", "10")
        matchEval("Array.prototype.lastEl = function () { return this[this.length - 1]; };\n[1, 2, 3, 4].lastEl()", "4")
        matchEval("Object.prototype.tag = 'tagged';\n({}).tag", "'tagged'")
    }

    @Test
    fun arrayLiterals() {
        matchEval("[]", "[]")
        matchEval("[ 1, 2, 3 ]", "[ 1, 2, 3 ]")
        matchEval("[ \"a\" ]", "[ 'a' ]")
        matchEval("[ (1 + 2) ]", "[ 3 ]")
        assertEquals(listOf<Any?>(5), list(eval("[ a ]", mapOf("a" to 5))))
        matchEval("[,]", "[null]")
    }

    @Test
    fun toMapIsOwnPropertyView() {
        assertEquals(emptyMap(), (eval("[]") as ObjectLike).toMap())
        assertEquals(listOf("0", "1", "2"), (eval("[1, 2, 3]") as ObjectLike).toMap().keys.toList())
        val named = (eval("var a = [1, 2]; a.x = 'y'; a") as ObjectLike).toMap()
        assertEquals(listOf("0", "1", "x"), named.keys.toList())
        assertEquals("y", named["x"])
        // holes are not own properties (the view skips them)
        assertEquals(listOf("0", "2"), (eval("[1, , 3]") as ObjectLike).toMap().keys.toList())
    }

    @Test
    fun keyEnumerationSkipsHoles() {
        matchEval("Object.keys([1, 2, 3])", "['0','1','2']")
        matchEval("Object.keys([1, , 3])", "['0','2']")
        matchEval("Object.getOwnPropertyNames([1, , 3])", "['0','2','length']")
        matchEval("var s = ''; for (var k in [1, , 3]) s += k + ','; s", "'0,2,'")
        matchEval("({ ...[1, , 3] })", "{'0':1,'2':3}")
        matchEval("Object.assign({}, [1, , 3])", "{'0':1,'2':3}")
    }

    @Test
    fun spread() {
        matchEval("var arr1 = [1, 2, 3]; var arr2 = [...arr1]; arr2", "[1, 2, 3]")
        matchEval("var arr1 = [1, 2]; var arr2 = [3, 4]; var arr3 = [...arr1, ...arr2]; arr3", "[1, 2, 3, 4]")
        matchEval("var arr1 = [1, [2, 3]]; var arr2 = [...arr1, 4]; arr2", "[1, [2, 3], 4]")
        matchEval("var str = 'abc'; var arr = [...str]; arr", "['a', 'b', 'c']")
        matchEval("[...[1, , 3]]", "[1, null, 3]")
    }

    @Test
    fun indexedAccessAndGrowth() {
        assertEquals(2, eval("a = [1, 2]; a[1]"))
        eval("var a = [1, 2]; a[1] = 3")
        match(get("a"), "[1, 3]")
        match(eval("var a = new Array(); a[0] = 'x'; a[1] = 'y'; a[2] = 'z'; a"), "['x', 'y', 'z']")
        assertEquals(4, eval("var b = []; b[3] = 'end'; b.length"))
        assertEquals("end", eval("var b = []; b[3] = 'end'; b[3]"))
        assertEquals(true, eval("var a = [];\na[100] = 1;\na.length === 101 && a[100] === 1 && !(50 in a)"))
        assertEquals(true, eval("var a = [1, 2];\na[-1] = 'neg';\na[-1] === 'neg' && a.length === 2"))
        assertEquals(true, eval("var a = [1, 2];\na[1.5] = 'f';\na[1.5] === 'f' && a.length === 2 && a[1] === 2"))
        assertEquals(true, eval("var a = [];\na[1]++;\na.length === 2 && isNaN(a[1]) && !(0 in a)"))
        assertEquals(4, eval("var b = [];\n++b[3];\nb.length"))
    }

    @Test
    fun methods() {
        match(eval("[1, 2, 3].map(x => x * 2)"), "[2, 4, 6]")
        match(eval("Array.prototype.map.call([1, 2, 3], x => x * 2)"), "[2, 4, 6]")
        match(eval("[].map.call([1, 2, 3], x => x * 2)"), "[2, 4, 6]")
        match(eval("[].map.call([1, 2, 3], String)"), "['1', '2', '3']")
        assertEquals("1,2,3", eval("[1, 2, 3].join()"))
        assertEquals("1, 2, 3", eval("[1, 2, 3].join(', ')"))
        match(eval("[].map.call({0:'a',1:'b',length:2}, (x, i) => x + i)"), "['a0','b1']")
        match(eval("Array.from([1, 2, 3])"), "[1, 2, 3]")
        match(eval("Array.from([1, 2, 3], x => x * 2)"), "[2, 4, 6]")
        match(eval("Array.from({ length: 3 }, (v, i) => i)"), "[0, 1, 2]")
        match(eval("Array.from({ length: 3 })"), "[null, null, null]")
        assertEquals(2, eval("[1, 2, 3].find(x => x % 2 === 0)"))
        assertNull(eval("[1, 2, 3].find(x => x % 5 === 0)"))
        assertEquals(1, eval("[1, 2, 3].findIndex(x => x % 2 === 0)"))
        assertEquals(-1, eval("[1, 2, 3].findIndex(x => x % 5 === 0)"))
        assertEquals(4, eval("[1, 2, 3].push(2)"))
        eval("var a = []; var b = a.push(1, 2, 3);")
        match(get("a"), "[1, 2, 3]")
        assertEquals(3, get("b"))
        match(eval("[1, 2, 3].reverse()"), "[3, 2, 1]")
        assertEquals(true, eval("[1, 2, 3].includes(2)"))
        assertEquals(1, eval("[1, 2, 3].indexOf(2)"))
        assertEquals(-1, eval("[1, 2, 3].indexOf(5)"))
        match(eval("[1, 2, 3, 4, 5].slice(1, 4)"), "[2, 3, 4]")
        match(eval("[1, 2, 3, 4, 5].slice(2)"), "[3, 4, 5]")
        match(eval("[1, 2, 3, 4, 5].slice(1, -1)"), "[2, 3, 4]")
        match(eval("[1, 2, 3, 4, 5].slice(-3, -1)"), "[3, 4]")
        match(eval("[1, 2, 3, 4, 5].slice(0, 10)"), "[1, 2, 3, 4, 5]")
        match(eval("[1, 2, 3, 4, 5].slice(10, 1)"), "[]")
        eval("var sum = 0; [1, 2, 3].forEach(function(value) { sum += value; });")
        assertEquals(6, get("sum"))
        eval("var result = []; [1, 2, 3].forEach(function(value, index) { result.push(value * index); });")
        match(get("result"), "[0, 2, 6]")
        match(eval("[1, 2, 3].concat([4, 5], 6, [7, 8])"), "[1, 2, 3, 4, 5, 6, 7, 8]")
        match(eval("[].concat('a', 'b', 'c')"), "['a', 'b', 'c']")
        assertEquals(true, eval("[2, 4, 6].every(x => x % 2 === 0)"))
        assertEquals(false, eval("[2, 3, 6].every(x => x % 2 === 0)"))
        assertEquals(true, eval("[].every(x => false)"))
        assertEquals(true, eval("[1, 2, 3].some(x => x % 2 === 0)"))
        assertEquals(false, eval("[].some(x => true)"))
        assertEquals(6, eval("[1, 2, 3].reduce((acc, val) => acc + val)"))
        assertEquals(10, eval("[1, 2, 3].reduce((acc, val) => acc + val, 4)"))
        assertEquals("123", eval("[1, 2, 3].reduce((acc, val) => acc + val, '')"))
        eval("var indices = []; var first = []; [10, 20, 30].reduce((acc, val, idx, arr) => { indices.push(idx); first.push(arr[0]); return acc + val; }, 0);")
        match(get("indices"), "[0, 1, 2]")
        match(get("first"), "[10, 10, 10]")
        assertEquals("initial", eval("[].reduce((acc, val) => acc + val, 'initial')"))
        assertEquals("321", eval("[1, 2, 3].reduceRight((acc, val) => acc + val, '')"))
        eval("var indices = []; [10, 20, 30].reduceRight((acc, val, idx) => { indices.push(idx); return acc + val; }, 0);")
        match(get("indices"), "[2, 1, 0]")
        match(eval("[1, 2, [3, [4, 5]]].flat(2)"), "[1, 2, 3, 4, 5]")
        match(eval("[1, 2, [3, [4, [5, 6]]]].flat(Infinity)"), "[1, 2, 3, 4, 5, 6]")
        match(eval("[1, 2, [3, 4]].flat(0)"), "[1, 2, [3, 4]]")
        match(eval("[1, [2, , 3]].flat()"), "[1, 2, 3]")
        match(eval("[1, 2, 3].flatMap(x => [x, x * 2])"), "[1, 2, 2, 4, 3, 6]")
        match(eval("[1, 2, 3].flatMap(x => x * 2)"), "[2, 4, 6]")
        match(eval("[\"hello\", \"world\"].flatMap(word => word.split(''))"), "['h', 'e', 'l', 'l', 'o', 'w', 'o', 'r', 'l', 'd']")
        match(eval("[1, 2, 3].flatMap((x, i) => [x, i])"), "[1, 0, 2, 1, 3, 2]")
        match(eval("[3, 1, 4, 1, 5, 9].sort()"), "[1, 1, 3, 4, 5, 9]")
        match(eval("[10, 9, 1].sort()"), "[1, 10, 9]")
        match(eval("[10, 2, 5, 1].sort((a, b) => a - b)"), "[1, 2, 5, 10]")
        match(eval("[10, 2, 5, 1].sort((a, b) => b - a)"), "[10, 5, 2, 1]")
        match(eval("[3, undefined, 1, , 2].sort()"), "[1, 2, 3, null, null]")
        // stable
        match(eval("[{k:1,n:'a'},{k:0,n:'b'},{k:1,n:'c'},{k:0,n:'d'}].sort((x, y) => x.k - y.k).map(o => o.n)"), "['b','d','a','c']")
        match(eval("[1, 2, 3].fill(4, 1)"), "[1, 4, 4]")
        match(eval("[1, 2, 3].fill(4, -3, -2)"), "[4, 2, 3]")
        match(eval("[1, 2, 3].fill(4, NaN, NaN)"), "[1, 2, 3]")
        match(eval("var a = [1, 2, 3]; a.splice(1, 1, 'a', 'b'); a"), "[1, 'a', 'b', 3]")
        match(eval("var a = [1, 2, 3]; a.splice(1, 0, 'a'); a"), "[1, 'a', 2, 3]")
        match(eval("var a = [1, 2, 3]; a.splice(-1, 1); a"), "[1, 2]")
        match(eval("var a = [1, 2, 3]; a.splice(10, 1); a"), "[1, 2, 3]")
        match(eval("var a = [1, 2, 3]; a.splice(0, 2)"), "[1, 2]")
        match(eval("var a = [1, 2, 3]; a.splice(1)"), "[2, 3]")
        match(eval("var a = [1, 2, 3]; a.splice(); a"), "[1, 2, 3]")
        assertEquals(1, eval("var a = [1, 2, 3]; a.shift()"))
        match(eval("var a = [1, 2, 3]; a.shift(); a"), "[2, 3]")
        assertNull(eval("[].shift()"))
        assertEquals(5, eval("var a = [1, 2, 3]; a.unshift(4, 5)"))
        match(eval("var a = [1, 2, 3]; a.unshift(4, 5); a"), "[4, 5, 1, 2, 3]")
        assertEquals(0, eval("[].unshift()"))
        assertEquals(3, eval("[1, 2, 3].pop()"))
        match(eval("var a = [1, 2, 3]; a.pop(); a"), "[1, 2]")
        assertNull(eval("[].pop()"))
        assertEquals(2, eval("[1, 2, 3].at(1)"))
        assertEquals(3, eval("[1, 2, 3].at(-1)"))
        assertNull(eval("[1, 2, 3].at(3)"))
        match(eval("[1, 2, 3, 4, 5].copyWithin(0, 3)"), "[4, 5, 3, 4, 5]")
        match(eval("[1, 2, 3, 4, 5].copyWithin(1, 3)"), "[1, 4, 5, 4, 5]")
        match(eval("[1, 2, 3, 4, 5].copyWithin(-2, 0, 2)"), "[1, 2, 3, 1, 2]")
        match(eval("[1, 2, 3, 4, 5].copyWithin(1, 0)"), "[1, 1, 2, 3, 4]")
        match(eval("[...[1, 2, 3].keys()]"), "[0, 1, 2]")
        match(eval("[...[1, 2, 3].values()]"), "[1, 2, 3]")
        assertEquals(1, eval("[1, 2, 3].values().next().value"))
        assertEquals(true, eval("[].values().next().done"))
        match(eval("[...[1, 2, 3].entries()]"), "[[0, 1], [1, 2], [2, 3]]")
        assertEquals(true, eval("Array.prototype[Symbol.iterator] === Array.prototype.values"))
        assertEquals(true, eval("Array.isArray([])"))
        assertEquals(false, eval("Array.isArray({})"))
        assertEquals(false, eval("Array.isArray('foo')"))
        match(eval("Array.of(1, 'a', true)"), "[1, 'a', true]")
        match(eval("Array.of()"), "[]")
        assertEquals(4, eval("[1, 2, 3, 4, 5].findLast(x => x % 2 === 0)"))
        assertNull(eval("[1, 3, 5, 7].findLast(x => x % 2 === 0)"))
        assertEquals(4, eval("[1, 2, 3, 4, 2].findLastIndex(x => x % 2 === 0)"))
        assertEquals(-1, eval("[].findLastIndex(x => true)"))
        match(eval("[1, 2, 3, 4].with(1, 'a')"), "[1, 'a', 3, 4]")
        match(eval("[1, 2, 3, 4].with(-1, 'a')"), "[1, 2, 3, 'a']")
        assertEquals("RangeError", eval("try { [1, 2].with(10, 'a') } catch (e) { e.name }"))
        match(eval("var a = [3, 1, 2]; [a.toSorted(), a.toReversed(), a.toSpliced(1, 1, 'x', 'y'), a]"), "[[1,2,3],[2,1,3],[3,'x','y',2],[3,1,2]]")
        assertEquals(1, eval("[1, 2, 3, 2].indexOf(2)"))
        assertEquals(3, eval("[1, 2, 3, 2].indexOf(2, 2)"))
        assertEquals(-1, eval("[1, 2, 3, 2].indexOf(2, 4)"))
        assertEquals(1, eval("[1, 2, 3, 2].indexOf(2, -4)"))
        assertEquals(3, eval("[1, 2, 3, 2].indexOf(2, -2)"))
        assertEquals(3, eval("[1, 2, 3, 2].lastIndexOf(2)"))
        assertEquals(1, eval("[1, 2, 3, 2].lastIndexOf(2, 2)"))
        assertEquals(-1, eval("[1, 2, 3, 2].lastIndexOf(2, 0)"))
        assertEquals(1, eval("[1, 2, 3, 2].lastIndexOf(2, -2)"))
    }

    @Test
    fun reduceOfEmptyThrows() {
        assertEquals("TypeError", eval("try { [].reduce((a, b) => a + b) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { [].reduceRight((a, b) => a + b) } catch (e) { e.name }"))
    }

    @Test
    fun constructorForms() {
        match(eval("new Array(1, 2, 3)"), "[1, 2, 3]")
        match(eval("new Array(3)"), "[null, null, null]")
        assertEquals(false, eval("new Array(3).hasOwnProperty(0)"))
        match(eval("Array('7')"), "['7']")
        assertEquals("RangeError", eval("try { new Array(-1) } catch (e) { e.name }"))
        assertEquals("RangeError", eval("try { new Array(1.5) } catch (e) { e.name }"))
        assertEquals("RangeError", eval("try { new Array(4294967296) } catch (e) { e.name }"))
        assertEquals(4294967295.0, (eval("new Array(4294967295).length") as Number).toDouble())
        assertEquals(true, eval("[] instanceof Array && [].constructor === Array && Array.prototype.constructor === Array"))
        assertEquals(1, eval("Array.length"))
        assertEquals("Array", eval("Array.name"))
    }

    @Test
    fun definePropertyIndexedAttrs() {
        assertEquals(1, eval("var a = []; Object.defineProperty(a, '0', {value: 1, writable: false, configurable: true}); a[0] = 99; a[0]"))
        assertEquals(false, eval("var a = []; Object.defineProperty(a, '0', {value: 1, writable: false, configurable: true}); Object.getOwnPropertyDescriptor(a, '0').writable"))
        assertEquals(true, eval("var a = [10]; Object.getOwnPropertyDescriptor(a, '0').writable"))
        assertEquals(
            99,
            eval(
                "var a = []; Object.defineProperty(a, '0', {value: 1, writable: false, configurable: true});" +
                    " Object.defineProperty(a, '0', {value: 99, writable: true, enumerable: true, configurable: true}); a[0]",
            ),
        )
        // accessor at an index
        assertEquals(7, eval("var a = [1]; Object.defineProperty(a, '3', {get: function () { return 7; }, configurable: true}); a[3]"))
        assertEquals(4, eval("var a = [1]; Object.defineProperty(a, '3', {get: function () { return 7; }, configurable: true}); a.length"))
        // length descriptor
        assertEquals(
            "2,true,false,false",
            eval("var d = Object.getOwnPropertyDescriptor([1, 2], 'length'); [d.value, d.writable, d.enumerable, d.configurable].join()"),
        )
        assertEquals("TypeError", eval("var a = [1, 2]; Object.defineProperty(a, 'length', {writable: false}); try { a.push(3) } catch (e) { e.name }"))
        assertEquals(2, eval("var a = [1, 2]; Object.defineProperty(a, 'length', {writable: false}); a.length = 0; a.length"))
        assertEquals("RangeError", eval("try { Object.defineProperty([], 'length', {value: -1}) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { Object.defineProperty([1], 'length', {configurable: true}) } catch (e) { e.name }"))
    }

    @Test
    fun integrityLevels() {
        assertEquals(1, eval("var a = Object.freeze([1, 2]); a[0] = 9; a[0]"))
        assertEquals(true, eval("Object.isFrozen(Object.freeze([1, 2]))"))
        assertEquals(2, eval("var a = Object.freeze([1, 2]); a.length = 0; a.length"))
        assertEquals("TypeError", eval("var a = Object.freeze([1, 2]); try { a.push(3) } catch (e) { e.name }"))
        assertEquals(2, eval("var a = Object.seal([1, 2]); a.length = 0; a.length"))
        assertEquals("TypeError", eval("var a = Object.preventExtensions([1]); try { a.push(2) } catch (e) { e.name }"))
        // length can still grow on a non-extensible array (no property is created)
        assertEquals(5, eval("var a = Object.preventExtensions([1]); a.length = 5; a.length"))
    }

    @Test
    fun lengthSemantics() {
        assertEquals(1, eval("var a = [1, 2, 3]; a.length = 1; a.length"))
        assertNull(eval("var a = [1, 2, 3]; a.length = 1; a[2]"))
        assertEquals(5, eval("var a = [1]; a.length = 5; a.length"))
        assertEquals(false, eval("var a = [1]; a.length = 5; 3 in a"))
        assertEquals(3, eval("var a = [1]; a.length = '3'; a.length"))
        assertEquals("RangeError", eval("var a = []; try { a.length = -1 } catch (e) { e.name }"))
        assertEquals("RangeError", eval("var a = []; try { a.length = 1.5 } catch (e) { e.name }"))
        assertEquals("RangeError", eval("var a = []; try { a.length = 4294967296 } catch (e) { e.name }"))
        assertEquals("RangeError", eval("var a = []; try { a.length = 'x' } catch (e) { e.name }"))
        assertEquals(7, eval("var a = []; a.length = { valueOf: function () { return 7; } }; a.length"))
        // a non-configurable element blocks the truncation
        assertEquals(3, eval("var a = [1, 2, 3]; Object.defineProperty(a, '2', {value: 3, configurable: false}); a.length = 0; a.length"))
        assertEquals(
            "TypeError",
            eval("'use strict'; var a = [1, 2, 3]; Object.defineProperty(a, '2', {value: 3, configurable: false}); try { a.length = 0 } catch (e) { e.name }"),
        )
    }

    @Test
    fun hugeIndicesAreSparse() {
        // no storage is allocated for the gap
        assertEquals(4294967295.0, (eval("var a = []; a[4294967294] = 'x'; a.length") as Number).toDouble())
        assertEquals("x", eval("var a = []; a[4294967294] = 'x'; a[4294967294]"))
        assertEquals("y", eval("var a = []; a['4294967294'] = 'y'; a['4294967294']"))
        // 2^32 - 1 is not an index: an ordinary property
        assertEquals(true, eval("var a = []; a[4294967295] = 'z'; a.length === 0 && a[4294967295] === 'z'"))
        assertEquals(-1, eval("var a = []; a[4294967294] = true; a.indexOf(true, Infinity)"))
        assertEquals(1000001, (eval("var a = []; a[1000000] = 1; a.length") as Number).toInt())
        assertEquals(2, eval("var a = []; a[1073741824] = 1; a[5] = 2; Object.keys(a).length"))
        assertEquals("5,1073741824", eval("var a = []; a[1073741824] = 1; a[5] = 2; Object.keys(a).join()"))
        assertEquals(1, eval("var a = [1, 2, 3]; a.length = 4294967295; a.length = 1; a.length"))
        assertEquals(true, eval("var a = new Array(1e9); a.length === 1e9 && !(5 in a)"))
        assertEquals(1, eval("var a = new Array(1e9); a[3] = 'q'; a.length = 4; a.length - 3"))
        assertEquals("RangeError", eval("var o = { length: 4294967296 }; try { Array.prototype.map.call(o, function (x) { return x }) } catch (e) { e.name }"))
        assertEquals("RangeError", eval("var o = { length: 4294967296 }; try { Array.prototype.toSpliced.call(o, 0, 0) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("var o = { length: 9007199254740992 }; try { Array.prototype.unshift.call(o, null) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("var o = { length: 9007199254740994 }; try { Array.prototype.splice.call(o, 0, 0, null) } catch (e) { e.name }"))
    }

    @Test
    fun indexOfIsStrictEquality() {
        assertEquals(-1, eval("[NaN].indexOf(NaN)"))
        assertEquals(-1, eval("[NaN].lastIndexOf(NaN)"))
        assertEquals(-1, eval("[1, 2].indexOf('1')"))
        assertEquals(1, eval("[NaN, 3].indexOf(3)"))
        assertEquals(true, eval("[NaN].includes(NaN)"))
        assertEquals(false, eval("[1, 2].includes('1')"))
        assertEquals(true, eval("[-0].includes(0)"))
        assertEquals(0, eval("[-0].indexOf(0)"))
        assertEquals(true, eval("[,].includes(undefined)"))
        assertEquals(-1, eval("[,].indexOf(undefined)"))
    }

    @Test
    fun holes() {
        assertEquals("1,,3", eval("[1, , 3].join()"))
        assertEquals(2, eval("var n = 0; [1, , 3].forEach(function () { n++ }); n"))
        assertEquals(3, eval("var n = 0; [1, , 3].find(function () { n++; return false }); n"))
        assertEquals(false, eval("1 in [1, , 3].map(x => x)"))
        assertEquals(true, eval("var a = [1, 2, 3]; delete a[1]; a.length === 3 && !(1 in a)"))
        assertEquals(1, eval("Array.prototype[1] = 'inherited'; [0, , 2].indexOf('inherited')"))
    }

    @Test
    fun genericReceivers() {
        match(eval("var o = {length: 3, 0: 'a', 2: 'c'}; Array.prototype.push.call(o, 'd'); [o.length, o[3]]"), "[4, 'd']")
        match(eval("var o = {length: 2, 0: 1, 1: 2}; Array.prototype.reverse.call(o); [o[0], o[1]]"), "[2, 1]")
        assertEquals("a-c", eval("Array.prototype.join.call({length: 2, 0: 'a', 1: 'c'}, '-')"))
        assertEquals(2, eval("Array.prototype.indexOf.call({length: 3, 2: 'x'}, 'x')"))
        assertEquals("TypeError", eval("try { Array.prototype.map.call(null, function () {}) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { [1].map(5) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { [1].forEach() } catch (e) { e.name }"))
    }

    @Test
    fun callbackErrorsPropagate() {
        assertEquals("boom", eval("try { [1, 2].forEach(function () { throw new Error('boom') }) } catch (e) { e.message }"))
        assertEquals("boom", eval("try { [2, 1].sort(function () { throw new Error('boom') }) } catch (e) { e.message }"))
        assertEquals("boom", eval("var o = {get length() { throw new Error('boom') }}; try { Array.prototype.map.call(o, function () {}) } catch (e) { e.message }"))
        assertEquals(1, eval("var r; try { [1].map(function () { throw 1 }) } catch (e) { r = e } r"))
    }

    @Test
    fun callbackThisBinding() {
        assertEquals(true, eval("var t; [1].forEach(function () { t = this }); t === globalThis"))
        assertEquals(true, eval("var t; [1].forEach(function () { 'use strict'; t = this }); t === undefined"))
        assertEquals(5, eval("var t; [1].forEach(function () { t = this.v }, {v: 5}); t"))
        assertEquals(true, eval("var arr = [1]; var seen; arr.map(function (v, i, a) { seen = a }); seen === arr"))
    }

    @Test
    fun cyclicJoinAndToString() {
        assertEquals("1,,2", eval("var a = [1]; a.push(a); a.push(2); a.join()"))
        assertEquals("1,2,3", eval("[1, [2, 3]].toString()"))
        assertEquals("1,2", eval("[1, 2] + ''"))
        assertEquals("[object Array]", eval("Object.prototype.toString.call([])"))
        assertEquals(",", eval("[null, undefined].join()"))
        assertEquals("x", eval("Array.prototype.toString.call({join: function () { return 'x' }})"))
    }

    @Test
    fun species() {
        assertEquals(true, eval("function C() {} C[Symbol.species] = undefined; var a = [1, 2]; a.constructor = C; Array.isArray(a.map(x => x))"))
        assertEquals(
            true,
            eval(
                "var calls = 0; function C(n) { calls++; this.length = 0 } var a = [1, 2]; a.constructor = {}; " +
                    "a.constructor[Symbol.species] = C; var r = a.map(x => x); r instanceof C && calls === 1 && r[1] === 2",
            ),
        )
        assertEquals("TypeError", eval("var a = []; a.constructor = {}; a.constructor[Symbol.species] = 1; try { a.slice() } catch (e) { e.name }"))
        assertEquals(true, eval("Array[Symbol.species] === Array"))
    }

    @Test
    fun fromAndOf() {
        match(eval("Array.from('abc')"), "['a','b','c']")
        assertEquals("TypeError", eval("try { Array.from(null) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { Array.from([], 1) } catch (e) { e.name }"))
        match(eval("Array.from({length: 2, 0: 'a', 1: 'b'}, function (v, i) { return v + i + this.s }, {s: '!'})"), "['a0!','b1!']")
        assertEquals(true, eval("function C() { this.made = true } var r = Array.of.call(C, 1, 2); r.made === true && r.length === 2 && r[1] === 2"))
        assertEquals(true, eval("var r = Array.from.call(Object, [1]); !Array.isArray(r) && r.length === 1"))
    }

    @Test
    fun prototypeShape() {
        assertEquals(0, eval("Array.prototype.length"))
        assertEquals(true, eval("Array.prototype[Symbol.unscopables].flat === true && Object.getPrototypeOf(Array.prototype[Symbol.unscopables]) === null"))
        assertEquals(1, eval("Array.prototype.push.length"))
        assertEquals("push", eval("Array.prototype.push.name"))
        assertEquals(true, eval("Object.getPrototypeOf([]) === Array.prototype && Object.getPrototypeOf(Array.prototype) === Object.prototype"))
        assertEquals(0, eval("Object.keys(Array.prototype).length"))
    }

    @Test
    fun objectGroupBy() {
        match(eval("Object.groupBy([1, 2, 3, 4, 5], x => x % 2 === 0 ? 'even' : 'odd')"), "{ odd: [1, 3, 5], even: [2, 4] }")
        match(eval("Object.groupBy(['apple', 'avocado', 'banana'], (x, i) => x[0])"), "{ a: ['apple', 'avocado'], b: ['banana'] }")
        match(eval("Object.groupBy([], x => x)"), "{}")
        assertEquals(true, eval("Object.getPrototypeOf(Object.groupBy([1], x => x)) === null"))
        assertEquals("TypeError", eval("try { Object.groupBy(null, x => x) } catch (e) { e.name }"))
        assertEquals("TypeError", eval("try { Object.groupBy([1], 5) } catch (e) { e.name }"))
        assertEquals("boom", eval("try { Object.groupBy([1], function () { throw new Error('boom') }) } catch (e) { e.message }"))
        match(eval("Object.groupBy('abca', x => x)"), "{ a: ['a','a'], b: ['b'], c: ['c'] }")
    }

    @Test
    fun taggedTemplateRaw() {
        assertEquals(true, eval("function tag(s) { return Array.isArray(s.raw) && s.raw[0] === 'a\\\\n' && s[0] === 'a\\n' && s.raw.length === 1 } tag`a\\n`"))
        assertEquals("a|b", eval("function tag(s, x) { return s.raw.join('|') } tag`a\${1}b`"))
    }

    @Test
    fun setPrototypeOfArray() {
        assertEquals(true, eval("var a = [1]; var p = {}; Object.setPrototypeOf(a, p); Object.getPrototypeOf(a) === p"))
        assertEquals(1, eval("var a = [1]; var p = {foo: 1}; Object.setPrototypeOf(a, p); a.foo"))
        assertEquals("TypeError", eval("var a = []; var p = Object.create(a); try { Object.setPrototypeOf(a, p) } catch (e) { e.name }"))
    }

    @Test
    fun sparseIterationOrder() {
        assertEquals("1,5,1073741824,x", eval("var a = []; a.x = 1; a[1073741824] = 1; a[5] = 1; a[1] = 1; Object.keys(a).join()"))
        assertEquals(true, eval("var s = 0; var a = []; a[3] = 1; a[10] = 1; for (var k in a) s += +k; s === 13"))
    }
}
