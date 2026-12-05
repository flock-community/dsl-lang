package community.flock.dsl.language.analysis

import community.flock.dsl.language.schema.Keyword
import community.flock.dsl.language.schema.Schema
import community.flock.dsl.language.syntax.LineIndex
import community.flock.dsl.language.syntax.Parser
import community.flock.dsl.language.syntax.Script

/**
 * A DSL script and everything an editor wants to know about it, each worked out once when first asked. With a
 * [schema] the script is also checked against it, and [completions] tells which keywords fit where.
 */
class DslDocument(val text: String, val schema: Schema? = null) {
    val lines: LineIndex by lazy { LineIndex(text) }
    val script: Script by lazy { Parser(text).parse() }
    val highlights: List<Highlight> by lazy { Highlighter(script).highlight() }
    val problems: List<Problem> by lazy { Checker(script, schema).check() }
    val outline: List<OutlineSymbol> by lazy { Outline(script).symbols() }
    val folding: List<FoldingRegion> by lazy { Folding(script, lines).regions() }

    /** The keywords of the schema that may be written at [offset]; none without a schema. */
    fun completions(offset: Int): List<Keyword> = schema?.let { Completion(script, it).at(offset) }.orEmpty()

    /** The same keywords, each with what to write for it: its parentheses and its block with it. */
    fun proposals(offset: Int): List<Proposal> = schema?.let { Completion(script, it).proposals(offset) }.orEmpty()
}
