package community.flock.dsl.language.syntax

/**
 * Splits a script into tokens. A DSL script has the syntax of Kotlin, so the lexer follows the Kotlin rules for
 * what it can contain: line and (nested) block comments, string literals with escapes and templates, raw strings,
 * identifiers (also between backticks) and numbers. It never fails: what it does not know becomes an
 * [TokenKind.Unknown] token, and the list always ends with [TokenKind.EndOfFile].
 */
class Lexer(private val text: String) {
    private var offset = 0
    private var lineBreakBefore = false

    fun tokenize(): List<Token> = buildList {
        while (true) {
            skipWhitespace()
            if (offset >= text.length) {
                add(Token(TokenKind.EndOfFile, TextRange.at(text.length), "", lineBreakBefore))
                return@buildList
            }
            add(next())
            lineBreakBefore = false
        }
    }

    private fun skipWhitespace() {
        while (offset < text.length) {
            when (text[offset]) {
                '\n', '\r' -> lineBreakBefore = true
                ' ', '\t', '\u000C' -> Unit
                else -> return
            }
            offset++
        }
    }

    private fun next(): Token {
        val start = offset
        val c = text[offset]
        return when {
            c == '/' && peek(1) == '/' -> lineComment(start)
            c == '/' && peek(1) == '*' -> blockComment(start)
            c == '"' && peek(1) == '"' && peek(2) == '"' -> rawString(start)
            c == '"' -> string(start)
            c == '`' -> backtickIdentifier(start)
            c.isIdentifierStart() -> identifier(start)
            c.isAsciiDigit() -> number(start)
            else -> punctuation(start, c)
        }
    }

    private fun peek(ahead: Int): Char? = text.getOrNull(offset + ahead)

    private fun token(
        kind: TokenKind,
        start: Int,
        value: String? = null,
        terminated: Boolean = true,
        raw: Boolean = false,
    ): Token {
        val tokenText = text.substring(start, offset)
        return Token(kind, TextRange(start, offset), tokenText, lineBreakBefore, value ?: tokenText, terminated, raw)
    }

    private fun lineComment(start: Int): Token {
        while (offset < text.length && !text[offset].isLineBreak()) offset++
        return token(TokenKind.LineComment, start)
    }

    private fun blockComment(start: Int): Token {
        offset += 2
        var depth = 1
        while (offset < text.length) {
            when {
                text.startsWith("/*", offset) -> {
                    depth++
                    offset += 2
                }

                text.startsWith("*/", offset) -> {
                    offset += 2
                    if (--depth == 0) return token(TokenKind.BlockComment, start)
                }

                else -> offset++
            }
        }
        return token(TokenKind.BlockComment, start, terminated = false)
    }

    private fun rawString(start: Int): Token {
        offset += 3
        val end = text.indexOf("\"\"\"", offset)
        if (end < 0) {
            offset = text.length
            return token(TokenKind.String, start, text.substring(start + 3), terminated = false, raw = true)
        }
        // Kotlin closes a raw string with the last three of a run of quotes: """a"""" is the string a"
        var close = end
        while (text.getOrNull(close + 3) == '"') close++
        offset = close + 3
        return token(TokenKind.String, start, text.substring(start + 3, close), raw = true)
    }

    private fun string(start: Int): Token {
        offset++
        val value = StringBuilder()
        while (offset < text.length) {
            val c = text[offset]
            when {
                c == '"' -> {
                    offset++
                    return token(TokenKind.String, start, value.toString())
                }

                c.isLineBreak() -> break
                c == '\\' -> value.append(escape())
                c == '$' && peek(1) == '{' -> value.append(template())
                else -> {
                    value.append(c)
                    offset++
                }
            }
        }
        return token(TokenKind.String, start, value.toString(), terminated = false)
    }

    /** Reads an escape such as \n or A and returns what it stands for; an unknown escape is kept as written. */
    private fun escape(): String {
        val escaped = peek(1) ?: return "\\".also { offset++ }
        if (escaped.isLineBreak()) return "\\".also { offset++ }
        offset += 2
        return when (escaped) {
            't' -> "\t"
            'b' -> "\b"
            'n' -> "\n"
            'r' -> "\r"
            '\'', '"', '\\', '$' -> escaped.toString()
            'u' -> {
                val hex = text.substring(offset, minOf(offset + 4, text.length))
                if (hex.length == 4 && hex.all { it.isHexDigit() }) {
                    offset += 4
                    hex.toInt(16).toChar().toString()
                } else {
                    "\\u"
                }
            }

            else -> "\\$escaped"
        }
    }

    /** Skips a ${...} template up to its closing brace (or the end of the line) and returns it as written. */
    private fun template(): String {
        val start = offset
        offset += 2
        var depth = 1
        while (offset < text.length && !text[offset].isLineBreak()) {
            when (text[offset]) {
                '{' -> depth++
                '}' -> if (--depth == 0) {
                    offset++
                    break
                }

                '"' -> {
                    skipNestedString()
                    continue
                }
            }
            offset++
        }
        return text.substring(start, offset)
    }

    /** Skips a string in a template, such as the "}" in "${"}"}", so that its braces do not count. */
    private fun skipNestedString() {
        offset++
        while (offset < text.length && !text[offset].isLineBreak()) {
            when (text[offset]) {
                '"' -> {
                    offset++
                    return
                }

                '\\' -> offset += 2
                else -> offset++
            }
        }
        offset = minOf(offset, text.length)
    }

    private fun backtickIdentifier(start: Int): Token {
        offset++
        while (offset < text.length && text[offset] != '`' && !text[offset].isLineBreak()) offset++
        val name = text.substring(start + 1, offset)
        if (offset < text.length && text[offset] == '`') {
            offset++
            return token(TokenKind.Identifier, start, name)
        }
        return token(TokenKind.Identifier, start, name, terminated = false)
    }

    private fun identifier(start: Int): Token {
        while (offset < text.length && text[offset].isIdentifierPart()) offset++
        return token(TokenKind.Identifier, start)
    }

    private fun number(start: Int): Token {
        offset++
        while (offset < text.length) {
            val c = text[offset]
            when {
                c.isLetterOrDigit() || c == '_' -> offset++
                c == '.' && peek(1)?.isAsciiDigit() == true -> offset++
                else -> break
            }
        }
        return token(TokenKind.Number, start)
    }

    private fun punctuation(start: Int, c: Char): Token {
        val kind = when (c) {
            '(' -> TokenKind.LeftParen
            ')' -> TokenKind.RightParen
            '{' -> TokenKind.LeftBrace
            '}' -> TokenKind.RightBrace
            '[' -> TokenKind.LeftBracket
            ']' -> TokenKind.RightBracket
            ',' -> TokenKind.Comma
            '.' -> TokenKind.Dot
            '=' -> TokenKind.Equals
            ';' -> TokenKind.Semicolon
            else -> TokenKind.Unknown
        }
        offset += if (c.isHighSurrogate() && peek(1)?.isLowSurrogate() == true) 2 else 1
        return token(kind, start)
    }
}

internal fun Char.isLineBreak(): Boolean = this == '\n' || this == '\r'

private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'

private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

private fun Char.isIdentifierStart(): Boolean = isLetter() || this == '_'

private fun Char.isIdentifierPart(): Boolean = isLetterOrDigit() || this == '_'
