package community.flock.dsl.language.analysis

import community.flock.dsl.language.schema.Keyword
import community.flock.dsl.language.schema.Parameter
import community.flock.dsl.language.schema.Schema
import community.flock.dsl.language.syntax.Call
import community.flock.dsl.language.syntax.Expression
import community.flock.dsl.language.syntax.NameReference
import community.flock.dsl.language.syntax.QualifiedExpression
import community.flock.dsl.language.syntax.Script
import community.flock.dsl.language.syntax.TextRange
import community.flock.dsl.language.syntax.TokenKind

enum class ValueKind { EnumMember, Boolean, Reference, Parameter }

/**
 * Something that fits in an argument: [text] is what to write for it, in the place of what is at [range]. [detail]
 * says what it is, such as the keyword of a statement, and [description] is what the schema says of it.
 */
data class ValueProposal(
    val label: String,
    val text: String,
    val range: TextRange,
    val kind: ValueKind,
    val detail: String? = null,
    val description: String? = null,
)

/**
 * What fits in an argument, by what the schema says the keyword takes there:
 *
 * - the values of an enum, and `true` and `false` for a boolean
 * - for a reference, the statements it may point at: by their name, or by their keyword when they have none. After
 *   a dot, what is in the block of the step before it and leads to one
 * - the names of the arguments that can be given by name and are not given yet
 *
 * Between quotes there are only the strings of an enum: a reference is written without quotes.
 */
class ArgumentCompletion(private val script: Script, private val schema: Schema, private val references: References) {
    fun at(offset: Int): List<ValueProposal> {
        val call = call(script.statements, offset) ?: return emptyList()
        val keyword = schema[call.name] ?: return emptyList()
        val parameters = keyword.arguments ?: return emptyList()
        val arguments = call.arguments?.arguments.orEmpty()

        // What is being written at the cursor, and what comes before it
        val typed = script.tokens.firstOrNull {
            when (it.kind) {
                TokenKind.Identifier -> it.range.start < offset && offset <= it.range.end
                TokenKind.String -> it.range.start < offset && (offset < it.range.end || !it.terminated)
                else -> false
            }
        }
        if (script.tokens.any { it.kind.isComment && it.range.start < offset && offset <= it.range.end && it !== typed }) return emptyList()
        val inString = typed?.kind == TokenKind.String
        val start = typed?.range?.start ?: offset
        val before = script.tokens.lastOrNull { !it.kind.isComment && it.kind != TokenKind.EndOfFile && it.range.end <= start } ?: return emptyList()
        val range = when {
            typed == null -> TextRange.at(offset)
            // Between the quotes
            inString -> {
                val quote = if (typed.raw) 3 else 1
                val from = minOf(typed.range.start + quote, typed.range.end)
                TextRange(from, maxOf(from, if (typed.terminated) typed.range.end - quote else typed.range.end))
            }

            else -> typed.range
        }

        return when (before.kind) {
            TokenKind.Dot -> {
                if (inString) return emptyList()
                val argument = arguments.firstOrNull { it.range.start <= before.range.start && before.range.end <= it.range.end } ?: return emptyList()
                val parameter = parameter(argument.name?.name, arguments.filter { it.name == null }.indexOf(argument), parameters)
                val allowed = parameter?.ref ?: return emptyList()
                val steps = steps(argument.value ?: return emptyList(), before.range.start) ?: return emptyList()
                members(references.targets(steps), allowed, range)
            }

            TokenKind.Equals -> {
                val index = script.tokens.indexOf(before)
                val name = script.tokens.getOrNull(index - 1)?.takeIf { it.kind == TokenKind.Identifier } ?: return emptyList()
                values(parameters.firstOrNull { it.name == name.value }, range, inString)
            }

            TokenKind.LeftParen, TokenKind.Comma -> {
                val position = arguments.count { it.name == null && it.range.end <= before.range.start }
                // What is given already: by name, or by its place
                val others = arguments.filter { it.range.end <= before.range.start || it.range.start > offset }
                val given = others.mapNotNull { it.name?.name } + parameters.take(others.count { it.name == null }).map { it.name }
                val positional = parameters.getOrNull(position)?.takeIf { it.name !in others.mapNotNull { other -> other.name?.name } }
                val names = if (inString) {
                    emptyList()
                } else {
                    parameters.filter { it.name !in given && it !== positional }.map {
                        ValueProposal(it.name, "${it.name} = ", range, ValueKind.Parameter, it.describe(), it.description)
                    }
                }
                values(positional, range, inString) + names
            }

            else -> emptyList()
        }
    }

    private fun parameter(name: String?, position: Int, parameters: List<Parameter>): Parameter? =
        if (name != null) parameters.firstOrNull { it.name == name } else parameters.getOrNull(position)

    /** The call of which the arguments are at [offset]: the statement, not a call in its arguments. */
    private fun call(statements: List<Expression>, offset: Int): Call? {
        for (statement in statements) {
            if (statement !is Call) continue
            val arguments = statement.arguments
            if (arguments != null && arguments.range.start < offset && (offset < arguments.range.end || !arguments.closed && onLine(arguments.range.end, offset))) {
                return statement
            }
            val block = statement.lambda
            if (block != null && block.range.start < offset && (offset < block.range.end || !block.closed)) {
                return call(block.statements, offset)
            }
        }
        return null
    }

    /** Whether nothing but spaces is between [from] and [to]: arguments that are not closed end with their line. */
    private fun onLine(from: Int, to: Int): Boolean = to >= from && script.text.substring(from, to).all { it == ' ' || it == '\t' }

    /** The names of a path up to [end], the dot the cursor is after. */
    private fun steps(value: Expression, end: Int): List<String>? = when (value) {
        is NameReference -> listOf(value.identifier.name).takeIf { value.range.end <= end }
        is QualifiedExpression -> {
            val receiver = steps(value.receiver, end)
            val selector = value.selector
            when {
                receiver == null -> null
                selector == null || selector.range.start >= end -> receiver
                else -> steps(selector, end)?.let { receiver + it }
            }
        }

        else -> null
    }

    private fun values(parameter: Parameter?, range: TextRange, inString: Boolean): List<ValueProposal> {
        parameter ?: return emptyList()
        val enum = parameter.enum
        val ref = parameter.ref
        return when {
            enum != null -> enum.mapNotNull { value ->
                when {
                    value is String && inString -> ValueProposal(value, value, range, ValueKind.EnumMember, parameter.name, parameter.description)
                    inString -> null
                    else -> Parameter.written(value).let { ValueProposal(it, it, range, ValueKind.EnumMember, parameter.name, parameter.description) }
                }
            }

            inString -> emptyList()
            ref != null -> first(ref, range)
            parameter.type == Keyword.BOOLEAN -> listOf("true", "false").map { ValueProposal(it, it, range, ValueKind.Boolean, parameter.name, parameter.description) }
            else -> emptyList()
        }
    }

    /** Where a path can start: every statement of one of the keywords [allowed], by the shortest path that means it alone. */
    private fun first(allowed: List<String>, range: TextRange): List<ValueProposal> =
        references.declarations.filter { it.keyword.name in allowed }.mapNotNull { declaration ->
            val path = generateSequence(declaration) { it.parent }.map { it.label }.toList()
            // The name alone, or with as much of what it stands in as is needed
            val shortest = (1..path.size).map { path.take(it).reversed() }.firstOrNull { references.resolve(it, allowed) === declaration }
                ?: return@mapNotNull null
            proposal(shortest, declaration, range)
        }.distinctBy { it.text }

    /** What is in the blocks of [parents] and is one of the keywords [allowed], or has one in its own block. */
    private fun members(parents: List<Declaration>, allowed: List<String>, range: TextRange): List<ValueProposal> =
        parents.flatMap { it.children }
            .filter { leads(it, allowed) }
            .map { proposal(listOf(it.label), it, range) }
            .distinctBy { it.text }

    private fun leads(declaration: Declaration, allowed: List<String>): Boolean =
        declaration.keyword.name in allowed || declaration.children.any { leads(it, allowed) }

    private fun proposal(path: List<String>, declaration: Declaration, range: TextRange): ValueProposal {
        val text = path.joinToString(".") { if (Keyword.isName(it) && it !in References.literals) it else "`$it`" }
        return ValueProposal(text, text, range, ValueKind.Reference, declaration.keyword.name, declaration.keyword.description)
    }
}
