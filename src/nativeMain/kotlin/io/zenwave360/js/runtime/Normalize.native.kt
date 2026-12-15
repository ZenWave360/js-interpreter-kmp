// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/** Pure Kotlin normalizer (no platform normalizer on Kotlin/Native). */
internal actual fun normalizeString(s: String, form: String): String = UnicodeNormalizer.normalize(s, form)
