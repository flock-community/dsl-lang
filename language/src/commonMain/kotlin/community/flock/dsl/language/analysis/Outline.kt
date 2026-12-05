package community.flock.dsl.language.analysis

import community.flock.dsl.language.syntax.Block
import community.flock.dsl.language.syntax.Call
import community.flock.dsl.language.syntax.Expression
import community.flock.dsl.language.syntax.Script
import community.flock.dsl.language.syntax.StringLiteral
import community.flock.dsl.language.syntax.TextRange

enum class SymbolKind { Module, Namespace, Package, Function, Property }

/**
 * An entry of the outline of a script. [range] is all of it, [selectionRange] the name to show when it is picked.
 */
data class OutlineSymbol(
    val name: String,
    val detail: String?,
    val kind: SymbolKind,
    val range: TextRange,
    val selectionRange: TextRange,
    val children: List<OutlineSymbol> = emptyList(),
)

/**
 * The outline of a script: every call, with the calls in its block under it.
 * - A call with a single string argument, such as `pkg("api") { }` or `allow("org.slf4j")`, is shown by that
 *   string, with the name of the call as its detail. With a block it is a package, without one a property.
 * - Any other call is shown by its name: with a block it is a module at the top of the script and a namespace
 *   in another block, and without one a function, shown as it is written: `flat()` or `flat`.
 */
class Outline(private val script: Script) {
    fun symbols(): List<OutlineSymbol> = symbols(script.statements, topLevel = true)

    private fun symbols(statements: List<Expression>, topLevel: Boolean): List<OutlineSymbol> = statements.flatMap { statement ->
        when (statement) {
            is Call -> listOf(symbol(statement, topLevel))
            is Block -> symbols(statement.statements, topLevel)
            else -> emptyList()
        }
    }

    private fun symbol(call: Call, topLevel: Boolean): OutlineSymbol {
        val children = call.lambda?.let { symbols(it.statements, topLevel = false) }.orEmpty()
        val argument = call.arguments?.arguments?.singleOrNull()?.takeIf { it.name == null }?.value as? StringLiteral
        if (argument != null) {
            val kind = if (call.lambda != null) SymbolKind.Package else SymbolKind.Property
            return OutlineSymbol(argument.value.ifBlank { "\"\"" }, call.name, kind, call.range, argument.range.within(call.range), children)
        }
        val kind = when {
            call.lambda == null -> SymbolKind.Function
            topLevel -> SymbolKind.Module
            else -> SymbolKind.Namespace
        }
        // As it is written: `flat()` with its parentheses, `flat` without
        val name = if (call.lambda == null && call.arguments != null) "${call.name}()" else call.name
        return OutlineSymbol(name, null, kind, call.range, call.callee.range, children)
    }

    private fun TextRange.within(outer: TextRange): TextRange =
        if (start >= outer.start && end <= outer.end) this else outer
}
