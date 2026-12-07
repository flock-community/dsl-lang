package community.flock.dsl.language

import community.flock.dsl.language.analysis.Checker
import community.flock.dsl.language.analysis.Severity
import community.flock.dsl.language.schema.Schema
import community.flock.dsl.language.syntax.Block
import community.flock.dsl.language.syntax.Call
import community.flock.dsl.language.syntax.Expression
import community.flock.dsl.language.syntax.LineIndex
import community.flock.dsl.language.syntax.NameReference
import community.flock.dsl.language.syntax.NumberLiteral
import community.flock.dsl.language.syntax.Parser
import community.flock.dsl.language.syntax.QualifiedExpression
import community.flock.dsl.language.syntax.StringLiteral
import community.flock.dsl.language.syntax.TextRange
import community.flock.dsl.language.syntax.TokenKind
import kotlin.jvm.JvmSynthetic

/**
 * Parses the text of a script. It never fails: see [DslFile.problems]. With a [schema] of the DSL the script is
 * checked against it as well, as the language server does: a statement that is not a keyword of the schema, or
 * that stands where the schema does not allow it, is one of the problems. From Java, use `Dsl.parse`.
 */
@JvmSynthetic
fun parseDsl(text: String, schema: Schema? = null): DslFile = Reader(text, schema).file()

private class Reader(private val text: String, private val schema: Schema?) {
    private val lines = LineIndex(text)

    fun file(): DslFile {
        val script = Parser(text).parse()
        return DslFile(
            text = text,
            statements = script.statements.map(::value),
            comments = script.comments.map { token ->
                val block = token.kind == TokenKind.BlockComment
                val content = if (block) token.text.removePrefix("/*").removeSuffix("*/") else token.text.removePrefix("//")
                DslComment(content.trim(), block, range(token.range), token.text)
            },
            problems = Checker(script, schema).check().map { DslProblem(it.message, severity(it.severity), range(it.range), it.code) },
        )
    }

    private fun value(expression: Expression): DslValue {
        val range = range(expression.range)
        val source = source(expression.range)
        return when (expression) {
            is StringLiteral -> DslString(expression.value, expression.raw, range, source)
            is NumberLiteral -> DslNumber(range, source)
            // `true` between backticks is a name, so this goes by how it is written
            is NameReference -> when (source) {
                "true" -> DslBoolean(true, range, source)
                "false" -> DslBoolean(false, range, source)
                "null" -> DslNull(range, source)
                else -> DslName(expression.identifier.name, range, source, expression.index?.value, expression.index?.name?.value)
            }

            // A missing name after the dot is one of the problems; what is before it is still a value
            is QualifiedExpression -> when (val selector = expression.selector) {
                null -> value(expression.receiver)
                else -> DslQualified(value(expression.receiver), value(selector), range, source)
            }

            is Call -> DslCall(
                name = expression.name,
                // Likewise an argument with a name and no value: there is nothing to give for it
                arguments = expression.arguments?.arguments.orEmpty().mapNotNull { argument ->
                    argument.value?.let { DslArgument(argument.name?.name, value(it), range(argument.range)) }
                },
                block = expression.lambda?.let(::block),
                range = range,
                source = source,
            )

            is Block -> block(expression)
        }
    }

    private fun block(block: Block): DslBlock = DslBlock(block.statements.map(::value), range(block.range), source(block.range))

    private fun source(range: TextRange): String = text.substring(range.start, range.end)

    private fun range(range: TextRange): DslRange = DslRange(position(range.start), position(range.end))

    private fun position(offset: Int): DslPosition {
        val position = lines.position(offset)
        return DslPosition(offset, position.line + 1, position.column + 1)
    }

    private fun severity(severity: Severity): DslSeverity = when (severity) {
        Severity.Error -> DslSeverity.ERROR
        Severity.Warning -> DslSeverity.WARNING
        Severity.Information -> DslSeverity.INFORMATION
        Severity.Hint -> DslSeverity.HINT
    }
}
