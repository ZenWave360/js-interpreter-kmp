# js-interpreter-kmp

Sandboxed JavaScript interpreter for Kotlin Multiplatform (JVM 17 + JS/Node), sourced from karate-v2 `karate-js` (MIT). GAV `io.zenwave360.js:js-interpreter-kmp`, package `io.zenwave360.js`. Be concise in commits and docs.

## Where things are
- `docs/decisions.md`: binding decisions (D9, D15, D19, D20, D38, D100, D101). Cite ids in commits/comments.
- `docs/port-manifest.md`: task list + status. `docs/host-contract.md`: what hosts (ZenWave SDK, handlebars-kmp) need; defines J.017/J.019.
- `docs/upstream-quirks.md` (Q200–Q249, then Q500+), `docs/open-questions.md` (OQ100+), `docs/orchestration-log.md`.
- `.upstream/` (gitignored, read-only): `karate` @ v2.1.4, `test262` @ d5e73fc. Create/refresh: `sh tools/fetch-upstream.sh`.
- `test262-subset.txt`: pinned subset (format in its header). `tools/gen-unicode-id.mjs`: regenerates `parser/UnicodeId.kt`.

## Build
- JDK 17+ (25 OK). `./gradlew build` = verification (JVM + JS tests). One class: `./gradlew jvmTest --tests '*FooTest*'`, `jsNodeTest`.
- test262: `./gradlew jvmTest --tests '*Test262*' -Ptest262 [-Ptest262.filter=test/language/expressions] [-Ptest262.strict]`. Reports in `build/test262/`.
- New JS deps change `kotlin-js-store/yarn.lock`: `./gradlew kotlinUpgradeYarnLock`, commit it.
- One Gradle build at a time (parallel runs cause flaky failures).

## Task workflow
1. **Pick** the lowest id `todo` in `docs/port-manifest.md` whose `deps` are `done` (respect the "usable release" order there). Never leave a task `wip` when you stop.
2. **Read** the upstream files of the row (`.upstream/karate/karate-js/src/main/java/io/karatelabs/...`) and their tests (`.../src/test/java/...`), the decisions cited, the already-ported Kotlin code it touches (incl. `runtime/ForwardStubs.kt`: stubs owned by later tasks are replaced in place).
3. **Implement** in `src/commonMain/kotlin/io/zenwave360/js/` (`parser`, `runtime`, others as needed). Header on files derived from upstream: `Upstream: <path>` (KDoc/comment; no version). Public API only what `docs/host-contract.md` needs; everything else `internal`.
4. **Tests** in `src/commonTest/kotlin/io/zenwave360/js/...`, green on JVM and JS. Port upstream behavioral tests idiomatically (D20); list dropped tests in the commit body.
5. **Upstream bugs are FIXED** (D19): `// QUIRK Qn (fixed)` + row in `docs/upstream-quirks.md`.
6. **Common code only**: no `java.*`/`kotlin.jvm` APIs/platform APIs in `commonMain` (platform code = `internal expect`/`actual`); `@JvmStatic`/`@JvmOverloads`/`@JvmName`/`@JvmField` allowed and expected on public API (D9). Regex rule D15.
7. **Graphs**: JS values and host values can be cyclic/shared: never put them in hash-based collections or call structural `equals`/`hashCode`/`toString` on them; use identity collections.
8. **Scope**: touch your task's files (+ manifest/quirks/OQ rows). Refactor existing code only as the task needs; say so in the commit. Blocking question → `blocked: <reason>` + row in `docs/open-questions.md`, move to the next unblocked task. Design contradiction → open question, don't decide silently.
9. **Done** = `./gradlew build` green, manifest row `done` (+ short note: quirks, test counts), one line in `docs/orchestration-log.md`.

## Commits
- One task per commit, on `main`. Ports: `port(J.0xx): <upstream name>`; own features: `feat(J.0xx): ...`; infra/docs/tests: `build: ...`, `docs: ...`, `test: ...`. Body only if non-obvious (quirks, dropped tests, deviations). No attribution lines.
- Never push unless the owner asks.

## Unattended mode (orchestrator)
The main session is the orchestrator: it plans, delegates, reviews, merges, keeps the log. It does not stop to ask the owner; it logs questions in `docs/open-questions.md` and continues with the next unblocked task.
- **Delegate** each task to a subagent (Agent tool) with: task id, the files to read, these rules, and "report: summary, test counts, quirks added, dropped tests, open questions". Model choice:
  - `sonnet`: well-delimited ports with an upstream test catalog (builtins J.010–J.016, J.018 skip triage, J.020, J.021, docs).
  - default model (no override): interpreter core and API design (J.007, J.008, J.009, J.017, J.019), and any task a `sonnet` agent failed.
- **Sequential by default** (deps are mostly a chain). After J.009, independent builtins (J.010–J.013, J.015, J.016) may run in parallel in manual worktrees (see orchestration log notes), merged one by one with `./gradlew build` after each merge.
- **Review** every subagent result before committing: read the diff, run `./gradlew build`, check rules 3–7 (header, internal-by-default, no java.* in common, quirks logged). Reject and re-delegate with concrete feedback if not met.
- **Budget**: prefer few, large, well-specified delegations over many small ones; don't re-read big files already summarized; keep the orchestrator context small (subagents read upstream sources, not the orchestrator).
- **Checkpoints**: after each task, commit + log line, so a new session can resume from `docs/port-manifest.md` + `docs/orchestration-log.md` alone.
- **Stop condition**: usable release reached (J.007–J.013, J.017, J.019–J.021 done) → continue with J.014–J.016, J.018; all done or everything left `blocked` → write a final summary at the end of `docs/orchestration-log.md` (what is done, test262 numbers, open questions, API for ZenWave SDK integration), then a last line `UNATTENDED: DONE` (exact; `tools/run-unattended.sh` stops on it), commit.
