// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/** Single-threaded platform: a plain variable. */
private var current: Engine? = null

internal actual fun currentEngine(): Engine? = current

internal actual fun setCurrentEngine(engine: Engine?) {
    current = engine
}
