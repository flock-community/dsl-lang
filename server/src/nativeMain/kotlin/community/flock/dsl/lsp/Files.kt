package community.flock.dsl.lsp

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.posix.FILE
import platform.posix.fclose
import platform.posix.fread

/** Opens the file at [path] to read its bytes, or gives null when that cannot be done. */
@OptIn(ExperimentalForeignApi::class)
internal expect fun openToRead(path: String): CPointer<FILE>?

@OptIn(ExperimentalForeignApi::class)
internal actual fun readFile(path: String): String? {
    val file = openToRead(path) ?: return null
    try {
        var bytes = ByteArray(0)
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = buffer.usePinned { fread(it.addressOf(0), 1.convert(), buffer.size.convert(), file) }.toInt()
            if (read <= 0) break
            bytes += buffer.copyOf(read)
        }
        return bytes.decodeToString()
    } finally {
        fclose(file)
    }
}
