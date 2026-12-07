package community.flock.dsl.lsp

import community.flock.dsl.language.analysis.DslDocument
import community.flock.dsl.language.analysis.HighlightType
import community.flock.dsl.language.syntax.TextRange
import community.flock.dsl.lsp.protocol.SemanticTokensLegend

/**
 * Encodes the highlights of a document as semantic tokens: five numbers per token, its line and start relative to
 * the token before it, its length, its type as an index in [legend], and its modifiers (none). A token does not span
 * lines, as not every client supports that, so a block comment over several lines becomes a token per line.
 */
object SemanticTokensEncoder {
    /** The standard token types, so that every theme colors them. */
    val legend = SemanticTokensLegend(
        tokenTypes = HighlightType.entries.map { it.tokenType },
        tokenModifiers = emptyList(),
    )

    fun encode(document: DslDocument, range: TextRange? = null): List<Int> {
        val lines = document.lines
        val data = ArrayList<Int>(document.highlights.size * 5)
        var previousLine = 0
        var previousStart = 0
        for (highlight in document.highlights) {
            if (range != null && !highlight.range.intersects(range)) continue
            val firstLine = lines.position(highlight.range.start).line
            val lastLine = lines.position(highlight.range.end).line
            for (line in firstLine..lastLine) {
                val start = if (line == firstLine) highlight.range.start else lines.lineStart(line)
                val end = if (line == lastLine) highlight.range.end else lines.lineEnd(line)
                if (end <= start) continue
                val column = start - lines.lineStart(line)
                data += line - previousLine
                data += if (line == previousLine) column - previousStart else column
                data += end - start
                data += highlight.type.ordinal
                data += 0
                previousLine = line
                previousStart = column
            }
        }
        return data
    }

    private val HighlightType.tokenType: String
        get() = when (this) {
            HighlightType.Comment -> "comment"
            HighlightType.String -> "string"
            HighlightType.Number -> "number"
            HighlightType.Keyword -> "keyword"
            HighlightType.Function -> "function"
            HighlightType.Namespace -> "namespace"
            HighlightType.Class -> "class"
            HighlightType.Parameter -> "parameter"
            HighlightType.Variable -> "variable"
            HighlightType.Property -> "property"
            HighlightType.EnumMember -> "enumMember"
        }
}
