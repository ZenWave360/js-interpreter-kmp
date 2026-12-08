// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/** Per thread: engines may run concurrently on separate threads. */
private val CURRENT = ThreadLocal<Engine?>()

internal actual fun currentEngine(): Engine? = CURRENT.get()

internal actual fun setCurrentEngine(engine: Engine?) {
    // remove (not set-null) so pooled threads do not pin a stale entry
    if (engine == null) CURRENT.remove() else CURRENT.set(engine)
}
