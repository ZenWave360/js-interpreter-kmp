# Orchestration log

Running notes for the owner (unattended mode: advance through the manifest, interrupt only for serious blockers). Newest last.

## Workflow notes (inherited)
- Built-in agent `isolation: worktree` fails on this machine (`c:` vs `C:` drive-case check) → manual worktrees `../js-interpreter-kmp-wt/<name>` if parallel agents are used.
- Never junction/symlink `.upstream` into a worktree (`git worktree remove --force` followed one and wiped it). Use `UPSTREAM_DIR=<main checkout>/.upstream`.
- Never `git commit -a` during an unresolved merge.
- Parallel Gradle runs on one machine cause transient test failures: one Gradle build at a time.

## History (asyncapi-tools-kmp, before the move)
- J.001 done: karate @ v2.1.4 (karate-js), test262 @ d5e73fc; subset 21.5k files (18.7k run); async/generators/Promise/BigInt out (JVM virtual threads / BigInteger upstream). Manifest J.003–J.006 upstream file names stale (lexer no longer JFlex). Upstream harness run (Maven) was denied by permissions — owner may allow it so J.008 starts from upstream's pass list.
- J.002 done: JsLexer (69 tests), Q200–Q203. Phase J re-split into J.002–J.018 (karate-js v2.1.4 file names); test262 green = J.018.
- J.004 done: JsParser, Q206–Q218; test262 parse-only 13826/14497 (671 fail: 297 out-of-scope untagged → J.018 skips, 334 regexp → J.014, ~40 open). Flaky :asyncapi-modelina:jvmTest seen once (not reproduced).
- J.005 done: value/object model, Q219–Q225; SlotTable moved to J.007; Engine.current plain var (J.009 must make concurrent-safe on JVM).
- J.006 done: Terms + PropertyAccess, Q226–Q239; jsDoubleToString expect/actual (JVM copy of Modelina jscompat). Parallel Gradle runs caused transient :asyncapi-parser:jvmTest EOF failures. From 2026-12-08: mechanical tasks via Grok (owner, until 12-14).

## Log
- 2026-12-08: repo created from asyncapi-tools-kmp `1ee3b12` (subtree split, J.001–J.006), package `io.zenwave360.js`, ZenWave KMP build/CI.
- 2026-12-08: J.007 done (subagent, default model): Context/CoreContext/BindingsStore/LexicalScope/SlotTable, 52 tests; Q240 (name inference), Q241 (var hoisting) to fix in J.008; ContextLocalVariablesTest dropped (debugger), SlotFrame parity tests deferred to J.008.
- 2026-12-08: J.008 done (subagent, default model): tree-walking Interpreter, JsFunction(Node), IterUtils; 120 new tests (523 JVM/JS); Q240/Q241 fixed, Q500–Q506 added+fixed; builtin-dependent tests deferred to J.009–J.015; regex literal SyntaxError until J.014. test262 needs J.009 JsEngine.
- 2026-12-08: J.009 done (subagent, default model; resumed after usage limit): Engine, ContextRoot, JsGlobalThis, Error hierarchy, globals, step/time budget; public `JsEngine`, `JsException`, `JsBudgetExceededException`; 766 tests JVM/JS; Q242–Q246 fixed; OQ101. test262 `test/language` JVM: pass 5198 / fail 2656 / skip 1874 (failures mostly missing builtins). On Windows use `--tests io.zenwave360.js.test262.Test262Test` (glob pattern finds no tests).
- 2026-12-08: GPG signing timed out; owner allowed unsigned commits (`-c commit.gpgsign=false`) from J.009 on, to be re-signed later.
- 2026-12-08: J.010 done (subagent, sonnet; resumed after limit): Object/Function/Symbol stand-ins; Q247–Q249 fixed. test262 JVM: built-ins/Object 1436/1799/176, Function 287/110/32, language 5936/1918/1874. Leftover: EvalTest/SpecPinTest deferred KDoc lists not pruned; Object.groupBy → J.011; caller/arguments poison pills, callable Function.prototype open.
- 2026-12-08: J.011 done (subagent, sonnet): JsArray (dense+sparse, Long length), prototype ES2023, constructor, groupBy; Q507–Q511 fixed; 905 tests. test262 JVM: built-ins/Array 2293/481/212, language 6161/1693/1874, Object 1771/1464/176. Pending: ArrayIteratorPrototype object, Map.groupBy (J.016).
- 2026-12-08: J.012 done (subagent, sonnet): String/Number/Boolean, common NumberFormat (exact, JVM=JS), normalize expect/actual; Q512–Q518 fixed; 979 tests. test262 JVM: String 836/301/93, Number 264/49/27, Boolean 36/10/5, language 6781/1073/1874. RegExp hooks via @@match etc. + RegExpStub (J.014). Note: test262 report needs `--rerun` (cached run doesn't rewrite it).
- 2026-12-08: J.013 done (subagent, sonnet): Math, JSON (cycle-safe stringify, reviver), own JsonParser+JsonSpan, fround expect/actual; Q519–Q521. test262 JVM: Math 276/0/51, JSON 109/19/37 (rawJSON/source = ES2025, out), built-ins 8167/2674/1002, language 6961/893/1874. Next: J.017 (usable-release path).
- 2026-12-08: J.017 done (subagent, default model): HostBridge (live read-only Map/List views, identity view cache, cycle-safe), JsHostFunction/JsFunctionHandle/JsLogger, JsEngine put/get/remove/call/functionNames/logger; 1137 tests; language 6961/893/1874 (no regression). OQ102 = bridge defaults (number mapping, write TypeError, returned live views w/ structural equals, ...) to confirm in J.019/J.020. Note: Kotlin/JS compiled "\uD83D" literal to '?' in JsonParserTest (worked around).
- 2026-12-08: J.019 done (subagent, default model): ScriptHelperContractTest (19; regexHelpers @Ignore until J.014), JsEngine.callHelper (contract return rule), throw column + budget exception location. OQ102 mostly resolved (open: structural equals on returned cyclic views → J.020); OQ103 (helper redefinition across helpers/ files).
- 2026-12-08: J.020 done (subagent, sonnet): JavaConsumerTest (src/jvmTest/java, 7 tests, KGP compiles it without withJava); API already Java-friendly, no signature changes; OQ102 resolved: returned views use identity equals/hashCode (rule 7).
- 2026-12-08: J.021 done (subagent, sonnet): README (Kotlin/Java/JS usage, scope, sandbox), docs/api.md (hand-written), ReadmeExamplesTest; publishToMavenLocal OK (0.1.0-SNAPSHOT, -jvm/-js, sources+javadoc jars (javadoc empty; Dokka for real docs), MIT POM). **Usable release 0.1.0 reached** (J.007–J.013, J.017, J.019–J.021). Continuing J.014–J.016, J.018.
- 2026-12-08: J.014 done (subagent, sonnet): own JS regex parser + backtracking matcher (package regex, D15, budget-aware), RegExp builtins, regex literal early errors; Q522–Q524 (Q524: `}` allows regex literal — risk `{}/2`, to verify in J.018). Unsupported: lookbehind, \p{}, flags d/v. test262 JVM: RegExp 1004/11/111, String 1101/30/92, language 7200/654/1874. Found: builtin function objects shared across engines (property deletion leaks between engines; isolation + JVM thread-safety risk) → fix in J.018.
