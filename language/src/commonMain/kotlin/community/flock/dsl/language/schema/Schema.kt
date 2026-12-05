package community.flock.dsl.language.schema

import kotlin.jvm.JvmOverloads

/**
 * A keyword of a DSL. [block] names the keywords that may stand in its block, and is null when the keyword takes
 * no block. [arguments] says of what kind each of its arguments usually is, one of [ARGUMENTS], and is null when
 * the schema does not say. It is what completion writes between the parentheses: a script is not checked against
 * it, so what a keyword takes as arguments is free.
 */
data class Keyword @JvmOverloads constructor(
    val name: String,
    val block: List<String>? = null,
    val description: String? = null,
    val arguments: List<String>? = null,
) {
    companion object {
        const val STRING = "string"
        const val NUMBER = "number"
        const val BOOLEAN = "boolean"
        const val ANY = "any"

        /** The kinds an argument can be of. */
        val ARGUMENTS = listOf(STRING, NUMBER, BOOLEAN, ANY)
    }
}

/**
 * What a DSL may say: its keywords, and where each may stand. [root] names the keywords at the top of a file.
 * A file checked against a schema is a whitelist: a statement that is not one of its keywords is an error.
 */
class Schema(val root: List<String>, keywords: List<Keyword>) {
    val keywords: Map<String, Keyword> = keywords.associateBy { it.name }

    operator fun get(name: String): Keyword? = keywords[name]

    /** The kinds of arguments that are not one of [Keyword.ARGUMENTS], each with the keyword that names it. */
    fun unknownArguments(): List<Pair<String, String>> = keywords.values.flatMap { keyword ->
        keyword.arguments.orEmpty().filter { it !in Keyword.ARGUMENTS }.map { keyword.name to it }
    }

    /** The names in [root] and in the blocks that are not keywords of this schema, each with where it is named. */
    fun undefined(): List<Pair<String, String>> = buildList {
        root.filter { it !in keywords }.forEach { add("root" to it) }
        keywords.values.forEach { keyword ->
            keyword.block.orEmpty().filter { it !in keywords }.forEach { add("the block of '${keyword.name}'" to it) }
        }
    }
}
