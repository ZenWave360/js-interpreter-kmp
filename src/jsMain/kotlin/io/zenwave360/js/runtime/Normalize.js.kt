// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

internal actual fun normalizeString(s: String, form: String): String = s.asDynamic().normalize(form).unsafeCast<String>()
