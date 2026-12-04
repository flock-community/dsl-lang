package community.flock.dsl.language.analysis

/** A part of a dotted name such as "org.slf4j.Logger", and where it starts in the name. */
data class NameSegment(val text: String, val offset: Int) {
    /** By the Java naming conventions a part that starts with a capital names a class, the others a package. */
    val isClass: Boolean get() = text.firstOrNull()?.isUpperCase() == true
}

/** Dotted names, such as the package or class name "org.slf4j.Logger" in a string. */
object QualifiedNames {
    fun segments(name: String): List<NameSegment> {
        var offset = 0
        return name.split('.').map { segment -> NameSegment(segment, offset).also { offset += segment.length + 1 } }
    }

    /**
     * Whether [text] is a dotted name: two or more parts with a dot between them, each a name that starts with a
     * letter or '_' and has only letters, digits, '_' and '$' in it.
     */
    fun isQualifiedName(text: String): Boolean {
        val segments = segments(text)
        return segments.size > 1 && segments.all { it.isName() }
    }

    private fun NameSegment.isName(): Boolean {
        val first = text.firstOrNull() ?: return false
        return (first.isLetter() || first == '_') && text.all { it.isLetterOrDigit() || it == '_' || it == '$' }
    }
}
