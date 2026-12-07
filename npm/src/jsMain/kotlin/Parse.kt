// No package, so that the compiled module exports `parse` at its top

import community.flock.dsl.language.DslArgument
import community.flock.dsl.language.DslBlock
import community.flock.dsl.language.DslBoolean
import community.flock.dsl.language.DslCall
import community.flock.dsl.language.DslName
import community.flock.dsl.language.DslNull
import community.flock.dsl.language.DslNumber
import community.flock.dsl.language.DslPosition
import community.flock.dsl.language.DslQualified
import community.flock.dsl.language.DslRange
import community.flock.dsl.language.DslString
import community.flock.dsl.language.DslValue
import community.flock.dsl.language.parseDsl

/** Parses a script into plain objects: index.d.ts describes them. */
@OptIn(ExperimentalJsExport::class)
@JsExport
fun parse(text: String): dynamic {
    val file = parseDsl(text)
    return obj {
        it.text = file.text
        it.valid = file.isValid
        it.statements = file.statements.array(::value)
        it.comments = file.comments.array { comment ->
            obj {
                it.text = comment.text
                it.block = comment.block
                it.range = range(comment.range)
                it.source = comment.source
            }
        }
        it.problems = file.problems.array { problem ->
            obj {
                it.message = problem.message
                it.severity = problem.severity.name.lowercase()
                it.range = range(problem.range)
            }
        }
    }
}

private fun value(value: DslValue): dynamic = obj {
    when (value) {
        is DslString -> {
            it.kind = "string"
            it.value = value.value
            it.raw = value.raw
        }

        is DslNumber -> {
            it.kind = "number"
            it.value = value.value
        }

        is DslBoolean -> {
            it.kind = "boolean"
            it.value = value.value
        }

        is DslNull -> {
            it.kind = "null"
            it.value = null
        }

        is DslName -> {
            it.kind = "name"
            it.name = value.name
            it.index = value.index
            it.key = value.key
        }

        is DslQualified -> {
            it.kind = "qualified"
            it.receiver = value(value.receiver)
            it.selector = value(value.selector)
            it.path = value.path
        }

        is DslCall -> {
            it.kind = "call"
            it.name = value.name
            it.arguments = value.arguments.array(::argument)
            it.block = value.block?.let(::value)
        }

        is DslBlock -> {
            it.kind = "block"
            it.statements = value.statements.array(::value)
        }
    }
    it.range = range(value.range)
    it.source = value.source
}

private fun argument(argument: DslArgument): dynamic = obj {
    it.name = argument.name
    it.value = value(argument.value)
    it.range = range(argument.range)
}

private fun range(range: DslRange): dynamic = obj {
    it.start = position(range.start)
    it.end = position(range.end)
}

private fun position(position: DslPosition): dynamic = obj {
    it.offset = position.offset
    it.line = position.line
    it.column = position.column
}

private fun obj(fill: (dynamic) -> Unit): dynamic {
    val result: dynamic = js("({})")
    fill(result)
    return result
}

private fun <T> List<T>.array(transform: (T) -> dynamic): Array<dynamic> = map(transform).toTypedArray()
