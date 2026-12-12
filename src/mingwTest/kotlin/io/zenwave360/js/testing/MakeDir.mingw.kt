package io.zenwave360.js.testing

internal actual fun makeDir(path: String) {
    platform.posix.mkdir(path)
}
