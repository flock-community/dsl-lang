package community.flock.dsl.language

import community.flock.dsl.language.analysis.Checker

/**
 * A place in the text of a script. [offset] counts from 0 in UTF-16 code units, as `String` does. [line] and
 * [column] count from 1, as a compiler prints them.
 */
data class DslPosition(val offset: Int, val line: Int, val column: Int) {
    override fun toString(): String = "$line:$column"
}

/** A piece of the text of a script, from [start] up to, and not including, [end]. */
data class DslRange(val start: DslPosition, val end: DslPosition) {
    override fun toString(): String = "$start-$end"
}

/** What has statements: a [DslFile], a [DslBlock], or a [DslCall], which has those of its block. */
interface DslContainer {
    /** The statements, in the order of the script. Most are calls, but any value can be a statement. */
    val statements: List<DslValue>

    /** The statements that are calls. Calls nested deeper are not in it: see [allCalls]. */
    val calls: List<DslCall> get() = statements.filterIsInstance<DslCall>()

    /** The [calls] of the function [name]. */
    fun calls(name: String): List<DslCall> = calls.filter { it.name == name }

    /** The first of the [calls] of the function [name], or null when there is none. */
    fun call(name: String): DslCall? = calls.firstOrNull { it.name == name }

    /** Every call in here, however deep, in the order of the script. That includes the calls in arguments. */
    fun allCalls(): List<DslCall> = buildList { statements.forEach { collectCalls(it, this) } }

    /** [allCalls] of the function [name]. */
    fun allCalls(name: String): List<DslCall> = allCalls().filter { it.name == name }
}

private fun collectCalls(value: DslValue, into: MutableList<DslCall>) {
    when (value) {
        is DslCall -> {
            into += value
            value.arguments.forEach { collectCalls(it.value, into) }
            value.block?.statements?.forEach { collectCalls(it, into) }
        }

        is DslBlock -> value.statements.forEach { collectCalls(it, into) }
        is DslQualified -> {
            collectCalls(value.receiver, into)
            collectCalls(value.selector, into)
        }

        is DslString, is DslNumber, is DslBoolean, is DslNull, is DslName -> Unit
    }
}

/**
 * A parsed script. Parsing never fails: a script with mistakes gives the [problems], and everything that could
 * still be read. Check [isValid], or call [requireValid], before trusting the contents.
 */
class DslFile internal constructor(
    /** The text that was parsed. */
    val text: String,
    override val statements: List<DslValue>,
    /** The comments, in the order of the script. They are not part of the statements. */
    val comments: List<DslComment>,
    /**
     * What is wrong with the script, in the order of the script: its syntax errors and, when it was parsed with a
     * schema, the statements the schema does not allow.
     */
    val problems: List<DslProblem>,
) : DslContainer {
    /** Whether the script has no errors. */
    val isValid: Boolean get() = problems.none { it.severity == DslSeverity.ERROR }

    /** This file when it [isValid]; a [DslSyntaxException] with the [problems] when not. */
    fun requireValid(): DslFile = if (isValid) this else throw DslSyntaxException(problems)

    override fun toString(): String = text
}

/** Anything that can be a statement or an argument. [toString] gives its [source]. */
sealed class DslValue {
    /** Where it is in the script. */
    abstract val range: DslRange

    /** How it is written in the script. */
    abstract val source: String

    /** The text of a string; null for anything else. */
    open fun asString(): String? = null

    /** A whole number that fits in an `Int`; null for anything else. */
    open fun asInt(): Int? = null

    /** A whole number that fits in a `Long`; null for anything else. */
    open fun asLong(): Long? = null

    /** A number; null for anything else. */
    open fun asDouble(): Double? = null

    /** `true` or `false`; null for anything else. */
    open fun asBoolean(): Boolean? = null

    /** A call; null for anything else. */
    open fun asCall(): DslCall? = null

    final override fun toString(): String = source
}

/**
 * A string, `"..."` or `"""..."""` ([raw]). [value] is what is between the quotes, with escapes such as `\n`
 * resolved. A template such as `${name}` is not filled in: it is in [value] as it is written.
 */
class DslString internal constructor(
    val value: String,
    val raw: Boolean,
    override val range: DslRange,
    override val source: String,
) : DslValue() {
    override fun asString(): String = value
}

/**
 * A number, as Kotlin writes it: `3`, `1_000`, `10L`, `0xFF`, `0b101`, `1.5`, `2.5f`, `1e3`. [value] is null
 * when it is not one of those, such as `12abc`; the script has no problem for that, as a DSL may give it a meaning.
 */
class DslNumber internal constructor(
    override val range: DslRange,
    override val source: String,
) : DslValue() {
    private val parsed: Number? = parseNumber(source)

    /** The number, null when the text is not a number. A whole number over 2^53 is rounded: see [asLong]. */
    val value: Double? get() = parsed?.toDouble()

    /** Whether it is written as a whole number, without a fraction, an exponent or an `f`. */
    val isWhole: Boolean get() = parsed is Long

    override fun asInt(): Int? = asLong()?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()

    override fun asLong(): Long? = parsed as? Long

    override fun asDouble(): Double? = value
}

/** `true` or `false`. */
class DslBoolean internal constructor(
    val value: Boolean,
    override val range: DslRange,
    override val source: String,
) : DslValue() {
    override fun asBoolean(): Boolean = value
}

/** `null`. */
class DslNull internal constructor(
    override val range: DslRange,
    override val source: String,
) : DslValue()

/**
 * A name as a value, such as a constant: `STRICT`. A statement that is only a name is a [DslCall]. With brackets
 * after it, [index] is the number of `route[0]` and [key] the string of `database["main"]`; each null without one.
 */
class DslName internal constructor(
    val name: String,
    override val range: DslRange,
    override val source: String,
    val index: Int? = null,
    val key: String? = null,
) : DslValue()

/**
 * `receiver.selector`, such as `Level.STRICT` or `config.limit(3)`. Of `a.b.c` the receiver is `a.b` and the
 * selector `c`.
 */
class DslQualified internal constructor(
    val receiver: DslValue,
    val selector: DslValue,
    override val range: DslRange,
    override val source: String,
) : DslValue() {
    /** The dotted name, such as `"Level.STRICT"`, when every part is a name; null when a part is a call. */
    val path: String?
        get() {
            val first = when (receiver) {
                is DslName -> receiver.name
                is DslQualified -> receiver.path
                else -> null
            }
            val last = (selector as? DslName)?.name
            return if (first != null && last != null) "$first.$last" else null
        }
}

/**
 * A call: `name(arguments) { block }`, where the arguments and the block can be left out: a statement that is only
 * a name, such as `strict`, is a call without arguments. Its [statements], and
 * with them [calls] and the other functions of [DslContainer], are those of the [block]: empty without one.
 */
class DslCall internal constructor(
    /** The name of the function that is called. */
    val name: String,
    /** The arguments between the parentheses, in the order of the script. Empty without parentheses. */
    val arguments: List<DslArgument>,
    /** The block between braces after the call; null when it has none. */
    val block: DslBlock?,
    override val range: DslRange,
    override val source: String,
) : DslValue(), DslContainer {
    override val statements: List<DslValue> get() = block?.statements.orEmpty()

    /** The value of the argument at [index], counted from 0 over all arguments; null when there are fewer. */
    fun argument(index: Int): DslValue? = arguments.getOrNull(index)?.value

    /** The value of the argument that is named [name], as in `name = value`; null when there is none. */
    fun argument(name: String): DslValue? = arguments.firstOrNull { it.name == name }?.value

    override fun asCall(): DslCall = this
}

/** An argument of a call, by position (`"a"`) or by [name] (`name = "a"`). */
class DslArgument internal constructor(
    /** The name of a named argument; null for an argument by position. */
    val name: String?,
    val value: DslValue,
    /** Where it is in the script, its name included. */
    val range: DslRange,
) {
    override fun toString(): String = if (name == null) value.source else "$name = ${value.source}"
}

/** The statements between braces: the block of a call, or a block on its own. */
class DslBlock internal constructor(
    override val statements: List<DslValue>,
    override val range: DslRange,
    override val source: String,
) : DslValue(), DslContainer

/** A comment: `// ...` or `/* ... */` ([block]). */
class DslComment internal constructor(
    /** The comment without its `//` or its `/*` and `*/`, and without the spaces around it. */
    val text: String,
    val block: Boolean,
    val range: DslRange,
    /** How it is written in the script. */
    val source: String,
) {
    override fun toString(): String = source
}

enum class DslSeverity { ERROR, WARNING, INFORMATION, HINT }

/**
 * Something that is wrong with a script: a syntax error, such as a missing `)`, `}` or `"`, or a statement that
 * the schema the script was parsed with does not allow.
 */
class DslProblem internal constructor(
    val message: String,
    val severity: DslSeverity,
    val range: DslRange,
    /** What kind of problem it is: [SYNTAX], or one of the others for a script that is parsed with a schema. */
    val code: String,
) {
    /** Whether it is a syntax error, and not something the schema does not allow. */
    val isSyntax: Boolean get() = code == SYNTAX

    companion object {
        /** A syntax error. */
        const val SYNTAX: String = Checker.SYNTAX

        /** A statement that is not a keyword of the schema. */
        const val UNKNOWN_KEYWORD: String = Checker.UNKNOWN_KEYWORD

        /** A keyword where the schema does not allow it. */
        const val MISPLACED_KEYWORD: String = Checker.MISPLACED_KEYWORD

        /** A block after a keyword that takes none. */
        const val UNEXPECTED_BLOCK: String = Checker.UNEXPECTED_BLOCK

        /** A statement that is not a call or a name, such as a string, where the schema wants a keyword. */
        const val UNEXPECTED_STATEMENT: String = Checker.UNEXPECTED_STATEMENT

        /** A keyword without a keyword that the schema requires in its block. */
        const val MISSING_KEYWORD: String = Checker.MISSING_KEYWORD

        /** A keyword for the second time in a block where the schema allows it once. */
        const val REPEATED_KEYWORD: String = Checker.REPEATED_KEYWORD
    }

    /** The place and the message, such as `3:14: Missing ')' to end the arguments of the call`. */
    override fun toString(): String = "${range.start}: $message"
}

/** Thrown for a script with errors, by [DslFile.requireValid]. The message has every problem on a line. */
class DslSyntaxException(val problems: List<DslProblem>) : RuntimeException(problems.joinToString("\n"))

/** The value of a Kotlin number literal: a `Long` for a whole number, a `Double` for any other; null for neither. */
internal fun parseNumber(source: String): Number? {
    val text = source.replace("_", "")
    val whole = text.removeSuffix("L").removeSuffix("l").removeSuffix("U").removeSuffix("u")
    return when {
        text.startsWith("0x", ignoreCase = true) -> whole.drop(2).toLongOrNull(16)
        text.startsWith("0b", ignoreCase = true) -> whole.drop(2).toLongOrNull(2)
        else -> whole.toLongOrNull() ?: text.removeSuffix("f").removeSuffix("F").takeIf(decimal::matches)?.toDoubleOrNull()
    }
}

private val decimal = Regex("""\d+(\.\d+)?([eE]\d+)?""")
