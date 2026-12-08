package com.asyncapi.kmp.jsinterpreter.runtime

internal actual fun jsDoubleToString(value: Double): String = js("String")(value).unsafeCast<String>()
