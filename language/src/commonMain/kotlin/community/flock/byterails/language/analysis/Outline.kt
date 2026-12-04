package community.flock.byterails.language.analysis

import community.flock.byterails.language.syntax.Block
import community.flock.byterails.language.syntax.Call
import community.flock.byterails.language.syntax.Expression
import community.flock.byterails.language.syntax.Script
import community.flock.byterails.language.syntax.StringLiteral
import community.flock.byterails.language.syntax.TextRange

enum class SymbolKind { Module, Namespace, Package, Function, Property, Object }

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
 * The outline of a script: `byterails`, `slice` and each `pkg` with what is in it. A rule is shown by the name
 * it is about, with the rule (allow, exclusive, exported) as its detail.
 */
class Outline(private val script: Script) {
    fun symbols(): List<OutlineSymbol> = symbols(script.statements)

    private fun symbols(statements: List<Expression>): List<OutlineSymbol> = statements.flatMap { statement ->
        when (statement) {
            is Call -> listOf(symbol(statement))
            is Block -> symbols(statement.statements)
            else -> emptyList()
        }
    }

    private fun symbol(call: Call): OutlineSymbol {
        val function = Vocabulary[call.name]
        val children = call.lambda?.let { symbols(it.statements) }.orEmpty()
        val argument = call.arguments?.arguments?.singleOrNull()?.value as? StringLiteral
        if (function?.parameters == Parameters.Name && argument != null) {
            val kind = if (function.declares) SymbolKind.Package else SymbolKind.Property
            return OutlineSymbol(argument.value.ifBlank { "\"\"" }, call.name, kind, call.range, argument.range.within(call.range), children)
        }
        val kind = when (function?.role) {
            FunctionRole.Root -> SymbolKind.Module
            FunctionRole.Block -> SymbolKind.Namespace
            FunctionRole.Preset, FunctionRole.Option, FunctionRole.Rule -> SymbolKind.Function
            null -> if (call.lambda != null) SymbolKind.Object else SymbolKind.Function
        }
        val name = if (call.lambda == null) "${call.name}()" else call.name
        return OutlineSymbol(name, null, kind, call.range, call.callee.range, children)
    }

    private fun TextRange.within(outer: TextRange): TextRange =
        if (start >= outer.start && end <= outer.end) this else outer
}
