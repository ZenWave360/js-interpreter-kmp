// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.parser.ParserException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Upstream: karate-js/src/test/java/io/karatelabs/js/SpecPinTest.java (mechanically ported per method;
 * loops over Java arrays hand-ported). `functionDeclAsIfBody_isStrictOnlyParseError` runs its strict
 * script-level `return` row inside a function (QUIRK Q207).
 * Deferred (need built-ins of J.010–J.016): `forLet_perIterationBindingCapturedByClosures`,
 * `mathPI_attributes_allFalse`, `copyDataProperties_skipsNonEnumerable`,
 * `setOnlyAccessor_readReturnsUndefined`, `pastEndIndexedWritePadsWithHoles`,
 * `iteration_throwingIteratorMethodErrorIsForwarded`, `jsonStringify_arrayHoleReadsThroughGet`,
 * `accessorDescriptor_hasAccessorShape`, `objectGroupBy_returnsNullPrototype`,
 * `setIntersection_orderFollowsSmallerOperand`, `sparseHole_hasOwnProperty_false`,
 * `frozenArrayBlocksHoleFill`, `matchAll_honorsStickyAndClonesLastIndex`,
 * `definePropertyNullGetter_throwsTypeError`, `postfix_aLineTerminatorBeforeItMakesItPrefix`,
 * `numericOperators_dispatchToPrimitiveOnObjects`, `copyDataProperties_getterInvokedAtCopyTime`,
 * `forHeader_absentInit_conditionAndIncrementStillFound`, `iteration_absentStepValueReadsAsUndefined`,
 * `relational_coercesInSourceOrderAndForwardsAbrupt`, `mapGetOrInsert_returnsExistingValueWithoutOverwrite`,
 * `looseEquality_coercesObjectsToPrimitives`, `perEngine_userExtensionsDoNotLeak`,
 * `perEngine_freezeDoesNotLeak`, `getPrototypeOf_setPrototype_returnsObjectPrototype`,
 * `lenient_writeToFrozenArrayIndexIsSilent`, `strict_deleteNonConfigurableThrowsTypeError`,
 * `jsonStringify_readsThroughGetAndReturnsUndefinedForUnrepresentableRoot`, `setDifferenceAndSymDiff_basics`,
 * `strict_setGetterOnlyThrowsTypeError`, `arrayIteration_honorsTamperedIterator`,
 * `protoLiteral_nonObjectValueIgnoredButStillEvaluated`,
 * `forIn_walksPrototypeChain_yieldsInheritedEnumerable`, `forIn_skipsInheritedNonEnumerable`,
 * `dataDescriptor_hasDataShape`, `strict_addToNonExtensibleThrowsTypeError`,
 * `mapGetOrInsertComputed_voidReturnSurfacesAsUndefined`, `protoSetter_escapedStringSpellingCounts`,
 * `popInvokesPrototypeGetterForHoleAtLastIndex`, `nonExtensibleArrayBlocksLengthExtension`,
 * `definePropertyNullSetter_throwsTypeError`, `lenient_deleteNonConfigurableIsSilent`,
 * `toBoolean_zeroAndEmptyAreFalsy`, `toBoolean_emptyArrayIsTruthy`,
 * `forHeader_absentCondition_letBindingIsPerIteration`, `setUnion_combinesSetsPreservingOrder`,
 * `explicitUndefined_hasOwnProperty_true`, `lenient_extendFrozenArrayIsSilent`,
 * `push_degradesToSpecPathOnEveryDirtyCondition`, `sealedArrayDescriptorReportsNonConfigurableButWritable`,
 * `objectEntries_invokesAccessorGetter`, `prototypeMethod_identityStable`,
 * `mathConstantIdentity_stableForSameEngine`, `objectSpread_sourceShapes`,
 * `copyDataProperties_restExcludesBoundKeys`, `relational_coercesObjectsToPrimitives`,
 * `jsArray_definePropertyValueNull_readsAsNull`, `iteratorClose_originalErrorWinsOverNonCallableReturn`,
 * `joinEmitsEmptyForHoles`, `delete_returnsSpecBooleans`,
 * `mapGetOrInsertComputed_callbackSkippedWhenKeyPresent`, `getOnlyAccessor_writeIsLenient`,
 * `protoLiteral_setsPrototype`, `tdz_closureCreatedBeforeDeclarationSeesTheTdz`,
 * `instanceMethodLookup_identityStable`, `genericDescriptor_onAccessor_preservesGetSet`,
 * `strict_writeToFrozenThrowsTypeError`, `sealedArrayAllowsExistingIndexWriteButBlocksNewIndex`,
 * `mapGroupBy_normalizesNegativeZero`, `objectAssign_mutatesAndReturnsTheTargetAndFiresItsSetters`,
 * `nonExtensibleArrayBlocksNewIndexButAllowsExisting`, `objectValues_invokesAccessorGetter`,
 * `builtinMethod_attributes_writableConfigurable_notEnumerable`, `strict_writeToReadOnlyThrowsTypeError`,
 * `setSubsetSupersetDisjoint_basics`, `lenient_writeToFrozenIsSilent`,
 * `functionLength_attributes_configurableOnly`, `perEngine_intrinsicsAlwaysAvailable`,
 * `split_unicodeFlagAdvancesOverSurrogatePairs`, `relational_twoStringPrimitivesCompareAsStrings`,
 * `defineProperty_onPrototype_dataDescriptor_storesAttrs`, `toStringEmitsEmptyForHoles`,
 * `protoLiteral_onlyThePlainColonFormTriggers`, `frozenArrayDescriptorReportsNonWritableNonConfigurable`,
 * `objectToNumber_NaN_notNull`, `lenient_writeToReadOnlyIsSilent`,
 * `destructuring_poisonedGetterErrorIsForwarded`, `genericDescriptor_onAccessor_preservesShape`.
 * Dropped (class / generator / BigInt syntax, D38): `switch_clauseLexicalBindingsAreInTdzFromCaseBlockEntry`,
 * `tdz_classDeclarationIsLexical`, `superAssignment_nullBaseIsTypeErrorAfterRhs`,
 * `numericOperators_forwardAbruptToPrimitive`, `yield_aLineTerminatorAfterItEndsTheExpression`.
 */
internal class SpecPinTest : EvalSupport() {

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
    fun tdz_scriptTopLevelAndReplRedeclaration() {
        val prev = SlotTable.enabled
        try {
            for (slots in listOf(true, false)) {
                SlotTable.enabled = slots
                val engine = Engine()
                assertEquals("ReferenceError", engine.eval("var r; try { top; } catch (e) { r = e.name; } let top = 1; r"))
                engine.eval("function readTop() { return top; }")
                assertEquals(1, engine.eval("readTop()"))
                assertEquals("1,2", engine.eval("var before = readTop(); let top = 2; before + ',' + readTop()"))
                assertEquals(2, engine.eval("top"))
                engine.put("hosted", 7)
                assertEquals("ReferenceError,8", engine.eval("var r; try { r = hosted; } catch (e) { r = e.name; } let hosted = 8; r + ',' + hosted"))
            }
        } finally {
            SlotTable.enabled = prev
        }
    }

    @Test
    fun exponentiation_unaryBaseIsParseError() {
        for (src in listOf("delete ({a:1}).a ** 2", "typeof 1 ** 2", "-1 ** 2", "!1 ** 2", "void 0 ** 2")) {
            assertFailsWith<Exception>(src) { eval(src) }
        }
        assertEquals(0.5, eval("2 ** -1"))
        assertEquals(1, eval("(-1) ** 2"))
    }

    @Test
    fun return_theCheckIsOnTheSourceNotOnALineNumberThatCanWrap() {
        val sb = StringBuilder(400_000)
        sb.append("var log = 'none'\nfunction f(x) {\n  if (!x) return\n")
        sb.append("//\n".repeat(65535))
        sb.append("  log = 'ran'\n}\nf(null)\nlog")
        assertEquals("none", eval(sb.toString()))
    }

    /** The braced strict row runs inside a function (script-level `return` is a SyntaxError, QUIRK Q207). */
    @Test
    fun functionDeclAsIfBody_isStrictOnlyParseError() {
        assertParseError("'use strict'; if (x) function f() {}")
        assertParseError("'use strict'; if (x) {} else function f() {}")
        assertEquals("function", eval("if (true) function f() {} typeof f;"))
        assertEquals("function", eval("if (false) {} else function f() {} typeof f;"))
        assertEquals(7, eval("(function() { 'use strict'; if (true) { function f() { return 7; } return f(); } })()"))
    }

    @Test
    fun sparseHole_readReturnsUndefined() {
        assertEquals("undefined", eval("typeof [,,,1][0]"))
        assertEquals(1, eval("[,,,1][3]"))
    }

    @Test
    fun sparseHole_lengthIsCorrect() {
        assertEquals(4, eval("[,,,1].length"))
        assertEquals(3, eval("[,,,].length")) // trailing comma elision
    }

    @Test
    fun userPrototypeAssignment_winsOverIntrinsic() {
        // Foo.prototype = X must surface X verbatim — even when X is itself a
        // function. The auto-allocated prototype is the fallback for
        // un-assigned functions; explicit own-slot writes must win. (Locked
        // down to prevent regression of the old "fromSuper instanceof JsFunction"
        // carve-out that silently discarded function-valued assignments.)
        assertEquals(true, eval(
                "function Foo() {} function Bar() {} Foo.prototype = Bar; Foo.prototype === Bar"))
        assertEquals(true, eval(
                "function Foo() {} var p = {x: 1}; Foo.prototype = p; Foo.prototype === p"))
    }

    @Test
    fun closure_mutatesEnclosingLet() {
        assertEquals(2, eval(
                "function makeCounter() {" +
                        "  var n = 0;" +
                        "  return function() { return ++n; };" +
                        "}" +
                        "var c = makeCounter(); c(); c()"))
    }

    @Test
    fun closure_capturesByReference_notValue() {
        assertEquals(42, eval(
                "var x = 1;" +
                        "function f() { return x; }" +
                        "x = 42;" +
                        "f()"))
    }

    @Test
    fun closure_isolatedPerInvocation() {
        // Two counters share a function but have independent `n` cells.
        assertEquals(1, eval(
                "function makeCounter() { var n = 0; return function(){ return ++n; }; }" +
                        "var c1 = makeCounter();" +
                        "var c2 = makeCounter();" +
                        "c1(); c2()")) // c2's first call → 1, not 2
    }

    @Test
    fun optionalChain_propagatesNull() {
        assertEquals("undefined", eval("typeof (null?.foo)"))
        assertEquals("undefined", eval("typeof (undefined?.foo)"))
        assertEquals("undefined", eval("typeof (null?.foo?.bar)"))
        assertEquals("undefined", eval("typeof (null?.foo.bar)")) // short-circuit BEFORE the .bar
    }

    @Test
    fun optionalChain_normalAccessOnNonNull() {
        assertEquals(1, eval("var o = {a: 1}; o?.a"))
        assertEquals(2, eval("var o = {a: {b: 2}}; o?.a?.b"))
    }

    @Test
    fun optionalCall_short_circuit() {
        assertEquals("undefined", eval("typeof (null?.())"))
        assertEquals("undefined", eval("var o = {f: null}; typeof o.f?.()"))
    }

    @Test
    fun optionalBracket_short_circuit() {
        assertEquals("undefined", eval("typeof (null?.[0])"))
        assertEquals(1, eval("[1, 2, 3]?.[0]"))
    }

    @Test
    fun toPrimitive_hintNumber_callsValueOf() {
        assertEquals(7, eval(
                "var o = {valueOf: function(){return 7;}, toString: function(){return 'x';}};" +
                        " +o"))
    }

    @Test
    fun toPrimitive_objectWithOnlyToString_concatsAsString() {
        // ES §13.15.3 binary `+`: ToPrimitive(o, "default") on a plain object,
        // which OrdinaryToPrimitive runs as valueOf-then-toString. With no
        // valueOf override, falls through to toString.
        assertEquals("x", eval(
                "var o = {toString: function(){return 'x';}};" +
                        " o + ''"))
    }

    @Test
    fun strict_undeclaredAssignThrowsReferenceError() {
        assertEquals("ReferenceError", strictErrName("undeclaredName = 1"))
        // sloppy: same code creates an implicit global (no throw).
        assertEquals(1, eval("(function(){ sloppyGlobal = 1; return sloppyGlobal; })()"))
    }

    @Test
    fun strict_thisInPlainCallIsUndefined() {
        // sloppy: `this` substitutes to the global object → typeof "object".
        assertEquals("object", eval("function f(){ return typeof this; } f()"))
        // strict: no substitution → undefined.
        assertEquals("undefined", eval(
                "'use strict'; function f(){ return typeof this; } f()"))
    }

    @Test
    fun strict_isLexicallyInherited() {
        // A nested function defined inside a strict function is itself strict,
        // even without its own directive: the undeclared assign throws.
        assertEquals("ReferenceError", strictErrName(
                "function outer(){ function inner(){ leaked = 1; } inner(); } outer()"))
    }

    @Test
    fun strict_directiveOnlyAppliesToOwnAndNestedScopes() {
        // A "use strict" *inside* a function does not leak to the caller's
        // sloppy scope: the implicit global after the call still works.
        assertEquals(2, eval(
                "function strictFn(){ 'use strict'; return 1; }" +
                        " strictFn(); afterCall = 2; afterCall"))
    }

    @Test
    fun ifConditionThrowPropagatesToCatch() {
        // Spec: a thrown exception in the if condition skips both branches
        // and propagates to the surrounding catch.
        assertEquals("caught:boom", eval(
                "function thrower(){ throw new Error('boom'); }" +
                        " var msg = 'no-catch';" +
                        " try { if (thrower()) msg='if-true'; else msg='if-false'; }" +
                        " catch (e) { msg = 'caught:' + e.message; }" +
                        " msg"))
    }

    @Test
    fun ifConditionThrowInOrChain_propagates() {
        // Same invariant exercised through a complex condition (||, !==).
        // Mirrors {@code propertyHelper.verifyProperty}'s
        // {@code desc.writable !== isWritable(obj, name)} call shape.
        assertEquals("caught:boom", eval(
                "function thrower(){ throw new Error('boom'); }" +
                        " var msg = 'no-catch';" +
                        " try { if (false || true !== thrower()) msg='if-true'; else msg='if-false'; }" +
                        " catch (e) { msg = 'caught:' + e.message; }" +
                        " msg"))
    }

    @Test
    fun whileConditionThrow_propagates() {
        // §14.7.3 abrupt completion in the while loop-test must skip the body
        // and surface the throw to the surrounding catch — was: body silently ran
        // because Terms.isTruthy(thrownJsError) returned true.
        assertEquals("caught:boom", eval(
                "function thrower(){ throw new Error('boom'); }" +
                        " var msg = 'no-catch';" +
                        " try { while (thrower()) msg='body-ran'; }" +
                        " catch (e) { msg = 'caught:' + e.message; }" +
                        " msg"))
    }

    @Test
    fun doWhileConditionThrow_propagates() {
        // §14.7.2 doWhile evaluates body first, then test; if test throws,
        // the second iteration must not run and the throw must propagate.
        // Body should have run exactly once before the throw.
        assertEquals("caught:boom:1", eval(
                "function thrower(){ throw new Error('boom'); }" +
                        " var msg = 'no-catch'; var count = 0;" +
                        " try { do { count++; } while (thrower()); }" +
                        " catch (e) { msg = 'caught:' + e.message; }" +
                        " msg + ':' + count"))
    }

    @Test
    fun forConditionThrow_propagates() {
        // §14.7.4 abrupt completion in the C-style for loop-test must exit
        // without running the body or the increment.
        assertEquals("caught:boom", eval(
                "function thrower(){ throw new Error('boom'); }" +
                        " var msg = 'no-catch';" +
                        " try { for (var i=0; thrower(); i++) msg='body-ran'; }" +
                        " catch (e) { msg = 'caught:' + e.message; }" +
                        " msg"))
    }

    @Test
    fun switchDiscriminantThrow_propagates() {
        // §14.12 abrupt completion in the switch discriminant must skip the body.
        assertEquals("caught:boom", eval(
                "function thrower(){ throw new Error('boom'); }" +
                        " var msg = 'no-catch';" +
                        " try { switch (thrower()) { case 1: msg='one'; break; default: msg='dflt'; } }" +
                        " catch (e) { msg = 'caught:' + e.message; }" +
                        " msg"))
    }

    @Test
    fun switchCaseLabelThrow_propagates() {
        // Abrupt completion in a CaseClause expression must propagate.
        assertEquals("caught:boom", eval(
                "function thrower(){ throw new Error('boom'); }" +
                        " var msg = 'no-catch';" +
                        " try { switch (1) { case thrower(): msg='matched'; break; default: msg='dflt'; } }" +
                        " catch (e) { msg = 'caught:' + e.message; }" +
                        " msg"))
    }

    @Test
    fun switch_caseMatchingIsStrictEquality() {
        // §14.12.9 CaseClauseIsSelected uses IsStrictlyEqual — NaN selects default
        assertEquals(2, eval("var r; switch (NaN) { case NaN: r = 1; break; default: r = 2; } r"))
    }

    @Test
    fun tdz_readBeforeBlockLetDoesNotReachOuterBinding() {
        // the read is a ReferenceError, not the outer `s`
        assertEquals("tdz,tdz", evalBothSlotModes(
                "function t() { var s = 1; { var seen; try { seen = s; } catch (e) { seen = 'tdz'; } let s = 2;" +
                        " return seen; } } t() + ',' + t()"))
        // same with the name only ever declared in the block (slot-eligible shape)
        assertEquals("tdz,tdz", evalBothSlotModes(
                "function t() { for (var i = 0; i < 1; i++) { var seen; try { seen = q; } catch (e) { seen = 'tdz'; }" +
                        " let q = 2; } return seen; } t() + ',' + t()"))
        // const and a function-body-level let
        assertEquals("ReferenceError,ReferenceError", evalBothSlotModes(
                "var c = 'outer'; function t() { try { return c; } catch (e) { return e.name; } const c = 1; }" +
                        " t() + ',' + t()"))
    }

    @Test
    fun tdz_writeBeforeDeclarationThrows() {
        // plain, compound and destructuring assignment — never the outer binding,
        // never an implicit global (test262 assignment/dstr/*-put-let)
        assertEquals("ReferenceError,1", evalBothSlotModes(
                "var x = 1; var r; { try { x = 2; } catch (e) { r = e.name; } let x; } r + ',' + x"))
        assertEquals("ReferenceError,undefined", evalBothSlotModes(
                "var r; { try { fresh = 2; } catch (e) { r = e.name; } let fresh; } r + ',' + typeof fresh"))
        assertEquals("ReferenceError", evalBothSlotModes(
                "function t() { try { n += 1; } catch (e) { return e.name; } let n = 0; } t() && t()"))
        assertEquals("ReferenceError", evalBothSlotModes(
                "var r; try { [d] = [1]; } catch (e) { r = e.name; } let d; r"))
        assertEquals("ReferenceError", evalBothSlotModes(
                "var r; try { ({ k: d2 } = { k: 1 }); } catch (e) { r = e.name; } let d2; r"))
    }

    @Test
    fun tdz_typeofThrowsForATdzBinding() {
        // §13.5.3: only an unresolvable reference reads "undefined"
        assertEquals("ReferenceError", evalBothSlotModes(
                "var r; { try { r = typeof q; } catch (e) { r = e.name; } let q; } r"))
        assertEquals("ReferenceError", evalBothSlotModes(
                "function t() { try { return typeof q; } catch (e) { return e.name; } let q; } t() && t()"))
        assertEquals("undefined", evalBothSlotModes("typeof neverDeclaredAnywhere"))
    }

    @Test
    fun tdz_forHeadBindingsAreInTdzWhileTheHeadEvaluates() {
        // test262 for-of / for-in head-{let,const}-bound-names-fordecl-tdz
        assertEquals("ReferenceError", evalBothSlotModes(
                "var r; let x = 1; try { for (let x of [x]) {} } catch (e) { r = e.name; } r"))
        assertEquals("ReferenceError", evalBothSlotModes(
                "var r; const y = {a: 1}; try { for (const y in y) {} } catch (e) { r = e.name; } r"))
        // C-style init (§14.7.4.2: the loop environment exists before the initializer)
        assertEquals("ReferenceError,ReferenceError", evalBothSlotModes(
                "function t() { let z = 1; try { for (let z = z; z < 2; z++) {} } catch (e) { return e.name; } }" +
                        " t() + ',' + t()"))
        // test262 for-of/scope-head-lex-open: a closure created in the head sees the TDZ binding
        assertEquals("outside,ReferenceError", evalBothSlotModes(
                "let w = 'outside'; var probeBefore = function () { return w; }; var probeExpr;" +
                        " for (let w of (probeExpr = function () { typeof w; }, [])) ;" +
                        " var r; try { probeExpr(); } catch (e) { r = e.name; } probeBefore() + ',' + r"))
    }

    @Test
    fun forHead_destructuringBindsItsBoundNamesOnly() {
        // `let { x: y }` binds y — the property key x is not a binding
        // (test262 statements/for/dstr/*-obj-ptrn-prop-*)
        assertEquals("23,ReferenceError", evalBothSlotModes(
                "var out; for (let { x: y } = { x: 23 }; !out; ) { var r; try { x; } catch (e) { r = e.name; }" +
                        " out = y + ',' + r; } out"))
    }

    @Test
    fun tdz_parameterDefaultsResolveOutsideTheBody() {
        // a body-level let is NOT yet in scope while the parameter list evaluates
        // (a separate environment, §10.2.11 step 28) — the default reaches the outer x
        assertEquals("1,1", evalBothSlotModes(
                "var x = 1; function f(a = x) { let x = 2; return a; } f() + ',' + f()"))
    }

    @Test
    fun numericLiteral_exponentRequiresDigits() {
        assertFailsWith<Exception> { eval("1.e") }
        assertFailsWith<Exception> { eval("1e+") }
        assertEquals(100, eval("1.e2"))
    }

    @Test
    fun switch_caseBlockIsOneSharedLexicalEnvironment() {
        // §14.12.11: the whole CaseBlock gets ONE fresh declarative environment.
        // A clause-level `let` must not collide with an outer binding of the same
        // name, must be shared across fallthrough clauses, and must not leak out.
        assertEquals("outer", eval(
                "let x = 'outer'; switch (0) { case 0: let x = 'inner'; } x"))
        assertEquals(9, eval(
                "var got; switch (2) { case 2: const c = 9; case 3: got = c; break; } got"))
        assertEquals("no-leak", eval(
                "switch (0) { default: let y = 1; }" +
                        " var msg; try { y; msg = 'leaked'; } catch (e) { msg = 'no-leak'; } msg"))
    }

    @Test
    fun ternaryTestThrow_propagates() {
        // §13.14 abrupt completion in the ?: test must skip both branches.
        assertEquals("caught:boom", eval(
                "function thrower(){ throw new Error('boom'); }" +
                        " var msg = 'no-catch';" +
                        " try { msg = thrower() ? 'a' : 'b'; }" +
                        " catch (e) { msg = 'caught:' + e.message; }" +
                        " msg"))
    }

    @Test
    fun logicAndShortCircuitOnThrow_propagates() {
        // §13.13 abrupt completion in the LHS of && / || must not evaluate the RHS.
        // rhsRan must remain false because the throw short-circuits.
        assertEquals("caught:boom:false", eval(
                "function thrower(){ throw new Error('boom'); }" +
                        " var rhsRan = false;" +
                        " function rhs(){ rhsRan = true; return 1; }" +
                        " var msg = 'no-catch';" +
                        " try { var x = thrower() && rhs(); msg='unreached'; }" +
                        " catch (e) { msg = 'caught:' + e.message; }" +
                        " msg + ':' + rhsRan"))
    }

    @Test
    fun logicNullishShortCircuitOnThrow_propagates() {
        // §13.13 ?? must propagate LHS throw without evaluating RHS.
        assertEquals("caught:boom:false", eval(
                "function thrower(){ throw new Error('boom'); }" +
                        " var rhsRan = false;" +
                        " function rhs(){ rhsRan = true; return 1; }" +
                        " var msg = 'no-catch';" +
                        " try { var x = thrower() ?? rhs(); msg='unreached'; }" +
                        " catch (e) { msg = 'caught:' + e.message; }" +
                        " msg + ':' + rhsRan"))
    }

    @Test
    fun strict_octalLiteralIsParseError() {
        assertParseError("'use strict'; var n = 0755;")
        assertParseError("'use strict'; var n = 08;")          // NonOctalDecimal
        assertParseError("'use strict'; var n = 09;")
        // sloppy: legacy octal / non-octal-decimal forms still parse (the early
        // error is strict-only; their Annex-B numeric value is a separate concern).
        assertEquals("number", eval("typeof 0755"))
        assertEquals("number", eval("typeof 08"))
        // strict but legitimately non-octal numeric forms still parse.
        assertEquals(255, eval("'use strict'; var n = 0xff; n"))
        assertEquals(0.5, eval("'use strict'; var n = 0.5; n"))
        assertEquals(0, eval("'use strict'; var n = 0; n"))
    }

    @Test
    fun strict_assignToEvalOrArgumentsIsParseError() {
        assertParseError("'use strict'; eval = 1;")
        assertParseError("'use strict'; arguments = 1;")
        assertParseError("'use strict'; eval += 1;")
        assertParseError("'use strict'; ++arguments;")
        // sloppy: assigning to eval / arguments is allowed.
        assertEquals(1, eval("eval = 1; eval"))
        // member targets are fine even in strict mode.
        assertEquals("undefined", eval("'use strict'; var o = {}; o.eval = 1; typeof undefinedX"))
    }

    @Test
    fun strict_bindEvalOrArgumentsIsParseError() {
        assertParseError("'use strict'; var eval = 1;")
        assertParseError("'use strict'; let arguments = 1;")
        assertParseError("'use strict'; function eval() {}")
        assertParseError("'use strict'; function f(eval) {}")
        assertParseError("'use strict'; function f(arguments) {}")
    }

    @Test
    fun strict_duplicateParametersIsParseError() {
        assertParseError("'use strict'; function f(a, a) {}")
        assertParseError("'use strict'; function f(a, b, a) {}")
        assertParseError("'use strict'; var g = function(x, x) {};")
        // sloppy: duplicate simple parameters are permitted (last wins).
        assertEquals(2, eval("function f(a, a) { return a; } f(1, 2)"))
    }

    @Test
    fun strict_isLexical_functionBodyAndInheritance() {
        // A directive inside a function body makes that function (and nested
        // functions) strict — the octal in the nested body is a parse error.
        assertParseError("function outer() { 'use strict'; function inner() { return 0755; } }")
        // ...but a sibling sloppy function in the same program is unaffected.
        assertEquals("number", eval(
                "function strictFn() { 'use strict'; return 1; }" +
                        " function sloppyFn() { return 0755; } typeof sloppyFn()"))
    }

    @Test
    fun strict_classBodyIsAlwaysStrict() {
        // Class bodies are strict regardless of any enclosing directive (§15.7):
        // a duplicate-parameter method is a parse error even with no directive.
        assertParseError("class C { m(a, a) {} }")
        assertParseError("class C { m() { return 0755; } }")
    }

    @Test
    fun strict_parenthesizedDirectiveDoesNotActivate() {
        // ("use strict") is a ParenthesizedExpression, not a directive prologue,
        // so the octal that follows stays legal (parses without a SyntaxError).
        assertEquals("number", eval("(\"use strict\"); typeof 0755"))
    }

    @Test
    fun dupParams_arrowIsAlwaysParseError() {
        assertParseError("var f = (a, a) => a;")           // arrow: UniqueFormalParameters
        assertParseError("var f = (a, b, a) => a;")
        // sloppy non-arrow simple list stays legal (last wins).
        assertEquals(2, eval("function f(a, a) { return a; } f(1, 2)"))
    }

    @Test
    fun dupParams_nonSimpleListIsAlwaysParseError() {
        assertParseError("function f(a, a = 1) {}")         // has a default -> non-simple
        assertParseError("function f({a}, a) {}")           // has a pattern  -> non-simple
        assertParseError("function f(a, ...a) {}")          // has a rest     -> non-simple
        assertParseError("function f([a, a]) {}")           // dup inside one array pattern
        assertParseError("function f({a, b: a}) {}")        // shorthand a + target a -> dup
    }

    @Test
    fun boundNames_mirrorStructure_noFalsePositive() {
        // Key, default, and renamed targets are NOT bound names of the property.
        assertEquals(12, eval("var f = ({a: x = 9, b: y}) => x + y; f({b: 3})"))  // x defaults to 9, y=3
        assertEquals(3, eval("function f({x: a, y: b}) { return a + b; } f({x: 1, y: 2})"))
        // Duplicate property KEY but distinct binding targets is valid (only
        // duplicate bound NAMES are an error).
        assertEquals(2, eval("function f({x: a, x: b}) { return b; } f({x: 2})"))
        // Nested patterns with all-distinct names parse and bind correctly.
        assertEquals(6, eval("var f = ([a, {b}, [c]]) => a + b + c; f([1, {b: 2}, [3]])"))
    }

    @Test
    fun dupCatchParam_isAlwaysParseError() {
        assertParseError("try {} catch ([x, x]) {}")
        assertParseError("try {} catch ({a, b: a}) {}")
        // distinct destructured catch names are fine; simple catch never collides.
        assertEquals(3, eval("try { throw [1, 2]; } catch ([x, y]) { x + y; }"))
        assertEquals("ok", eval("try { throw 'ok'; } catch (e) { e; }"))
    }

    @Test
    fun evalArguments_boundInsidePattern_strictOnly() {
        assertParseError("'use strict'; function f({eval}) {}")
        assertParseError("'use strict'; function f([arguments]) {}")
        assertParseError("'use strict'; var {eval} = {};")
        assertParseError("'use strict'; try {} catch ({arguments}) {}")
        // sloppy: eval/arguments bound inside a pattern is permitted.
        assertEquals(7, eval("function f({eval}) { return eval; } f({eval: 7})"))
    }

    @Test
    fun forLet_inBodyUpdate_carriesForward_noIncrementClause() {
        // Without copy-forward this loops forever (x resets to 0 each iteration).
        assertEquals(10, eval("var count = 0; for (let x = 0; x < 10;) { x++; count++; } count;"))
        // continue does not skip the copy-forward.
        assertEquals(10, eval("var count = 0; for (let x = 0; x < 10;) { x++; count++; continue; } count;"))
        // a shadowing inner block before the continue must not clobber the outer binding.
        assertEquals(10, eval(
                "var count = 0; for (let x = 0; x < 10;) { x++; count++; { let x = 'hi'; continue; } } count;"))
        // nested let-bound loops, inner in-body update.
        assertEquals(20, eval(
                "var count = 0; for (let x = 0; x < 10;) { x++; for (let y = 0; y < 2;) { y++; count++; } } count;"))
    }

    @Test
    fun forLet_initializerNamesAreNotCaptured() {
        // The binding is only `i`; the initializer references the outer `const digits`,
        // which the per-iteration capture must NOT attempt to re-declare or reassign.
        assertEquals("012", eval(
                "const digits = [2, 1, 0]; var out = '';" +
                        " for (let i = digits.length - 1; i >= 0; i--) { out += digits[i]; } out;"))
    }

    @Test
    fun forHeader_absentCondition_loopsUntilAbruptCompletion() {
        // return exits
        assertEquals(3, eval("function f() { for (var i = 0; ; i++) { if (i >= 3) return i; } } f()"))
        // break exits, and the body really runs (side effects observed)
        assertEquals("start,iter,iter,end", eval(
                "var log = 'start,'; for (var i = 0; ; i++) { log += 'iter,'; if (i >= 1) break; } log + 'end'"))
        // throw exits and is catchable
        assertEquals(2, eval(
                "var r; try { for (var i = 0; ; i++) { if (i >= 2) throw i; } } catch (e) { r = e; } r"))
        // fully empty header
        assertEquals(4, eval("var n = 0; for (;;) { n++; if (n >= 4) break; } n"))
        // absent increment with init + no condition
        assertEquals(4, eval("var n = 0; for (var i = 0;;) { n++; if (n >= 4) break; } n"))
        // absent init + condition, increment present
        assertEquals(6, eval("var n = 0; for (;; n++) { if (n >= 6) break; } n"))
    }

    @Test
    fun functionDeclAsLoopBody_isAlwaysParseError() {
        assertParseError("for (;;) function f() {}")
        assertParseError("while (x) function f() {}")
        assertParseError("do function f() {} while (x);")
        assertParseError("for (k in o) function f() {}")
        assertParseError("for (k of o) function f() {}")
        // a braced body is a Block (StatementList) — function declaration is fine there.
        assertEquals(1, eval("for (var i = 0; i < 1; i++) { function f() { return 1; } } f();"))
    }

    @Test
    fun lexicalOrClassDeclAsClauseBody_isAlwaysParseError() {
        assertParseError("if (x) let y = 1;")
        assertParseError("if (x) {} else const y = 1;")
        assertParseError("for (;;) let y = 1;")
        assertParseError("while (x) const y = 1;")
        assertParseError("do let y = 1; while (x);")
        assertParseError("for (k in o) let y = 1;")
        assertParseError("for (k of o) class C {}")
        assertParseError("if (x) class C {}")
        // `var` hoists — legal as a clause body; braced lexical bodies are fine.
        assertEquals(1, eval("if (true) var y = 1; y;"))
        assertEquals(2, eval("if (true) { let y = 2; y; }"))
    }

    @Test
    fun letAsIdentifierWithLineTerminator_isNotALexicalDeclaration() {
        // `let` is not reserved in sloppy mode: a LineTerminator after it forces ASI,
        // so the clause body is the standalone ExpressionStatement identifier `let`
        // (skipped here, condition false) and what follows is a separate statement —
        // this must parse, not raise the lexical-declaration-as-clause-body error.
        // (The trailing literal confirms parse success without depending on the
        // engine's ASI handling of the skipped body.)
        assertEquals(99, eval("if (false) let\n x = 1; 99"))
        assertEquals(7, eval("while (false) let\n x; 7"))
        // `const` is a reserved word, so it has no such ASI escape — still an error.
        assertParseError("if (x) const\n y = 1;")
    }

    @Test
    fun duplicateLexicalNamesInScope_isParseError() {
        // switch CaseBlock — all clauses share one lexical scope.
        assertParseError("switch (0) { case 1: let f; default: const f = 0 }")
        assertParseError("switch (0) { case 1: let f; default: let f }")
        assertParseError("switch (0) { case 1: class f {} default: const f = 0 }")
        // plain Block and Script top level.
        assertParseError("{ let x; let x; }")
        assertParseError("let x; const x = 1;")
        assertParseError("function g() { let x; let x; }")
        // duplicate BoundNames WITHIN a single lexical declaration's pattern.
        assertParseError("let {a, a} = obj;")
        assertParseError("const [b, b] = arr;")
    }

    @Test
    fun lexicalNameClashingWithVar_isParseError() {
        // lexical ∩ var has NO Annex B carve-out — error in both modes.
        assertParseError("switch (0) { case 1: var f; default: let f }")
        assertParseError("switch (0) { case 1: var f; default: function f() {} }")
        assertParseError("switch (0) { case 1: function f() {} default: var f }")
        assertParseError("{ let x; var x; }")
        assertParseError("let x; var x;")
        // a `var` nested in an inner block still hoists into the outer scope.
        assertParseError("{ let x; { var x; } }")
    }

    @Test
    fun duplicateFunctionDeclarations_areSloppyLegalStrictError() {
        // Annex B.3.3: duplicate names bound ONLY by FunctionDeclarations are legal
        // in sloppy code (in a Block / CaseBlock) ...
        assertEquals(5, eval("{ function f() {} function f() {} } 5"))
        assertEquals(6, eval("switch (0) { case 1: function f() {} default: function f() {} } 6"))
        // ... but a strict-mode early error.
        assertParseError("'use strict'; { function f() {} function f() {} }")
        // At Script / function-body top level a FunctionDeclaration is var-scoped, so a
        // duplicate is legal even in strict mode (no lexical name involved).
        assertEquals(7, eval("function f() {} function f() {} 7"))
        assertEquals(9, eval("function g() { 'use strict'; function f() {} function f() {} return 9; } g()"))
        // top-level function + var share var scope — legal.
        assertEquals(1, eval("function f() {} var f; 1"))
    }

    @Test
    fun return_aLineTerminatorEndsTheStatement() {
        // the failure this pins: `return\n f()` must NOT read as `return f()`
        assertEquals(null, eval("(function () {\n  return\n  1 + 1\n})()"))
        assertEquals(2, eval("(function () {\n  return 1 + 1\n})()"))
        // the shape every guard clause is written in — the call below must still run
        assertEquals("guarded", eval("var log = 'none'\n" +
                "function f(x) {\n  if (!x) return\n  log = 'ran'\n}\n" +
                "f(null)\n log === 'none' ? 'guarded' : 'leaked'"))
        assertEquals("ran", eval("var log = 'none'\n" +
                "function f(x) {\n  if (!x) return\n  log = 'ran'\n}\n" +
                "f(1)\n log"))
        // and a return whose expression genuinely continues on the same line is untouched
        assertEquals(3, eval("(function () {\n  return (\n    1 + 2\n  )\n})()"))
    }

    @Test
    fun return_everyLineTerminatorCountsAndNothingElseDoes() {
        // ES 11.3 lists four, and the three beyond LF are the ones a line-counter quietly misses
        assertEquals(null, eval("(function () { return\r1 + 1 })()"), "a lone CR is a LineTerminator")
        assertEquals(null, eval("(function () { return\r\n1 + 1 })()"))
        assertEquals(null, eval("(function () { return\u20281 + 1 })()"), "U+2028 LINE SEPARATOR")
        assertEquals(null, eval("(function () { return\u20291 + 1 })()"), "U+2029 PARAGRAPH SEPARATOR")
        // a terminator hidden inside a block comment still terminates the statement
        assertEquals(null, eval("(function () { return /*\n*/ 1 + 1 })()"))
        assertEquals(null, eval("(function () { return /*\r*/ 1 + 1 })()"))
        assertEquals(null, eval("(function () { return /*\u2028*/ 1 + 1 })()"))
        // ...and a vertical tab is NOT one, so this return really does carry its expression
        assertEquals(2, eval("(function () { return\u000b1 + 1 })()"))
    }

    @Test
    fun throw_aLineTerminatorAfterItIsAnError() {
        // the spec makes this an EARLY error, not an ASI: there is no such thing as throwing nothing, so
        // `throw` + newline is a mistake to report rather than a statement to silently complete
        assertParseError("try { throw\n'boom' } catch (e) { e }")
        assertParseError("throw\nnew Error('x')")
        // ...and the ordinary form is untouched, including a multi-line expression that genuinely continues
        assertEquals("boom", eval("try { throw 'boom' } catch (e) { e }"))
        assertEquals("boom", eval("try { throw (\n  'boom'\n) } catch (e) { e }"))
    }

    @Test
    fun arrow_aLineTerminatorBeforeTheArrowIsAnError() {
        // ES 15.3: ArrowParameters [no LineTerminator here] =>
        assertParseError("var f = x\n=> x")
        assertParseError("var f = ()\n=> {}")
        assertParseError("var f = (a)\n=> a")
        assertParseError("var f = (a) /*\n*/ => a")
        assertParseError("var async; var f = async (a)\n=> a")
        assertParseError("var async; var f = async a\n=> a")
        assertEquals(2, eval("var f = (a) =>\n  a; f(2)"))
    }

    @Test
    fun assignment_lhsReferenceEvaluatesBeforeRhs() {
        // computed key before RHS
        assertEquals("PE", eval("var order=''; function p(){order+='P';return 'k'}" +
                " function e(){order+='E';return 1} var b={}; b[p()]=e(); order"))
        // member base before RHS
        assertEquals("BE", eval("var order=''; function base(){order+='B';return {}}" +
                " function e(){order+='E';return 1} base().k=e(); order"))
        // nested member: outer reference fully resolves left-to-right first
        assertEquals("PQE", eval("var order=''; var o={x:{}};" +
                " function p(){order+='P';return 'x'} function q(){order+='Q';return 'y'}" +
                " function e(){order+='E';return 1} o[p()][q()]=e(); order"))
    }

    @Test
    fun assignment_abruptCompletionStopsLaterOperands() {
        // a throwing key expression must prevent the RHS from running
        assertEquals("P", eval("var order=''; function p(){order+='P';throw new Error('x')}" +
                " function e(){order+='E';return 1} var o={}; try { o[p()]=e() } catch(err){} order"))
        // a throwing base must prevent both the key and the RHS
        assertEquals("B", eval("var order=''; function b(){order+='B';throw new Error('x')}" +
                " function i(){order+='I';return 0} try { b()[i()]=1 } catch(e){} order"))
        // ...including for inc/dec: the key's throw wins over the null-base TypeError
        assertEquals("DUMMY", eval("var base=null; function p(){throw new Error('DUMMY')}" +
                " var r; try { base[p()]-- } catch(e) { r=e.message } r"))
    }

    @Test
    fun compoundAssignment_getValuePrecedesRhs() {
        // Get (via getter) → RHS → Set: order is G, E, S
        assertEquals("GES", eval("var order='';" +
                " var o = { get k(){order+='G';return 10}, set k(v){order+='S'} };" +
                " function e(){order+='E';return 1} o.k += e(); order"))
    }

    @Test
    fun lexer_formatCharsAreNotIdentifierParts() {
        // U+180E (Mongolian vowel separator, Cf) must not fuse `var foo` into
        // one identifier — and is not whitespace either, so this is a parse error
        assertParseError("var᠎foo;")
        // ZWNJ / ZWJ are the two Cf chars the spec DOES allow inside identifiers
        assertEquals(5, eval("var ab‌cd = 5; ab‌cd"))
        assertEquals(3, eval("var café = 3; café"))
    }

    @Test
    fun eval_parseFailureIsACatchableJsSyntaxError() {
        assertEquals(true, eval("var r; try { eval('var\\u180Efoo;') } catch (e) { r = e instanceof SyntaxError } r"))
        assertEquals(true, eval("var r; try { eval('1 +') } catch (e) { r = e instanceof SyntaxError } r"))
    }

    @Test
    fun comparison_nanIsNeverEqualAndNeverOrdered() {
        assertEquals(false, eval("NaN == NaN"))
        assertEquals(false, eval("NaN === NaN"))
        assertEquals(true, eval("NaN != NaN"))
        assertEquals(true, eval("NaN !== NaN"))
        assertEquals(false, eval("NaN < 1"))
        assertEquals(false, eval("NaN >= 1"))
        assertEquals(false, eval("NaN <= NaN"))
        assertEquals(false, eval("({valueOf:function(){return NaN}}) < 1"))
        assertEquals(false, eval("'x' < 1"))
    }
}
