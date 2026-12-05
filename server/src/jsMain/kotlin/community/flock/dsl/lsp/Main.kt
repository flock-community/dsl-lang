package community.flock.dsl.lsp

import community.flock.dsl.lsp.jsonrpc.MessageReader
import community.flock.dsl.lsp.jsonrpc.ProtocolException
import community.flock.dsl.lsp.jsonrpc.frame
import org.khronos.webgl.Int8Array
import org.khronos.webgl.Uint8Array

external val process: dynamic

/** Runs the language server over stdin and stdout: `node dsl-lsp.js`. */
fun main() {
    val server = DslLanguageServer { message ->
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
            console.error("dsl-lsp: ${e.message}")
            process.exit(1)
        }
    }
    process.stdin.on("end") { process.exit(server.exitCode ?: 0) }
}
