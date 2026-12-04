package community.flock.dsl.language.analysis

import community.flock.dsl.language.syntax.LineIndex
import community.flock.dsl.language.syntax.Parser
import community.flock.dsl.language.syntax.Script

/** A DSL script and everything an editor wants to know about it, each worked out once when first asked. */
class DslDocument(val text: String) {
    val lines: LineIndex by lazy { LineIndex(text) }
    val script: Script by lazy { Parser(text).parse() }
    val highlights: List<Highlight> by lazy { Highlighter(script).highlight() }
    val problems: List<Problem> by lazy { Checker(script).check() }
    val outline: List<OutlineSymbol> by lazy { Outline(script).symbols() }
    val folding: List<FoldingRegion> by lazy { Folding(script, lines).regions() }
}
