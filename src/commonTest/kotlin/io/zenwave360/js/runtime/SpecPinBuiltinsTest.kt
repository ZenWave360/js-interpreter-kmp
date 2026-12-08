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
}
