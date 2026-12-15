# js-interpreter-kmp

Sandboxed JavaScript interpreter for Kotlin Multiplatform (JVM 17 + JS/Node) with a Java-friendly API. Runs small user scripts (template helpers, expressions) inside a host: no `require`, I/O, timers or Java interop; host data is exposed as live read-only views.

Ported from [karate-js](https://github.com/karatelabs/karate) v2.1.4 (MIT), see [NOTICE](NOTICE)

## Install

Maven Central publishes `js-interpreter-kmp` (KMP metadata), `-jvm` and `-js`. Snapshots: `https://www.zenwave360.io/maven-snapshots/` (or `mavenLocal()` after `./gradlew publishToMavenLocal`).

```kotlin
repositories { maven("https://www.zenwave360.io/maven-snapshots/") { mavenContent { snapshotsOnly() } } }
dependencies { implementation("io.zenwave360.js:js-interpreter-kmp:0.1.1-SNAPSHOT") }  // KMP; Java: js-interpreter-kmp-jvm
```

## Usage

```kotlin
val engine = JsEngine()
engine.maxSteps = 100_000                 // loop iterations + calls per eval/call (0 = unlimited)
engine.timeoutMillis = 2_000              // wall clock per eval/call (0 = unlimited)
engine.maxCallDepth = 100                 // nested JS calls, default 100 (0 = platform stack only)
engine.logger = JsLogger { println(it) }  // enables console.*

engine.put("model", mapOf("name" to "Order", "items" to listOf("a", "b")))
engine.put("twice", JsHostFunction { args -> (args[0] as Number).toInt() * 2 })

engine.eval("model.items.length + twice(4)")   // 10
engine.eval("function cap(s, o) { return s.toUpperCase() + o.hash.suffix }", "helpers.js")
engine.functionNames()                         // [cap]
engine.callHelper("cap", "ab", mapOf("hash" to mapOf("suffix" to "!")))  // "AB!"

// Handlebars.js-style helper: `this` = current template context, params = only the template ones
engine.eval("function fullName(options) { return this.first + ' ' + this.last; }")
engine.callHelperWithThis("fullName", mapOf("first" to "Ada", "last" to "Lovelace"), mapOf("hash" to emptyMap<String, Any?>()))  // "Ada Lovelace"

// one scope per script (e.g. per template {{{{js}}}} block): same names in two scripts do not collide
val helpers = engine.evalFunctions("function label() { return 'A:' + this.name; }", "a.hbs")
helpers.getValue("label").callHelperWithThis(mapOf("name" to "Order"))    // "A:Order"
engine.getFunction("cap")?.callHelper("x", mapOf("hash" to mapOf("suffix" to "!")))  // global function by reference

// plain host values (new ArrayList / LinkedHashMap, recursively) instead of live views
engine.eval("function rows() { return [{ id: 1 }, { id: 2 }]; }")
engine.callRaw("rows")                         // [{id=1}, {id=2}]
```

Java: same API (`new JsEngine()`, `setMaxSteps`, `eval`, `call`, `callHelper`, ... with varargs).

| Call | `this` | Result |
|---|---|---|
| `call(name, ...args)` | `undefined` | live read-only views |
| `callHelper(name, ...args)` | `undefined` | helper rule: string / boolean / number / `null`, else JS `String(value)` |
| `callRaw(name, ...args)` | `undefined` | plain `List` / `Map` copies; host objects passed in come back as the same instance; functions and cycles throw |
| `callWithThis` / `callHelperWithThis` / `callRawWithThis(name, thisValue, ...args)` | `thisValue` (read-only view; arrows keep lexical `this`) | as above |

The same calls exist on a `JsFunctionHandle` (from `getFunction(name)`, `evalFunctions(source)` or a returned function), without the name. A JS `Date` always reaches the host as epoch milliseconds (`Long`).

- **Host → JS**: primitives, `Number`, `Map<String,*>` / `List<*>` as live read-only views (cycles OK, writes throw `TypeError`), `JsHostFunction`.
- **JS → host**: `undefined`/`null` → `null`; integral numbers → `Int`/`Long`, else `Double`; arrays/objects/Map/Set → read-only views (compared by identity: copy them before `equals`); functions → `JsFunctionHandle`; Date → epoch millis.
- **Errors**: always `JsException` (`jsErrorName`, `jsMessage`, `sourceName`, `line`, `column`, `cause`). `JsBudgetExceededException` when a budget runs out; the engine stays usable.
- **Threads**: one engine = one thread; separate engines can run in parallel.
- **Recursion**: past `maxCallDepth` nested JS calls (callbacks from `map`, `sort`, getters, `toJSON` included) scripts get a catchable `RangeError: Maximum call stack size exceeded`, the same on JVM and Node. The default 100 stays below what a 512 KB thread stack holds. For deeper recursion raise it together with the stack, on a thread you own:

  ```kotlin
  Thread(null, { engine.maxCallDepth = 2_000; engine.callHelper("walk", model) }, "js", 64L * 1024 * 1024).apply { start(); join() }
  ```

  On the JVM the first engine warms the runtime up (~1 s once per JVM), so even a real stack overflow (`maxCallDepth = 0`) stays a `RangeError` and never breaks later engines.

Full API: [docs/api.md](docs/api.md). Template-helper contract (ZenWave SDK, handlebars-kmp): [docs/host-contract.md](docs/host-contract.md).

## Scope

ES2023 subset: `let`/`const`, arrows, destructuring, spread/rest, template literals, optional chaining, exceptions; Object, Function, Array, String, Number, Boolean, Math, JSON, RegExp, Date, Map, Set, Symbol, Error types, global functions.

- RegExp: own engine, identical on JVM and JS. No lookbehind, `\p{...}`, flags `d`/`v`.
- Date: platform default zone; `toLocale*String` is en-US shaped.
- Out of scope: classes, async/Promise, generators, BigInt, modules, Proxy/Reflect, WeakMap, typed arrays.

## Build

```bash
./gradlew build                      # JVM + JS unit tests
sh tools/fetch-upstream.sh           # pinned karate + test262 sources into .upstream/
./gradlew jvmTest    --tests io.zenwave360.js.test262.Test262Test -Ptest262   # ~5 min
./gradlew jsNodeTest --tests io.zenwave360.js.test262.Test262Test -Ptest262   # ~40 min
```

Kotlin/Native (`mingwX64`, `linuxX64`, `linuxArm64`, `macosArm64`) is not published: build it from source as a sibling, `includeBuild("../js-interpreter-kmp")` in your `settings.gradle.kts` and run with `-Pnative=true` (or `native=true` in `~/.gradle/gradle.properties`; the consumer's own `gradle.properties` does not reach the included build).

test262 is a conformance suite against a pinned subset ([test262-subset.txt](test262-subset.txt)): out-of-scope features are `skip-*`, known gaps are `known-fail` with an open question ([docs/open-questions.md](docs/open-questions.md)). Strict: any FAIL or unexpected pass fails. JVM: 18,169 pass / 0 fail / 124 known-fail / 3,246 skipped. CI: on demand via [test262.yml](.github/workflows/test262.yml), not in `build`.

Porting docs: [decisions](docs/decisions.md), [manifest](docs/port-manifest.md), [upstream quirks fixed](docs/upstream-quirks.md).

## License

MIT. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
