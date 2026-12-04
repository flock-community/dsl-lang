package community.flock.byterails.language

import community.flock.byterails.language.analysis.ByterailsDocument
import community.flock.byterails.language.analysis.Severity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CheckerTest {
    private fun problems(text: String) = ByterailsDocument(text).problems.map {
        "${text.substring(it.range.start, it.range.end)}: ${it.severity} ${it.code}: ${it.message}"
    }

    @Test
    fun the_sample_has_no_problems() {
        assertEquals(emptyList(), problems(sample))
    }

    @Test
    fun syntax_errors_are_errors() {
        val problem = ByterailsDocument("allow(\"x\"").problems.single()
        assertEquals(Severity.Error, problem.severity)
        assertEquals("syntax", problem.code)
    }

    @Test
    fun unknown_function() {
        assertEquals(
            listOf(
                "alow: Warning unknown-function: Unknown function 'alow'. The byterails DSL has " +
                    "allow, byterails, exclusive, exported, flat, hexagonalSpring, kotlin, pkg, slice",
            ),
            problems("pkg(\"a\") {\n    alow(\"x\")\n}"),
        )
    }

    @Test
    fun arguments() {
        assertEquals(
            listOf(
                "(\"x\"): Warning arguments: 'kotlin' takes no arguments",
                "(): Warning arguments: 'allow' takes the name of a package or class, such as allow(\"org.slf4j\")",
                "(org): Warning arguments: 'exclusive' takes the name of a package or class, such as exclusive(\"org.slf4j\")",
                "(\"a\", \"b\"): Warning arguments: 'pkg' takes the name of a package or class, such as pkg(\"org.slf4j\")",
            ),
            problems("kotlin(\"x\")\nallow()\nexclusive(org)\npkg(\"a\", \"b\")"),
        )
    }

    @Test
    fun invalid_names() {
        assertEquals(
            listOf(
                "\"\": Error invalid-name: The name is empty",
                "\".org\": Error invalid-name: A name cannot start or end with '.'",
                "\"org..x\": Error invalid-name: A name cannot have '..' in it",
                "\"org.1x\": Error invalid-name: '1x' cannot be part of a name: a part starts with a letter, '_' or '$'",
                "\"org.spring-framework\": Error invalid-name: '-' cannot be in a package or class name",
                "\"org. x\": Error invalid-name: A name cannot have a space in it",
            ),
            problems("allow(\"\")\nallow(\".org\")\nallow(\"org..x\")\nallow(\"org.1x\")\nallow(\"org.spring-framework\")\nallow(\"org. x\")"),
        )
    }

    @Test
    fun blocks() {
        assertEquals(
            listOf(
                "slice: Warning block: 'slice' needs a block: slice { ... }",
                "{ }: Warning block: 'allow' takes no block",
            ),
            problems("slice\nallow(\"x\") { }"),
        )
        assertEquals(
            listOf(
                "kotlin: Warning arguments: 'kotlin' needs parentheses: kotlin()",
                "allow: Warning arguments: 'allow' needs a name: allow(\"...\")",
            ),
            problems("kotlin\nallow"),
        )
    }

    @Test
    fun duplicates_in_the_same_block() {
        val text = "pkg(\"a\") {\n    allow(\"x\")\n    allow(\"x\")\n}\npkg(\"b\") {\n    allow(\"x\")\n}\npkg(\"a\")"
        assertEquals(
            listOf(
                "allow(\"x\"): Warning duplicate: allow(\"x\") is already in this block",
                "pkg(\"a\"): Warning duplicate: pkg(\"a\") is already declared in this block: merge the two",
            ),
            problems(text),
        )
        assertTrue(ByterailsDocument(text).problems.first().unnecessary)
    }
}
