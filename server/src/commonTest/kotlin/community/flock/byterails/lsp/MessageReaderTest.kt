package community.flock.byterails.lsp

import community.flock.byterails.lsp.jsonrpc.MessageReader
import community.flock.byterails.lsp.jsonrpc.ProtocolException
import community.flock.byterails.lsp.jsonrpc.frame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MessageReaderTest {
    private val first = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}"""
    private val second = """{"jsonrpc":"2.0","method":"textDocument/didOpen","params":{"text":"// é ✓ 😀"}}"""

    @Test
    fun messages_in_one_chunk() {
        assertEquals(listOf(first, second), MessageReader().feed(frame(first) + frame(second)))
    }

    @Test
    fun messages_byte_by_byte() {
        val reader = MessageReader()
        val bytes = frame(first) + frame(second)
        val messages = bytes.flatMap { reader.feed(byteArrayOf(it)) }
        assertEquals(listOf(first, second), messages)
    }

    @Test
    fun messages_in_odd_chunks() {
        val reader = MessageReader()
        val bytes = frame(first) + frame(second) + frame(first)
        val messages = bytes.toList().chunked(7).flatMap { reader.feed(it.toByteArray()) }
        assertEquals(listOf(first, second, first), messages)
    }

    @Test
    fun bytes_wanted_is_the_rest_of_the_body() {
        val reader = MessageReader()
        val bytes = frame(second)
        val headerLength = bytes.size - second.encodeToByteArray().size
        assertEquals(1, reader.bytesWanted())
        reader.feed(bytes, 0, headerLength + 3)
        assertEquals(bytes.size - headerLength - 3, reader.bytesWanted())
        assertEquals(listOf(second), reader.feed(bytes, headerLength + 3, bytes.size - headerLength - 3))
        assertEquals(1, reader.bytesWanted())
    }

    @Test
    fun other_headers_are_ignored() {
        val body = """{"jsonrpc":"2.0","method":"exit"}"""
        val message = "content-type: application/vscode-jsonrpc; charset=utf-8\r\ncontent-length: ${body.length}\r\n\r\n$body"
        assertEquals(listOf(body), MessageReader().feed(message.encodeToByteArray()))
    }

    @Test
    fun a_header_without_content_length_is_an_error() {
        assertFailsWith<ProtocolException> { MessageReader().feed("Content-Type: x\r\n\r\n{}".encodeToByteArray()) }
    }
}
