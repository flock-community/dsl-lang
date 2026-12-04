package community.flock.byterails.language

import community.flock.byterails.language.syntax.LineColumn
import community.flock.byterails.language.syntax.LineIndex
import kotlin.test.Test
import kotlin.test.assertEquals

class LineIndexTest {
    private val text = "ab\r\ncd\n\ne\rf"
    private val lines = LineIndex(text)

    @Test
    fun positions() {
        assertEquals(5, lines.lineCount)
        assertEquals(LineColumn(0, 2), lines.position(2))
        assertEquals(LineColumn(1, 0), lines.position(4))
        assertEquals(LineColumn(3, 1), lines.position(9))
        assertEquals(LineColumn(4, 1), lines.position(text.length))
    }

    @Test
    fun offsets() {
        assertEquals(5, lines.offset(LineColumn(1, 1)))
        // A column past the end of a line is the end of that line
        assertEquals(2, lines.offset(LineColumn(0, 10)))
        assertEquals(text.length, lines.offset(LineColumn(9, 0)))
        assertEquals(2, lines.lineEnd(0))
        assertEquals(7, lines.lineStart(2))
    }

    @Test
    fun columns_count_utf16_code_units() {
        val emoji = LineIndex("😀x")
        assertEquals(LineColumn(0, 2), emoji.position(2))
    }
}
