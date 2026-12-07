package community.flock.dsl.language.analysis

import community.flock.dsl.language.schema.Keyword
import community.flock.dsl.language.schema.Parameter
import community.flock.dsl.language.schema.Schema
import community.flock.dsl.language.syntax.Call
import community.flock.dsl.language.syntax.Expression
import community.flock.dsl.language.syntax.NameReference
import community.flock.dsl.language.syntax.Script
import community.flock.dsl.language.syntax.Token
import community.flock.dsl.language.syntax.TokenKind

/** A keyword that may be written at a place in a script. It is [required] when the block it is offered in requires it. */
data class Suggestion(val keyword: Keyword, val required: Boolean) {
    val name: String get() = keyword.name
}

/**
 * A keyword that fits at a place in a script. [snippet] is what to write for it, in the snippet syntax of the
 * language server protocol: the name with its parentheses and its block, as far as they are not there yet, with a
 * tab stop `$1`, `$2` for each argument and `$0` in the block. It is [required] when the block it is offered in
 * requires it.
 */
class Proposal(val keyword: Keyword, val snippet: String, val required: Boolean = false)

/**
 * The keywords of a [schema] that may be written at a place in a script: at the top of the file the root keywords,
 * and in a block those of the block of its keyword. There are none in arguments, strings and comments, which are
 * free, and none in the block of something the schema does not know. Each tells whether its block requires it.
 */
class Completion(private val script: Script, private val schema: Schema) {
    /**
     * The keywords that fit at [offset], each with what to write for it. A keyword gets its parentheses, with
     * quotes for an argument that is a string, and its block:
     *
     * - `pkg("$1") {`, a line with `$0`, and `}` for a keyword with a string as argument and a block.
     * - `allow($1)` for a keyword of which the schema does not say what it takes, and `flat()` for one that takes
     *   nothing.
     * - `routes {`, a line with `$0`, and `}` for a keyword with a block and no arguments.
     *
     * What the script already has after the name is not written again: nothing but the name before a `(`, and no
     * block before a `{`.
     */
    fun proposals(offset: Int): List<Proposal> {
        val suggestions = at(offset).ifEmpty { return emptyList() }
        // What comes after the name that is written or changed at the cursor
        val word = script.tokens.firstOrNull { it.kind == TokenKind.Identifier && it.range.start <= offset && offset <= it.range.end }
        val next = script.tokens.firstOrNull { !it.kind.isComment && it !== word && it.range.start >= (word?.range?.end ?: offset) }
        // The arguments start on the line of the name; a block may start on the next
        val hasArguments = next?.kind == TokenKind.LeftParen && !next.lineBreakBefore
        val hasBlock = next?.kind == TokenKind.LeftBrace
        return suggestions.map { (keyword, required) ->
            val name = keyword.name.escaped()
            val block = if (keyword.block != null && !hasBlock) " {\n\t$0\n}" else ""
            // What has to be given gets a place; what may be left out is not written
            val needed = keyword.arguments?.filter { !it.optional }
            val snippet = when {
                hasArguments -> name
                // The parentheses of a keyword with a block are left out when it has nothing to put in them
                keyword.arguments == null -> if (keyword.block != null) name + block else "$name($1)"
                needed.isNullOrEmpty() -> when {
                    keyword.block != null -> name + block
                    keyword.arguments.isEmpty() -> "$name()"
                    else -> "$name($1)"
                }

                else -> name + needed.mapIndexed { index, parameter -> placeholder(index + 1, parameter) }.joinToString(", ", "(", ")") + block
            }
            Proposal(keyword, snippet, required)
        }
    }

    private fun placeholder(index: Int, parameter: Parameter): String {
        val enum = parameter.enum?.map { Parameter.written(it) }
        return when {
            // A choice has its values between commas and bars, so a value with one of those is typed
            enum != null -> if (enum.any { ',' in it || '|' in it || '$' in it || '}' in it || '\\' in it }) "$$index" else "\${$index|${enum.joinToString(",")}|}"
            parameter.ref != null -> "$$index"
            parameter.type == Keyword.STRING || parameter.type == Keyword.NAME -> "\"$$index\""
            parameter.type == Keyword.BOOLEAN -> "\${$index|true,false|}"
            else -> "$$index"
        }
    }

    /** In a snippet a `$`, a `}` and a `\` are written with a `\` before them. */
    private fun String.escaped(): String = replace(Regex("[\\\\$}]")) { "\\" + it.value }

    fun at(offset: Int): List<Suggestion> {
        if (script.tokens.any { it.isTextAround(offset) }) return emptyList()
        // After a dot comes a member, which is not a keyword
        val word = script.tokens.firstOrNull { it.kind == TokenKind.Identifier && it.range.start < offset && offset <= it.range.end }
        val before = script.tokens.lastOrNull { !it.kind.isComment && it.kind != TokenKind.EndOfFile && it.range.end <= (word?.range?.start ?: offset) }
        if (before?.kind == TokenKind.Dot) return emptyList()
        val place = place(script.statements, Place(schema.root, emptyList()), offset) ?: return emptyList()
        return place.allowed.mapNotNull { schema[it] }.map { Suggestion(it, it.name in place.required) }
    }

    /** Whether [offset] is in the text of a string or a comment. */
    private fun Token.isTextAround(offset: Int): Boolean = when (kind) {
        TokenKind.String, TokenKind.BlockComment -> range.start < offset && (offset < range.end || !terminated && offset == range.end)
        TokenKind.LineComment -> range.start < offset && offset <= range.end
        else -> false
    }

    /** The names that may stand in a block or at the top of the file, and those of them that have to. */
    private class Place(val allowed: List<String>, val required: List<String>)

    /** The place of [offset] in [statements], which are those of the place [here]; null when no keyword can stand there. */
    private fun place(statements: List<Expression>, here: Place?, offset: Int): Place? {
        for (statement in statements) {
            when (statement) {
                is Call -> {
                    val arguments = statement.arguments
                    if (arguments != null && arguments.range.start < offset && (offset < arguments.range.end || !arguments.closed && offset == arguments.range.end)) {
                        return null
                    }
                    val block = statement.lambda
                    // A block that is not closed yet runs on to wherever the cursor is
                    if (block != null && block.range.start < offset && (offset < block.range.end || !block.closed)) {
                        val keyword = schema[statement.name]
                        return place(block.statements, keyword?.block?.let { Place(it, keyword.required) }, offset)
                    }
                }

                is NameReference -> Unit
                // In a.b, a string, a number or a loose block there is no keyword to write
                else -> if (statement.range.start < offset && offset < statement.range.end) return null
            }
        }
        return here
    }
}
