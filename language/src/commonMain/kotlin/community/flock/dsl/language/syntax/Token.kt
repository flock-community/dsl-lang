package community.flock.dsl.language.syntax

enum class TokenKind {
    Identifier,
    String,
    Number,
    LeftParen,
    RightParen,
    LeftBrace,
    RightBrace,
    LeftBracket,
    RightBracket,
    Comma,
    Dot,
    Equals,
    Semicolon,
    LineComment,
    BlockComment,

    /** A character the DSL has no use for. */
    Unknown,
    EndOfFile,
    ;

    val isComment: Boolean get() = this == LineComment || this == BlockComment
}

/**
 * A token of the source. [lineBreakBefore] tells whether a line break separates it from the token before it,
 * which ends a statement in Kotlin script. For a string, [value] is its content with the escapes resolved; for
 * an identifier, its name without backticks. A string, a block comment and a backtick identifier can be cut off
 * by the end of the line or the file: then [terminated] is false.
 */
data class Token(
    val kind: TokenKind,
    val range: TextRange,
    val text: String,
    val lineBreakBefore: Boolean,
    val value: String = text,
    val terminated: Boolean = true,
    val raw: Boolean = false,
)
