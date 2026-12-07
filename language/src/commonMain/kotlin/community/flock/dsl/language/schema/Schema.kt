package community.flock.dsl.language.schema

import kotlin.jvm.JvmOverloads

/**
 * What a keyword takes as an argument. A script is checked against it:
 *
 * - Every argument has a [name]. A script may write it, as in `auth = true`, or leave it out and give the
 *   arguments in the order of the schema.
 * - [type] is the kind of value: a [Keyword.STRING] between quotes, a [Keyword.NUMBER], a [Keyword.BOOLEAN], or
 *   [Keyword.ANY] for a value that is free. A [Keyword.NAME] is a string that names the statement, by which another
 *   statement refers to it: only the first argument of a keyword can be one.
 * - [enum] lists the values that are allowed, each a String, a Double or a Boolean. It goes before [type].
 * - [ref] names the keywords of which a statement is to be referred to. A reference is written without quotes: a
 *   name, or a path of names with dots between them. It goes before [type] as well.
 * - An [optional] argument may be left out.
 */
data class Parameter @JvmOverloads constructor(
    val name: String,
    val type: String = Keyword.ANY,
    val enum: List<Any>? = null,
    val ref: List<String>? = null,
    val optional: Boolean = false,
    val description: String? = null,
) {
    /** What to write for it, as a message says it: `a string`, `one of "GET", "POST"`, `a reference to a service`. */
    fun describe(): String = when {
        enum != null -> "one of " + enum.joinToString(", ") { written(it) }
        ref != null -> "a reference to a " + ref.joinToString(" or ")
        type == Keyword.STRING || type == Keyword.NAME -> "a string"
        type == Keyword.NUMBER -> "a number"
        type == Keyword.BOOLEAN -> "true or false"
        else -> "a value"
    }

    companion object {
        /** A value of an enum as a script writes it: a string between quotes, a whole number without its `.0`. */
        fun written(value: Any): String = when (value) {
            is String -> "\"" + value + "\""
            is Double -> if (value % 1.0 == 0.0 && value in -1e15..1e15) value.toLong().toString() else value.toString()
            else -> value.toString()
        }
    }
}

/**
 * A keyword of a DSL. [block] names the keywords that may stand in its block, and is null when the keyword takes
 * no block. [arguments] says what it takes between its parentheses, and is null when the schema does not say: then
 * its arguments are free. With [arguments] a script is checked against them: their number, their names and the
 * kind of each. [required] names the keywords of [block] that have to stand in it, at least once, and [single]
 * those that may stand in it at most once: a keyword in both stands in it exactly once.
 */
data class Keyword @JvmOverloads constructor(
    val name: String,
    val block: List<String>? = null,
    val description: String? = null,
    val arguments: List<Parameter>? = null,
    val required: List<String> = emptyList(),
    val single: List<String> = emptyList(),
) {
    /** The argument that names a statement of this keyword, if it has one. */
    val naming: Parameter? get() = arguments?.firstOrNull { it.enum == null && it.ref == null && it.type == NAME }

    companion object {
        const val STRING = "string"
        const val NUMBER = "number"
        const val BOOLEAN = "boolean"
        const val ANY = "any"
        const val NAME = "name"

        /** The kinds an argument can be of. */
        val ARGUMENTS = listOf(STRING, NUMBER, BOOLEAN, ANY, NAME)

        /** Whether [text] can be a keyword: it starts with a letter or `_`, and has letters, digits and `_` after it. */
        fun isName(text: String): Boolean {
            val first = text.firstOrNull() ?: return false
            return (first.isLetter() || first == '_') && text.all { it.isLetterOrDigit() || it == '_' }
        }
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
        keyword.arguments.orEmpty().filter { it.type !in Keyword.ARGUMENTS }.map { keyword.name to it.type }
    }

    /**
     * What is wrong with the keywords and their arguments, each as the end of a sentence: a keyword that is not a
     * name, a reference to a keyword there is not, an enum without values, an argument that is named twice, more
     * than one that names the statement, or one that has to be given after one that may be left out.
     */
    fun invalid(): List<String> = buildList {
        keywords.keys.filter { !Keyword.isName(it) }.forEach {
            add("the keyword '$it' is not a name: a name starts with a letter or '_', and has letters, digits and '_' after it")
        }
        unknownArguments().forEach { (name, kind) ->
            add("the arguments of '$name' name '$kind', which is not one of ${Keyword.ARGUMENTS.joinToString()}")
        }
        for (keyword in keywords.values) {
            val arguments = keyword.arguments ?: continue
            val of = "the arguments of '${keyword.name}'"
            arguments.forEach { argument ->
                argument.ref?.filter { it !in keywords }?.forEach { add("$of refer to '$it', which is not in keywords") }
                if (argument.ref?.isEmpty() == true) add("$of have a ref that names no keyword")
                if (argument.enum?.isEmpty() == true) add("$of have an enum without values")
                if (argument.enum != null && argument.ref != null) add("$of have an argument that is both an enum and a ref")
                argument.enum?.firstOrNull { it !is String && it !is Double && it !is Boolean }?.let {
                    add("$of have an enum with '$it', which is not a string, a number or a boolean")
                }
            }
            val names = arguments.map { it.name }
            names.filter { !Keyword.isName(it) }.forEach { add("$of name '$it', which is not a name") }
            names.groupingBy { it }.eachCount().filter { it.value > 1 }.keys.forEach { add("$of name '$it' twice") }
            val naming = arguments.filter { it.enum == null && it.ref == null && it.type == Keyword.NAME }
            if (naming.size > 1) add("$of have more than one that names the statement")
            if (naming.isNotEmpty() && naming.first() !== arguments.first()) {
                add("$of have '${naming.first().name}' as the name of the statement, which has to be the first argument")
            }
        }
    }

    /** The names in [root] and in the blocks that are not keywords of this schema, each with where it is named. */
    fun undefined(): List<Pair<String, String>> = buildList {
        root.filter { it !in keywords }.forEach { add("root" to it) }
        keywords.values.forEach { keyword ->
            keyword.block.orEmpty().filter { it !in keywords }.forEach { add("the block of '${keyword.name}'" to it) }
        }
    }

    /** The names in a required or single that are not in the block of that keyword, each with where it is named. */
    fun outsideBlock(): List<Pair<String, String>> = keywords.values.flatMap { keyword ->
        val block = keyword.block.orEmpty()
        keyword.required.filter { it !in block }.map { "required of '${keyword.name}'" to it } +
            keyword.single.filter { it !in block }.map { "single of '${keyword.name}'" to it }
    }
}
