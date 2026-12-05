package community.flock.dsl.lsp

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.wcstr
import platform.posix.FILE
import platform.posix._wfopen

/** The wide variant, as fopen reads a path in the code page of the machine and not as Unicode. */
@OptIn(ExperimentalForeignApi::class)
internal actual fun openToRead(path: String): CPointer<FILE>? = _wfopen(path.wcstr, "rb".wcstr)
