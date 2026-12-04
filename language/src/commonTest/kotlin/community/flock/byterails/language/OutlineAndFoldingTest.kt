package community.flock.byterails.language

import community.flock.byterails.language.analysis.ByterailsDocument
import community.flock.byterails.language.analysis.FoldingKind
import community.flock.byterails.language.analysis.FoldingRegion
import community.flock.byterails.language.analysis.OutlineSymbol
import community.flock.byterails.language.analysis.SymbolKind
import kotlin.test.Test
import kotlin.test.assertEquals

class OutlineAndFoldingTest {
    private val text = """
        |// Rules
        |// of the application
        |byterails {
        |    kotlin()
        |    pkg("api") {
        |        allow("org.slf4j") // logging
        |    }
        |    slice {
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
            |byterails Module
            |  kotlin() Function
            |  api (pkg) Package
            |    org.slf4j (allow) Property
            |  slice Namespace
            |    domain (exported) Property
            |
            """.trimMargin(),
            ByterailsDocument(text).outline.joinToString("") { it.render() },
        )
    }

    @Test
    fun the_selection_of_a_package_is_its_name() {
        val api = ByterailsDocument(text).outline.single().children[1]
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
            ByterailsDocument(text).folding,
        )
    }

    @Test
    fun the_sample_has_an_outline_entry_per_package() {
        val root = ByterailsDocument(sample).outline.single()
        assertEquals(40, root.children.size)
        assertEquals(listOf("kotlin()", "hexagonalSpring()", "api"), root.children.take(3).map { it.name })
    }
}
