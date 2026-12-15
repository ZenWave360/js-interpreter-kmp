// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import kotlin.native.concurrent.ThreadLocal

/** Per thread (as on the JVM): engines may run concurrently on separate threads. */
@ThreadLocal
private var current: Engine? = null

internal actual fun currentEngine(): Engine? = current

internal actual fun setCurrentEngine(engine: Engine?) {
    current = engine
}
