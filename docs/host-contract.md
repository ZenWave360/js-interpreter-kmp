# Host contract (what consumers need from the public API)

Source of truth for J.017 (host bridge + public API) and J.019 (script-helper conformance). Shapes below are requirements, not final names.

## Consumers
1. **ZenWave SDK** (Java 17, handlebars.java 4.3). A `.hbs` may contain a raw block with JS functions usable in that same file only:
   ```handlebars
   {{{{js}}}}
   function _cap(s) { return s.charAt(0).toUpperCase() + s.slice(1); }
   function testDoubleName(name, options) { return _cap(name) + (options.hash.suffix || "Service") + "TestDouble"; }
   function isReactive(options) { return options.data.root.style === "reactive"; }
   {{{{/js}}}}
   public class {{testDoubleName serviceName suffix="Consumer"}} { {{#if (isReactive)}}...{{/if}} }
   ```
   The SDK extracts the block before compiling, evaluates it in a fresh engine, registers each function as a handlebars.java `Helper` for the compile of that file only (local function wins over a built-in of the same name). The adapter lives in zenwave-sdk, not here.
2. **asyncapi-tools-kmp** (`handlebars-kmp`, Kotlin, JVM + JS): `helpers/*.js` per template set, one engine per set; name clash with a built-in = load error.

## Shared script-helper semantics (both consumers)
- Every top-level `function` declaration whose name does not start with `_` is a helper; `_name` functions are private (callable from other functions).
- Call: `name(...params, options)`. `options.hash` = hash args; `options.data.root` = root template context; `options.name` = helper name. Values are **live read-only views** of host `Map`/`List`/primitives (no copy; cyclic graphs OK).
- Return: string as is (the host decides escaping: `{{ }}` escaped, `{{{ }}}` raw); boolean/number returned as JS values so `{{#if (fn)}}` works; other values → JS `String()`; `undefined`/`null` → host null/empty.
- v1: inline helpers only (no `options.fn`/`options.inverse`).

## Required API (Java-friendly, D9)
- `JsEngine()` (+ options: step budget, time budget, optional `log(String)` sink for `console.log`).
- `eval(source: String, sourceName: String): Any?` — script mode; errors carry `sourceName`, line, column.
- `functionNames(): List<String>` (or equivalent) — top-level function declarations, declaration order, after eval.
- `call(name: String, vararg args: Any?): Any?` and `JsFunction`-like handle with `call(args: List<Any?>)`.
- Host → JS conversion: `null`→`null`, `String`/`Boolean`/`Number` (Int, Long, Double, BigDecimal → number), `Map<String, *>` → object view, `List<*>` → array view, Kotlin `fun interface JsHostFunction { fun call(args: List<Any?>): Any? }` → callable. Views are read-only: writes throw `TypeError` (or are ignored in sloppy mode; pick one and document it).
- JS → host conversion of results: `undefined`→`null`, number → `Double` (or `Int`/`Long` when integral? decide in J.017; document), string → `String`, boolean, JS array → `List` view or copy, JS object → `Map` view or copy, function → handle.
- One exception type `JsException` (unchecked) with `sourceName`, `line`, `column`, `jsErrorName` (`TypeError`, `SyntaxError`, ...), message; budget exhaustion = subclass `JsBudgetExceededException`.
- Thread-safety: an engine is single-threaded; separate engines may run in parallel on the JVM (no global mutable state).

## Not needed by hosts (keep internal)
AST, tokens, slot tables, property slots, prototypes, builtin classes.

## Implementation notes (J.017, J.019)
- Implemented: `JsEngine` (`eval`, `call`, `callHelper`, `callWithThis`, `callHelperWithThis`, `callRaw`, `callRawWithThis`, `functionNames`, `get`/`put`/`remove`, `maxSteps`, `timeoutMillis`, `maxCallDepth`, `logger`), `JsHostFunction`, `JsFunctionHandle`, `JsLogger`, `JsException`, `JsBudgetExceededException`. Bridge defaults: OQ102.
- Script helpers: `callHelper(name, ...params, options)` applies the "Return" rule above (strings, booleans, numbers as is; `undefined`/`null` → `null`; anything else → JS `String()`); `call` keeps structured results (views, handles). `functionNames()` lists `_private` functions too: the adapter filters. `options` is a host `Map` built by the adapter (`hash`, `data.root`, `name`).
- Errors: runtime errors, authored `throw`s (line + column), syntax errors and budget exhaustion (innermost running statement) carry `sourceName`/`line`/`column`. Inline `{{{{js}}}}` blocks: prefix the block with the newlines before it in the `.hbs` to get template line numbers.
- Explicit `this` (Handlebars.js-style helpers, zenwave-sdk): `callHelperWithThis(name, context, ...params, options)` = JS `fn.call(context, ...params, options)`, so `this` is the current template context and the params are only the ones written in the template. `context` is converted like an argument (a `Map` / `List` is a live read-only view; `null` is JS `null`; strings / numbers / booleans as JS primitives); arrow functions keep their lexical `this`. `callWithThis` / `callRawWithThis` are the same with the `call` / `callRaw` result rule.
- Structured results: `callRaw` / `callRawWithThis` return plain host values instead of live views: JS array or `Set` → new `ArrayList`, JS `Map` (string / number / boolean / `null` keys) or any other object (own enumerable string keys, getters run) → new `LinkedHashMap`, recursively; primitives as `call` (`undefined` → `null`, integral numbers → `Int` / `Long`, `Date` → epoch ms); a host `Map` / `List` passed in comes back as the same instance (not copied, at any depth). A function or a cycle in the result → `TypeError` `JsException`. Unlike views, the copies are safe for `equals` / `hashCode` and outlive the engine.
- Per-template scripts (zenwave-sdk `{{{{js}}}}` blocks): `evalFunctions(source, sourceName)` evaluates the block in its own top-level scope and returns its top-level functions as `JsFunctionHandle`s (source order). Nothing reaches the globals or `functionNames()`, so two templates can declare the same helper (or `_private` / `const`) names; calls between a block's own functions resolve within the block. Built-ins, `put` globals and `eval` globals stay visible. The adapter registers the returned handles (skipping `_` names) and calls `handle.callHelperWithThis(context, ...params, options)`. `getFunction(name)` returns a global function by reference.
- `JsFunctionHandle` mirrors the by-name calls: `call(List)`, `callWithThis`, `callHelper`, `callHelperWithThis`, `callRaw`, `callRawWithThis`; a handle keeps its function even when the global is redefined.
- Dates: a JS `Date` reaches the host as epoch milliseconds (`Long`, `null` when invalid) in every result mode (OQ104); the type is not preserved.
- All `call*` variants run under the same budgets (`maxSteps`, `timeoutMillis`, `maxCallDepth`); the raw conversion runs inside the budget too.
- Budget: fresh per outermost `eval` / `call` / `callHelper` (not per render); a runaway helper leaves the engine usable.
- Conformance suite: `src/commonTest/kotlin/io/zenwave360/js/ScriptHelperContractTest.kt` (both consumers; regex helpers `@Ignore`d pending J.014).
- Dates (J.015, OQ104): a JS `Date` result / property converts to a `Long` of epoch milliseconds (`null` for an Invalid Date); hosts do not pass dates in (pass numbers). Local time zone = platform default (kotlinx-datetime).
- Map / Set (J.016, OQ105): a JS `Map` result / property converts to a live read-only `Map<Any?, Any?>` view (insertion order, keys and values converted on read), a JS `Set` to a live read-only `Set<Any?>` view; handed back to JS they unwrap to the same JS `Map` / `Set`. Identity `equals` / `hashCode`, `toString` `Map(n)` / `Set(n)`. Host `Map` -> JS object view (string keys only); hosts do not pass `Set`.
