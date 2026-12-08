// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsLogger

/**
 * `console` installed only when the host sets a [JsLogger] (sandbox, D38): `log`, `info`, `debug`, `warn`,
 * `error`, each joining its arguments with JS `String()` and a space (a symbol as `String(sym)` shows it).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsConsole.java (output sink only; `trace`, `dir`,
 * `table`, `assert`, `count`, `time*` dropped).
 */
internal object JsConsole {

    fun create(logger: JsLogger): JsObject {
        val console = JsObject()
        for (name in listOf("log", "info", "debug", "warn", "error")) {
            console.defineOwn(name, JsObject.method(name, 0, JsCallable { context, args ->
                logger.log(format(context as? CoreContext, args))
                JsUndefined
            }), Attrs.WRITABLE or Attrs.CONFIGURABLE)
        }
        return console
    }

    private fun format(context: CoreContext?, args: Array<Any?>): String {
        val sb = StringBuilder()
        for (i in args.indices) {
            if (i > 0) sb.append(' ')
            val a = args[i]
            sb.append(if (a is JsSymbol) a.toString() else Terms.toStringCoerce(a, context))
        }
        return sb.toString()
    }
}
