package community.flock.dsl.lsp

import java.io.File
import java.io.IOException

internal actual fun readFile(path: String): String? = try {
    File(path).takeIf { it.isFile }?.readText()
} catch (e: IOException) {
    null
} catch (e: SecurityException) {
    null
}
