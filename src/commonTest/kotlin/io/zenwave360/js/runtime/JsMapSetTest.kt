// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/JsMapSetTest.java (the Map / Set rows; `stringMatchAll` rows
 * live in the RegExp / String tests, J.014) plus the J.016-deferred rows of SpecPinTest (`setUnion*`,
 * `setIntersection*`, `setDifferenceAndSymDiff*`, `setSubsetSupersetDisjoint*`, `mapGroupBy*`, `mapGetOrInsert*`).
 * New rows pin the spec behavior behind the store ([OrderedTable]): identity keys (cyclic graphs, boxed primitives),
 * SameValueZero across number types, live iteration under mutation, iterator objects, `forEach` `thisArg`,
 * constructor iterable protocol (overridden `set` / `add`, iterator close), set-like arguments, `size` accessor,
 * brand checks and the host `Map` / `Set` views (OQ105).
 */
internal class JsMapSetTest : EvalSupport() {

    private fun errorName(src: String) = eval("try { $src; 'no error' } catch (e) { e.name }")

    //=== ported ===

    @Test
    fun mapFromIterable() {
        assertEquals(2, eval("new Map([['a',1],['b',2]]).size"))
        assertEquals(1, eval("new Map([['a',1],['b',2]]).get('a')"))
    }

    @Test
    fun mapNormalizesNegativeZero() {
        assertEquals(42, eval("var m = new Map(); m.set(-0, 42); m.get(0)"))
        assertEquals(1, eval("var m = new Map(); m.set(-0, 42); m.set(0, 1); m.size"))
        assertEquals(true, eval("var m = new Map(); m.set(-0, 1); Object.is([...m.keys()][0], 0)"))
    }

    @Test
    fun mapNaNKey() {
        assertEquals(7, eval("var m = new Map(); m.set(NaN, 7); m.get(NaN)"))
    }

    @Test
    fun mapForEachAndIteration() {
        assertEquals(3, eval("var m = new Map([['a',1],['b',2]]); var t = 0; m.forEach(function(v){ t += v; }); t"))
        assertEquals("a,b", eval("var m = new Map([['a',1],['b',2]]); var out = []; for (var k of m.keys()) out.push(k); out.join()"))
    }

    @Test
    fun mapEntriesIteration() {
        assertEquals("a:1,b:2", eval("var m = new Map([['a',1],['b',2]]); var out = []; for (var e of m) out.push(e[0] + ':' + e[1]); out.join()"))
    }

    @Test
    fun mapClear() {
        assertEquals(0, eval("var m = new Map([['a',1]]); m.clear(); m.size"))
    }

    @Test
    fun withoutNewThrows() {
        assertEquals("TypeError", errorName("Map()"))
        assertEquals("TypeError", errorName("Set()"))
    }

    @Test
    fun setBasics() {
        assertEquals(0, eval("new Set().size"))
        assertEquals(2, eval("var s = new Set(); s.add(1); s.add(2); s.size"))
        assertEquals(1, eval("var s = new Set(); s.add(1); s.add(1); s.size"))
        assertEquals(true, eval("var s = new Set(); s.add('x'); s.has('x')"))
        assertEquals(false, eval("new Set().has('x')"))
        assertEquals(true, eval("var s = new Set(); s.add('x'); s.delete('x')"))
        assertEquals(false, eval("var s = new Set(); s.delete('x')"))
    }

    @Test
    fun setFromIterable() {
        assertEquals(3, eval("new Set([1,2,3,2,1]).size"))
        assertEquals(3, eval("new Set('abca').size"))
    }

    @Test
    fun setNormalizesNegativeZero() {
        assertEquals(1, eval("var s = new Set(); s.add(-0); s.add(0); s.size"))
        assertEquals(true, eval("var s = new Set(); s.add(-0); s.has(0)"))
    }

    @Test
    fun setIteration() {
        assertEquals("1,2,3", eval("var s = new Set([1,2,3]); var out = []; for (var v of s) out.push(v); out.join()"))
    }

    @Test
    fun setForEachReceivesValueTwice() {
        assertEquals(true, eval("var s = new Set([1]); var same = false; s.forEach(function(v,k){ same = (v === k); }); same"))
    }

    @Test
    fun typeofAndConstructor() {
        assertEquals("function", eval("typeof Map"))
        assertEquals("function", eval("typeof Set"))
        assertEquals("object", eval("typeof new Map()"))
        assertEquals("object", eval("typeof new Set()"))
        assertEquals(true, eval("new Map().constructor === Map"))
        assertEquals(true, eval("new Set().constructor === Set"))
        assertEquals(true, eval("Map.prototype.constructor === Map"))
        assertEquals(false, eval("new Map().hasOwnProperty('constructor')"))
        assertEquals(true, eval("new Map() instanceof Map && !(new Map() instanceof Set)"))
    }

    //=== deferred SpecPinTest rows ===

    @Test
    fun setUnion_combinesSetsPreservingOrder() {
        assertEquals("1,2,3", eval("Array.from(new Set([1,2]).union(new Set([2,3]))).join(',')"))
    }

    @Test
    fun setIntersection_orderFollowsSmallerOperand() {
        assertEquals("1,3", eval("Array.from(new Set([1,3,5]).intersection(new Set([3,2,1]))).join(',')"))
        assertEquals("1,3", eval("Array.from(new Set([3,2,1,0]).intersection(new Set([1,3,5]))).join(',')"))
    }

    @Test
    fun setDifferenceAndSymDiff_basics() {
        assertEquals("1", eval("Array.from(new Set([1,2]).difference(new Set([2,3]))).join(',')"))
        assertEquals("1,3", eval("Array.from(new Set([1,2]).symmetricDifference(new Set([2,3]))).join(',')"))
    }

    @Test
    fun setSubsetSupersetDisjoint_basics() {
        assertEquals(true, eval("new Set([1,2]).isSubsetOf(new Set([1,2,3]))"))
        assertEquals(false, eval("new Set([1,2]).isSubsetOf(new Set([2,3]))"))
        assertEquals(true, eval("new Set([1,2,3]).isSupersetOf(new Set([1,2]))"))
        assertEquals(true, eval("new Set([1,2]).isDisjointFrom(new Set([3,4]))"))
        assertEquals(false, eval("new Set([1,2]).isDisjointFrom(new Set([2,3]))"))
    }

    @Test
    fun mapGroupBy_normalizesNegativeZero() {
        assertEquals(1, eval("var m = Map.groupBy([-0, +0], i => i); m.size"))
        assertEquals(2, eval("var m = Map.groupBy([-0, +0], i => i); m.get(0).length"))
        assertEquals("odd:1,3|even:2", eval("Array.from(Map.groupBy([1,2,3], i => i % 2 ? 'odd' : 'even')).map(e => e[0] + ':' + e[1].join()).join('|')"))
        assertEquals(true, eval("var k = {}; Map.groupBy([1,2], () => k).get(k).length === 2"))
        assertEquals("TypeError", errorName("Map.groupBy(null, x => x)"))
        assertEquals("TypeError", errorName("Map.groupBy([], 1)"))
    }

    @Test
    fun mapGetOrInsert_returnsExistingValueWithoutOverwrite() {
        assertEquals("a", eval("var m = new Map([[1,'a']]); m.getOrInsert(1, 'b')"))
        assertEquals("a", eval("var m = new Map([[1,'a']]); m.getOrInsert(1, 'b'); m.get(1)"))
        assertEquals("b", eval("var m = new Map(); m.getOrInsert(1, 'b'); m.get(1)"))
    }

    @Test
    fun mapGetOrInsertComputed_callbackSkippedWhenKeyPresent() {
        assertEquals(false, eval("var called = false; var m = new Map([[1,'a']]); m.getOrInsertComputed(1, () => { called = true; return 'b'; }); called"))
        assertEquals(true, eval("var m = new Map(); m.getOrInsertComputed(-0, k => Object.is(k, 0) ? 'ok' : 'bad'); m.get(0) === 'ok'"))
    }

    @Test
    fun mapGetOrInsertComputed_voidReturnSurfacesAsUndefined() {
        assertEquals("undefined", eval("var m = new Map(); m.getOrInsertComputed(1, () => {}); typeof m.get(1)"))
    }

    //=== keys: identity, cycles, number types ===

    @Test
    fun objectKeysCompareByIdentity() {
        assertEquals("1,,2", eval("var a = {}; var b = {}; var m = new Map([[a,1]]); m.set(b,2); [m.get(a), m.get({}), m.get(b)].join()"))
        assertEquals(2, eval("var m = new Map(); m.set({}, 1); m.set({}, 2); m.size"))
        assertEquals(true, eval("var f = function(){}; var s = new Set([f, f, [], []]); s.size === 3 && s.has(f)"))
    }

    @Test
    fun cyclicKeysAreSafe() {
        assertEquals(true, eval("var a = {}; a.self = a; var b = [a]; b.push(b); var m = new Map([[a,1],[b,2]]); var s = new Set([a,b,a,b]); m.get(a) === 1 && m.get(b) === 2 && s.size === 2 && s.has(b)"))
    }

    @Test
    fun boxedPrimitivesAreObjects() {
        // QUIRK Q529 (fixed): upstream unwrapped boxed primitives as keys
        assertEquals(false, eval("new Map([[1,'x']]).has(new Number(1))"))
        assertEquals(2, eval("var n = new Number(1); var s = new Set([1, n, n]); s.size"))
        assertEquals(false, eval("new Set(['a']).has(new String('a'))"))
    }

    @Test
    fun numbersAreOneType() {
        assertEquals("one,one", eval("var m = new Map([[1,'one']]); [m.get(1.0), m.get(2/2)].join()"))
        assertEquals(1, eval("new Set([1, 1.0, 10/10, 0.5 + 0.5]).size"))
        assertEquals(false, eval("new Set([1]).has('1')"))
        assertEquals(false, eval("new Set([0]).has(false)"))
        assertEquals(3, eval("new Set([null, undefined, NaN, NaN, null]).size"))
        assertEquals(true, eval("new Set([undefined]).has(undefined) && new Set([null]).has(null) && !new Set([null]).has(undefined)"))
    }

    @Test
    fun symbolKeys() {
        assertEquals(true, eval("var s1 = Symbol('a'); var s2 = Symbol('a'); var m = new Map([[s1, 1]]); m.get(s1) === 1 && !m.has(s2)"))
    }

    //=== iteration under mutation ===

    @Test
    fun forEachSeesAddedAndSkipsDeleted() {
        assertEquals("a,b,c", eval("var m = new Map([['a',1],['b',2]]); var out = []; m.forEach(function(v, k){ out.push(k); if (k === 'a') { m.set('c', 3); } }); out.join()"))
        assertEquals("a,c", eval("var m = new Map([['a',1],['b',2],['c',3]]); var out = []; m.forEach(function(v, k){ out.push(k); if (k === 'a') m.delete('b'); }); out.join()"))
        assertEquals("1,2,3", eval("var s = new Set([1]); var out = []; s.forEach(function(v){ out.push(v); if (v < 3) s.add(v + 1); }); out.join()"))
    }

    @Test
    fun iteratorIsLiveAndStaysExhausted() {
        assertEquals("a,b,c", eval("var m = new Map([['a',1]]); var out = []; for (var k of m.keys()) { out.push(k); if (k === 'a') { m.set('b', 2); m.set('c', 3); } } out.join()"))
        // clear during iteration, then adding: the iterator continues with the new entries
        assertEquals("a,x", eval("var s = new Set(['a','b']); var out = []; for (var v of s) { out.push(v); if (v === 'a') { s.clear(); s.add('x'); } } out.join()"))
        // delete + re-add of a visited key is visited again
        assertEquals("a,b,a", eval("var s = new Set(['a','b']); var out = []; var once = true; for (var v of s) { out.push(v); if (v === 'a' && once) { once = false; s.delete('a'); s.add('a'); } } out.join()"))
        assertEquals("true,", eval("var s = new Set([1]); var it = s.values(); it.next(); var r = it.next(); s.add(2); var r2 = it.next(); [r.done, r2.value].join()"))
    }

    @Test
    fun deleteBehindIteratorKeepsPosition() {
        assertEquals("a,b,d", eval("var m = new Map([['a',1],['b',2],['c',3],['d',4]]); var out = []; for (var k of m.keys()) { out.push(k); if (k === 'b') { m.delete('b'); m.delete('c'); } } out.join()"))
    }

    @Test
    fun forEachThisArgAndCallbackCheck() {
        assertEquals("x", eval("var o = {n:'x'}; var r; new Map([[1,1]]).forEach(function(){ r = this.n; }, o); r"))
        assertEquals("1:1:true", eval("var m = new Map([[1,1]]); var r; m.forEach(function(v,k,mm){ r = v + ':' + k + ':' + (mm === m); }); r"))
        assertEquals("TypeError", errorName("new Map().forEach(1)"))
        assertEquals("TypeError", errorName("new Set().forEach()"))
        assertEquals("boom", eval("try { new Set([1]).forEach(function(){ throw new Error('boom'); }); } catch (e) { e.message }"))
    }

    //=== iterator objects, accessors, brand checks ===

    @Test
    fun iteratorObjects() {
        assertEquals("[object Map Iterator]", eval("Object.prototype.toString.call(new Map().entries())"))
        assertEquals("[object Set Iterator]", eval("Object.prototype.toString.call(new Set().values())"))
        assertEquals("[object Map]", eval("Object.prototype.toString.call(new Map())"))
        assertEquals("[object Set]", eval("Object.prototype.toString.call(new Set())"))
        assertEquals("a,1|true", eval("var it = new Map([['a',1]]).entries(); var r = it.next(); r.value.join() + '|' + it.next().done"))
        assertEquals(true, eval("var it = new Set().values(); it[Symbol.iterator]() === it"))
        assertEquals(true, eval("var p = Object.getPrototypeOf(new Map().keys()); typeof p.next === 'function' && Object.getPrototypeOf(p) === Object.getPrototypeOf(Object.getPrototypeOf(new Set().keys()))"))
        assertEquals("TypeError", errorName("Object.getPrototypeOf(new Map().keys()).next.call(new Set().values())"))
        assertEquals("1,1", eval("[...new Set([1]).entries()][0].join()"))
    }

    @Test
    fun identitiesOfAliases() {
        assertEquals(true, eval("Map.prototype[Symbol.iterator] === Map.prototype.entries"))
        assertEquals(true, eval("Set.prototype[Symbol.iterator] === Set.prototype.values && Set.prototype.keys === Set.prototype.values"))
        assertEquals("entries,values,values", eval("[Map.prototype[Symbol.iterator].name, Set.prototype[Symbol.iterator].name, Set.prototype.keys.name].join()"))
        assertEquals("0,2,2,1", eval("[Map.length, Map.groupBy.length, Map.prototype.set.length, Set.prototype.add.length].join()"))
    }

    @Test
    fun sizeIsAnAccessor() {
        assertEquals(true, eval("var d = Object.getOwnPropertyDescriptor(Map.prototype, 'size'); typeof d.get === 'function' && d.set === undefined && d.configurable && !d.enumerable"))
        assertEquals(false, eval("new Map().hasOwnProperty('size')"))
        assertEquals("TypeError", errorName("Object.getOwnPropertyDescriptor(Set.prototype, 'size').get.call({})"))
        assertEquals("TypeError", errorName("Map.prototype.size"))
        assertEquals("TypeError", errorName("Map.prototype.get.call({}, 1)"))
        assertEquals("TypeError", errorName("Set.prototype.add.call(new Map(), 1)"))
    }

    @Test
    fun speciesAndToStringTag() {
        assertEquals(true, eval("Map[Symbol.species] === Map && Set[Symbol.species] === Set"))
        assertEquals("Map,Set", eval("[Map.prototype[Symbol.toStringTag], Set.prototype[Symbol.toStringTag]].join()"))
    }

    //=== constructor protocol ===

    @Test
    fun constructorUsesOverriddenAdder() {
        assertEquals("a,b", eval("var calls = []; var orig = Set.prototype.add; Set.prototype.add = function(v){ calls.push(v); return orig.call(this, v); }; new Set(['a','b']); calls.join()"))
        assertEquals("a:1", eval("var calls = []; var orig = Map.prototype.set; Map.prototype.set = function(k, v){ calls.push(k + ':' + v); return orig.call(this, k, v); }; new Map([['a', 1]]); calls.join()"))
        assertEquals("TypeError", errorName("var o = Set.prototype.add; Set.prototype.add = 1; try { new Set([1]) } finally { Set.prototype.add = o }"))
    }

    @Test
    fun constructorValidatesEntriesAndClosesIterator() {
        assertEquals("TypeError", errorName("new Map([1])"))
        assertEquals("TypeError", errorName("new Map(5)"))
        assertEquals("TypeError", errorName("new Set(5)"))
        assertEquals(0, eval("new Map(null).size + new Set(undefined).size"))
        assertEquals("TypeError,1", eval("var closed = 0; var it = { [Symbol.iterator]() { return { next() { return { value: 1, done: false }; }, return() { closed++; return {}; } }; } }; var n; try { new Map(it); } catch (e) { n = e.name } n + ',' + closed"))
        assertEquals("boom,1", eval("var closed = 0; var orig = Set.prototype.add; Set.prototype.add = function(){ throw new Error('boom'); }; var it = { [Symbol.iterator]() { return { next() { return { value: 1, done: false }; }, return() { closed++; return {}; } }; } }; var n; try { new Set(it); } catch (e) { n = e.message } Set.prototype.add = orig; n + ',' + closed"))
        // entries may be any object with `0` / `1`
        assertEquals("v", eval("new Map([{0: 'k', 1: 'v'}]).get('k')"))
        assertEquals("undefined", eval("String(new Map([[]]).get(undefined))"))
    }

    @Test
    fun mapFromMapAndSetFromSet() {
        assertEquals("a:1,b:2", eval("Array.from(new Map(new Map([['a',1],['b',2]]))).map(e => e.join(':')).join()"))
        assertEquals("1,2", eval("[...new Set(new Set([1,2]))].join()"))
        assertEquals("a,b", eval("[...new Map([['a',1],['b',2]]).keys()].join()"))
        assertEquals("1,2", eval("[...new Map([['a',1],['b',2]]).values()].join()"))
    }

    @Test
    fun mapSetReturnsAndNullValues() {
        assertEquals(true, eval("var m = new Map(); m.set(1, 2) === m && m.set(3, 4).set(5, 6).size === 3"))
        assertEquals(true, eval("var s = new Set(); s.add(1) === s"))
        assertEquals("null,undefined,true", eval("var m = new Map([[1, null]]); [String(m.get(1)), String(m.get(2)), m.has(1)].join()"))
        assertEquals(true, eval("var m = new Map([[1, null]]); m.get(1) === null && m.get(2) === undefined"))
    }

    @Test
    fun jsonOfMapAndSetIsEmptyObject() {
        assertEquals("{}", eval("JSON.stringify(new Map([[1,2]]))"))
        assertEquals("{}", eval("JSON.stringify(new Set([1]))"))
    }

    //=== set methods ===

    @Test
    fun setMethodsOnSetLikes() {
        val like = "var like = { size: 2, has: function(v){ return v === 2 || v === 5; }, keys: function(){ return [2, 5][Symbol.iterator](); } };"
        assertEquals("1,2,3,5", eval("$like [...new Set([1,2,3]).union(like)].join()"))
        assertEquals("2", eval("$like [...new Set([1,2,3]).intersection(like)].join()"))
        assertEquals("1,3", eval("$like [...new Set([1,2,3]).difference(like)].join()"))
        assertEquals("1,3,5", eval("$like [...new Set([1,2,3]).symmetricDifference(like)].join()"))
        assertEquals(false, eval("$like new Set([1,2,3]).isSubsetOf(like)"))
        assertEquals(false, eval("$like new Set([1,2,3]).isSupersetOf(like)"))
        assertEquals(false, eval("$like new Set([1,2,3]).isDisjointFrom(like)"))
    }

    @Test
    fun setMethodsValidateTheSetLike() {
        assertEquals("TypeError", errorName("new Set().union([])"))
        assertEquals("TypeError", errorName("new Set().union(1)"))
        assertEquals("TypeError", errorName("new Set().union({size: NaN, has(){}, keys(){}})"))
        assertEquals("RangeError", errorName("new Set().union({size: -1, has(){}, keys(){}})"))
        assertEquals("TypeError", errorName("new Set().union({size: 1, has: 1, keys(){}})"))
        assertEquals("TypeError", errorName("new Set().union({size: 1, has(){}, keys: 1})"))
        assertEquals("TypeError", errorName("Set.prototype.union.call({}, new Set())"))
    }

    @Test
    fun setMethodsDoNotCallAddAndReturnPlainSets() {
        assertEquals(0, eval("var n = 0; var orig = Set.prototype.add; Set.prototype.add = function(v){ n++; return orig.call(this, v); }; var s1 = new Set([1]), s2 = new Set([2]); n = 0; s1.union(s2); var r = n; Set.prototype.add = orig; r - 0"))
        assertEquals(true, eval("var r = new Set([1]).union(new Set([2])); r instanceof Set && r.size === 2"))
        assertEquals(true, eval("var s = new Set([0]).union({size: 1, has(){}, keys: () => [-0][Symbol.iterator]()}); s.size === 1 && Object.is([...s][0], 0)"))
    }

    @Test
    fun isSupersetOfClosesTheKeysIteratorOnEarlyExit() {
        assertEquals("false,1", eval("var closed = 0; var other = { size: 1, has(){ return true }, keys() { return { next() { return { value: 99, done: false } }, return() { closed++; return {} } } } }; var r = new Set([1]).isSupersetOf(other); r + ',' + closed"))
    }

    @Test
    fun intersectionReadsTheReceiverLive() {
        // has() deletes a not yet visited element of the receiver: it is skipped
        assertEquals("1", eval("var s = new Set([1,2,3]); var other = { size: 5, has(v){ if (v === 1) s.delete(2); return v === 1 || v === 2; }, keys(){ return [][Symbol.iterator]() } }; [...s.intersection(other)].join()"))
    }

    //=== deferred rows of other suites ===

    @Test
    fun fromEntriesTakesMapAndSet() {
        // JsObjectScriptTest `testFromEntriesTakesAnyIterable` Map / Set rows
        assertEquals(1, eval("Object.fromEntries(new Map([['k', 1]])).k"))
        assertEquals(2, eval("Object.fromEntries(new Map([['a', 1], ['b', 2]])).b"))
        assertEquals(1, eval("Object.fromEntries(new Set([['k', 1]])).k"))
        assertEquals("v", eval("Object.fromEntries(new Map([[1, 'v']]))['1']"))
    }

    @Test
    fun termsKinds() {
        // TermsKindTest `new Map()` / `new Set()` rows: neither a plain object nor a plain array
        for (src in listOf("new Map()", "new Set()", "new Map().keys()")) {
            val v = eval(src)
            assertEquals(false, Terms.isPlainObject(v), src)
            assertEquals(false, Terms.isPlainArray(v), src)
            assertEquals(false, Terms.isSymbol(v), src)
        }
    }

    //=== host conversion (OQ105) ===

    @Test
    fun hostViewsOfMapAndSet() {
        val e = JsEngine()
        val m = e.eval("var m = new Map([['a', 1], [2, {x: 1}], [null, [1, 2]]]); m")
        assertIs<Map<*, *>>(m)
        assertEquals(3, m.size)
        assertEquals(listOf<Any?>("a", 2, null), m.keys.toList())
        assertEquals(1, m["a"])
        assertEquals(true, m.containsKey(2))
        assertEquals(true, m.containsKey(2L))
        assertEquals(true, m.containsKey(null))
        assertEquals(false, m.containsKey("zz"))
        assertEquals(listOf<Any?>(1, 2), (m[null] as List<*>).map { it })
        assertEquals(mapOf<Any?, Any?>("x" to 1), (m[2] as Map<*, *>).toMap())
        val s = e.eval("new Set([1, 'b', 1])")
        assertIs<Set<*>>(s)
        assertEquals(listOf<Any?>(1, "b"), s.toList())
        assertTrue(s.contains(1L))
        // live: a later JS mutation shows
        e.eval("m.set('z', 9)")
        assertEquals(4, m.size)
        // round trip: a host view handed back is the same JS Map
        e.put("back", m)
        assertEquals(true, e.eval("back === m && back instanceof Map"))
        assertEquals(true, m == m && m.hashCode() == m.hashCode())
    }

    @Test
    fun cyclicMapAsHostValueTerminates() {
        val e = JsEngine()
        val m = e.eval("var m = new Map(); m.set('self', m); m") as Map<*, *>
        assertEquals(1, m.size)
        assertTrue(m["self"] === m || m["self"] == m)
        assertEquals("Map(1)", m.toString())
    }
}
