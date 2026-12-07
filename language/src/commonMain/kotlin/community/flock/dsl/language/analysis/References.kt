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

/** A part of a path as it is written: a name, and the index after it when it has one, as in `route[0]`. */
data class PathStep(val text: String, val index: Int? = null) {
    override fun toString(): String = if (index == null) text else "$text[$index]"
}

/**
 * A part of a reference: `services` and `route[0]` in `services.route[0]`. [target] is what it points at, when it
 * does. It is [byName] when it names the statement by its name, not by its keyword.
 */
class Step(val text: String, val range: TextRange, val target: Declaration?, val index: Int? = null) {
    val byName: Boolean get() = index == null && target?.name == text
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
 * A value between quotes is always a string. A name without quotes is a reference: a name on its own, or a path of
 * names with dots between them, where each step goes into the block of the one before it. A step names a statement
 * by its name, or by its keyword; with an index, as in `route[0]`, it is one of the statements of that keyword in
 * the block, counted from 0. The first step is looked for in the whole script, and at the top of it with an index.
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
            val hint = if (value is StringLiteral) ", written without quotes" else ""
            return error(value.range, "Expected ${parameter.describe()}$hint", INVALID_ARGUMENT)
        }
        val texts = names.map { PathStep(it.identifier.name, it.index?.value) }
        val (chains, matched) = chains(texts)
        // As far as the path goes to one statement, each step points at it
        fun steps(chain: List<Declaration>?) = names.mapIndexed { index, name ->
            val target = if (chain != null) chain.getOrNull(index) else chains.map { it.getOrNull(index) }.distinct().singleOrNull()
            Step(name.identifier.name, name.range, target, name.index?.value)
        }
        if (matched < names.size) {
            found += Reference(value.range, steps(null))
            val step = names[matched]
            val text = step.identifier.name
            // Where the step was looked for: at the top of the script, or in the blocks of the step before it
            val scope = if (matched == 0) top else chains.flatMap { it.last().children }
            val where = if (matched == 0) "The script" else "'${texts[matched - 1].text}'"
            val count = scope.count { it.keyword.name == text }
            val message = when {
                // An index that was not read is a syntax error already
                step.index != null && step.index.value == null -> return
                step.index != null && count > 0 ->
                    "$where has $count '$text': the index goes ${if (count == 1) "no further than 0" else "from 0 to ${count - 1}"}"

                step.index != null -> "$where has no '$text'"
                matched > 0 -> {
                    val has = scope.map { it.label }.distinct()
                    "$where has no '$text'" + if (has.isEmpty()) "" else ". It has: ${has.joinToString(", ")}"
                }

                names.size > 1 -> "Unknown '$text'"
                else -> {
                    val declared = all.filter { it.keyword.name in allowed }.map { it.label }.distinct()
                    "Unknown ${allowed.joinToString(" or ")} '$text'" + if (declared.isEmpty()) "" else ". Declared: ${declared.joinToString(", ")}"
                }
            }
            return error(step.range, message, UNRESOLVED_REFERENCE)
        }
        val fitting = chains.filter { it.last().keyword.name in allowed }
        if (fitting.isEmpty()) {
            found += Reference(value.range, steps(null))
            val other = chains.first().last()
            return error(value.range, "Expected ${parameter.describe()}, but '${texts.last()}' is a ${other.keyword.name}", UNRESOLVED_REFERENCE)
        }
        // Of several, the one that starts at the top of the script
        val chain = fitting.singleOrNull() ?: fitting.singleOrNull { it.first().parent == null }
        found += Reference(value.range, steps(chain))
        if (chain == null) {
            val last = texts.last().text
            val what = if (fitting.all { it.last().name == last }) "have that name" else "are a '$last'"
            error(
                value.range,
                "'$last' is ambiguous: ${fitting.size} statements $what. Give each a name of its own, or write which one it is: $last[0]",
                AMBIGUOUS_REFERENCE,
            )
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
     * The statements of [scope] that a [step] names: those with that name, or else those of that keyword. With an
     * index it is the one statement of that keyword at that place in the scope.
     */
    private fun match(scope: List<Declaration>, step: PathStep): List<Declaration> = when (step.index) {
        null -> scope.filter { it.name == step.text }.ifEmpty { scope.filter { it.keyword.name == step.text } }
        else -> listOfNotNull(scope.filter { it.keyword.name == step.text }.getOrNull(step.index))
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
        if (step != null) return step.range.takeIf { step.byName }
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
        val quoted = "\"" + newName.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\""
        val bare = if (Keyword.isName(newName) && newName !in literals) newName else "`$newName`"
        return (listOf(Edit(literal, quoted)) + usages(declaration).filter { it.byName }.map { Edit(it.range, bare) }).sortedBy { it.range.start }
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

        /** Whether a name can be the new name of a statement: it fits on a line, between quotes and between backticks. */
        fun isValidName(name: String): Boolean = name.isNotEmpty() && name.none { it == '`' || it == '\n' || it == '\r' }
    }
}
