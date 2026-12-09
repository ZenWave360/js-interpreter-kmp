// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.test.Test
import kotlin.test.assertEquals

/** Fixes found by the test262 subset run (J.018): one row per quirk (Q533–Q552) or own bug. */
internal class Test262FixesTest : EvalSupport() {

    private fun check(expected: String, src: String) = assertEquals(expected, eval(src), src)

    @Test
    fun completionValues_q533() {
        check("1", "String(eval('1; var x;'))")
        check("2", "String(eval('do { 2; break; } while (false)'))")
        check("undefined", "String(eval('3; if (false) 4;'))")
        check("undefined", "String(eval('5; while (false);'))")
    }

    @Test
    fun unresolvableUpdateThrows_q534() {
        check("ReferenceError", "try { nope += 1; 'none' } catch (e) { e.name }")
        check("ReferenceError", "try { nope2++; 'none' } catch (e) { e.name }")
    }

    @Test
    fun deleteSemantics_q535() {
        check("true,false,true", "var v = 1; [delete 1, delete v, delete nope].join()")
        check("undefined", "imp = 1; delete imp; typeof imp")
        check("false,2", "var a = [1, 2]; [delete a.length, a.length].join()")
        check("TypeError", "try { delete null.p } catch (e) { e.name }")
    }

    @Test
    fun globalVarNotConfigurable_q536() {
        check("false", "var gv = 1; String(Object.getOwnPropertyDescriptor(this, 'gv').configurable)")
    }

    @Test
    fun nativeErrors_q537() {
        check("true,true", "[Object.getPrototypeOf(TypeError) === Error, TypeError.prototype.hasOwnProperty('message')].join()")
    }

    @Test
    fun constructorNotEnumerable_q538() {
        check("false", "function F() {}; String(F.prototype.propertyIsEnumerable('constructor'))")
    }

    @Test
    fun functionPrototypeRestricted_q539_q545() {
        check("function,undefined,TypeError", "[typeof Function.prototype, String(Function.prototype()), (function () { try { Function.prototype.caller } catch (e) { return e.name } })()].join()")
    }

    @Test
    fun argumentsObject_q540() {
        check("[object Arguments],false,9", "function f(a) { arguments[0] = 9; return [Object.prototype.toString.call(arguments), Array.isArray(arguments), a].join() }; f(1)")
        check("TypeError", "function g() { 'use strict'; try { return arguments.callee } catch (e) { return e.name } }; g()")
    }

    @Test
    fun strictBlockFunctionIsBlockScoped_q541() {
        check("undefined", "(function () { 'use strict'; { function inner() {} } return typeof inner })()")
    }

    @Test
    fun argumentsBeforeCallableCheck_q542() {
        check("1", "var n = 0; try { (void 0)(n++) } catch (e) {}; String(n)")
    }

    @Test
    fun propertyKeyConversion_q543_q552() {
        check("x,1", "var o = {}; var k = { toString() { return 'x' } }; o[k] = 1; [Object.keys(o)[0], o.x].join()")
        check("1", "var c = 0, b = {}; var p = { toString() { c++; return 'q' } }; b[p] += 1; String(c)")
        check("1", "var c2 = 0, b2 = {q: 1}; var p2 = { toString() { c2++; return 'q' } }; b2[p2]++; String(c2)")
    }

    @Test
    fun globalAccessorAsIdentifier_q544() {
        check("7", "Object.defineProperty(this, 'acc', { get: function () { return 7 }, configurable: true }); String(acc)")
    }

    @Test
    fun protoAccessor_q546() {
        check("function,true", "var d = Object.getOwnPropertyDescriptor(Object.prototype, '__proto__'); [typeof d.get, ({}).__proto__ === Object.prototype].join()")
    }

    @Test
    fun parenthesizedTargets_q547() {
        check("2,3,", "var x; (x) = 2; var y = 2; (y)++; var f; (f) = function () {}; [x, y, f.name].join()")
    }

    @Test
    fun instanceof_q548() {
        check("true,TypeError,TypeError", """
            var O = { [Symbol.hasInstance]: function (v) { return v === 1 } };
            var r = [1 instanceof O];
            try { ({}) instanceof {} } catch (e) { r.push(e.name) }
            try { function F() {}; F.prototype = 1; ({}) instanceof F } catch (e) { r.push(e.name) }
            r.join()
        """)
        check("true", "function B() {}; var bf = B.bind(null); String(new B() instanceof bf)")
    }

    @Test
    fun methodsNotConstructors_q549() {
        check("false,TypeError", "var o = { m() {} }; var r = [o.m.hasOwnProperty('prototype')]; try { new o.m() } catch (e) { r.push(e.name) }; r.join()")
    }

    @Test
    fun templateObjects_q550() {
        check("true,true,true", "function t(s) { return s }; function g() { return t`a${1}b` }; var a = g(), b = g(); [a === b, Object.isFrozen(a), Object.isFrozen(a.raw)].join()")
    }

    @Test
    fun destructuringTargetBeforeStep_q551() {
        check("1", """
            var closed = 0;
            var it = { [Symbol.iterator]() { return { next() { return { done: false } }, return() { closed++; return {} } } } };
            try { [ (void 0).p ] = it } catch (e) {}
            String(closed)
        """)
    }

    @Test
    fun objectCoercions() {
        check("object,true", "[typeof Object.assign('s'), Object.getPrototypeOf('abc') === String.prototype].join()")
        check("TypeError", "try { Object.prototype.isPrototypeOf.call(null, {}) } catch (e) { e.name }")
    }
}
