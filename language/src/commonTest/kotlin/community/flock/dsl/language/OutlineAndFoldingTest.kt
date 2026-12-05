package community.flock.dsl.language

import community.flock.dsl.language.analysis.DslDocument
import community.flock.dsl.language.analysis.FoldingKind
import community.flock.dsl.language.analysis.FoldingRegion
import community.flock.dsl.language.analysis.OutlineSymbol
import community.flock.dsl.language.analysis.SymbolKind
import kotlin.test.Test
import kotlin.test.assertEquals

class OutlineAndFoldingTest {
    private val text = """
        |// Rules
        |// of the application
        |rules {
        |    strict()
        |    pkg("api") {
        |        allow("org.slf4j") // logging
        |    }
        |    group {
        |        exported(
        |            "domain"
        |        )
        |    }
        |}
    """.trimMargin()

    private fun OutlineSymbol.render(indent: String = ""): String =
        "$indent$name${detail?.let { " ($it)" } ?: ""} $kind\n" + children.joinToString("") { it.render("$indent  ") }

    @Test
    fun outline() {
        assertEquals(
            """
            |rules Module
            |  strict() Function
            |  api (pkg) Package
            |    org.slf4j (allow) Property
            |  group Namespace
            |    domain (exported) Property
            |
            """.trimMargin(),
            DslDocument(text).outline.joinToString("") { it.render() },
        )
    }

    @Test
    fun a_call_without_parentheses_is_in_the_outline_as_it_is_written() {
        assertEquals(
            "rules Module\n  kotlin Function\n  flat() Function\n",
            DslDocument("rules {\n    kotlin\n    flat()\n}").outline.joinToString("") { it.render() },
        )
    }

    @Test
    fun the_selection_of_a_package_is_its_name() {
        val api = DslDocument(text).outline.single().children[1]
        assertEquals("\"api\"", text.substring(api.selectionRange.start, api.selectionRange.end))
        assertEquals(SymbolKind.Package, api.kind)
    }

    @Test
    fun folding() {
        assertEquals(
            listOf(
                FoldingRegion(0, 1, FoldingKind.Comment),
                FoldingRegion(2, 11, FoldingKind.Region),
                FoldingRegion(4, 5, FoldingKind.Region),
                FoldingRegion(7, 10, FoldingKind.Region),
                FoldingRegion(8, 9, FoldingKind.Region),
            ),
            DslDocument(text).folding,
        )
    }

    @Test
    fun the_sample_has_an_outline_entry_per_package() {
        val root = DslDocument(sample).outline.single()
        assertEquals(40, root.children.size)
        assertEquals(listOf("kotlin()", "hexagonalSpring()", "api"), root.children.take(3).map { it.name })
    }
}
