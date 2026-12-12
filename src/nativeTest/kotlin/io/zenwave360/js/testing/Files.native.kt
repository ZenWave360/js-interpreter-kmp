package io.zenwave360.js.testing

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.pointed
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.closedir
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.opendir
import platform.posix.readdir

@OptIn(ExperimentalForeignApi::class)
internal actual fun readTextFile(path: String): String {
    val f = fopen(path, "rb") ?: error("cannot open $path")
    try {
        val out = ArrayList<ByteArray>()
        var total = 0
        memScoped {
            val buf = allocArray<ByteVar>(65536)
            while (true) {
                val n = fread(buf, 1u, 65536u, f).toInt()
                if (n <= 0) break
                out.add(buf.readBytes(n))
                total += n
            }
        }
        val all = ByteArray(total)
        var pos = 0
        for (b in out) {
            b.copyInto(all, pos)
            pos += b.size
        }
        return all.decodeToString()
    } finally {
        fclose(f)
    }
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun fileExists(path: String): Boolean {
    val f = fopen(path, "rb")
    if (f != null) {
        fclose(f)
        return true
    }
    return isDirectory(path)
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun isDirectory(path: String): Boolean {
    val d = opendir(path) ?: return false
    closedir(d)
    return true
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun listFiles(path: String): List<String> {
    val d = opendir(path) ?: return emptyList()
    val names = ArrayList<String>()
    try {
        while (true) {
            val e = readdir(d) ?: break
            val name = e.pointed.d_name.toKString()
            if (name != "." && name != "..") names.add(name)
        }
    } finally {
        closedir(d)
    }
    return names.sorted()
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun writeTextFile(path: String, text: String) {
    val parent = path.substringBeforeLast('/', "")
    if (parent.isNotEmpty()) makeDirs(parent)
    val f = fopen(path, "wb") ?: error("cannot write $path")
    try {
        val bytes = text.encodeToByteArray()
        if (bytes.isNotEmpty()) bytes.usePinned { fwrite(it.addressOf(0), 1u, bytes.size.toULong(), f) }
    } finally {
        fclose(f)
    }
}

private fun makeDirs(path: String) {
    if (path.isEmpty() || isDirectory(path)) return
    makeDirs(path.substringBeforeLast('/', ""))
    makeDir(path)
}

/** posix `mkdir` differs per platform (mingw: no mode argument). */
internal expect fun makeDir(path: String)

internal actual val platformName: String = "native"
