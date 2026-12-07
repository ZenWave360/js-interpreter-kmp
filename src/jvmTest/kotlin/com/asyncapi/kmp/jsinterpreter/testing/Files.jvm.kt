package com.asyncapi.kmp.jsinterpreter.testing

import java.io.File

internal actual fun readTextFile(path: String): String = File(path).readText(Charsets.UTF_8)

internal actual fun fileExists(path: String): Boolean = File(path).exists()

internal actual fun isDirectory(path: String): Boolean = File(path).isDirectory

internal actual fun listFiles(path: String): List<String> = File(path).list()?.sorted() ?: emptyList()

internal actual fun writeTextFile(path: String, text: String) {
    val f = File(path)
    f.parentFile?.mkdirs()
    f.writeText(text, Charsets.UTF_8)
}

internal actual val platformName: String = "jvm"
