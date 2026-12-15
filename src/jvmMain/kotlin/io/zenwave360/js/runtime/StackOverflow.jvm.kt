// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

internal actual fun isStackOverflow(t: Throwable): Boolean = t is StackOverflowError

/** JVM: a class first initialized during a stack overflow is poisoned for the whole JVM (see [RuntimeWarmup]). */
internal actual val classInitCanFailOnOverflow: Boolean = true

/** JVM: a real overflow is a catchable `StackOverflowError`. */
internal actual val platformMaxCallDepth: Int = 0
