package community.flock.dsl.language.analysis

import community.flock.dsl.language.schema.Schema
import community.flock.dsl.language.syntax.Block
import community.flock.dsl.language.syntax.Call
import community.flock.dsl.language.syntax.Expression
import community.flock.dsl.language.syntax.Identifier
import community.flock.dsl.language.syntax.NameReference
import community.flock.dsl.language.syntax.Script
import community.flock.dsl.language.syntax.TextRange

enum class Severity { Error, Warning, Information, Hint }

/** A problem in a script. [code] tells what kind of problem it is. */
data class Problem(
    val range: TextRange,
    val severity: Severity,
    val message: String,
    val code: String,
)

/**
 * Finds the problems of a script: its syntax errors, such as a missing `)`, `}` or `"`, and with a [schema] also
 * the statements the schema does not allow. A statement is a call at the top of the file or in a block: it has to
 * be a keyword of the schema, in a place where the schema allows it, with the keywords it requires in its block and no more than one
 * of those it takes once.
 * The arguments of a keyword are checked against what the schema says it takes: see [References]. Those of a
 * keyword of which the schema does not say are free.
 * Without a schema it checks the syntax only: which functions there are is up to each DSL.
 */
class Checker(private val script: Script, private val schema: Schema? = null, private val references: References? = null) {
    private val problems = mutableListOf<Problem>()

    fun check(): List<Problem> {
        problems.clear()
        script.errors.mapTo(problems) { Problem(it.range, Severity.Error, it.message, SYNTAX) }
        if (schema != null) {
            check(script.statements, schema.root, parent = null, schema)
            problems += (references ?: References(script, schema)).problems
        }
        return problems.sortedBy { it.range.start }
    }

    /** Checks the statements of the block of [parent], or of the file. [allowed] is null when anything may stand here. */
    private fun check(statements: List<Expression>, allowed: List<String>?, parent: String?, schema: Schema) {
        for (statement in statements) {
            val callee: Identifier = when (statement) {
                is Call -> statement.callee
                is NameReference -> statement.identifier
                else -> {
                    // A block can be long: mark where it starts
                    val range = if (statement is Block) TextRange.at(statement.range.start, 1) else statement.range
                    error(range, "Expected a keyword" + allowedHere(allowed), UNEXPECTED_STATEMENT)
                    continue
                }
            }
            val keyword = schema[callee.name]
            when {
                keyword == null -> error(callee.range, "Unknown keyword '${callee.name}'" + allowedHere(allowed), UNKNOWN_KEYWORD)
                allowed != null && keyword.name !in allowed -> {
                    val where = if (parent == null) "at the top of the file" else "in '$parent'"
                    error(callee.range, "'${keyword.name}' is not allowed $where" + allowedHere(allowed), MISPLACED_KEYWORD)
                }
            }
            val block = (statement as? Call)?.lambda
            if (keyword != null) {
                val written = block?.statements.orEmpty().mapNotNull {
                    when (it) {
                        is Call -> it.callee.name
                        is NameReference -> it.identifier.name
                        else -> null
                    }
                }
                val missing = keyword.required.filter { it !in written }
                if (missing.isNotEmpty()) {
                    error(callee.range, "'${keyword.name}' requires ${missing.joinToString(", ") { "'$it'" }} in its block", MISSING_KEYWORD)
                }
                val seen = mutableSetOf<String>()
                for (child in block?.statements.orEmpty()) {
                    val name = when (child) {
                        is Call -> child.callee
                        is NameReference -> child.identifier
                        else -> continue
                    }
                    if (name.name in keyword.single && !seen.add(name.name)) {
                        error(name.range, "'${name.name}' may stand in '${keyword.name}' only once", REPEATED_KEYWORD)
                    }
                }
            }
            if (block == null) continue
            if (keyword != null && keyword.block == null) {
                error(TextRange.at(block.range.start, 1), "'${keyword.name}' does not take a block", UNEXPECTED_BLOCK)
            }
            // In a block that is itself a mistake, anything that is a keyword may stand: one mistake, one error
            check(block.statements, keyword?.block, keyword?.name, schema)
        }
    }

    private fun allowedHere(allowed: List<String>?): String = when {
        allowed == null -> ""
        allowed.isEmpty() -> ". Nothing is allowed here"
        else -> ". Allowed here: ${allowed.joinToString(", ")}"
    }

    private fun error(range: TextRange, message: String, code: String) {
        problems += Problem(range, Severity.Error, message, code)
    }

    companion object {
        const val SYNTAX = "syntax"
        const val UNKNOWN_KEYWORD = "unknown-keyword"
        const val MISPLACED_KEYWORD = "misplaced-keyword"
        const val UNEXPECTED_BLOCK = "unexpected-block"
        const val UNEXPECTED_STATEMENT = "unexpected-statement"
        const val MISSING_KEYWORD = "missing-keyword"
        const val REPEATED_KEYWORD = "repeated-keyword"
    }
}
