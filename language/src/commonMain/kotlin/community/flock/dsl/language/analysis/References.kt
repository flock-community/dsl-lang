package community.flock.dsl.language.analysis

import community.flock.dsl.language.schema.Keyword
import community.flock.dsl.language.schema.Parameter
import community.flock.dsl.language.schema.Schema
import community.flock.dsl.language.syntax.Argument
import community.flock.dsl.language.syntax.Block
import community.flock.dsl.language.syntax.Call
import community.flock.dsl.language.syntax.Expression
import community.flock.dsl.language.syntax.NameReference
import community.flock.dsl.language.syntax.NumberLiteral
import community.flock.dsl.language.syntax.QualifiedExpression
import community.flock.dsl.language.syntax.Script
import community.flock.dsl.language.syntax.StringLiteral
import community.flock.dsl.language.syntax.TextRange

/**
 * A statement of a keyword of the schema: what a reference can point at. It has a [name] when its keyword has an
 * argument that names it, as the "orders" of `service("orders")`. [parent] is the statement in whose block it
 * stands, and [children] are those in its own.
 */
class Declaration internal constructor(val call: Call, val keyword: Keyword, val parent: Declaration?) {
    var name: String? = null
        internal set

    /** The string that names it, with its quotes. */
    var nameLiteral: TextRange? = null
        internal set

    /** Where its name is, without the quotes. */
    var nameRange: TextRange? = null
        internal set

    val children: List<Declaration> get() = nested
    internal val nested = mutableListOf<Declaration>()
    internal var bound: List<Bound> = emptyList()

    /** How a path names it: by its name, or by its keyword when it has none. */
    val label: String get() = name ?: keyword.name

    /** What to show of it when it is gone to: its name, or its keyword. */
    val selection: TextRange get() = nameRange ?: call.callee.range
}

/** An argument of a statement and what the schema says of it. */
internal class Bound(val argument: Argument, val parameter: Parameter)

/**
 * A part of a path as it is written: the keyword of a statement, and which one it is: the one with the [name] of
 * `database["main"]`, or the one at the [index] of `route[0]`. With neither it is the one statement of that keyword.
 */
data class PathStep(val text: String, val index: Int? = null, val name: String? = null) {
    override fun toString(): String = when {
        name != null -> "$text[${quoted(name)}]"
        index != null -> "$text[$index]"
        else -> text
    }

    companion object {
        /** A name as a script writes it: between quotes, with a `\` before what would end or change it. */
        fun quoted(name: String): String = "\"" + name.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\""
    }
}

/**
 * A part of a reference: `service["orders"]` and `route[0]` in `service["orders"].route[0]`. [text] is its keyword
 * and [target] what it points at, when it does. It is [byName] when it says which statement by its name, and then
 * [nameLiteral] is where that name is written, with its quotes, and [nameRange] without them.
 */
class Step(
    val text: String,
    val range: TextRange,
    val target: Declaration?,
    val index: Int? = null,
    val nameLiteral: TextRange? = null,
    val nameRange: TextRange? = null,
) {
    val byName: Boolean get() = nameLiteral != null
}

/** An argument that refers to a statement, as a path of [steps]. [target] is the statement, when there is one. */
class Reference(val range: TextRange, val steps: List<Step>) {
    val target: Declaration? get() = steps.lastOrNull()?.target
}

/** A change of the text: [text] in the place of what is at [range]. */
data class Edit(val range: TextRange, val text: String)

/**
 * What the arguments of a script mean by its [schema]: the statements that can be referred to, the references and
 * what each points at, the values of enums, and what is wrong with the arguments. It is worked out once, and is
 * what the checks, the completion and the navigation of an editor all go by.
 *
 * A value between quotes is always a string. A reference is written without quotes, and always with the keyword of
 * what it refers to: `service["orders"]` is the service with that name, `route[0]` the first route, and `settings`
 * the one statement of that keyword. A path has a dot between its steps, as in `service["orders"].database["main"]`,
 * and each step goes into the block of the one before it. The first step is looked for in the whole script, and at
 * the top of it with an index.
 */
class References(private val script: Script, private val schema: Schema) {
    private val all = mutableListOf<Declaration>()
    private val found = mutableListOf<Reference>()
    private val enums = mutableListOf<TextRange>()
    private val wrong = mutableListOf<Problem>()

    /** Every statement of a keyword of the schema, in the order of the script. */
    val declarations: List<Declaration> get() = all

    /** Every reference, in the order of the script. */
    val references: List<Reference> get() = found

    /** Where a value of an enum is written. */
    val enumValues: List<TextRange> get() = enums

    /** What is wrong with the arguments. */
    val problems: List<Problem> get() = wrong

    init {
        declare(script.statements, null)
        all.forEach { declaration -> declaration.bound.forEach { bound -> bound.argument.value?.let { check(it, bound.parameter) } } }
        duplicates()
    }

    private fun declare(statements: List<Expression>, parent: Declaration?) {
        for (statement in statements) {
            when (statement) {
                is Block -> declare(statement.statements, parent)
                is Call -> {
                    val keyword = schema[statement.name]
                    val declaration = keyword?.let { Declaration(statement, it, parent) }
                    if (declaration != null) {
                        all += declaration
                        parent?.nested?.add(declaration)
                        keyword.arguments?.let { declaration.bound = bind(statement, keyword, it) }
                        val name = declaration.bound.firstOrNull { it.parameter === keyword.naming }?.argument?.value as? StringLiteral
                        if (name != null) {
                            declaration.name = name.value
                            declaration.nameLiteral = name.range
                            declaration.nameRange = name.contentRange
                        }
                    }
                    statement.lambda?.let { declare(it.statements, declaration ?: parent) }
                }

                else -> Unit
            }
        }
    }

    /** Gives each argument of [call] its place in [parameters]: by position, or by name. */
    private fun bind(call: Call, keyword: Keyword, parameters: List<Parameter>): List<Bound> {
        val bound = mutableListOf<Bound>()
        val given = mutableSetOf<Parameter>()
        var position = 0
        for (argument in call.arguments?.arguments.orEmpty()) {
            val name = argument.name
            val parameter = if (name == null) {
                parameters.getOrNull(position++) ?: run {
                    val most = if (parameters.isEmpty()) "no arguments" else "at most ${parameters.size} argument${if (parameters.size == 1) "" else "s"}"
                    error(argument.range, "'${keyword.name}' takes $most", UNEXPECTED_ARGUMENT)
                    null
                }
            } else {
                parameters.firstOrNull { it.name == name.name } ?: run {
                    val names = parameters.map { it.name }
                    val has = if (names.isEmpty()) "" else ". It has: ${names.joinToString(", ")}"
                    error(name.range, "'${keyword.name}' has no argument '${name.name}'$has", UNKNOWN_ARGUMENT)
                    null
                }
            } ?: continue
            if (!given.add(parameter)) {
                error(name?.range ?: argument.range, "'${parameter.name}' is given twice", REPEATED_ARGUMENT)
                continue
            }
            bound += Bound(argument, parameter)
        }
        parameters.filter { !it.optional && it !in given }.forEach {
            error(call.callee.range, "'${keyword.name}' misses '${it.name}': ${it.describe()}", MISSING_ARGUMENT)
        }
        return bound
    }

    private fun check(value: Expression, parameter: Parameter) {
        val enum = parameter.enum
        val ref = parameter.ref
        when {
            enum != null ->
                if (literal(value) in enum) {
                    enums += value.range
                } else {
                    error(value.range, "${source(value)} is not allowed. Expected ${parameter.describe()}", INVALID_ARGUMENT)
                }

            ref != null -> reference(value, parameter)
            else -> {
                val fits = when (parameter.type) {
                    Keyword.STRING, Keyword.NAME -> value is StringLiteral
                    Keyword.NUMBER -> value is NumberLiteral
                    Keyword.BOOLEAN -> literal(value) is Boolean
                    else -> true
                }
                if (fits) return
                // A name where a string belongs is most likely a string without its quotes
                val hint = if (value is NameReference && (parameter.type == Keyword.STRING || parameter.type == Keyword.NAME)) {
                    ": write \"${value.identifier.name}\""
                } else {
                    ""
                }
                error(value.range, "Expected ${parameter.describe()}$hint", INVALID_ARGUMENT)
            }
        }
    }

    /** What a literal says: a String, a Double or a Boolean; null for anything else. */
    private fun literal(value: Expression): Any? = when (value) {
        is StringLiteral -> value.value
        is NumberLiteral -> value.token.text.replace("_", "").toDoubleOrNull()
        is NameReference -> when (source(value)) {
            "true" -> true
            "false" -> false
            else -> null
        }

        else -> null
    }

    private fun source(value: Expression): String = script.text.substring(value.range.start, value.range.end)

    private fun reference(value: Expression, parameter: Parameter) {
        val allowed = parameter.ref.orEmpty()
        val names = path(value)
        if (names == null) {
            // A string where a reference belongs is most likely the name of what is meant
            val hint = if (value is StringLiteral && allowed.isNotEmpty()) ": write ${PathStep(allowed.first(), name = value.value)}" else ""
            return error(value.range, "Expected ${parameter.describe()}$hint", INVALID_ARGUMENT)
        }
        // An index that was not read is a syntax error already
        if (names.any { it.index != null && it.index.value == null && it.index.name == null }) return
        val texts = names.map { PathStep(it.identifier.name, it.index?.value, it.index?.name?.value) }
        val (chains, matched) = chains(texts)
        // As far as the path goes to one statement, each step points at it
        fun steps(chain: List<Declaration>?) = names.mapIndexed { index, name ->
            val target = if (chain != null) chain.getOrNull(index) else chains.map { it.getOrNull(index) }.distinct().singleOrNull()
            val literal = name.index?.name
            Step(name.identifier.name, name.range, target, name.index?.value, literal?.range, literal?.contentRange)
        }
        if (matched < names.size) {
            found += Reference(value.range, steps(null))
            val step = texts[matched]
            // Where the step was looked for: in the script, or in the blocks of the step before it
            val scope = when {
                matched > 0 -> chains.flatMap { it.last().children }
                step.index != null -> top
                else -> all
            }
            val where = if (matched == 0) "The script" else "'${texts[matched - 1]}'"
            val same = scope.filter { it.keyword.name == step.text }
            val message = when {
                // A name on its own is most likely the name of what is meant, without its keyword
                schema[step.text] == null -> {
                    val meant = all.firstOrNull { matched == 0 && names.size == 1 && step.index == null && step.name == null && it.name == step.text && it.keyword.name in allowed }
                    if (meant != null) {
                        "Expected ${parameter.describe()}: write ${PathStep(meant.keyword.name, name = step.text)}"
                    } else {
                        "'${step.text}' is not a keyword. A reference names the keyword of what it refers to, as in ${PathStep(allowed.firstOrNull() ?: "keyword", name = "name")}"
                    }
                }

                same.isEmpty() -> "$where has no '${step.text}'"
                step.name != null -> {
                    val declared = same.mapNotNull { it.name }.distinct()
                    "Unknown ${step.text} '${step.name}'" + if (declared.isEmpty()) "" else ". Declared: ${declared.joinToString(", ")}"
                }

                else -> "$where has ${same.size} '${step.text}': the index goes ${if (same.size == 1) "no further than 0" else "from 0 to ${same.size - 1}"}"
            }
            return error(names[matched].range, message, UNRESOLVED_REFERENCE)
        }
        val fitting = chains.filter { it.last().keyword.name in allowed }
        if (fitting.isEmpty()) {
            found += Reference(value.range, steps(null))
            return error(value.range, "Expected ${parameter.describe()}, but '${texts.last()}' is a ${chains.first().last().keyword.name}", UNRESOLVED_REFERENCE)
        }
        // Of several, the one that starts at the top of the script
        val chain = fitting.singleOrNull() ?: fitting.singleOrNull { it.first().parent == null }
        found += Reference(value.range, steps(chain))
        if (chain == null) {
            val last = texts.last().text
            val named = fitting.mapNotNull { it.last().name }.firstOrNull()
            val which = if (named != null) PathStep(last, name = named).toString() else "$last[0]"
            error(value.range, "'$last' is ambiguous: ${fitting.size} statements are a '$last'. Write which one it is, as in $which", AMBIGUOUS_REFERENCE)
        }
    }

    /** The names of a path such as `services.route[0]`, or null when [value] is not one. */
    private fun path(value: Expression): List<NameReference>? = when (value) {
        is NameReference -> if (value.index == null && source(value) in literals) null else listOf(value)
        is QualifiedExpression -> {
            val receiver = path(value.receiver)
            val selector = value.selector?.let { path(it) }
            if (receiver == null || selector == null) null else receiver + selector
        }

        else -> null
    }

    /**
     * The statements of [scope] that a [step] means: those of its keyword, of which the one with its name or at its
     * index when it has one.
     */
    private fun match(scope: List<Declaration>, step: PathStep): List<Declaration> {
        val same = scope.filter { it.keyword.name == step.text }
        return when {
            step.name != null -> same.filter { it.name == step.name }
            step.index != null -> listOfNotNull(same.getOrNull(step.index))
            else -> same
        }
    }

    /**
     * Follows a path as far as it goes: the first step anywhere in the script, or at the top of it with an index,
     * and each next one in the block of the one before it. Gives every way to read it, each a statement per step,
     * and how many steps were found.
     */
    private fun chains(steps: List<PathStep>): Pair<List<List<Declaration>>, Int> {
        val first = steps.first()
        var chains = match(if (first.index == null) all else top, first).map { listOf(it) }
        if (chains.isEmpty()) return chains to 0
        for (index in 1 until steps.size) {
            val next = chains.flatMap { chain -> match(chain.last().children, steps[index]).map { chain + it } }
            if (next.isEmpty()) return chains to index
            chains = next
        }
        return chains to steps.size
    }

    /** The statements at the top of the script. */
    private val top: List<Declaration> get() = all.filter { it.parent == null }

    /** The statements that stand where [declaration] does: in the same block, or at the top of the script. */
    fun siblings(declaration: Declaration): List<Declaration> = declaration.parent?.children ?: top

    /** The statement a path points at when it is one, of one of the keywords [allowed]; null when it is none or several. */
    fun resolve(texts: List<PathStep>, allowed: List<String>): Declaration? {
        if (texts.isEmpty()) return null
        val (chains, matched) = chains(texts)
        if (matched < texts.size) return null
        val fitting = chains.filter { it.last().keyword.name in allowed }
        return (fitting.singleOrNull() ?: fitting.singleOrNull { it.first().parent == null })?.last()
    }

    /** The statements a path can point at, of any keyword. */
    fun targets(texts: List<PathStep>): List<Declaration> {
        if (texts.isEmpty()) return emptyList()
        val (chains, matched) = chains(texts)
        return if (matched < texts.size) emptyList() else chains.map { it.last() }.distinct()
    }

    /** A name is of one statement of its keyword, wherever in the script the statements stand. */
    private fun duplicates() {
        val seen = mutableSetOf<Pair<String, String>>()
        for (declaration in all) {
            val name = declaration.name ?: continue
            if (!seen.add(declaration.keyword.name to name)) {
                error(declaration.nameLiteral!!, "'$name' is already declared as a ${declaration.keyword.name}", DUPLICATE_NAME)
            }
        }
    }

    private fun error(range: TextRange, message: String, code: String) {
        wrong += Problem(range, Severity.Error, message, code)
    }

    /** The step of a reference at [offset]. */
    fun stepAt(offset: Int): Step? = found.firstNotNullOfOrNull { reference ->
        reference.steps.firstOrNull { it.range.start <= offset && offset <= it.range.end }
    }

    /** The statement of which the name, or else the keyword, is at [offset]. */
    fun declarationAt(offset: Int): Declaration? =
        all.firstOrNull { it.nameRange?.let { range -> range.start <= offset && offset <= range.end } == true }
            ?: all.firstOrNull { it.call.callee.range.let { range -> range.start <= offset && offset <= range.end } }

    /** The statement that is meant at [offset]: the one a reference there points at, or the one that is named there. */
    fun targetAt(offset: Int): Declaration? {
        val step = stepAt(offset)
        return if (step != null) step.target else declarationAt(offset)
    }

    /** Every step of a reference that points at [declaration]. */
    fun usages(declaration: Declaration): List<Step> = found.flatMap { it.steps }.filter { it.target === declaration }

    /** Where the name at [offset] is written, when it can be changed: that of a statement with a name, or a reference to one. */
    fun renameable(offset: Int): TextRange? {
        val step = stepAt(offset)
        if (step != null) return step.nameRange?.takeIf { step.target?.name != null }
        val declaration = declarationAt(offset) ?: return null
        return declaration.nameRange?.takeIf { it.start <= offset && offset <= it.end }
    }

    /**
     * What to change to call the statement that is meant at [offset] [newName]: its name and every reference to it.
     * Null when there is no name to change there.
     */
    fun rename(offset: Int, newName: String): List<Edit>? {
        renameable(offset) ?: return null
        val declaration = targetAt(offset) ?: return null
        val literal = declaration.nameLiteral ?: return null
        val quoted = PathStep.quoted(newName)
        return (listOf(Edit(literal, quoted)) + usages(declaration).mapNotNull { step -> step.nameLiteral?.let { Edit(it, quoted) } }).sortedBy { it.range.start }
    }

    companion object {
        const val MISSING_ARGUMENT = "missing-argument"
        const val UNEXPECTED_ARGUMENT = "unexpected-argument"
        const val UNKNOWN_ARGUMENT = "unknown-argument"
        const val REPEATED_ARGUMENT = "repeated-argument"
        const val INVALID_ARGUMENT = "invalid-argument"
        const val UNRESOLVED_REFERENCE = "unresolved-reference"
        const val AMBIGUOUS_REFERENCE = "ambiguous-reference"
        const val DUPLICATE_NAME = "duplicate-name"

        /** Kotlin literals that read as a name. */
        internal val literals = setOf("true", "false", "null")

        /** Whether a name can be the new name of a statement: it is not empty and fits on a line. */
        fun isValidName(name: String): Boolean = name.isNotEmpty() && name.none { it == '\n' || it == '\r' }
    }
}
