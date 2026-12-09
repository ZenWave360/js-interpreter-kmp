// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

import io.zenwave360.js.JsEngine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Engines on separate threads mutating built-ins concurrently never see each other's changes (Q532). */
class EngineConcurrencyTest {

    @Test
    fun `concurrent engines mutating builtins do not cross-talk`() {
        val threads = 8
        val rounds = 200
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        try {
            val futures = (0 until threads).map { t ->
                pool.submit<List<String>> {
                    start.await()
                    val errors = ArrayList<String>()
                    repeat(rounds) { r ->
                        val e = JsEngine()
                        val tag = "t${t}r$r"
                        // mutate built-in function objects, prototypes, Math / JSON, iterator prototypes
                        e.eval(
                            """
                            RegExp.prototype.exec.tag = '$tag';
                            Array.prototype.push.tag = '$tag';
                            Array.prototype.tag = '$tag';
                            Math.abs.tag = '$tag';
                            JSON.stringify.tag = '$tag';
                            Object.getPrototypeOf(new Map().keys()).tag = '$tag';
                            Object.getOwnPropertyDescriptor(Map.prototype, 'size').get.tag = '$tag';
                            if (${r % 2} === 0) delete RegExp.prototype.exec.length;
                            """.trimIndent(),
                        )
                        val seen = e.eval(
                            """
                            [RegExp.prototype.exec.tag, [].push.tag, [].tag, Math.abs.tag, JSON.stringify.tag,
                             Object.getPrototypeOf(new Map().entries()).tag,
                             Object.getOwnPropertyDescriptor(Map.prototype, 'size').get.tag].join(',')
                            """.trimIndent(),
                        )
                        val expected = List(7) { tag }.joinToString(",")
                        if (seen != expected) errors.add("$tag saw $seen")
                        val len = e.eval("RegExp.prototype.exec.hasOwnProperty('length')")
                        if (len != (r % 2 != 0)) errors.add("$tag length own = $len")
                        // a pristine engine on this thread sees none of it
                        val fresh = JsEngine().eval(
                            "[RegExp.prototype.exec.tag, [].push.tag, [].tag, Math.abs.tag, RegExp.prototype.exec.length].join(',')",
                        )
                        if (fresh != ",,,,1") errors.add("$tag fresh engine saw $fresh")
                    }
                    errors
                }
            }
            start.countDown()
            val errors = futures.flatMap { it.get(120, TimeUnit.SECONDS) }
            assertEquals(emptyList(), errors.take(20))
        } finally {
            pool.shutdownNow()
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        }
    }
}
