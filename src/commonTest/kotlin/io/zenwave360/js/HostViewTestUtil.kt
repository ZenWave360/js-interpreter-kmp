// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

/** Deep copy of host views into plain `List` / `Map` (acyclic only): views have identity equality (OQ102). */
internal fun Any?.plain(): Any? = when (this) {
    is Map<*, *> -> LinkedHashMap<Any?, Any?>().also { out -> for ((k, v) in this) out[k] = v.plain() }
    is List<*> -> map { it.plain() }
    else -> this
}

internal class HostViewIdentityTest {
    @kotlin.test.Test
    fun viewsHaveIdentityEquality() {
        val e = JsEngine()
        val a = e.eval("var o = {n: 1}; o.self = o; o")
        val xs = e.eval("var xs = [1]; xs.push(xs); xs")
        kotlin.test.assertEquals(a, e.eval("o"))
        kotlin.test.assertEquals(a.hashCode(), e.eval("o").hashCode())
        kotlin.test.assertEquals(xs, e.eval("xs"))
        kotlin.test.assertNotEquals(a, e.eval("({n: 1})"))
        kotlin.test.assertEquals(2, hashSetOf(a, xs, e.eval("o"), e.eval("xs")).size)
    }
}
