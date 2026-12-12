// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/** IEEE-754 round-to-nearest-even Double -> Float conversion. */
internal actual fun fround(value: Double): Double = value.toFloat().toDouble()
