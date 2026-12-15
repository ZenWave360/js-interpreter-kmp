// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/** Kotlin/Native: a real stack overflow is not catchable (the process dies); [NATIVE_MAX_CALL_DEPTH] guards it. */
internal actual fun isStackOverflow(t: Throwable): Boolean = false

/** Kotlin/Native: no class initialization that an overflow could poison. */
internal actual val classInitCanFailOnOverflow: Boolean = false

/** Kotlin/Native hard cap on nested JS calls, see [NATIVE_MAX_CALL_DEPTH]. */
internal actual val platformMaxCallDepth: Int = NATIVE_MAX_CALL_DEPTH

/**
 * Kotlin/Native cap on nested JS calls, also when [Engine.maxCallDepth] is 0 or larger. Measured on mingwX64
 * (worst case: callbacks through `map` / `replace` / `toJSON`): ~17 KB of native stack per nested JS call in
 * debug binaries, ~12 KB in release. 400 calls need ~7 MB (debug): fits the 8 MB main thread of Linux / macOS.
 * The default `maxCallDepth` (100) needs ~2 MB: on Windows (1 MB main thread) run engines on a bigger thread.
 */
internal const val NATIVE_MAX_CALL_DEPTH: Int = 400
