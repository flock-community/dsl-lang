package community.flock.dsl.language.analysis

import community.flock.dsl.language.schema.Keyword
import community.flock.dsl.language.schema.Schema
import community.flock.dsl.language.syntax.Call
import community.flock.dsl.language.syntax.Expression
import community.flock.dsl.language.syntax.NameReference
import community.flock.dsl.language.syntax.Script
import community.flock.dsl.language.syntax.Token
import community.flock.dsl.language.syntax.TokenKind

/**
 * The keywords of a [schema] that may be written at a place in a script: at the top of the file the root keywords,
 * and in a block those of the block of its keyword. There are none in arguments, strings and comments, which are
 * free, and none in the block of something the schema does not know.
 */
class Completion(private val script: Script, private val schema: Schema) {
    fun at(offset: Int): List<Keyword> {
        if (script.tokens.any { it.isTextAround(offset) }) return emptyList()
        // After a dot comes a member, which is not a keyword
        val word = script.tokens.firstOrNull { it.kind == TokenKind.Identifier && it.range.start < offset && offset <= it.range.end }
        val before = script.tokens.lastOrNull { !it.kind.isComment && it.kind != TokenKind.EndOfFile && it.range.end <= (word?.range?.start ?: offset) }
        if (before?.kind == TokenKind.Dot) return emptyList()
        return allowed(script.statements, schema.root, offset).orEmpty().mapNotNull { schema[it] }
    }

    /** Whether [offset] is in the text of a string or a comment. */
    private fun Token.isTextAround(offset: Int): Boolean = when (kind) {
        TokenKind.String, TokenKind.BlockComment -> range.start < offset && (offset < range.end || !terminated && offset == range.end)
        TokenKind.LineComment -> range.start < offset && offset <= range.end
        else -> false
    }

    /** The names allowed at [offset] in [statements], of which [allowed] may stand; null when there are none. */
    private fun allowed(statements: List<Expression>, allowed: List<String>?, offset: Int): List<String>? {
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
                        return allowed(block.statements, schema[statement.name]?.block, offset)
                    }
                }

                is NameReference -> Unit
                // In a.b, a string, a number or a loose block there is no keyword to write
                else -> if (statement.range.start < offset && offset < statement.range.end) return null
            }
        }
        return allowed
    }
}
