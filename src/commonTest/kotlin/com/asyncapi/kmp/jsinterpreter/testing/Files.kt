package com.asyncapi.kmp.jsinterpreter.testing

// Same pattern as asyncapi-modelina testing/Files.kt (JVM: java.io, JS: node:fs).

/** Reads a UTF-8 text file by absolute path. */
internal expect fun readTextFile(path: String): String

internal expect fun fileExists(path: String): Boolean

internal expect fun isDirectory(path: String): Boolean

/** Names of the entries of directory [path] (files and directories), sorted; empty if it does not exist. */
internal expect fun listFiles(path: String): List<String>

/** Writes [text] as UTF-8 to [path], creating parent directories. */
internal expect fun writeTextFile(path: String, text: String)

/** `jvm` or `js`. */
internal expect val platformName: String
