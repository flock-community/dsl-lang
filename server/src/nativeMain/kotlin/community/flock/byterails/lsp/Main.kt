package community.flock.byterails.lsp

import community.flock.byterails.lsp.jsonrpc.MessageReader
import community.flock.byterails.lsp.jsonrpc.ProtocolException
import community.flock.byterails.lsp.jsonrpc.frame
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.posix.fflush
import platform.posix.fputs
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.stderr
import platform.posix.stdin
import platform.posix.stdout
import kotlin.system.exitProcess

/** Makes stdin and stdout pass bytes as they are, which on Windows they do not do by default. */
internal expect fun useBinaryStdio()

/** Runs the language server over stdin and stdout: `byterails-lsp`. */
@OptIn(ExperimentalForeignApi::class)
fun main() {
    useBinaryStdio()
    val server = ByterailsLanguageServer { message ->
        val bytes = frame(message)
        bytes.usePinned { fwrite(it.addressOf(0), 1.convert(), bytes.size.convert(), stdout) }
        fflush(stdout)
    }
    val reader = MessageReader()
    val buffer = ByteArray(64 * 1024)
    try {
        while (server.exitCode == null) {
            // fread waits until it has all it asks for, so ask for no more than the message being read needs
            val wanted = reader.bytesWanted().coerceAtMost(buffer.size)
            val read = buffer.usePinned { fread(it.addressOf(0), 1.convert(), wanted.convert(), stdin) }.toInt()
            if (read <= 0) break
            for (message in reader.feed(buffer, 0, read)) {
                server.receive(message)
                if (server.exitCode != null) break
            }
        }
    } catch (e: ProtocolException) {
        fputs("byterails-lsp: ${e.message}\n", stderr)
        exitProcess(1)
    }
    exitProcess(server.exitCode ?: 0)
}
