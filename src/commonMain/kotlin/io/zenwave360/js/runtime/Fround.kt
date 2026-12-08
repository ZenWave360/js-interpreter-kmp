package io.zenwave360.js.runtime

/** Math.fround (21.3.2.17): [value] rounded to the nearest IEEE-754 binary32. Platform code: Kotlin/JS `toFloat` is the identity. */
internal expect fun fround(value: Double): Double
