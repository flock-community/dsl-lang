package community.flock.byterails.language

import community.flock.byterails.language.analysis.ByterailsDocument
import community.flock.byterails.language.analysis.HighlightModifier
import community.flock.byterails.language.analysis.HighlightType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HighlighterTest {
    /** The highlights of [text] as "text type", with the modifiers after the type. */
    private fun highlights(text: String): List<String> = ByterailsDocument(text).highlights.map { highlight ->
        val modifiers = highlight.modifiers.joinToString("") { "+${it.name}" }
        "${text.substring(highlight.range.start, highlight.range.end)} ${highlight.type}$modifiers"
    }

    @Test
    fun structure_presets_and_rules() {
        assertEquals(
            listOf(
                "byterails Keyword+DefaultLibrary",
                "kotlin Macro+DefaultLibrary",
                "slice Keyword+DefaultLibrary",
                "exported Function+DefaultLibrary",
                "\" String",
                "domain Namespace",
                "services Namespace",
                "\" String",
            ),
            highlights("byterails {\n    kotlin()\n    slice {\n        exported(\"domain.services\")\n    }\n}"),
        )
    }

    @Test
    fun a_package_declaration_and_a_class() {
        assertEquals(
            listOf(
                "pkg Keyword+DefaultLibrary",
                "\" String",
                "api Namespace+Declaration",
                "\" String",
                "flat Macro+DefaultLibrary",
                "exclusive Function+DefaultLibrary",
                "\" String",
                "org Namespace",
                "springframework Namespace",
                "context Namespace",
                "annotation Namespace",
                "Configuration Class",
                "\" String",
            ),
            highlights("pkg(\"api\") {\n    flat()\n    exclusive(\"org.springframework.context.annotation.Configuration\")\n}"),
        )
    }

    @Test
    fun comments() {
        assertEquals(
            listOf(
                "// Rules Comment",
                "allow Function+DefaultLibrary",
                "\" String",
                "Foo Class",
                "\" String",
                "// FooUser Comment",
                "/* done */ Comment",
            ),
            highlights("// Rules\nallow(\"Foo\") // FooUser\n/* done */"),
        )
    }

    @Test
    fun unknown_functions_and_other_expressions() {
        assertEquals(
            listOf(
                "deny Function",
                "\"org.slf4j\" String",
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
            highlights("deny(\"org.slf4j\")\nlayout(name = \"x\", strict = true, size = 3)\nbase.value"),
        )
    }

    @Test
    fun a_name_that_is_not_valid_stays_a_string() {
        assertEquals(
            listOf("allow Function+DefaultLibrary", "\"org..slf4j\" String"),
            highlights("allow(\"org..slf4j\")"),
        )
        assertEquals(
            listOf("allow Function+DefaultLibrary", "\"org\\u002eslf4j\" String"),
            highlights("allow(\"org\\u002eslf4j\")"),
        )
    }

    @Test
    fun the_whole_sample_is_highlighted_in_order() {
        val document = ByterailsDocument(sample)
        val highlights = document.highlights
        highlights.zipWithNext().forEach { (a, b) -> assertTrue(a.range.end <= b.range.start, "$a overlaps $b") }
        assertEquals(document.script.comments.size, highlights.count { it.type == HighlightType.Comment })
        assertEquals(59, highlights.count { it.type == HighlightType.Keyword && sample.substring(it.range.start, it.range.end) == "pkg" })
        val declared = highlights.filter { HighlightModifier.Declaration in it.modifiers }
        assertTrue(declared.all { it.type == HighlightType.Namespace })
        val classes = highlights.filter { it.type == HighlightType.Class }.map { sample.substring(it.range.start, it.range.end) }.toSet()
        assertTrue("Configuration" in classes && "PersonEntityMapperKt" in classes && "ApplicationConstants" in classes)
    }
}
