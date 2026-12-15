package io.zenwave360.js.testing

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
internal actual fun makeDir(path: String) {
    platform.posix.mkdir(path, 0x1ffu)
}
