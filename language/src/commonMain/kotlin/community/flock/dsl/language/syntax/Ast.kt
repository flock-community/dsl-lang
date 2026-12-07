package community.flock.dsl.language.syntax

/** A parsed script: its statements, and every token including the comments, which the statements leave out. */
class Script(
    val text: String,
    val tokens: List<Token>,
    val statements: List<Expression>,
    val errors: List<SyntaxError>,
) {
    val comments: List<Token> get() = tokens.filter { it.kind.isComment }
}

data class SyntaxError(val range: TextRange, val message: String)

data class Identifier(val name: String, val range: TextRange)

sealed interface Expression {
    val range: TextRange
}

/**
 * `name(arguments) { lambda }`, where the arguments and the lambda can be left out. With neither it is a statement
 * that is only a name, such as `strict`; anywhere else a name on its own is a [NameReference].
 */
data class Call(
    val callee: Identifier,
    val arguments: ArgumentList?,
    val lambda: Block?,
    override val range: TextRange,
) : Expression {
    val name: String get() = callee.name
}

/** The arguments between parentheses; [closed] is false when the closing parenthesis is missing. */
data class ArgumentList(val range: TextRange, val arguments: List<Argument>, val closed: Boolean)

/** An argument, by position or by [name] (`name = value`); [value] is null when it is missing after the `=`. */
data class Argument(val name: Identifier?, val value: Expression?, val range: TextRange)

/** A block between braces: the lambda of a call. [closed] is false when the closing brace is missing. */
data class Block(override val range: TextRange, val statements: List<Expression>, val closed: Boolean) : Expression

data class StringLiteral(val token: Token) : Expression {
    override val range: TextRange get() = token.range
    val value: String get() = token.value
    val raw: Boolean get() = token.raw
    val terminated: Boolean get() = token.terminated

    /** Where the content is in the source: the literal without its quotes. */
    val contentRange: TextRange
        get() {
            val quote = if (raw) 3 else 1
            val start = minOf(range.start + quote, range.end)
            val end = if (terminated) range.end - quote else range.end
            return TextRange(start, maxOf(start, end))
        }

    /** Whether the content is written as is, without escapes or templates, so that each character is in the source. */
    val isVerbatim: Boolean get() = contentRange.length == value.length && '$' !in value
}

data class NumberLiteral(val token: Token) : Expression {
    override val range: TextRange get() = token.range
}

/**
 * A name on its own as a value, such as `true` or a constant. As a statement it is a [Call], but for `true`, `false`
 * and `null`. With an [index] after it, as in `route[0]` or `database["main"]`, it is one of several.
 */
data class NameReference(val identifier: Identifier, val index: Index? = null) : Expression {
    override val range: TextRange get() = index?.let { identifier.range.cover(it.range) } ?: identifier.range
}

/**
 * The `[0]` or `["main"]` after a name: which one it is, by its place or by its name. [value] is the number, and
 * [name] the string; both are null when there is neither, or the number is not a whole number. [valueRange] is where
 * the number or the string is written. [closed] is false when the closing bracket is missing.
 */
data class Index(val value: Int?, val valueRange: TextRange?, val range: TextRange, val closed: Boolean, val name: StringLiteral? = null)

/** `receiver.selector`; [selector] is null when the name after the dot is missing. */
data class QualifiedExpression(val receiver: Expression, val selector: Expression?, override val range: TextRange) :
    Expression

/** Visits [expressions] and everything nested in them, depth first, in source order. */
fun walk(expressions: List<Expression>, visit: (Expression) -> Unit) {
    expressions.forEach { walk(it, visit) }
}

fun walk(expression: Expression, visit: (Expression) -> Unit) {
    visit(expression)
    when (expression) {
        is Call -> {
            expression.arguments?.arguments?.forEach { argument -> argument.value?.let { walk(it, visit) } }
            expression.lambda?.let { walk(it, visit) }
        }

        is Block -> walk(expression.statements, visit)
        is QualifiedExpression -> {
            walk(expression.receiver, visit)
            expression.selector?.let { walk(it, visit) }
        }

        is StringLiteral, is NumberLiteral, is NameReference -> Unit
    }
}
