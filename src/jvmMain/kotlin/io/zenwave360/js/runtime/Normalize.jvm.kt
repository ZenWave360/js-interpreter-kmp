// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import java.text.Normalizer

internal actual fun normalizeString(s: String, form: String): String = Normalizer.normalize(s, Normalizer.Form.valueOf(form))
