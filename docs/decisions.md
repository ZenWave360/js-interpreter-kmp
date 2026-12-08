# Decisions

Binding. Ids kept from asyncapi-tools-kmp (where this library started) so code comments stay valid; new ones from D100.

## D38 — Sourced from karate-js, sandboxed, no Java interop
- Kotlin Multiplatform migration of karate-v2 `karate-js` (MIT), pinned at `.upstream/karate` v2.1.4 (`d90cc1b`). Sourcing, never a dependency: no `io.karatelabs:*` artifact in the build. Re-sync = diff between pins, port the diff.
- Hand-written lexer, parser, tree-walking interpreter, builtins. Dates via kotlinx-datetime. Regex under D15.
- No Java interop (`JavaBridge`, `JavaObject`, `JavaType`, `JsJava` dropped). Host values = live views of Kotlin `Map`/`List`/functions (no copy, cycle-safe).
- Sandbox by construction: no `require`/modules, I/O, timers, network, console (host may inject a logger). Optional step/time budget.
- Out of scope (async/Promise/generators run on JVM virtual threads upstream; BigInt on `BigInteger`; class private elements; WeakMap/WeakSet; typed arrays; `Reflect`; debugger hooks; `common/*`): see `docs/port-manifest.md` notes.
- Done = pinned test262 subset (`test262-subset.txt`) green on JVM and JS.

## D9 — Java-friendly public API
- Primary consumers: ZenWave SDK (Java 17, handlebars.java) and Kotlin (`handlebars-kmp`, asyncapi generator).
- Public API: `@JvmStatic`/`@JvmOverloads`/`@JvmName`/`@JvmField` where useful (allowed in commonMain), no `suspend`, no Kotlin-only types in signatures (no `Result`, value classes, function types with receivers; plain `fun interface` for callbacks). Exceptions are unchecked and carry source name, line, column.
- `java.util.Map`/`List` passed from Java are Kotlin `Map`/`List`: the host bridge must accept them as live views.
- Everything not needed by a host is `internal` (`explicitApi()`).

## D15 — Regex
- Regexes the interpreter itself uses behave the same on `java.util.regex` and JS `RegExp`. JS `RegExp` semantics exposed to scripts (flags, `lastIndex`, unicode, named groups) are implemented explicitly, not borrowed from the host.

## D19 — Fix upstream quirks
- Known karate-js bugs are fixed, not replicated: `// QUIRK Qn (fixed)` + row in `docs/upstream-quirks.md`. Deviation from upstream only to match ECMAScript (test262 wins).

## D20 — Idiomatic Kotlin, behavioral parity
- Upstream defines WHAT (observable JS semantics, error kinds/messages where tests assert them); HOW is idiomatic Kotlin. Upstream tests (`karate-js/src/test`) are a behavior catalog: port behavioral assertions, drop tests of dropped features (list them in the commit body).
- Traceability: each file/class ported from upstream carries `Upstream: <path>` (KDoc or header comment).

## D100 — Standalone repo under ZenWave360
- Moved out of asyncapi-tools-kmp (history kept via `git subtree split`, source commit `1ee3b12`). Repo `ZenWave360/js-interpreter-kmp`, GAV `io.zenwave360.js:js-interpreter-kmp` (`-jvm`, `-js`), package `io.zenwave360.js`. MIT (ZenWave + Karate Labs, `NOTICE`).
- Build layout and CI = the ZenWave KMP library standard (same as json-schema-ref-parser-kmp): single root module, `version = "..."` / `group = "..."` in `build.gradle.kts`, workflows from `ZenWave360/release-workflows`.
- File header on derived files: one copyright line + `Upstream:` path (no version per file; the pin lives in `tools/fetch-upstream.sh`).

## D101 — Host contract first: template script helpers
- First consumers are template engines running user helpers: ZenWave SDK (handlebars.java, inline `{{{{js}}}}` blocks in `.hbs`, file-scoped) and asyncapi-tools-kmp `handlebars-kmp` (`helpers/*.js` per template set). Their needs (`docs/host-contract.md`) define "usable": tasks are ordered to reach a usable release (`0.1.0`) before full test262.
