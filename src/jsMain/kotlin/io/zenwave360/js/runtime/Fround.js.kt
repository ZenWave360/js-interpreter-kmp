package io.zenwave360.js.runtime

/** Math.fround: [value] rounded to the nearest IEEE-754 binary32 (Kotlin/JS `toFloat` is the identity). */
internal actual fun fround(value: Double): Double = js("Math.fround")(value).unsafeCast<Double>()
