package community.flock.dsl.language.analysis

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
 * Finds the problems of a script: its syntax errors, such as a missing `)`, `}` or `"`. It checks the syntax only:
 * which functions there are and what they take is up to each DSL.
 */
class Checker(private val script: Script) {
    fun check(): List<Problem> =
        script.errors.map { Problem(it.range, Severity.Error, it.message, "syntax") }.sortedBy { it.range.start }
}
