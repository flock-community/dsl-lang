package community.flock.byterails.language.analysis

/** What a function of the DSL does, which decides how it is highlighted and shown in the outline. */
enum class FunctionRole {
    /** `byterails { }`, around all rules. */
    Root,

    /** A block that groups rules: `pkg("name") { }` and `slice { }`. */
    Block,

    /** A layout or language the rules start from, such as `kotlin()` and `hexagonalSpring()`. */
    Preset,

    /** A setting of the package it is in, such as `flat()`. */
    Option,

    /** A rule about a package or class, such as `allow("org.slf4j")`. */
    Rule,
}

/** What a function takes between its parentheses. */
enum class Parameters {
    None,

    /** One string with the name of a package or a class, such as "org.springframework.stereotype". */
    Name,
}

enum class Lambda { None, Optional, Required }

data class DslFunction(
    val name: String,
    val role: FunctionRole,
    val parameters: Parameters,
    val lambda: Lambda,
) {
    /** Whether the name in its argument declares a package, rather than refers to one. */
    val declares: Boolean get() = role == FunctionRole.Block && parameters == Parameters.Name
}

/** The functions of the byterails DSL. */
object Vocabulary {
    val functions: Map<String, DslFunction> = listOf(
        DslFunction("byterails", FunctionRole.Root, Parameters.None, Lambda.Required),
        DslFunction("kotlin", FunctionRole.Preset, Parameters.None, Lambda.None),
        DslFunction("hexagonalSpring", FunctionRole.Preset, Parameters.None, Lambda.None),
        DslFunction("slice", FunctionRole.Block, Parameters.None, Lambda.Required),
        DslFunction("pkg", FunctionRole.Block, Parameters.Name, Lambda.Optional),
        DslFunction("flat", FunctionRole.Option, Parameters.None, Lambda.None),
        DslFunction("allow", FunctionRole.Rule, Parameters.Name, Lambda.None),
        DslFunction("exclusive", FunctionRole.Rule, Parameters.Name, Lambda.None),
        DslFunction("exported", FunctionRole.Rule, Parameters.Name, Lambda.None),
    ).associateBy { it.name }

    operator fun get(name: String): DslFunction? = functions[name]

    /** Kotlin literals that read as a name. */
    val literals: Set<String> = setOf("true", "false", "null")
}

/** The parts of a package or class name, such as "org.slf4j.Logger": each segment and where it starts in the name. */
data class NameSegment(val text: String, val offset: Int) {
    /** By the Java naming conventions a segment that starts with a capital names a class, the others a package. */
    val isClass: Boolean get() = text.firstOrNull()?.isUpperCase() == true
}

object QualifiedNames {
    fun segments(name: String): List<NameSegment> {
        var offset = 0
        return name.split('.').map { segment -> NameSegment(segment, offset).also { offset += segment.length + 1 } }
    }

    /** Why [name] is not a valid package or class name, or null when it is. */
    fun problem(name: String): String? {
        if (name.isEmpty()) return "The name is empty"
        if (name.startsWith('.') || name.endsWith('.')) return "A name cannot start or end with '.'"
        if (".." in name) return "A name cannot have '..' in it"
        if (name.any { it.isWhitespace() }) return "A name cannot have a space in it"
        for (segment in segments(name)) {
            val first = segment.text.first()
            if (!first.isLetter() && first != '_' && first != '$') {
                return "'${segment.text}' cannot be part of a name: a part starts with a letter, '_' or '$'"
            }
            val invalid = segment.text.firstOrNull { !it.isLetterOrDigit() && it != '_' && it != '$' }
            if (invalid != null) return "'$invalid' cannot be in a package or class name"
        }
        return null
    }
}
