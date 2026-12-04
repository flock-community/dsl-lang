package community.flock.byterails.lsp.jsonrpc

/** The stream of messages is broken: a header without a Content-Length, or one that is too long. */
class ProtocolException(message: String) : Exception(message)

/**
 * Reads the messages of the language server protocol from a stream of bytes, however it is cut into chunks.
 * A message is a header, an empty line, and then a JSON body of as many bytes as its Content-Length says:
 *
 * ```
 * Content-Length: 52\r\n
 * \r\n
 * {"jsonrpc":"2.0","method":"initialized","params":{}}
 * ```
 */
class MessageReader(private val maxContentLength: Int = 64 * 1024 * 1024) {
    private var buffer = ByteArray(8 * 1024)
    private var size = 0

    /** How far the header has been searched for the empty line that ends it. */
    private var scanned = 0

    /** Where the body starts, once its header is read; -1 while reading the header. */
    private var bodyStart = -1
    private var contentLength = 0

    /**
     * How many bytes to read at least to get further: the rest of the body, or one byte of the header. A platform
     * whose reads wait until they are complete reads no more than this, so it does not wait for the next message.
     */
    fun bytesWanted(): Int = if (bodyStart < 0) 1 else maxOf(1, bodyStart + contentLength - size)

    /** Adds [length] bytes from [bytes] and returns the bodies of the messages they complete. */
    fun feed(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): List<String> {
        ensureCapacity(size + length)
        bytes.copyInto(buffer, size, offset, offset + length)
        size += length

        val messages = mutableListOf<String>()
        var start = 0
        while (true) {
            if (bodyStart < 0) {
                val headerEnd = headerEnd(start) ?: break
                contentLength = contentLength(buffer.decodeToString(start, headerEnd))
                bodyStart = headerEnd + 4
            }
            val bodyEnd = bodyStart + contentLength
            if (size < bodyEnd) break
            messages += buffer.decodeToString(bodyStart, bodyEnd)
            start = bodyEnd
            scanned = bodyEnd
            bodyStart = -1
        }
        discard(start)
        return messages
    }

    private fun headerEnd(start: Int): Int? {
        var i = maxOf(start, scanned - 3)
        while (i + 3 < size) {
            if (buffer[i] == CR && buffer[i + 1] == LF && buffer[i + 2] == CR && buffer[i + 3] == LF) return i
            i++
        }
        scanned = size
        return null
    }

    private fun contentLength(header: String): Int {
        val value = header.split("\r\n")
            .map { it.substringBefore(':').trim() to it.substringAfter(':', "").trim() }
            .firstOrNull { (name, _) -> name.equals("Content-Length", ignoreCase = true) }
            ?.second
            ?: throw ProtocolException("A message header has no Content-Length: $header")
        val length = value.toIntOrNull()
        if (length == null || length < 0) throw ProtocolException("Invalid Content-Length: $value")
        if (length > maxContentLength) throw ProtocolException("A message of $length bytes is too long")
        return length
    }

    /** Drops the first [count] bytes, which are read. */
    private fun discard(count: Int) {
        if (count == 0) return
        buffer.copyInto(buffer, 0, count, size)
        size -= count
        scanned = maxOf(0, scanned - count)
        if (bodyStart >= 0) bodyStart -= count
    }

    private fun ensureCapacity(capacity: Int) {
        if (capacity > buffer.size) buffer = buffer.copyOf(maxOf(capacity, buffer.size * 2))
    }

    private companion object {
        const val CR: Byte = 13
        const val LF: Byte = 10
    }
}

/** A message as it is written to the stream: its header, and its body in UTF-8. */
fun frame(body: String): ByteArray {
    val bytes = body.encodeToByteArray()
    return "Content-Length: ${bytes.size}\r\n\r\n".encodeToByteArray() + bytes
}
