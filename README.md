# js-interpreter-kmp

Sandboxed JavaScript interpreter for Kotlin Multiplatform (JVM 17 and JS/Node), with a Java-friendly API. Made to run small user scripts (template helpers, expressions) inside a host without giving them access to the host: no `require`, no I/O, no timers, no Java interop. Host data is exposed as live read-only views of `Map`/`List`.

Sourced from [karate-js](https://github.com/karatelabs/karate) (Karate v2.1.4, MIT); see [NOTICE](NOTICE).

> Status: in progress, not released. Roadmap: [docs/port-manifest.md](docs/port-manifest.md). Host API: [docs/host-contract.md](docs/host-contract.md).

## Coordinates

```xml
<dependency>
  <groupId>io.zenwave360.js</groupId>
  <artifactId>js-interpreter-kmp-jvm</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

Kotlin Multiplatform: `implementation("io.zenwave360.js:js-interpreter-kmp:0.1.0-SNAPSHOT")`.

## Scope

ES2015+ scripts: `let`/`const`, arrow functions, destructuring, spread, template literals, closures; builtins Object, Function, Array, String, Number, Boolean, Math, JSON, RegExp, Date, Map, Set, Error types. Not supported: async/await, Promise, generators, classes with private elements, BigInt, modules, typed arrays, Proxy/Reflect. Conformance is tracked against a pinned [test262](https://github.com/tc39/test262) subset ([test262-subset.txt](test262-subset.txt)).

## Build

```bash
sh tools/fetch-upstream.sh   # pinned karate + test262 sources (porting reference, test262 runner)
./gradlew build              # JVM + JS tests
```

## License

MIT. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
