// No package, so that the compiled module exports `check` and `complete` at its top

import community.flock.dsl.language.analysis.DslDocument
import community.flock.dsl.language.schema.Schema
import community.flock.dsl.lsp.Schemas

/**
 * What an editor shows of a script with the schema in [schemaText]: its problems and its colors, as the language
 * server gives them. A schema that cannot be used is the `schemaError`, and the script is then checked for syntax
 * errors only. site/src/playground/engine.ts describes what it gives.
 */
@OptIn(ExperimentalJsExport::class)
@JsExport
fun check(schemaText: String, script: String): dynamic {
    val source = schemas.parse(SCHEMA, schemaText)
    val document = DslDocument(script, source.schema)
    return obj {
        it.schemaError = source.error
        it.problems = document.problems.array { problem ->
            obj {
                it.from = problem.range.start
                it.to = problem.range.end
                it.message = problem.message
                it.code = problem.code
                it.severity = problem.severity.name.lowercase()
            }
        }
        it.highlights = document.highlights.array { highlight ->
            obj {
                it.from = highlight.range.start
                it.to = highlight.range.end
                it.type = highlight.type.name.lowercase()
            }
        }
    }
}

/** The keywords of the schema in [schemaText] that fit at [offset] in a script, each with the snippet to write for it. */
@OptIn(ExperimentalJsExport::class)
@JsExport
fun complete(schemaText: String, script: String, offset: Int): Array<dynamic> {
    val schema: Schema = schemas.parse(SCHEMA, schemaText).schema ?: return emptyArray()
    return DslDocument(script, schema).proposals(offset).array { proposal ->
        obj {
            it.name = proposal.keyword.name
            it.description = proposal.keyword.description
            it.snippet = proposal.snippet
            it.block = proposal.keyword.block != null
            it.required = proposal.required
        }
    }
}

/** The schema of the playground is the text of an editor, not a file */
private const val SCHEMA = "schema.json"

private val schemas = Schemas { null }

private fun obj(fill: (dynamic) -> Unit): dynamic {
    val result: dynamic = js("({})")
    fill(result)
    return result
}

private fun <T> List<T>.array(transform: (T) -> dynamic): Array<dynamic> = map(transform).toTypedArray()
