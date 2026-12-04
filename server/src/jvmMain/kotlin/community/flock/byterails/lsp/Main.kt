package community.flock.byterails.lsp

import community.flock.byterails.lsp.jsonrpc.MessageReader
import community.flock.byterails.lsp.jsonrpc.ProtocolException
import community.flock.byterails.lsp.jsonrpc.frame
import java.io.FileDescriptor
import java.io.FileOutputStream
import kotlin.system.exitProcess

/** Runs the language server over stdin and stdout: `java -jar byterails-lsp.jar`. */
fun main() {
    val output = FileOutputStream(FileDescriptor.out)
    // stdout carries the protocol: whatever else prints goes to stderr instead
    System.setOut(System.err)
    val server = ByterailsLanguageServer { message -> output.write(frame(message)) }
    val reader = MessageReader()
    val buffer = ByteArray(64 * 1024)
    try {
        while (server.exitCode == null) {
            val read = System.`in`.read(buffer)
            if (read < 0) break
            for (message in reader.feed(buffer, 0, read)) {
                server.receive(message)
                if (server.exitCode != null) break
            }
        }
    } catch (e: ProtocolException) {
        System.err.println("byterails-lsp: ${e.message}")
        exitProcess(1)
    }
    exitProcess(server.exitCode ?: 0)
}
