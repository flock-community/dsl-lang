package community.flock.byterails.language.analysis

import community.flock.byterails.language.syntax.Argument
import community.flock.byterails.language.syntax.Block
import community.flock.byterails.language.syntax.Call
import community.flock.byterails.language.syntax.Expression
import community.flock.byterails.language.syntax.NameReference
import community.flock.byterails.language.syntax.NumberLiteral
import community.flock.byterails.language.syntax.QualifiedExpression
import community.flock.byterails.language.syntax.Script
import community.flock.byterails.language.syntax.StringLiteral
import community.flock.byterails.language.syntax.TextRange

enum class HighlightType {
    Comment,
    String,
    Number,
    Keyword,
    Function,
    Macro,
    Namespace,
    Class,
    Parameter,
    Variable,
    Property,
}

enum class HighlightModifier {
    /** The name of a package that is declared here, in `pkg("...")`. */
    Declaration,

    /** A function of the byterails DSL. */
    DefaultLibrary,
}

data class Highlight(val range: TextRange, val type: HighlightType, val modifiers: Set<HighlightModifier> = emptySet())

/**
 * Says what each part of a script is, for semantic highlighting:
 * - `byterails`, `pkg` and `slice`, which give the rules their structure, are keywords
 * - presets and options without arguments, such as `kotlin()` and `flat()`, are macros
 * - rules such as `allow` and `exclusive` are functions, as is a call the DSL does not know
 * - in the name a rule or `pkg` takes, each package is a namespace and a class (it starts with a capital) a class;
 *   the quotes stay a string, and the name `pkg` declares gets the declaration modifier
 *
 * The highlights are sorted and do not overlap. A highlight may span lines (a block comment or a raw string).
 */
class Highlighter(private val script: Script) {
    private val highlights = mutableListOf<Highlight>()

    fun highlight(): List<Highlight> {
        script.comments.forEach { highlights += Highlight(it.range, HighlightType.Comment) }
        script.statements.forEach { expression(it) }
        return highlights.sortedBy { it.range.start }
    }

    private fun add(range: TextRange, type: HighlightType, modifiers: Set<HighlightModifier> = emptySet()) {
        if (!range.isEmpty()) highlights += Highlight(range, type, modifiers)
    }

    private fun expression(expression: Expression) {
        when (expression) {
            is Call -> call(expression)
            is Block -> expression.statements.forEach { expression(it) }
            is StringLiteral -> add(expression.range, HighlightType.String)
            is NumberLiteral -> add(expression.range, HighlightType.Number)
            is NameReference -> add(
                expression.range,
                if (expression.identifier.name in Vocabulary.literals) HighlightType.Keyword else HighlightType.Variable,
            )

            is QualifiedExpression -> {
                expression(expression.receiver)
                when (val selector = expression.selector) {
                    is NameReference -> add(selector.range, HighlightType.Property)
                    null -> Unit
                    else -> expression(selector)
                }
            }
        }
    }

    private fun call(call: Call) {
        val function = Vocabulary[call.name]
        when (function?.role) {
            FunctionRole.Root, FunctionRole.Block -> add(call.callee.range, HighlightType.Keyword, dsl)
            FunctionRole.Preset, FunctionRole.Option -> add(call.callee.range, HighlightType.Macro, dsl)
            FunctionRole.Rule -> add(call.callee.range, HighlightType.Function, dsl)
            null -> add(call.callee.range, HighlightType.Function)
        }
        call.arguments?.arguments?.forEach { argument(it, function) }
        call.lambda?.let { expression(it) }
    }

    private fun argument(argument: Argument, function: DslFunction?) {
        argument.name?.let { add(it.range, HighlightType.Parameter) }
        val value = argument.value ?: return
        if (value is StringLiteral && function?.parameters == Parameters.Name) {
            qualifiedName(value, if (function.declares) setOf(HighlightModifier.Declaration) else emptySet())
        } else {
            expression(value)
        }
    }

    /** Highlights the packages and classes in a string such as "org.slf4j.Logger", and its quotes as a string. */
    private fun qualifiedName(literal: StringLiteral, modifiers: Set<HighlightModifier>) {
        val content = literal.contentRange
        if (literal.raw || !literal.isVerbatim || QualifiedNames.problem(literal.value) != null) {
            add(literal.range, HighlightType.String)
            return
        }
        add(TextRange(literal.range.start, content.start), HighlightType.String)
        for (segment in QualifiedNames.segments(literal.value)) {
            val start = content.start + segment.offset
            val type = if (segment.isClass) HighlightType.Class else HighlightType.Namespace
            add(TextRange(start, start + segment.text.length), type, modifiers)
        }
        add(TextRange(content.end, literal.range.end), HighlightType.String)
    }

    private companion object {
        val dsl = setOf(HighlightModifier.DefaultLibrary)
    }
}
