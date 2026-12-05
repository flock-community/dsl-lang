package community.flock.dsl.language

import community.flock.dsl.language.analysis.DslDocument
import community.flock.dsl.language.schema.Keyword
import community.flock.dsl.language.schema.Schema
import kotlin.test.Test
import kotlin.test.assertEquals

internal val rules = Schema(
    root = listOf("rules"),
    keywords = listOf(
        Keyword("rules", block = listOf("kotlin", "pkg", "slice")),
        Keyword("kotlin"),
        Keyword("slice", block = listOf("pkg"), description = "What every slice gets"),
        Keyword("pkg", block = listOf("pkg", "flat", "allow")),
        Keyword("flat"),
        Keyword("allow", description = "What the package may use"),
        Keyword("empty", block = emptyList()),
        Keyword("service", block = listOf("replicas", "routes", "kotlin"), required = listOf("replicas", "routes"), single = listOf("routes", "kotlin")),
        Keyword("replicas"),
        Keyword("routes"),
    ),
)

class SchemaCheckerTest {
    private fun problems(text: String) = DslDocument(text, rules).problems.map {
        "${text.substring(it.range.start, it.range.end)}: ${it.code}: ${it.message}"
    }

    @Test
    fun what_the_schema_allows_has_no_problems() {
        val text = """
            // Rules
            rules {
                kotlin()
                slice { pkg("domain") { } }
                pkg("api") {
                    flat()
                    allow("org.Foo", transitive = true, via = anything(1) { whatever() })
                    pkg("nested") { allow("x") }
                }
            }
        """.trimIndent()
        assertEquals(emptyList(), problems(text))
    }

    @Test
    fun a_name_the_schema_does_not_have_is_unknown() {
        assertEquals(
            listOf("pkgs: unknown-keyword: Unknown keyword 'pkgs'. Allowed here: kotlin, pkg, slice"),
            problems("rules {\n    pkgs(\"api\")\n}"),
        )
    }

    @Test
    fun a_keyword_in_the_wrong_block_is_not_allowed() {
        assertEquals(
            listOf("allow: misplaced-keyword: 'allow' is not allowed in 'rules'. Allowed here: kotlin, pkg, slice"),
            problems("rules {\n    allow(\"x\")\n}"),
        )
    }

    @Test
    fun a_keyword_that_is_not_a_root_is_not_allowed_at_the_top() {
        assertEquals(
            listOf("pkg: misplaced-keyword: 'pkg' is not allowed at the top of the file. Allowed here: rules"),
            problems("pkg(\"api\") { flat() }"),
        )
    }

    @Test
    fun a_keyword_without_a_block_does_not_take_one() {
        assertEquals(
            listOf("{: unexpected-block: 'flat' does not take a block"),
            problems("rules { pkg(\"a\") { flat { allow(\"x\") } } }"),
        )
    }

    @Test
    fun an_empty_block_allows_nothing() {
        assertEquals(
            listOf(
                "empty: misplaced-keyword: 'empty' is not allowed at the top of the file. Allowed here: rules",
                "flat: misplaced-keyword: 'flat' is not allowed in 'empty'. Nothing is allowed here",
            ),
            problems("empty { flat() }"),
        )
    }

    @Test
    fun in_an_unknown_keyword_the_names_are_still_checked() {
        assertEquals(
            listOf(
                "package: unknown-keyword: Unknown keyword 'package'. Allowed here: kotlin, pkg, slice",
                "nope: unknown-keyword: Unknown keyword 'nope'",
            ),
            problems("rules {\n    package(\"api\") {\n        allow(\"x\")\n        nope()\n    }\n}"),
        )
    }

    @Test
    fun a_name_without_arguments_is_checked_as_a_keyword() {
        assertEquals(
            listOf("pk: unknown-keyword: Unknown keyword 'pk'. Allowed here: kotlin, pkg, slice"),
            problems("rules {\n    kotlin\n    pk\n}"),
        )
    }

    @Test
    fun a_statement_that_is_not_a_call_is_not_a_keyword() {
        assertEquals(
            listOf(
                "\"text\": unexpected-statement: Expected a keyword. Allowed here: kotlin, pkg, slice",
                "42: unexpected-statement: Expected a keyword. Allowed here: kotlin, pkg, slice",
                "a.kotlin(): unexpected-statement: Expected a keyword. Allowed here: kotlin, pkg, slice",
            ),
            problems("rules {\n    \"text\"\n    42\n    a.kotlin()\n}"),
        )
    }

    @Test
    fun a_keyword_that_is_required_has_to_stand_in_the_block() {
        val schema = Schema(listOf("service"), rules.keywords.values.toList())
        fun problems(text: String) = DslDocument(text, schema).problems.map {
            "${text.substring(it.range.start, it.range.end)}: ${it.code}: ${it.message}"
        }
        assertEquals(emptyList(), problems("service {\n    routes\n    replicas(3)\n    replicas\n}"))
        assertEquals(
            listOf("service: missing-keyword: 'service' requires 'routes' in its block"),
            problems("service {\n    replicas(3)\n    kotlin()\n}"),
        )
        assertEquals(
            listOf("service: missing-keyword: 'service' requires 'replicas', 'routes' in its block"),
            problems("service(\"orders\")"),
        )
        // In a block of another keyword it does not count
        assertEquals(
            listOf(
                "service: missing-keyword: 'service' requires 'replicas' in its block",
                "{: unexpected-block: 'routes' does not take a block",
            ),
            problems("service {\n    routes { replicas(3) }\n}"),
        )
    }

    @Test
    fun a_single_keyword_stands_in_the_block_at_most_once() {
        val schema = Schema(listOf("service"), rules.keywords.values.toList())
        fun problems(text: String) = DslDocument(text, schema).problems.map {
            "${it.range.start}: ${it.code}: ${it.message}"
        }
        // kotlin is single and not required: none is fine, and so is one in each of two blocks
        assertEquals(emptyList(), problems("service {\n    routes\n    replicas(1)\n}\nservice {\n    kotlin()\n    routes\n    replicas(1)\n}"))
        val text = "service {\n    routes\n    replicas(1)\n    routes()\n    kotlin\n    routes\n}"
        assertEquals(
            listOf(
                "${text.indexOf("routes()")}: repeated-keyword: 'routes' may stand in 'service' only once",
                "${text.lastIndexOf("routes")}: repeated-keyword: 'routes' may stand in 'service' only once",
            ),
            problems(text),
        )
    }

    @Test
    fun syntax_errors_are_reported_next_to_those_of_the_schema() {
        assertEquals(listOf("unknown-keyword", "syntax"), DslDocument("rules {\n    nope(\"x\"\n}", rules).problems.map { it.code })
    }

    @Test
    fun the_names_a_schema_uses_but_does_not_define() {
        val schema = Schema(listOf("a", "b"), listOf(Keyword("a", block = listOf("a", "c"))))
        assertEquals(listOf("root" to "b", "the block of 'a'" to "c"), schema.undefined())
        assertEquals(emptyList(), rules.undefined())
    }

    @Test
    fun what_a_schema_requires_or_takes_once_but_does_not_allow() {
        val schema = Schema(
            listOf("a"),
            listOf(Keyword("a", block = listOf("b"), required = listOf("b", "c"), single = listOf("b", "a")), Keyword("b", required = listOf("a")), Keyword("c")),
        )
        assertEquals(listOf("required of 'a'" to "c", "single of 'a'" to "a", "required of 'b'" to "a"), schema.outsideBlock())
        assertEquals(emptyList(), rules.outsideBlock())
    }
}
