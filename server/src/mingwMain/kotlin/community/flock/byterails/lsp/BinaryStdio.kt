package community.flock.byterails.lsp

import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.O_BINARY
import platform.posix._fileno
import platform.posix._setmode
import platform.posix.stdin
import platform.posix.stdout

@OptIn(ExperimentalForeignApi::class)
internal actual fun useBinaryStdio() {
    // In text mode Windows turns \n into \r\n, which breaks the Content-Length of every message
    _setmode(_fileno(stdin), O_BINARY)
    _setmode(_fileno(stdout), O_BINARY)
}
