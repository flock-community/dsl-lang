package community.flock.dsl.language.analysis

import community.flock.dsl.language.syntax.Argument
import community.flock.dsl.language.syntax.Block
import community.flock.dsl.language.syntax.Call
import community.flock.dsl.language.syntax.Expression
import community.flock.dsl.language.syntax.NameReference
import community.flock.dsl.language.syntax.NumberLiteral
import community.flock.dsl.language.syntax.QualifiedExpression
import community.flock.dsl.language.syntax.Script
import community.flock.dsl.language.syntax.StringLiteral
import community.flock.dsl.language.syntax.TextRange

enum class HighlightType {
    Comment,
    String,
    Number,
    Keyword,
    Function,
    Namespace,
    Class,
    Parameter,
    Variable,
    Property,
    EnumMember,
}

data class Highlight(val range: TextRange, val type: HighlightType)

/**
 * Says what each part of a script is, for semantic highlighting. It goes by the shape of the script, not by the
 * names in it, so it works for any DSL:
 * - a call with a block, such as `rules { }` or `pkg("api") { }`, is a keyword: it gives the script its structure
 * - any other call, such as `allow("org.slf4j")`, `flat()` or `flat` without its parentheses, is a function
 * - the name of a named argument is a parameter; `true`, `false` and `null` are keywords; any other name is a
 *   variable, or a property after a dot
 * - in a string that holds a dotted name, such as "org.slf4j.Logger", each part is a namespace, or a class when it
 *   starts with a capital; the quotes stay a string
 *
 * With the [References] of a schema, a value of an enum is an enum member, whatever it is written as.
 *
 * The highlights are sorted and do not overlap. A highlight may span lines (a block comment or a raw string).
 */
class Highlighter(private val script: Script, references: References? = null) {
    private val enumValues: Set<TextRange> = references?.enumValues.orEmpty().toSet()
    private val highlights = mutableListOf<Highlight>()

    fun highlight(): List<Highlight> {
        script.comments.forEach { highlights += Highlight(it.range, HighlightType.Comment) }
        script.statements.forEach { expression(it) }
        return highlights.sortedBy { it.range.start }
    }

    private fun add(range: TextRange, type: HighlightType) {
        if (!range.isEmpty()) highlights += Highlight(range, type)
    }

    private fun expression(expression: Expression) {
        if (expression.range in enumValues) return add(expression.range, HighlightType.EnumMember)
        when (expression) {
            is Call -> call(expression)
            is Block -> expression.statements.forEach { expression(it) }
            is StringLiteral -> string(expression)
            is NumberLiteral -> add(expression.range, HighlightType.Number)
            is NameReference -> name(expression, if (expression.identifier.name in literals) HighlightType.Keyword else HighlightType.Variable)

            is QualifiedExpression -> {
                expression(expression.receiver)
                when (val selector = expression.selector) {
                    is NameReference -> name(selector, HighlightType.Property)
                    null -> Unit
                    else -> expression(selector)
                }
            }
        }
    }

    /** A name, and what is between its brackets when it has those: the number of `route[0]`, the string of `database["main"]`. */
    private fun name(name: NameReference, type: HighlightType) {
        add(name.identifier.range, type)
        val index = name.index ?: return
        index.valueRange?.let { add(it, if (index.name != null) HighlightType.String else HighlightType.Number) }
    }

    private fun call(call: Call) {
        add(call.callee.range, if (call.lambda != null) HighlightType.Keyword else HighlightType.Function)
        call.arguments?.arguments?.forEach { argument(it) }
        call.lambda?.let { expression(it) }
    }

    private fun argument(argument: Argument) {
        argument.name?.let { add(it.range, HighlightType.Parameter) }
        argument.value?.let { expression(it) }
    }

    /** A string, or the packages and classes of a dotted name such as "org.slf4j.Logger" between its quotes. */
    private fun string(literal: StringLiteral) {
        val content = literal.contentRange
        if (literal.raw || !literal.isVerbatim || !QualifiedNames.isQualifiedName(literal.value)) {
            add(literal.range, HighlightType.String)
            return
        }
        add(TextRange(literal.range.start, content.start), HighlightType.String)
        for (segment in QualifiedNames.segments(literal.value)) {
            val start = content.start + segment.offset
            add(TextRange(start, start + segment.text.length), if (segment.isClass) HighlightType.Class else HighlightType.Namespace)
        }
        add(TextRange(content.end, literal.range.end), HighlightType.String)
    }

    private companion object {
        /** Kotlin literals that read as a name. */
        val literals = setOf("true", "false", "null")
    }
}
