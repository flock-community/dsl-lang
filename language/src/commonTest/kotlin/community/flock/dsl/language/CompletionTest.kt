package community.flock.dsl.language

import community.flock.dsl.language.analysis.DslDocument
import community.flock.dsl.language.schema.Keyword
import community.flock.dsl.language.schema.Parameter
import community.flock.dsl.language.schema.Schema
import kotlin.test.Test
import kotlin.test.assertEquals

class CompletionTest {
    private val services = Schema(
        root = listOf("service"),
        keywords = listOf(
            Keyword("service", block = listOf("replicas", "uses", "strict", "routes", "free", "group", "each"), arguments = listOf(Parameter("name", "string"))),
            Keyword("replicas", arguments = listOf(Parameter("count", "number"))),
            Keyword("uses", arguments = listOf(Parameter("name", "string"))),
            Keyword("strict", arguments = emptyList()),
            Keyword("routes", block = listOf("post"), arguments = emptyList()),
            Keyword("post", arguments = listOf(Parameter("name", "string"), Parameter("flag", "boolean"), Parameter("value", "any"))),
            Keyword("free"),
            Keyword("group", block = emptyList()),
            Keyword("each", block = emptyList(), arguments = listOf(Parameter("name", "string"))),
        ),
    )

    /** The names offered at the `|` in [text]. */
    private fun at(text: String): List<String> {
        val offset = text.indexOf('|')
        return DslDocument(text.removeRange(offset, offset + 1), rules).completions(offset).map { it.name }
    }

    /** What is written for the keyword [name] at the `|` in [text]. */
    private fun snippet(name: String, text: String): String {
        val offset = text.indexOf('|')
        return DslDocument(text.removeRange(offset, offset + 1), services).proposals(offset).single { it.keyword.name == name }.snippet
    }

    @Test
    fun a_keyword_is_written_with_its_parentheses_and_its_block() {
        // A string gets its quotes, and the block its braces
        assertEquals("service(\"$1\") {\n\t$0\n}", snippet("service", "|"))
        assertEquals("routes {\n\t$0\n}", snippet("routes", "service(\"a\") { ro| }"))
        assertEquals("replicas($1)", snippet("replicas", "service(\"a\") { | }"))
        assertEquals("uses(\"$1\")", snippet("uses", "service(\"a\") { | }"))
        assertEquals("strict()", snippet("strict", "service(\"a\") { | }"))
        assertEquals("post(\"$1\", \${2|true,false|}, $3)", snippet("post", "service(\"a\") { routes { | } }"))
        // Of free the schema does not say what it takes
        assertEquals("free($1)", snippet("free", "service(\"a\") { | }"))
        assertEquals("group {\n\t$0\n}", snippet("group", "service(\"a\") { | }"))
        assertEquals("each(\"$1\") {\n\t$0\n}", snippet("each", "service(\"a\") { | }"))
    }

    @Test
    fun what_is_there_already_is_not_written_again() {
        assertEquals("service", snippet("service", "serv|(\"a\") { }"))
        assertEquals("service", snippet("service", "|service(\"a\") { }"))
        assertEquals("uses", snippet("uses", "service(\"a\") { us|(\"b\") }"))
        assertEquals("service(\"$1\")", snippet("service", "serv| { }"))
        assertEquals("routes", snippet("routes", "service(\"a\") {\n    rou|\n    {\n    }\n}"))
        // The arguments of the next statement are not those of this one
        assertEquals("uses(\"$1\")", snippet("uses", "service(\"a\") {\n    us|\n    uses(\"b\")\n}"))
        assertEquals("uses(\"$1\")", snippet("uses", "service(\"a\") {\n    us| // (\n}"))
    }

    @Test
    fun a_name_that_is_not_plain_is_escaped() {
        val schema = Schema(listOf("a\$b}"), listOf(Keyword("a\$b}")))
        assertEquals("a\\\$b\\}($1)", DslDocument("", schema).proposals(0).single().snippet)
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
