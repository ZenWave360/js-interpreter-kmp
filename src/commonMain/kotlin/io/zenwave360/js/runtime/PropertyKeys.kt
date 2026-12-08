// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

private const val MAX_ARRAY_INDEX = 4294967294L

/**
 * ECMAScript array index (§6.1.7): canonical decimal string of an integer in `0..2^32-2`, else -1.
 * Rejects `"01"`, `"+1"`, `"-1"`, `"1.0"`.
 *
 * Upstream: `JsArray.parseIndex` (Int-bounded there; Q219).
 */
internal fun parseArrayIndex(s: String): Long {
    val n = s.length
    if (n == 0 || n > 10) return -1
    if (n > 1 && s[0] == '0') return -1
    var v = 0L
    for (c in s) {
        if (c < '0' || c > '9') return -1
        v = v * 10 + (c - '0')
    }
    return if (v > MAX_ARRAY_INDEX) -1 else v
}

/**
 * §10.1.11.1 OrdinaryOwnPropertyKeys for string keys: array indices ascending, then the remaining
 * strings in insertion order. Symbols come after (see [JsObject.ownPropertyKeys]).
 *
 * Upstream: `JsObject.orderedOwnKeys` (QUIRK Q219: indices above `Int.MAX_VALUE` were treated as
 * ordinary strings).
 */
internal fun orderedOwnKeys(insertionOrder: List<String>): List<String> {
    if (insertionOrder.size < 2) return insertionOrder
    var indexed: ArrayList<Pair<Long, String>>? = null
    val named = ArrayList<String>(insertionOrder.size)
    for (k in insertionOrder) {
        val idx = parseArrayIndex(k)
        if (idx >= 0) {
            (indexed ?: ArrayList<Pair<Long, String>>().also { indexed = it }).add(idx to k)
        } else {
            named.add(k)
        }
    }
    val ints = indexed ?: return insertionOrder
    ints.sortBy { it.first }
    val out = ArrayList<String>(insertionOrder.size)
    for (p in ints) out.add(p.second)
    out.addAll(named)
    return out
}
