package community.flock.byterails.language.analysis

import community.flock.byterails.language.syntax.Block
import community.flock.byterails.language.syntax.Call
import community.flock.byterails.language.syntax.Expression
import community.flock.byterails.language.syntax.NameReference
import community.flock.byterails.language.syntax.Script
import community.flock.byterails.language.syntax.StringLiteral
import community.flock.byterails.language.syntax.TextRange

enum class Severity { Error, Warning, Information, Hint }

/**
 * A problem in a script. [code] tells what kind of problem it is; [unnecessary] marks code that does nothing,
 * which an editor may show faded.
 */
data class Problem(
    val range: TextRange,
    val severity: Severity,
    val message: String,
    val code: String,
    val unnecessary: Boolean = false,
)

/**
 * Finds the problems of a script: the syntax errors, and the calls that do not fit the DSL: a function it does
 * not know, the wrong arguments, a block where none belongs or none where one is needed, a package or class
 * name that cannot exist, and a rule or package that is in the same block twice.
 */
class Checker(private val script: Script) {
    private val problems = mutableListOf<Problem>()

    fun check(): List<Problem> {
        script.errors.forEach { problems += Problem(it.range, Severity.Error, it.message, "syntax") }
        statements(script.statements)
        return problems.sortedBy { it.range.start }
    }

    private fun report(range: TextRange, severity: Severity, message: String, code: String, unnecessary: Boolean = false) {
        problems += Problem(range, severity, message, code, unnecessary)
    }

    /** Checks the statements of one block; [Call]s are the statements of the DSL. */
    private fun statements(statements: List<Expression>) {
        val seen = mutableMapOf<String, Call>()
        for (statement in statements) {
            when (statement) {
                is Call -> {
                    call(statement)
                    duplicate(statement, seen)
                }

                is Block -> statements(statement.statements)
                is NameReference -> bareName(statement)
                else -> Unit
            }
        }
    }

    private fun call(call: Call) {
        val function = Vocabulary[call.name]
        if (function == null) {
            report(
                call.callee.range,
                Severity.Warning,
                "Unknown function '${call.name}'. The byterails DSL has ${Vocabulary.functions.keys.sorted().joinToString()}",
                "unknown-function",
            )
        } else {
            arguments(call, function)
            lambda(call, function)
        }
        call.lambda?.let { statements(it.statements) }
    }

    /** `slice` or `kotlin` on its own line is not a call, and does nothing. */
    private fun bareName(reference: NameReference) {
        val function = Vocabulary[reference.identifier.name] ?: return
        val (message, code) = when {
            function.lambda == Lambda.Required -> "'${function.name}' needs a block: ${function.name} { ... }" to "block"
            function.parameters == Parameters.Name -> "'${function.name}' needs a name: ${function.name}(\"...\")" to "arguments"
            else -> "'${function.name}' needs parentheses: ${function.name}()" to "arguments"
        }
        report(reference.range, Severity.Warning, message, code)
    }

    private fun arguments(call: Call, function: DslFunction) {
        val arguments = call.arguments?.arguments.orEmpty()
        val range = call.arguments?.range ?: call.callee.range
        when (function.parameters) {
            Parameters.None -> if (arguments.isNotEmpty()) {
                report(range, Severity.Warning, "'${function.name}' takes no arguments", "arguments")
            }

            Parameters.Name -> {
                val value = arguments.singleOrNull()?.value
                if (value !is StringLiteral) {
                    report(
                        range,
                        Severity.Warning,
                        "'${function.name}' takes the name of a package or class, such as ${function.name}(\"org.slf4j\")",
                        "arguments",
                    )
                    return
                }
                if (value.raw || '$' in value.value || !value.terminated) return
                QualifiedNames.problem(value.value)?.let { report(value.range, Severity.Error, it, "invalid-name") }
            }
        }
    }

    private fun lambda(call: Call, function: DslFunction) {
        when {
            function.lambda == Lambda.None && call.lambda != null -> report(
                call.lambda.range,
                Severity.Warning,
                "'${function.name}' takes no block",
                "block",
            )

            function.lambda == Lambda.Required && call.lambda == null -> report(
                call.range,
                Severity.Warning,
                "'${function.name}' needs a block: ${function.name} { ... }",
                "block",
            )
        }
    }

    /** A rule or package that is already in the same block does nothing. */
    private fun duplicate(call: Call, seen: MutableMap<String, Call>) {
        val function = Vocabulary[call.name] ?: return
        if (function.parameters != Parameters.Name) return
        val name = (call.arguments?.arguments?.singleOrNull()?.value as? StringLiteral)?.value ?: return
        val key = "${function.name}(\"$name\")"
        if (seen.put(key, call) == null) return
        val message = if (function.declares) {
            "$key is already declared in this block: merge the two"
        } else {
            "$key is already in this block"
        }
        report(call.range, Severity.Warning, message, "duplicate", unnecessary = !function.declares)
    }
}
