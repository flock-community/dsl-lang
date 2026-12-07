package community.flock.dsl.language

import community.flock.dsl.language.analysis.DslDocument
import community.flock.dsl.language.analysis.HighlightType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HighlighterTest {
    /** The highlights of [text] as "text type". */
    private fun highlights(text: String): List<String> = DslDocument(text).highlights.map { highlight ->
        "${text.substring(highlight.range.start, highlight.range.end)} ${highlight.type}"
    }

    @Test
    fun what_is_between_the_brackets_of_a_name_is_a_number_or_a_string() {
        assertEquals(
            listOf("item Function", "service Variable", "\"orders\" String", "route Property", "1 Number"),
            highlights("item(service[\"orders\"].route[1])"),
        )
    }

    @Test
    fun a_call_with_a_block_is_a_keyword_and_any_other_call_a_function() {
        assertEquals(
            listOf(
                "service Keyword",
                "\"orders\" String",
                "replicas Function",
                "3 Number",
                "routes Keyword",
                "get Function",
                "\"/orders\" String",
            ),
            highlights("service(\"orders\") {\n    replicas(3)\n    routes {\n        get(\"/orders\")\n    }\n}"),
        )
    }

    @Test
    fun a_name_on_its_own_is_a_call_without_parentheses() {
        assertEquals(
            listOf("rules Keyword", "kotlin Function", "hexagonalSpring Function", "strict Function", "true Keyword"),
            highlights("rules {\n    kotlin\n    hexagonalSpring()\n}\nstrict; true"),
        )
    }

    @Test
    fun a_name_that_is_a_value_is_not_a_call() {
        assertEquals(
            listOf("level Function", "STRICT Variable", "mode Function", "Level Variable", "STRICT Property"),
            highlights("level(STRICT)\nmode(Level.STRICT)"),
        )
    }

    @Test
    fun the_parts_of_a_dotted_name_in_a_string() {
        assertEquals(
            listOf(
                "exclusive Function",
                "\" String",
                "org Namespace",
                "springframework Namespace",
                "context Namespace",
                "annotation Namespace",
                "Configuration Class",
                "\" String",
            ),
            highlights("exclusive(\"org.springframework.context.annotation.Configuration\")"),
        )
    }

    @Test
    fun a_string_that_is_not_a_dotted_name_stays_a_string() {
        assertEquals(
            listOf(
                "title Function", "\"Hello, world.\" String",
                "version Function", "\"1.0\" String",
                "name Function", "\"api\" String",
                "allow Function", "\"org..slf4j\" String",
                "allow Function", "\"org\\u002eslf4j\" String",
                "allow Function", "\"\"\"org.slf4j\"\"\" String",
            ),
            highlights(
                "title(\"Hello, world.\")\nversion(\"1.0\")\nname(\"api\")\nallow(\"org..slf4j\")\n" +
                    "allow(\"org\\u002eslf4j\")\nallow(\"\"\"org.slf4j\"\"\")",
            ),
        )
    }

    @Test
    fun comments() {
        assertEquals(
            listOf(
                "// Rules Comment",
                "allow Function",
                "\" String",
                "org Namespace",
                "Foo Class",
                "\" String",
                "// FooUser Comment",
                "/* done */ Comment",
            ),
            highlights("// Rules\nallow(\"org.Foo\") // FooUser\n/* done */"),
        )
    }

    @Test
    fun named_arguments_names_and_literals() {
        assertEquals(
            listOf(
                "layout Function",
                "name Parameter",
                "\"x\" String",
                "strict Parameter",
                "true Keyword",
                "size Parameter",
                "3 Number",
                "base Variable",
                "value Property",
            ),
            highlights("layout(name = \"x\", strict = true, size = 3)\nbase.value"),
        )
    }

    @Test
    fun the_whole_sample_is_highlighted_in_order() {
        val document = DslDocument(sample)
        val highlights = document.highlights
        highlights.zipWithNext().forEach { (a, b) -> assertTrue(a.range.end <= b.range.start, "$a overlaps $b") }
        assertEquals(document.script.comments.size, highlights.count { it.type == HighlightType.Comment })
        fun names(type: HighlightType) = highlights.filter { it.type == type }.map { sample.substring(it.range.start, it.range.end) }.toSet()
        assertEquals(setOf("byterails", "pkg", "slice"), names(HighlightType.Keyword))
        assertEquals(setOf("kotlin", "hexagonalSpring", "flat", "allow", "exclusive", "exported"), names(HighlightType.Function))
        val classes = names(HighlightType.Class)
        assertTrue("Configuration" in classes && "PersonEntityMapperKt" in classes && "ApplicationConstants" in classes)
    }
}
