# js-interpreter-kmp 0.1.0

First release. Sandboxed JavaScript interpreter for Kotlin Multiplatform (JVM 17 + JS/Node), ported from [karate-js](https://github.com/karatelabs/karate) v2.1.4 (MIT).

- Artifacts on Maven Central: `io.zenwave360.js:js-interpreter-kmp` (KMP metadata), `-jvm`, `-js`. Kotlin/Native builds from source only (`includeBuild` + `-Pnative=true`).
- ES2023 subset: `let`/`const`, arrows, destructuring, spread/rest, template literals, optional chaining, exceptions; Object, Function, Array, String, Number, Boolean, Math, JSON, RegExp (own engine, identical on JVM and JS), Date, Map, Set, Symbol, Error types.
- Sandbox: no `require`, I/O, timers or Java interop. Host data exposed as live read-only views.
- Deterministic limits: `maxSteps`, `timeoutMillis`, `maxCallDepth` (default 100, catchable `RangeError` on every platform).
- Host API (Java-friendly): `eval`, `put`, `call`, `callHelper` (Handlebars-style helpers), `callWithThis` / `callHelperWithThis`, `callRaw` (plain `List`/`Map` results), `getFunction`, `evalFunctions` (one scope per script), `JsHostFunction`, `JsLogger`.
- Conformance: pinned test262 subset, JVM 18,169 pass / 0 fail / 124 known-fail.
- Out of scope: classes, async/Promise, generators, BigInt, modules, Proxy/Reflect, WeakMap, typed arrays.
