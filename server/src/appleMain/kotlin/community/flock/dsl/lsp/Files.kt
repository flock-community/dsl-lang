package community.flock.dsl.lsp

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.FILE
import platform.posix.fopen

@OptIn(ExperimentalForeignApi::class)
internal actual fun openToRead(path: String): CPointer<FILE>? = fopen(path, "rb")
