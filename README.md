# js-interpreter-kmp

Sandboxed JavaScript interpreter for Kotlin Multiplatform (JVM 17 and JS/Node), with a Java-friendly API. Made to run small user scripts (template helpers, expressions) inside a host without giving them access to the host: no `require`, no I/O, no timers, no Java interop. Host data is exposed as live read-only views of `Map`/`List`.

Sourced from [karate-js](https://github.com/karatelabs/karate) (Karate v2.1.4, MIT); see [NOTICE](NOTICE).

> Status: in progress, not released. Roadmap: [docs/port-manifest.md](docs/port-manifest.md). Host API: [docs/host-contract.md](docs/host-contract.md).

## Coordinates

```kotlin
// Kotlin Multiplatform (commonMain): resolves -jvm / -js
implementation("io.zenwave360.js:js-interpreter-kmp:0.1.0-SNAPSHOT")
```

```xml
<!-- Java / JVM only -->
<dependency>
  <groupId>io.zenwave360.js</groupId>
  <artifactId>js-interpreter-kmp-jvm</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

Kotlin/JS (Node): `js-interpreter-kmp-js` (klib, consumed from Kotlin/JS; no `@JsExport` JS API yet). Public API: [docs/api.md](docs/api.md).

## Usage

Kotlin:

```kotlin
val engine = JsEngine()
engine.maxSteps = 100_000          // loop iterations + calls per eval/call; 0 = unlimited
engine.timeoutMillis = 2_000       // wall clock per eval/call; 0 = unlimited
engine.logger = JsLogger { println(it) }   // enables console.log/info/warn/error/debug

engine.put("model", mapOf("name" to "Order", "items" to listOf("a", "b")))  // live read-only views
engine.put("twice", JsHostFunction { args -> (args[0] as Number).toInt() * 2 })

engine.eval("model.items.length + twice(4)")        // 10 (Int)
engine.eval("function cap(s, options) { return s.toUpperCase() + options.hash.suffix; }", "helpers.js")
engine.functionNames()                               // ["cap"]
engine.callHelper("cap", "ab", mapOf("hash" to mapOf("suffix" to "!")))  // "AB!"
engine.call("cap", "ab", mapOf("hash" to mapOf("suffix" to "?")))        // same, structured result
engine.get("model")                                  // the original host Map
```

Java:

```java
JsEngine engine = new JsEngine();
engine.setMaxSteps(100_000);
engine.setLogger(System.out::println);
engine.put("model", Map.of("name", "Order"));
engine.put("twice", (JsHostFunction) args -> ((Number) args.get(0)).intValue() * 2);
Object r = engine.eval("model.name + twice(4)", "inline.js");   // "Order8"
Object h = engine.callHelper("cap", "ab", options);             // varargs; Object[] works too
```

Kotlin/JS: same API (`JsEngine()`, `eval`, ...) from Kotlin code compiled to JS.

### Conversions

- Host to JS: `null`, `String`/`Boolean`/`Char`, any `Number`, `Map<String, *>` and `List<*>` as live read-only views (no copy, cyclic graphs OK; writes throw `TypeError`), `JsHostFunction` as function. Other host objects are opaque.
- JS to host: `undefined`/`null` -> `null`; number -> `Int`/`Long` when integral, else `Double`; string; boolean; array -> read-only `List`; object -> read-only `Map`; function -> `JsFunctionHandle` (`call(args)`).
- `callHelper` additionally turns any non-string/boolean/number result into JS `String(value)` (template helper rule).

### Exceptions

Every failure is an unchecked `JsException`: `message`, `jsErrorName` (`TypeError`, `SyntaxError`, ...), `jsMessage`, `sourceName`, `line`, `column` (1-based, 0 = unknown), `cause` (original host exception from a `JsHostFunction`). `JsBudgetExceededException` (subclass) when `maxSteps`/`timeoutMillis` runs out; JS `try/catch` cannot intercept it, the engine stays usable, and each outermost `eval`/`call`/`callHelper` gets a fresh budget.

### Template helpers

ZenWave SDK (inline `{{{{js}}}}` block in a `.hbs`) and handlebars-kmp (`helpers/*.js`): evaluate the script in one engine, register every top-level function from `functionNames()` whose name does not start with `_` as a helper, and call it with `callHelper(name, ...params, options)` where `options` is a host map `{hash, data: {root}, name}`. Contract: [docs/host-contract.md](docs/host-contract.md).

```javascript
function _cap(s) { return s.charAt(0).toUpperCase() + s.slice(1); }
function testDoubleName(name, options) { return _cap(name) + (options.hash.suffix || "Service"); }
function isReactive(options) { return options.data.root.style === "reactive"; }
```

## Scope

ES2023-ish subset: `var`/`let`/`const`, arrow functions, destructuring, spread/rest, template literals, closures, optional chaining, exceptions; builtins Object, Function, Array, String, Number, Boolean, Math, JSON, RegExp, Date, Map, Set, Symbol, Error types, global functions (`parseInt`, URI functions, ...).

RegExp is an own implementation (identical on JVM and JS): flags `g i m s u y`, named groups, backreferences, lookahead, sticky, `lastIndex`, `matchAll`, modifier groups. Not supported (`SyntaxError`): lookbehind, `\p{...}` property escapes, flags `d` and `v`; no `RegExp.prototype.compile` or legacy `RegExp.$1`.

Date: local time uses the platform's default zone; `toLocale*String` is locale independent (en-US shape); `Date.parse` accepts ISO and the `toString` / `toUTCString` shapes only. A JS Date reaches the host as epoch milliseconds (`Long`, `null` if invalid).

Map / Set: SameValueZero keys (objects by identity), insertion order, live iteration, `Map.groupBy`, ES2025 set methods; a JS `Map` / `Set` reaches the host as a live read-only `Map` / `Set` view.

Out of scope: async/await, Promise, generators, classes, BigInt, modules (`import`/`require`), Reflect, Proxy, WeakMap/WeakSet, typed arrays, any I/O, timers, Java interop.

Conformance is tracked against a pinned [test262](https://github.com/tc39/test262) subset ([test262-subset.txt](test262-subset.txt)).

## Sandbox

No I/O, timers, `require`, reflection or host access unless the host injects it (`put`). `console` exists only when a `logger` is set. Host objects are read-only views; step and time budgets stop runaway scripts. Engines share no global state: one engine is single-threaded, separate engines may run in parallel.

## Build

```bash
sh tools/fetch-upstream.sh   # pinned karate + test262 sources (porting reference, test262 runner)
./gradlew build              # JVM + JS tests
```

test262 is opt-in (not part of `build`; needs `.upstream/test262`, takes minutes):

```bash
./gradlew jvmTest    --tests io.zenwave360.js.test262.Test262Test -Ptest262 [-Ptest262.filter=test/language/expressions]
./gradlew jsNodeTest --tests io.zenwave360.js.test262.Test262Test -Ptest262
```

Strict by default: the run fails on any FAIL or XPASS (a `known-fail` that passes); `-Ptest262.strict=false` only reports.
Report: `build/test262/`. Rules in [test262-subset.txt](test262-subset.txt): `skip-*` (out of scope, each with a reason) and
`known-fail` (in scope, not fixed; each group cites an OQ in [docs/open-questions.md](docs/open-questions.md)).
Current (JVM): 18,166 pass, 127 known-fail, 3,246 skipped, 0 fail (~3–5 min; Kotlin/JS ~12+ min).

## License

MIT. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
