package community.flock.byterails.language.analysis

import community.flock.byterails.language.syntax.Block
import community.flock.byterails.language.syntax.Call
import community.flock.byterails.language.syntax.LineIndex
import community.flock.byterails.language.syntax.Script
import community.flock.byterails.language.syntax.TextRange
import community.flock.byterails.language.syntax.TokenKind
import community.flock.byterails.language.syntax.walk

enum class FoldingKind { Region, Comment }

/** Lines that can be folded: [startLine] stays visible, the lines after it up to [endLine] are hidden. */
data class FoldingRegion(val startLine: Int, val endLine: Int, val kind: FoldingKind)

/** What can be folded in a script: blocks and argument lists over several lines, and comments of several lines. */
class Folding(private val script: Script, private val lines: LineIndex) {
    fun regions(): List<FoldingRegion> = (brackets() + comments()).sortedWith(compareBy({ it.startLine }, { it.endLine }))

    private fun brackets(): List<FoldingRegion> = buildList {
        walk(script.statements) { expression ->
            when (expression) {
                is Block -> if (expression.closed) add(bracketed(expression.range))
                is Call -> expression.arguments?.takeIf { it.closed }?.let { add(bracketed(it.range)) }
                else -> Unit
            }
        }
    }.filterNotNull()

    /** Folds the lines between an opening and a closing bracket, leaving the closing one visible. */
    private fun bracketed(range: TextRange): FoldingRegion? {
        val start = lines.position(range.start).line
        val end = lines.position(range.end - 1).line - 1
        return if (end > start) FoldingRegion(start, end, FoldingKind.Region) else null
    }

    private fun comments(): List<FoldingRegion> = buildList {
        var runStart = -1
        var runEnd = -1
        fun endRun() {
            if (runStart >= 0 && runEnd > runStart) add(FoldingRegion(runStart, runEnd, FoldingKind.Comment))
            runStart = -1
            runEnd = -1
        }
        script.tokens.forEachIndexed { index, token ->
            when {
                token.kind == TokenKind.BlockComment -> {
                    endRun()
                    val start = lines.position(token.range.start).line
                    val end = lines.position(token.range.end).line
                    if (end > start) add(FoldingRegion(start, end, FoldingKind.Comment))
                }

                // A run of line comments, each on a line of its own
                token.kind == TokenKind.LineComment && (token.lineBreakBefore || index == 0) -> {
                    val line = lines.position(token.range.start).line
                    if (runStart >= 0 && line == runEnd + 1) {
                        runEnd = line
                    } else {
                        endRun()
                        runStart = line
                        runEnd = line
                    }
                }

                else -> endRun()
            }
        }
        endRun()
    }
}
