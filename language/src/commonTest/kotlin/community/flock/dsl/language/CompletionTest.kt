package community.flock.dsl.language

import community.flock.dsl.language.analysis.DslDocument
import kotlin.test.Test
import kotlin.test.assertEquals

class CompletionTest {
    /** The names offered at the `|` in [text]. */
    private fun at(text: String): List<String> {
        val offset = text.indexOf('|')
        return DslDocument(text.removeRange(offset, offset + 1), rules).completions(offset).map { it.name }
    }

    @Test
    fun the_roots_at_the_top_of_the_file() {
        assertEquals(listOf("rules"), at("|"))
        assertEquals(listOf("rules"), at("// Rules\n|\nrules { }"))
        assertEquals(listOf("rules"), at("rules { }\n|"))
        assertEquals(listOf("rules"), at("ru|"))
    }

    @Test
    fun the_keywords_of_the_block() {
        assertEquals(listOf("kotlin", "pkg", "slice"), at("rules {\n    |\n}"))
        assertEquals(listOf("kotlin", "pkg", "slice"), at("rules {|}"))
        assertEquals(listOf("pkg", "flat", "allow"), at("rules {\n    pkg(\"api\") {\n        allow(\"x\")\n        |\n    }\n}"))
        assertEquals(listOf("pkg"), at("rules { slice { | } }"))
        assertEquals(listOf("kotlin", "pkg", "slice"), at("rules { slice { } | }"))
    }

    @Test
    fun the_keywords_the_block_requires() {
        fun required(text: String): List<String> {
            val offset = text.indexOf('|')
            return DslDocument(text.removeRange(offset, offset + 1), rules).completions(offset).filter { it.required }.map { it.name }
        }
        assertEquals(listOf("replicas", "routes", "kotlin"), at("service { | }"))
        assertEquals(listOf("replicas", "routes"), required("service { | }"))
        // Also when it is there already: it is of the block that it is required
        assertEquals(listOf("replicas", "routes"), required("service {\n    routes\n    |\n}"))
        assertEquals(emptyList(), required("rules { | }"))
        assertEquals(emptyList(), required("|"))
    }

    @Test
    fun while_a_name_is_typed_or_changed() {
        assertEquals(listOf("pkg", "flat", "allow"), at("rules {\n    pkg(\"api\") {\n        al|\n    }\n}"))
        assertEquals(listOf("kotlin", "pkg", "slice"), at("rules {\n    pk|g(\"api\") { }\n}"))
        assertEquals(listOf("kotlin", "pkg", "slice"), at("rules {\n    |pkg(\"api\") { }\n}"))
    }

    @Test
    fun in_a_block_that_is_not_closed_yet() {
        assertEquals(listOf("kotlin", "pkg", "slice"), at("rules {\n    |"))
        assertEquals(listOf("pkg", "flat", "allow"), at("rules {\n    pkg(\"api\") {\n        flat()\n\n        |"))
    }

    @Test
    fun nothing_in_arguments_strings_and_comments() {
        assertEquals(emptyList(), at("rules { pkg(|) { } }"))
        assertEquals(emptyList(), at("rules { pkg(\"a|pi\") { } }"))
        assertEquals(emptyList(), at("rules { pkg(a = |) }"))
        assertEquals(emptyList(), at("rules { pkg(|"))
        assertEquals(emptyList(), at("rules {\n    // all|\n}"))
        assertEquals(emptyList(), at("rules { /* | */ }"))
        assertEquals(emptyList(), at("rules { \"lo|ose\" }"))
    }

    @Test
    fun nothing_where_no_keyword_can_stand() {
        assertEquals(emptyList(), at("rules { pkg(\"a\") { flat { | } } }"))
        assertEquals(emptyList(), at("rules { nope { | } }"))
        assertEquals(emptyList(), at("rules { empty { | } }"))
        assertEquals(emptyList(), at("rules { a.|\n}"))
        assertEquals(emptyList(), at("rules { a.b| }"))
    }

    @Test
    fun nothing_without_a_schema() {
        assertEquals(emptyList(), DslDocument("rules { }").completions(8))
    }
}
