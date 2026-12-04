package community.flock.byterails.lsp

import community.flock.byterails.language.analysis.ByterailsDocument
import community.flock.byterails.language.analysis.HighlightModifier
import community.flock.byterails.language.analysis.HighlightType
import community.flock.byterails.language.syntax.TextRange
import community.flock.byterails.lsp.protocol.SemanticTokensLegend

/**
 * Encodes the highlights of a document as semantic tokens: five numbers per token, its line and start relative to
 * the token before it, its length, its type and its modifiers, as indexes in [legend]. A token does not span
 * lines, as not every client supports that, so a block comment over several lines becomes a token per line.
 */
object SemanticTokensEncoder {
    /** The standard token types and modifiers, so that every theme colors them. */
    val legend = SemanticTokensLegend(
        tokenTypes = HighlightType.entries.map { it.tokenType },
        tokenModifiers = HighlightModifier.entries.map { it.tokenModifier },
    )

    fun encode(document: ByterailsDocument, range: TextRange? = null): List<Int> {
        val lines = document.lines
        val data = ArrayList<Int>(document.highlights.size * 5)
        var previousLine = 0
        var previousStart = 0
        for (highlight in document.highlights) {
            if (range != null && !highlight.range.intersects(range)) continue
            val modifiers = highlight.modifiers.fold(0) { bits, modifier -> bits or (1 shl modifier.ordinal) }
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
                data += modifiers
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
            HighlightType.Macro -> "macro"
            HighlightType.Namespace -> "namespace"
            HighlightType.Class -> "class"
            HighlightType.Parameter -> "parameter"
            HighlightType.Variable -> "variable"
            HighlightType.Property -> "property"
        }

    private val HighlightModifier.tokenModifier: String
        get() = when (this) {
            HighlightModifier.Declaration -> "declaration"
            HighlightModifier.DefaultLibrary -> "defaultLibrary"
        }
}
