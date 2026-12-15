// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/** Pure Kotlin shortest round-trip digits (same output as the JVM / JS actuals). */
internal actual fun jsDoubleToString(value: Double): String = ShortestDouble.toJsString(value)
