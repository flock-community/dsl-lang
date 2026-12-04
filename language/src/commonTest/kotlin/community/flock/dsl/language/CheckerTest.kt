package community.flock.dsl.language

import community.flock.dsl.language.analysis.DslDocument
import community.flock.dsl.language.analysis.Severity
import kotlin.test.Test
import kotlin.test.assertEquals

class CheckerTest {
    private fun problems(text: String) = DslDocument(text).problems.map {
        "${text.substring(it.range.start, it.range.end)}: ${it.severity} ${it.code}: ${it.message}"
    }

    @Test
    fun the_sample_has_no_problems() {
        assertEquals(emptyList(), problems(sample))
    }

    @Test
    fun any_function_is_fine() {
        assertEquals(emptyList(), problems("service(\"orders\") {\n    replicas(3)\n    whatever(\"x\", y = true) { }\n    slice\n}"))
    }

    @Test
    fun syntax_errors_are_errors() {
        val problem = DslDocument("allow(\"x\"").problems.single()
        assertEquals(Severity.Error, problem.severity)
        assertEquals("syntax", problem.code)
    }
}
