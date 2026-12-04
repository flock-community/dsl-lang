package community.flock.byterails.lsp

import community.flock.byterails.lsp.jsonrpc.MessageReader
import community.flock.byterails.lsp.jsonrpc.ProtocolException
import community.flock.byterails.lsp.jsonrpc.frame
import org.khronos.webgl.Int8Array
import org.khronos.webgl.Uint8Array

external val process: dynamic

/** Runs the language server over stdin and stdout: `node byterails-lsp.js`. */
fun main() {
    val server = ByterailsLanguageServer { message ->
        val bytes = frame(message).unsafeCast<Int8Array>()
        process.stdout.write(Uint8Array(bytes.buffer, bytes.byteOffset, bytes.length))
    }
    val reader = MessageReader()
    process.stdin.on("data") { chunk: dynamic ->
        // A Buffer is a Uint8Array, and a Kotlin ByteArray an Int8Array: view the same bytes as one
        val bytes = Int8Array(chunk.buffer, chunk.byteOffset, chunk.length).unsafeCast<ByteArray>()
        try {
            for (message in reader.feed(bytes)) {
                server.receive(message)
                server.exitCode?.let { process.exit(it) }
            }
        } catch (e: ProtocolException) {
            console.error("byterails-lsp: ${e.message}")
            process.exit(1)
        }
    }
    process.stdin.on("end") { process.exit(server.exitCode ?: 0) }
}
