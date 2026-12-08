package io.zenwave360.js.runtime

internal actual fun jsDoubleToString(value: Double): String = js("String")(value).unsafeCast<String>()
