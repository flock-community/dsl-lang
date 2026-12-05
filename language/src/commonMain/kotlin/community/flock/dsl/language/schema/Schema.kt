package community.flock.dsl.language.schema

import kotlin.jvm.JvmOverloads

/**
 * A keyword of a DSL. [block] names the keywords that may stand in its block, and is null when the keyword takes
 * no block. [required] names those of [block] that have to stand in it, at least once. What it takes as arguments
 * is free.
 */
data class Keyword @JvmOverloads constructor(
    val name: String,
    val block: List<String>? = null,
    val description: String? = null,
    val required: List<String> = emptyList(),
)

/**
 * What a DSL may say: its keywords, and where each may stand. [root] names the keywords at the top of a file.
 * A file checked against a schema is a whitelist: a statement that is not one of its keywords is an error.
 */
class Schema(val root: List<String>, keywords: List<Keyword>) {
    val keywords: Map<String, Keyword> = keywords.associateBy { it.name }

    operator fun get(name: String): Keyword? = keywords[name]

    /** The names in [root] and in the blocks that are not keywords of this schema, each with where it is named. */
    fun undefined(): List<Pair<String, String>> = buildList {
        root.filter { it !in keywords }.forEach { add("root" to it) }
        keywords.values.forEach { keyword ->
            keyword.block.orEmpty().filter { it !in keywords }.forEach { add("the block of '${keyword.name}'" to it) }
        }
    }

    /** The keywords that require a keyword that may not stand in their block, each with the name it requires. */
    fun unsatisfiable(): List<Pair<String, String>> = keywords.values.flatMap { keyword ->
        keyword.required.filter { it !in keyword.block.orEmpty() }.map { keyword.name to it }
    }
}
