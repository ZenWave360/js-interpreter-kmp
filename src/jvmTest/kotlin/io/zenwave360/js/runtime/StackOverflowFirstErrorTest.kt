package io.zenwave360.js.runtime

import java.io.File
import java.lang.reflect.InvocationTargetException
import java.net.URLClassLoader
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A stack overflow as the first JS error of a JVM must not poison error-class initialization
 * (ExceptionInInitializerError, then NoClassDefFoundError for every later JS error). Runs in a fresh
 * class loader so classes already initialized by other tests do not hide the bug.
 */
class StackOverflowFirstErrorTest {

    @Test
    fun stackOverflowAsFirstErrorKeepsLaterErrorsWorking() {
        val urls = System.getProperty("java.class.path").split(File.pathSeparator).map { File(it).toURI().toURL() }
        URLClassLoader(urls.toTypedArray(), ClassLoader.getPlatformClassLoader()).use { loader ->
            val engineClass = loader.loadClass("io.zenwave360.js.JsEngine")
            val eval = engineClass.getMethod("eval", String::class.java)
            val call = engineClass.getMethod("call", String::class.java, Array<Any?>::class.java)

            val e1 = engineClass.getConstructor().newInstance()
            // 0 = no call-depth limit: a real platform stack overflow
            engineClass.getMethod("setMaxCallDepth", Int::class.javaPrimitiveType).invoke(e1, 0)
            eval.invoke(e1, "function rec(n) { return [n].map(function (x) { return JSON.stringify({ toJSON: function () { return rec(x + 1); } }); })[0]; }")
            assertEquals("RangeError", jsErrorName(loader) { call.invoke(e1, "rec", arrayOf<Any?>(1)) })

            val e2 = engineClass.getConstructor().newInstance()
            assertEquals("TypeError", jsErrorName(loader) { eval.invoke(e2, "null.x") })
        }
    }

    private fun jsErrorName(loader: ClassLoader, block: () -> Unit): String? {
        val jsException = loader.loadClass("io.zenwave360.js.JsException")
        try {
            block()
        } catch (e: InvocationTargetException) {
            val t = e.targetException
            if (!jsException.isInstance(t)) throw AssertionError("expected JsException, got $t", t)
            return jsException.getMethod("getJsErrorName").invoke(t) as String?
        }
        throw AssertionError("expected a JS error")
    }
}
