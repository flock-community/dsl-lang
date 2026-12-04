package community.flock.byterails.language

import community.flock.byterails.language.syntax.Lexer
import community.flock.byterails.language.syntax.TokenKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LexerTest {
    private fun kinds(text: String) = Lexer(text).tokenize().map { it.kind }

    @Test
    fun call_with_string_argument_and_lambda() {
        assertEquals(
            listOf(
                TokenKind.Identifier, TokenKind.LeftParen, TokenKind.String, TokenKind.RightParen,
                TokenKind.LeftBrace, TokenKind.RightBrace, TokenKind.EndOfFile,
            ),
            kinds("pkg(\"api\") { }"),
        )
    }

    @Test
    fun comments() {
        val tokens = Lexer("// line\nallow() /* block /* nested */ still */ x").tokenize()
        assertEquals(TokenKind.LineComment, tokens[0].kind)
        assertEquals("// line", tokens[0].text)
        assertEquals(TokenKind.BlockComment, tokens[4].kind)
        assertEquals("/* block /* nested */ still */", tokens[4].text)
        assertEquals("x", tokens[5].text)
    }

    @Test
    fun unterminated_block_comment_runs_to_the_end() {
        val token = Lexer("/* open").tokenize().first()
        assertEquals(TokenKind.BlockComment, token.kind)
        assertFalse(token.terminated)
    }

    @Test
    fun string_escapes_are_resolved() {
        val token = Lexer("\"a\\\"b\\n\\u0041\\$\"").tokenize().first()
        assertEquals("a\"b\nA$", token.value)
        assertTrue(token.terminated)
    }

    @Test
    fun a_string_ends_at_the_end_of_the_line() {
        val tokens = Lexer("allow(\"org.slf4j\nflat()").tokenize()
        val string = tokens[2]
        assertEquals(TokenKind.String, string.kind)
        assertEquals("\"org.slf4j", string.text)
        assertFalse(string.terminated)
        assertEquals("flat", tokens[3].text)
        assertTrue(tokens[3].lineBreakBefore)
    }

    @Test
    fun raw_string_spans_lines() {
        val token = Lexer("\"\"\"a\n\"b\"\"\"\"").tokenize().first()
        assertTrue(token.raw)
        assertEquals("a\n\"b\"", token.value)
    }

    @Test
    fun string_template_with_quotes_inside() {
        val tokens = Lexer("\"\${\"}\"}\" x").tokenize()
        assertEquals(TokenKind.String, tokens[0].kind)
        assertEquals("x", tokens[1].text)
    }

    @Test
    fun backtick_identifier() {
        val token = Lexer("`odd name`").tokenize().first()
        assertEquals(TokenKind.Identifier, token.kind)
        assertEquals("odd name", token.value)
    }

    @Test
    fun line_breaks_are_remembered() {
        val tokens = Lexer("a b\r\nc\rd").tokenize()
        assertEquals(listOf(false, false, true, true, false), tokens.map { it.lineBreakBefore })
    }

    @Test
    fun unknown_characters_and_numbers() {
        assertEquals(
            listOf(TokenKind.Number, TokenKind.Unknown, TokenKind.Number, TokenKind.Unknown, TokenKind.EndOfFile),
            kinds("1.5 + 0x1F 😀"),
        )
    }
}
