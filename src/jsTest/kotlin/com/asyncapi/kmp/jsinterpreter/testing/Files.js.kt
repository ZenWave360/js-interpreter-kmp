package com.asyncapi.kmp.jsinterpreter.testing

@JsModule("node:fs")
private external object NodeFs {
    fun readFileSync(path: String, encoding: String): String
    fun writeFileSync(path: String, data: String, encoding: String)
    fun existsSync(path: String): Boolean
    fun readdirSync(path: String): Array<String>
    fun statSync(path: String): dynamic
    fun mkdirSync(path: String, options: dynamic)
}

@JsModule("node:path")
private external object NodePath {
    fun dirname(path: String): String
}

internal actual fun readTextFile(path: String): String = NodeFs.readFileSync(path, "utf8")

internal actual fun fileExists(path: String): Boolean = NodeFs.existsSync(path)

internal actual fun isDirectory(path: String): Boolean =
    NodeFs.existsSync(path) && (NodeFs.statSync(path).isDirectory() as Boolean)

internal actual fun listFiles(path: String): List<String> =
    if (NodeFs.existsSync(path)) NodeFs.readdirSync(path).sorted() else emptyList()

internal actual fun writeTextFile(path: String, text: String) {
    val options: dynamic = js("({})")
    options.recursive = true
    NodeFs.mkdirSync(NodePath.dirname(path), options)
    NodeFs.writeFileSync(path, text, "utf8")
}

internal actual val platformName: String = "js"
