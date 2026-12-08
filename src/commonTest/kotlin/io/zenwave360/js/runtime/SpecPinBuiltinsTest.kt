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

/** Rows of upstream SpecPinTest.java enabled by J.010 (Object/Function/Symbol); the rest stay deferred in SpecPinTest. */
internal class SpecPinBuiltinsTest : EvalSupport() {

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
    fun setOnlyAccessor_readReturnsUndefined() {
        assertEquals("undefined", eval(
                "var captured; var o = {};" +
                        " Object.defineProperty(o, 'x', {set: function(v){captured = v;}});" +
                        " typeof o.x"));
    }

    @Test
    fun iteration_throwingIteratorMethodErrorIsForwarded() {
        // a @@iterator method that throws: its error wins over "not iterable"
        assertEquals("POISON", eval("var it={}; it[Symbol.iterator]=function(){throw new Error('POISON')};" +
                " var r; try { var arr=[...it] } catch(e) { r=e.message } r"));
        assertEquals("POISON", eval("var it={}; it[Symbol.iterator]=function(){throw new Error('POISON')};" +
                " var r; try { var q; [q]=it } catch(e) { r=e.message } r"));
        // a non-callable @@iterator is still the engine's clean TypeError
        assertEquals(true, eval("var it={}; it[Symbol.iterator]=7;" +
                " var r; try { var arr=[...it] } catch(e) { r=e instanceof TypeError } r"));
    }

    @Test
    fun accessorDescriptor_hasAccessorShape() {
        assertEquals(true, eval(
                "var o = {}; Object.defineProperty(o, 'x', {get: function(){return 1;}});" +
                        " var d = Object.getOwnPropertyDescriptor(o, 'x');" +
                        " typeof d.get === 'function'"));
        assertEquals("undefined", eval(
                "var o = {}; Object.defineProperty(o, 'x', {get: function(){return 1;}});" +
                        " var d = Object.getOwnPropertyDescriptor(o, 'x');" +
                        " typeof d.value"));
        assertEquals("undefined", eval(
                "var o = {}; Object.defineProperty(o, 'x', {get: function(){return 1;}});" +
                        " var d = Object.getOwnPropertyDescriptor(o, 'x');" +
                        " typeof d.writable"));
    }

    @Test
    fun definePropertyNullGetter_throwsTypeError() {
        assertEquals(true, eval(
                "var threw = false;" +
                        " try { Object.defineProperty({}, 'x', {get: null}); }" +
                        " catch (e) { threw = e instanceof TypeError; }" +
                        " threw"));
    }

    @Test
    fun copyDataProperties_getterInvokedAtCopyTime() {
        assertEquals(2, eval("var o = {a: 1, get b() { return this.a + 1 }}; ({...o}).b"));
        assertEquals(2, eval("var o = {a: 1, get b() { return this.a + 1 }}; var {a, ...r} = o; r.b"));
        assertEquals(2, eval("var o = {a: 1, get b() { return this.a + 1 }}; Object.assign({}, o).b"));
        // the copy is a data property, not a shared accessor
        assertEquals(2, eval("var o = {a: 1, get b() { return this.a + 1 }};" +
                " var c = {...o}; o.a = 100; c.b"));
        // a throwing getter ends the copy — later properties are not copied
        assertEquals("boom", eval("var o = {get a() { throw new Error('boom') }, b: 2};" +
                " try { ({...o}) } catch (e) { e.message }"));
    }

    @Test
    fun iteration_absentStepValueReadsAsUndefined() {
        // {done:false} with no `value` member is undefined per GetV — a
        // destructuring default fires on it...
        assertEquals(42, eval("var it={ [Symbol.iterator]:function(){return this}," +
                " next:function(){return {done:false}} }; var a; [a=42]=it; a"));
        // ...but an explicit null value does NOT fire the default
        assertEquals("null", eval("var it={ [Symbol.iterator]:function(){return this}," +
                " next:function(){return {done:false, value:null}} }; var a; [a=42]=it; ''+a"));
    }

    @Test
    fun strict_deleteNonConfigurableThrowsTypeError() {
        assertEquals("TypeError", strictErrName(
                "var o = {}; Object.defineProperty(o, 'x', {value: 1, configurable: false}); delete o.x"));
    }

    @Test
    fun strict_setGetterOnlyThrowsTypeError() {
        assertEquals("TypeError", strictErrName(
                "var o = {}; Object.defineProperty(o, 'x', {get: function(){return 7;}}); o.x = 9"));
    }

    @Test
    fun forIn_walksPrototypeChain_yieldsInheritedEnumerable() {
        assertEquals(true, eval(
                "Object.defineProperty(Function.prototype, 'p'," +
                        "   {value: 1, writable: true, enumerable: true, configurable: true});" +
                        " var fn = function(){};" +
                        " var found = false;" +
                        " for (var k in fn) { if (k === 'p') found = true; }" +
                        " delete Function.prototype.p;" +
                        " found"));
    }

    @Test
    fun forIn_skipsInheritedNonEnumerable() {
        assertEquals(false, eval(
                "Object.defineProperty(Function.prototype, 'p'," +
                        "   {value: 1, writable: true, enumerable: false, configurable: true});" +
                        " var fn = function(){};" +
                        " var found = false;" +
                        " for (var k in fn) { if (k === 'p') found = true; }" +
                        " delete Function.prototype.p;" +
                        " found"));
    }

    @Test
    fun dataDescriptor_hasDataShape() {
        assertEquals("undefined", eval(
                "var d = Object.getOwnPropertyDescriptor({a: 1}, 'a'); typeof d.get"));
        assertEquals("undefined", eval(
                "var d = Object.getOwnPropertyDescriptor({a: 1}, 'a'); typeof d.set"));
        assertEquals(1, eval("Object.getOwnPropertyDescriptor({a: 1}, 'a').value"));
        assertEquals(true, eval("Object.getOwnPropertyDescriptor({a: 1}, 'a').writable"));
    }

    @Test
    fun strict_addToNonExtensibleThrowsTypeError() {
        assertEquals("TypeError", strictErrName(
                "var o = {}; Object.preventExtensions(o); o.y = 1"));
    }

    @Test
    fun protoSetter_escapedStringSpellingCounts() {
        // B.3.1 compares the StringValue — an escaped "__proto__" key is
        // still the proto-setter form
        assertEquals(true, eval("Object.getPrototypeOf({\"__prot\\u006f__\": null}) === null"));
    }

    @Test
    fun definePropertyNullSetter_throwsTypeError() {
        assertEquals(true, eval(
                "var threw = false;" +
                        " try { Object.defineProperty({}, 'x', {set: null}); }" +
                        " catch (e) { threw = e instanceof TypeError; }" +
                        " threw"));
    }

    @Test
    fun lenient_deleteNonConfigurableIsSilent() {
        assertEquals(true, eval(
                "var o = {};" +
                        " Object.defineProperty(o, 'x', {value: 1, configurable: false});" +
                        " delete o.x;" +
                        " o.hasOwnProperty('x')"));
    }

    @Test
    fun objectEntries_invokesAccessorGetter() {
        assertEquals(7, eval(
                "var o = {}; Object.defineProperty(o, 'a'," +
                        " {get: function(){return 7;}, enumerable: true});" +
                        " Object.entries(o)[0][1]"));
    }

    @Test
    fun iteratorClose_originalErrorWinsOverNonCallableReturn() {
        // IteratorClose during an abrupt completion discards its own failures —
        // here `return` is not callable, but the default-expr's error must win
        assertEquals("MyError", eval("function MyError(){}; function thrower(){ throw new MyError() };" +
                " var it={ [Symbol.iterator]:function(){return this}," +
                " next:function(){return {done:false}}, 'return': 0 };" +
                " var r; try { var a; [a=thrower()]=it }" +
                " catch(e){ r = (e instanceof MyError) ? 'MyError' : ('wrong: '+e) } r"));
    }

    @Test
    fun delete_returnsSpecBooleans() {
        // §13.5.1.2: primitive bases ToObject into a temp wrapper (delete
        // succeeds); sloppy delete of a non-configurable own property is false
        assertEquals(true, eval("delete (1).x"));
        assertEquals(true, eval("delete 'ab'.x"));
        assertEquals(false, eval("delete 'ab'.length"));
        assertEquals(false, eval("delete 'ab'[0]"));
        assertEquals(false, eval(
                "var o = {}; Object.defineProperty(o, 'x', { value: 1, configurable: false }); delete o.x"));
        assertEquals(true, eval("var o = { x: 1 }; delete o.x"));
    }

    @Test
    fun getOnlyAccessor_writeIsLenient() {
        // get-only accessor: writes are silently ignored in sloppy mode.
        // (The strict-mode TypeError flip is pinned in strict_setGetterOnlyThrows.)
        assertEquals(7, eval(
                "var o = {}; Object.defineProperty(o, 'x', {get: function(){return 7;}});" +
                        " o.x = 99; o.x"));
    }

    @Test
    fun genericDescriptor_onAccessor_preservesGetSet() {
        assertEquals("data", eval(
                "var obj = {}; obj.v = 'data';" +
                        " Object.defineProperty(obj, '0'," +
                        "   {get: function(){ return obj.v; }," +
                        "    set: function(x){ obj.v = x; }," +
                        "    enumerable: true, configurable: true});" +
                        " Object.defineProperty(obj, '0', {enumerable: false});" +
                        " obj['0']"));
    }

    @Test
    fun strict_writeToFrozenThrowsTypeError() {
        assertEquals("TypeError",
                strictErrName("var o = {a: 1}; Object.freeze(o); o.a = 99"));
    }

    @Test
    fun objectAssign_mutatesAndReturnsTheTargetAndFiresItsSetters() {
        // §20.1.2.1: identity is observable, and step 4c is Set(to, key, value, true)
        assertEquals(true, eval("var t = {}; Object.assign(t, {a: 1}) === t"));
        assertEquals(1, eval("var t = {}; Object.assign(t, {a: 1}); t.a"));
        assertEquals(3, eval("var seen; var t = { set x(v){ seen = v } }; Object.assign(t, {x: 3}); seen"));
    }

    @Test
    fun objectValues_invokesAccessorGetter() {
        assertEquals(42, eval(
                "var o = {}; Object.defineProperty(o, 'x'," +
                        " {get: function(){return 42;}, enumerable: true});" +
                        " Object.values(o)[0]"));
    }

    @Test
    fun strict_writeToReadOnlyThrowsTypeError() {
        assertEquals("TypeError", strictErrName(
                "var o = {}; Object.defineProperty(o, 'x', {value: 1, writable: false}); o.x = 9"));
    }

    @Test
    fun lenient_writeToFrozenIsSilent() {
        assertEquals(1, eval(
                "var o = {a: 1}; Object.freeze(o); o.a = 99; o.a"));
    }

    @Test
    fun defineProperty_onPrototype_dataDescriptor_storesAttrs() {
        assertEquals(false, eval(
                "Object.defineProperty(Function.prototype, 'p'," +
                        "   {value: 1, writable: true, enumerable: false, configurable: true});" +
                        " var d = Object.getOwnPropertyDescriptor(Function.prototype, 'p');" +
                        " var enumerable = d.enumerable;" +
                        " delete Function.prototype.p;" +
                        " enumerable"));
    }

    @Test
    fun lenient_writeToReadOnlyIsSilent() {
        assertEquals(1, eval(
                "var o = {};" +
                        " Object.defineProperty(o, 'x', {value: 1, writable: false});" +
                        " o.x = 99; o.x"));
    }

    @Test
    fun destructuring_poisonedGetterErrorIsForwarded() {
        // an accessor on the source object fires (GetV) and its throw propagates
        val poisoned = "var p=Object.defineProperty({},'x',{get:function(){throw new Error('POI')}});";
        assertEquals("POI", eval(poisoned + " var r; try { var {x}=p } catch(e){ r=e.message } r"));
        assertEquals("POI", eval(poisoned + " var r; var x; try { ({x}=p) } catch(e){ r=e.message } r"));
        // in a for-init, the abrupt completion skips the loop — the test
        // expression (an undefined identifier here) must never evaluate
        assertEquals("POI", eval(poisoned + " var r;" +
                " try { (function(){ for (var {x}=p; notDefined < 1; ) { return; } })() }" +
                " catch(e){ r=e.message } r"));
    }

    @Test
    fun genericDescriptor_onAccessor_preservesShape() {
        assertEquals(true, eval(
                "var obj = {};" +
                        " Object.defineProperty(obj, 'x', {get: function(){ return 7; }, configurable: true});" +
                        " Object.defineProperty(obj, 'x', {enumerable: false});" +
                        " var d = Object.getOwnPropertyDescriptor(obj, 'x');" +
                        " typeof d.get === 'function' && d.value === undefined"));
    }

    @Test
    fun forLet_perIterationBindingCapturedByClosures() {
        // Each iteration captures a distinct `i` binding (classic loop-closure test).
        assertEquals("0,1,2", eval(
                "var fns = []; for (let i = 0; i < 3; i++) { fns.push(function() { return i; }); }"
                        + " fns.map(function(f) { return f(); }).join(',');"))
    }

    @Test
    fun copyDataProperties_skipsNonEnumerable() {
        assertEquals(false, eval("var o = {a: 1};"
                + " Object.defineProperty(o, 'h', {value: 4, enumerable: false}); 'h' in {...o}"))
        assertEquals("b", eval("var o = {a: 1, b: 2};"
                + " Object.defineProperty(o, 'h', {value: 4, enumerable: false});"
                + " var {a, ...r} = o; Object.keys(r).join(',')"))
    }

    @Test
    fun pastEndIndexedWritePadsWithHoles() {
        // Spec: arr[i] = x for i >= length extends length and leaves
        // [oldLen, i) as absent indices (sparse holes), not as explicit
        // undefined. So hasOwnProperty must report false for the gap.
        assertEquals(false, eval("var a = []; a[5] = 'x'; a.hasOwnProperty(0)"))
        assertEquals(false, eval("var a = []; a[5] = 'x'; a.hasOwnProperty(4)"))
        assertEquals(true, eval("var a = []; a[5] = 'x'; a.hasOwnProperty(5)"))
        assertEquals(6, eval("var a = []; a[5] = 'x'; a.length"))
        // The gap reads as undefined per JS semantics — same as a literal
        // hole. typeof of a hole is "undefined".
        assertEquals("undefined", eval("var a = []; a[5] = 'x'; typeof a[0]"))
    }

    @Test
    fun objectGroupBy_returnsNullPrototype() {
        assertEquals(true, eval(
                "var o = Object.groupBy([1,2,3], i => i % 2 ? 'odd' : 'even');"
                        + " Object.getPrototypeOf(o) === null"))
        assertEquals("undefined", eval(
                "typeof Object.groupBy([1], () => 'k').hasOwnProperty"))
    }

    @Test
    fun sparseHole_hasOwnProperty_false() {
        assertEquals(false, eval("[,,,].hasOwnProperty(0)"))
        assertEquals(false, eval("[,,,1].hasOwnProperty(0)"))
        assertEquals(true, eval("[,,,1].hasOwnProperty(3)"))
    }

    @Test
    fun frozenArrayBlocksHoleFill() {
        // Filling a HOLE creates a new own property — frozen blocks it.
        // Use [1,,3] not [,,,] because the implementation reads list[i] for
        // hole detection; HOLE positions count as "key absent".
        assertEquals(false, eval(
                "var a = [1,,3]; Object.freeze(a); a[1] = 2; a.hasOwnProperty(1)"))
    }

    @Test
    fun postfix_aLineTerminatorBeforeItMakesItPrefix() {
        // ES 13.4: `a\n++\nb` is `a; ++b`, not `a++; b`
        assertEquals("1,2", eval("var a=1,b=1;\na\n++\nb;\n'' + [a, b]"))
        assertEquals("1,0", eval("var a=1,b=1;\na\n--\nb;\n'' + [a, b]"))
        assertEquals("1,2", eval("var a=1,b=1;\na /*\n*/ ++b;\n'' + [a, b]"))
        assertEquals("1,2", eval("var a=1,b=1;\na ++b;\n'' + [a, b]"))
        assertEquals("2,1", eval("var a=1,b=1;\na++\nb;\n'' + [a, b]"))
        assertEquals("2,1", eval("var a=1,b=1;\na /* c */ ++;\nb;\n'' + [a, b]"))
        assertEquals("1,2", eval("var o={x:1},b=1;\no.x\n++b;\n'' + [o.x, b]"))
    }

    @Test
    fun numericOperators_dispatchToPrimitiveOnObjects() {
        assertEquals(42, eval("({valueOf:function(){return 6}}) * 7"))
        assertEquals(6, eval("10 - ({valueOf:function(){return 4}})"))
        assertEquals(2, eval("({valueOf:function(){return 6}}) & 3"))
        assertEquals(-9, eval("-({valueOf:function(){return 9}})"))
        assertEquals(-3, eval("~({valueOf:function(){return 2}})"))
        assertEquals(6, eval("[3] * 2"))
    }

    @Test
    fun lenient_writeToFrozenArrayIndexIsSilent() {
        assertEquals(1, eval(
                "var a = [1, 2, 3]; Object.freeze(a); a[0] = 99; a[0]"))
    }

    @Test
    fun nonExtensibleArrayBlocksLengthExtension() {
        // QUIRK Q508 (fixed): upstream pinned 3; `length` is an existing own property, so growing it
        // creates nothing (§10.4.2.4) and is allowed on a non-extensible array
        assertEquals(10, eval(
                "var a = [1, 2, 3]; Object.preventExtensions(a); a.length = 10; a.length"))
    }

    @Test
    fun forHeader_absentCondition_letBindingIsPerIteration() {
        // The per-iteration let path must also treat the absent condition as true.
        assertEquals(3, eval("function f() { for (let i = 0; ; i++) { if (i >= 3) return i; } } f()"))
        // Per-iteration capture semantics hold without a condition clause.
        assertEquals("0,1,2", eval(
                "var fns = []; for (let i = 0; ; i++) { if (i >= 3) break; fns.push(function() { return i; }); }"
                        + " fns.map(function(f) { return f(); }).join(',');"))
    }

    @Test
    fun explicitUndefined_hasOwnProperty_true() {
        assertEquals(true, eval("[undefined].hasOwnProperty(0)"))
    }

    @Test
    fun lenient_extendFrozenArrayIsSilent() {
        assertEquals(3, eval(
                "var a = [1, 2, 3]; Object.freeze(a); a[5] = 'x'; a.length"))
    }

    @Test
    fun sealedArrayDescriptorReportsNonConfigurableButWritable() {
        assertEquals(true, eval(
                "var a = [1]; Object.seal(a);"
                        + " Object.getOwnPropertyDescriptor(a, 0).writable"))
        assertEquals(false, eval(
                "var a = [1]; Object.seal(a);"
                        + " Object.getOwnPropertyDescriptor(a, 0).configurable"))
    }

    @Test
    fun copyDataProperties_restExcludesBoundKeys() {
        assertEquals("c", eval("var {a, b, ...r} = {a: 1, b: 2, c: 3}; Object.keys(r).join(',')"))
        assertEquals("0,1", eval("var {length, ...r} = 'ab'; Object.keys(r).join(',')"))
    }

    @Test
    fun jsArray_definePropertyValueNull_readsAsNull() {
        assertEquals(true, eval(
                "var a = []; Object.defineProperty(a, '0', {value: null});"
                        + " a[0] === null"))
    }

    @Test
    fun joinEmitsEmptyForHoles() {
        // Spec §23.1.3.18: join walks 0..length-1, holes contribute "".
        // Pre-rewrite, join used the hole-skipping {@code jsEntries} which
        // produced "0,3" — wrong. Locked down so a future "use jsEntries
        // for join" simplification doesn't regress.
        assertEquals("0,,,3", eval("[0,,,3].join()"))
        assertEquals("0,,,3", eval("var x=[]; x[0]=0; x[3]=3; x.join()"))
        assertEquals(",,,", eval("[,,,,].join()")); // 4 holes → 3 commas
    }

    @Test
    fun instanceMethodLookup_identityStable() {
        // arr.push and (same arr).push resolve to the same function via prototype chain.
        assertEquals(true, eval("var a = []; a.push === a.push"))
        // Across two arrays sharing Array.prototype, identity holds.
        assertEquals(true, eval("[].push === [].push"))
        // Instance method === prototype method.
        assertEquals(true, eval("var a = []; a.push === Array.prototype.push"))
    }

    @Test
    fun sealedArrayAllowsExistingIndexWriteButBlocksNewIndex() {
        // Sealed: existing-index modification still allowed (writable=true)
        // adding a new index is blocked (non-extensible).
        assertEquals(99, eval(
                "var a = [1, 2, 3]; Object.seal(a); a[0] = 99; a[0]"))
        assertEquals(3, eval(
                "var a = [1, 2, 3]; Object.seal(a); a[5] = 'x'; a.length"))
    }

    @Test
    fun nonExtensibleArrayBlocksNewIndexButAllowsExisting() {
        assertEquals(99, eval(
                "var a = [1, 2, 3]; Object.preventExtensions(a); a[0] = 99; a[0]"))
        assertEquals(3, eval(
                "var a = [1, 2, 3]; Object.preventExtensions(a); a[5] = 'x'; a.length"))
    }

    @Test
    fun builtinMethod_attributes_writableConfigurable_notEnumerable() {
        assertEquals(true, eval(
                "var d = Object.getOwnPropertyDescriptor(Array.prototype, 'push');"
                        + " d.writable === true && d.configurable === true && d.enumerable === false"))
        assertEquals(true, eval(
                "var d = Object.getOwnPropertyDescriptor(Object.prototype, 'hasOwnProperty');"
                        + " d.writable === true && d.configurable === true && d.enumerable === false"))
    }

    @Test
    fun relational_twoStringPrimitivesCompareAsStrings() {
        assertEquals(true, eval("'a' < 'b'"))
        assertEquals(false, eval("'b' < 'a'"))
        assertEquals(true, eval("'abc' < 'abd'"))
        assertEquals(true, eval("'a' <= 'a'"))
        assertEquals(true, eval("'Z' < 'a'")); // UTF-16 code-unit order
        assertEquals(true, eval("'10' < '9'"))
        assertEquals(false, eval("'10' < 9")); // one number operand → numeric
        assertEquals(true, eval("['a'] < 'b'"))
    }

    @Test
    fun frozenArrayDescriptorReportsNonWritableNonConfigurable() {
        assertEquals(false, eval(
                "var a = [1]; Object.freeze(a);"
                        + " Object.getOwnPropertyDescriptor(a, 0).writable"))
        assertEquals(false, eval(
                "var a = [1]; Object.freeze(a);"
                        + " Object.getOwnPropertyDescriptor(a, 0).configurable"))
    }

    @Test
    fun arrayIteration_honorsTamperedIterator() {
        assertEquals(true, eval("delete Array.prototype[Symbol.iterator];" +
                " var r; try { var [x] = [] } catch(e) { r = e instanceof TypeError } r"))
        assertEquals("10,20,", eval("Array.prototype[Symbol.iterator] = function(){" +
                " var i=0, self=this; return { next: function(){" +
                " return i < self.length ? {value: self[i++]*10, done:false} : {done:true} } } };" +
                " var s=''; for (var x of [1,2]) s+=x+','; s"))
        assertEquals("none", eval("var arr=[1,2];" +
                " arr[Symbol.iterator] = function(){ return { next: function(){ return {done:true} } } };" +
                " var s='none'; for (var x of arr) s = 'iterated'; s"))
        // the untampered fast path is untouched
        assertEquals("123", eval("var s=''; for (var x of [1,2,3]) s += x; s"))
    }

    @Test
    fun popInvokesPrototypeGetterForHoleAtLastIndex() {
        assertEquals(1, eval(
                "var a = new Array(1); var calls = 0;" +
                        " Object.defineProperty(Array.prototype, '0'," +
                        "   {get: function(){ calls++; }, configurable: true});" +
                        " try { a.pop(); } catch (e) {}" +
                        " var c = calls;" +
                        " delete Array.prototype['0'];" +
                        " c"))
    }

    @Test
    fun push_degradesToSpecPathOnEveryDirtyCondition() {
        // defineProperty at index 0 grows length to 1, so push stores at index 1 (the setter is not fired)
        assertEquals("unset|2|2", eval("var seen = 'unset'; var a = [];" +
                " Object.defineProperty(a, '0', { set: function(v) { seen = v } });" +
                " var ret = a.push(42); [seen, a.length, ret].join('|')"))
        // poisoned Array.prototype[index]: setter fires for a plain array push
        assertEquals(7, eval("var seen; Object.defineProperty(Array.prototype, '0', {" +
                " set: function(v) { seen = v }, configurable: true });" +
                " [].push(7); delete Array.prototype[0]; seen"))
        assertEquals(0, eval("var a = []; Object.freeze(a); try { a.push(1) } catch (e) {} a.length"))
        assertEquals(0, eval("var a = []; Object.seal(a); try { a.push(1) } catch (e) {} a.length"))
        assertEquals(0, eval("var a = []; Object.preventExtensions(a); try { a.push(1) } catch (e) {} a.length"))
        // QUIRK Q508 (fixed): a non-writable length rejects the append (upstream appended anyway)
        assertEquals(0, eval("var a = []; Object.defineProperty(a, 'length', { writable: false });" +
                " try { a.push(1) } catch (e) {} a.length"))
        assertEquals(3, eval("var a = [1]; a.push(2, 3)"))
        assertEquals("1,2,3", eval("var a = [1]; a.push(2, 3); a.join(',')"))
    }

    @Test
    fun toStringEmitsEmptyForHoles() {
        assertEquals("0,,,3", eval("[0,,,3].toString()"))
    }

    // ---- enabled by J.012 (String / Number / Boolean)

    @Test
    fun toBoolean_zeroAndEmptyAreFalsy() {
        assertEquals(false, eval("Boolean(0)"))
        assertEquals(false, eval("Boolean('')"))
        assertEquals(false, eval("Boolean(null)"))
        assertEquals(false, eval("Boolean(undefined)"))
        assertEquals(false, eval("Boolean(NaN)"))
    }

    @Test
    fun toBoolean_emptyArrayIsTruthy() {
        assertEquals(true, eval("Boolean([])"))
        assertEquals(true, eval("Boolean({})"))
    }

    @Test
    fun prototypeMethod_identityStable() {
        assertEquals(true, eval("Array.prototype.push === Array.prototype.push"))
        assertEquals(true, eval("Object.prototype.hasOwnProperty === Object.prototype.hasOwnProperty"))
        assertEquals(true, eval("String.prototype.indexOf === String.prototype.indexOf"))
    }

    /** BigInt rows dropped (D38). */
    @Test
    fun looseEquality_coercesObjectsToPrimitives() {
        assertEquals(true, eval("[1] == 1"))
        assertEquals(true, eval("[] == false"))
        assertEquals(true, eval("[] == ''"))
        assertEquals(true, eval("'' == false"))
        assertEquals(true, eval("[1,2] == '1,2'"))
        assertEquals(true, eval("({}) == '[object Object]'"))
        assertEquals(true, eval("({toString:function(){return 'b'}}) == 'b'"))
        assertEquals(true, eval("({valueOf:function(){return 3}}) == 3"))
        assertEquals(true, eval("[1] != 2"))
        assertEquals(false, eval("({}) == ({})"))
        assertEquals(false, eval("new Number(1) == new Number(1)"))
        assertEquals(true, eval("var o = {}; o == o"))
        assertEquals(false, eval("[] == null"))
        assertEquals(false, eval("({}) == undefined"))
        assertEquals(true, eval("null == undefined"))
        assertEquals(false, eval("null == 0"))
        assertEquals(true, eval("+0 == -0"))
    }

    @Test
    fun relational_coercesInSourceOrderAndForwardsAbrupt() {
        val probes = "var log = [];" +
            " var a = {valueOf:function(){log.push('a'); return 1}}," +
            " b = {valueOf:function(){log.push('b'); return 2}};"
        assertEquals("a,b", eval("$probes a < b; log.join(',')"))
        assertEquals("a,b", eval("$probes a > b; log.join(',')"))
        assertEquals("a,b", eval("$probes a <= b; log.join(',')"))
        assertEquals("a,b", eval("$probes a >= b; log.join(',')"))
        assertEquals(
            "MyError",
            eval(
                "function MyError(){}; var r;" +
                    " try { ({valueOf:function(){throw new MyError()}}) > 1 }" +
                    " catch(e) { r = (e instanceof MyError) ? 'MyError' : ('wrong: '+e) } r",
            ),
        )
        assertEquals(
            "MyError",
            eval(
                "function MyError(){}; var r;" +
                    " try { ({valueOf:function(){throw new MyError()}}) == 1 }" +
                    " catch(e) { r = (e instanceof MyError) ? 'MyError' : ('wrong: '+e) } r",
            ),
        )
        assertEquals(
            "",
            eval(
                "var log = [];" +
                    " var a = {valueOf:function(){throw new Error('poison')}}," +
                    " b = {valueOf:function(){log.push('b'); return 1}};" +
                    " try { a > b } catch(e) {} log.join(',')",
            ),
        )
        assertEquals(
            "none",
            eval(
                "var r = 'none';" +
                    " try { if (({valueOf:function(){throw new Error('poison')}}) < 1)" +
                    " { r = 'then' } else { r = 'else' } } catch(e) {} r",
            ),
        )
    }

    /** `Date` and BigInt rows dropped (J.015 / D38). */
    @Test
    fun relational_coercesObjectsToPrimitives() {
        assertEquals(true, eval("({valueOf:function(){return 3}}) > 1"))
        assertEquals(false, eval("({valueOf:function(){return 3}}) < 1"))
        assertEquals(true, eval("[2] > 1"))
        assertEquals(true, eval("[2] >= 2"))
        assertEquals(true, eval("1 < [2]"))
        assertEquals(true, eval("1 <= [1]"))
        assertEquals(true, eval("new Number(3) > 2"))
        assertEquals(true, eval("new String('a') < 'b'"))
    }

    @Test
    fun objectToNumber_NaN_notNull() {
        assertEquals(true, eval("isNaN(Number({}))"))
        assertEquals(true, eval("isNaN(+{})"))
    }

    @Test
    fun perEngine_userExtensionsDoNotLeak() {
        val a = Engine()
        a.eval("Array.prototype.fooBar = function() { return 42; };")
        assertEquals(42, a.eval("[].fooBar()"))
        val b = Engine()
        assertEquals("undefined", b.eval("typeof [].fooBar"))
    }

    @Test
    fun perEngine_freezeDoesNotLeak() {
        Engine().eval("Object.freeze(Array.prototype);")
        val b = Engine()
        b.eval("Array.prototype.fresh = function() { return 'ok'; };")
        assertEquals("ok", b.eval("[].fresh()"))
    }

    @Test
    fun forHeader_absentInit_conditionAndIncrementStillFound() {
        assertEquals("xxx", eval("var s = ''; for (; s.length < 3; ) { s += 'x'; } s"))
        assertEquals(5, eval("var n = 0; for (; n < 5; n++) {} n"))
    }

    @Test
    fun tdz_closureCreatedBeforeDeclarationSeesTheTdz() {
        assertEquals(
            "ReferenceError",
            evalBothSlotModes("var r; try { { function f() { x = 1; } f(); let x; } } catch (e) { r = e.name; } r"),
        )
        assertEquals(
            "ReferenceError,ReferenceError",
            evalBothSlotModes(
                "function t() { function f() { x = 1; } try { f(); } catch (e) { return e.name; } let x; }" +
                    " t() + ',' + t()",
            ),
        )
        assertEquals(
            "ReferenceError",
            evalBothSlotModes("function f() { x = 1; } var r; try { f(); } catch (e) { r = e.name; } let x; r"),
        )
        assertEquals(
            "5,5",
            evalBothSlotModes("function t() { { function f() { return x; } let x = 5; return f(); } } t() + ',' + t()"),
        )
        assertEquals(
            "0,1,2",
            evalBothSlotModes(
                "var fs = []; for (var i = 0; i < 3; i++) { function g() { return v; } let v = i; fs.push(g); }" +
                    " fs.map(function (f) { return f(); }).join()",
            ),
        )
    }
}
