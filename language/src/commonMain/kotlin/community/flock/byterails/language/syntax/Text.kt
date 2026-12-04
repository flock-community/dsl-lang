package community.flock.byterails.language.syntax

/** A piece of the source text, from [start] (inclusive) to [end] (exclusive), counted in UTF-16 code units. */
data class TextRange(val start: Int, val end: Int) {
    init {
        require(start in 0..end) { "Invalid range $start..$end" }
    }

    val length: Int get() = end - start

    fun isEmpty(): Boolean = start == end

    operator fun contains(offset: Int): Boolean = offset in start until end

    fun intersects(other: TextRange): Boolean = start < other.end && other.start < end

    fun cover(other: TextRange): TextRange = TextRange(minOf(start, other.start), maxOf(end, other.end))

    companion object {
        fun at(offset: Int, length: Int = 0): TextRange = TextRange(offset, offset + length)
    }
}

/** A position as the language server protocol counts it: zero-based line, and UTF-16 code units in that line. */
data class LineColumn(val line: Int, val column: Int) : Comparable<LineColumn> {
    override fun compareTo(other: LineColumn): Int = compareValuesBy(this, other, { it.line }, { it.column })
}

/** Converts between offsets in a text and line/column positions. A line ends at \n, \r\n or \r. */
class LineIndex(private val text: String) {
    private val lineStarts: IntArray = buildList {
        add(0)
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '\n' -> add(i + 1)
                '\r' -> {
                    if (i + 1 < text.length && text[i + 1] == '\n') i++
                    add(i + 1)
                }
            }
            i++
        }
    }.toIntArray()

    val lineCount: Int get() = lineStarts.size

    fun lineStart(line: Int): Int = lineStarts[line.coerceIn(0, lineStarts.size - 1)]

    /** The offset just after the last character of [line], before its line break. */
    fun lineEnd(line: Int): Int {
        if (line >= lineStarts.size - 1) return text.length
        var end = lineStarts[line + 1]
        if (end > 0 && text[end - 1] == '\n') end--
        if (end > lineStarts[line] && text[end - 1] == '\r') end--
        return end
    }

    fun position(offset: Int): LineColumn {
        val clamped = offset.coerceIn(0, text.length)
        var low = 0
        var high = lineStarts.size - 1
        while (low < high) {
            val mid = (low + high + 1) ushr 1
            if (lineStarts[mid] <= clamped) low = mid else high = mid - 1
        }
        return LineColumn(low, clamped - lineStarts[low])
    }

    /** The offset of a position; a column past the end of its line means the end of that line. */
    fun offset(position: LineColumn): Int {
        if (position.line < 0) return 0
        if (position.line >= lineStarts.size) return text.length
        val start = lineStarts[position.line]
        return (start + position.column.coerceAtLeast(0)).coerceAtMost(lineEnd(position.line))
    }
}
