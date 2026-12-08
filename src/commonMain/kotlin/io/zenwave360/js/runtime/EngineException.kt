// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsException
import io.zenwave360.js.parser.Node
import io.zenwave360.js.parser.Token

/**
 * Host-facing failure of a JS evaluation (the internal face of [JsException]). [jsErrorName] /
 * [jsMessage] are the JS-side `name` / `message`; an authored `throw` keeps its [thrownValue] and
 * 1-based [throwLine] ([authoredThrow] is about the statement reached, never the value's type).
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/EngineException.java. Deviation: the position
 * (`sourceName`, `line`, `column`) is structured (J.019 host contract), not only in the message.
 */
internal class EngineException(
    message: String,
    cause: Throwable? = null,
    jsErrorName: String? = null,
    jsMessage: String? = null,
    val authoredThrow: Boolean = false,
    val thrownValue: Any? = null,
    val throwLine: Int = 0,
    sourceName: String? = null,
    line: Int = 0,
    column: Int = 0,
) : JsException(message, cause, jsErrorName, jsMessage, sourceName, line, column) {

    /** The JS value that escaped (any throw, authored or not), for a JS `catch` across a host boundary. */
    var jsValue: JsThrown? = null

    companion object {
        /** Position arguments of [token] (1-based), or nothing for the empty token. */
        fun at(
            message: String,
            cause: Throwable?,
            jsErrorName: String?,
            jsMessage: String?,
            token: Token?,
            authoredThrow: Boolean = false,
            thrownValue: Any? = null,
            throwLine: Int = 0,
            throwColumn: Int = 0,
        ): EngineException {
            val valid = token != null && token !== Token.EMPTY
            val line = if (authoredThrow && throwLine > 0) throwLine else if (valid) token!!.line + 1 else 0
            val column = if (authoredThrow && throwLine > 0) throwColumn else if (valid) token!!.col + 1 else 0
            return EngineException(
                message, cause, jsErrorName, jsMessage, authoredThrow, thrownValue, throwLine,
                if (valid) token!!.source.name else null, line, column,
            )
        }

        fun at(message: String, cause: Throwable?, jsErrorName: String?, jsMessage: String?, node: Node?): EngineException =
            at(message, cause, jsErrorName, jsMessage, node?.firstToken)
    }
}

/** Box for a thrown JS value (which may be `null`). */
internal class JsThrown(val value: Any?)
