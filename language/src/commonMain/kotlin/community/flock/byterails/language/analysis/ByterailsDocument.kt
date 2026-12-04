package community.flock.byterails.language.analysis

import community.flock.byterails.language.syntax.LineIndex
import community.flock.byterails.language.syntax.Parser
import community.flock.byterails.language.syntax.Script

/** A byterails script and everything an editor wants to know about it, each worked out once when first asked. */
class ByterailsDocument(val text: String) {
    val lines: LineIndex by lazy { LineIndex(text) }
    val script: Script by lazy { Parser(text).parse() }
    val highlights: List<Highlight> by lazy { Highlighter(script).highlight() }
    val problems: List<Problem> by lazy { Checker(script).check() }
    val outline: List<OutlineSymbol> by lazy { Outline(script).symbols() }
    val folding: List<FoldingRegion> by lazy { Folding(script, lines).regions() }
}
