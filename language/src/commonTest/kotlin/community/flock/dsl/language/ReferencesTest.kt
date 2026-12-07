package community.flock.dsl.language

import community.flock.dsl.language.analysis.DslDocument
import community.flock.dsl.language.schema.Keyword
import community.flock.dsl.language.schema.Parameter
import community.flock.dsl.language.schema.Schema
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReferencesTest {
    private val shop = Schema(
        root = listOf("service", "handler", "stages", "run"),
        keywords = listOf(
            Keyword(
                "service",
                block = listOf("database", "uses", "route", "replicas"),
                description = "A service",
                arguments = listOf(Parameter("name", Keyword.NAME)),
            ),
            Keyword("database", arguments = listOf(Parameter("name", Keyword.NAME))),
            Keyword("uses", arguments = listOf(Parameter("service", ref = listOf("service")))),
            Keyword("replicas", arguments = listOf(Parameter("count", Keyword.NUMBER))),
            Keyword(
                "route",
                arguments = listOf(
                    Parameter("method", enum = listOf("GET", "POST")),
                    Parameter("path", Keyword.STRING),
                    Parameter("auth", Keyword.BOOLEAN, optional = true),
                    Parameter("handler", ref = listOf("handler"), optional = true),
                    Parameter("retries", enum = listOf(0.0, 1.0, 3.0), optional = true),
                ),
            ),
            Keyword("handler", arguments = listOf(Parameter("name", Keyword.NAME))),
            Keyword("stages", block = listOf("step", "group")),
            Keyword("group", block = listOf("step"), arguments = listOf(Parameter("name", Keyword.NAME))),
            Keyword("step", block = emptyList(), arguments = listOf(Parameter("name", Keyword.NAME, optional = true))),
            Keyword("run", block = listOf("item", "store"), arguments = emptyList()),
            Keyword("item", arguments = listOf(Parameter("step", ref = listOf("step")))),
            Keyword("store", arguments = listOf(Parameter("in", ref = listOf("database", "service")))),
        ),
    )

    private fun problems(text: String) = DslDocument(text, shop).problems.map {
        "${text.substring(it.range.start, it.range.end)}: ${it.code}: ${it.message}"
    }

    /** What the reference at the `|` in [text] points at: the text of what is selected of it. */
    private fun target(text: String): String? {
        val offset = text.indexOf('|')
        val script = text.removeRange(offset, offset + 1)
        return DslDocument(script, shop).references!!.targetAt(offset)?.selection?.let { script.substring(it.start, it.end) }
    }

    /** What is offered at the `|` in [text]. */
    private fun values(text: String): List<String> {
        val offset = text.indexOf('|')
        return DslDocument(text.removeRange(offset, offset + 1), shop).values(offset).map { it.text }
    }

    @Test
    fun arguments_of_the_right_kind_have_no_problems() {
        val text = """
            handler("create")
            service("orders") {
                database("main")
                replicas(3)
                route("GET", "/orders")
                route("POST", "/orders", true, handler["create"], 3)
                route(path = "/orders", method = "POST", handler = handler["create"], auth = false)
            }
            service("billing") {
                uses(service["orders"])
            }
            run {
                store(database["main"])
                store(service["orders"].database["main"])
                store(service["billing"])
            }
        """.trimIndent()
        assertEquals(emptyList(), problems(text))
    }

    @Test
    fun an_argument_is_of_the_kind_the_schema_says() {
        assertEquals(
            listOf(
                "orders: invalid-argument: Expected a string: write \"orders\"",
                "\"3\": invalid-argument: Expected a number",
                "GET: invalid-argument: GET is not allowed. Expected one of \"GET\", \"POST\"",
                "1: invalid-argument: Expected a string",
                "\"yes\": invalid-argument: Expected true or false",
                "2: invalid-argument: 2 is not allowed. Expected one of 0, 1, 3",
            ),
            problems("service(orders) {\n replicas(\"3\")\n route(GET, 1, \"yes\", retries = 2)\n}"),
        )
    }

    @Test
    fun the_number_and_the_names_of_the_arguments_are_checked() {
        assertEquals(
            listOf(
                "route: missing-argument: 'route' misses 'path': a string",
                "replicas: missing-argument: 'replicas' misses 'count': a number",
                "2: unexpected-argument: 'replicas' takes at most 1 argument",
                "cache: unknown-argument: 'route' has no argument 'cache'. It has: method, path, auth, handler, retries",
                "method: repeated-argument: 'method' is given twice",
            ),
            problems("service(\"a\") {\n route(\"GET\")\n replicas\n replicas(1, 2)\n route(\"GET\", \"/\", cache = true)\n route(\"GET\", \"/\", method = \"GET\")\n}"),
        )
        assertEquals(listOf("1: unexpected-argument: 'run' takes no arguments"), problems("run(1) { }"))
    }

    @Test
    fun a_reference_has_to_exist_and_names_its_keyword() {
        assertEquals(
            listOf(
                "service[\"ordres\"]: unresolved-reference: Unknown service 'ordres'. Declared: orders, billing",
                "\"orders\": invalid-argument: Expected a reference to a service: write service[\"orders\"]",
                "orders: unresolved-reference: Expected a reference to a service: write service[\"orders\"]",
                "nothing: unresolved-reference: 'nothing' is not a keyword. A reference names the keyword of what it refers to, as in service[\"name\"]",
                "database[\"main\"]: unresolved-reference: Expected a reference to a service, but 'database[\"main\"]' is a database",
                "database[\"cache\"]: unresolved-reference: Unknown database 'cache'. Declared: main",
                "handler: unresolved-reference: 'service[\"orders\"]' has no 'handler'",
            ),
            problems(
                """
                service("orders") { database("main") }
                service("billing") {
                    uses(service["ordres"])
                    uses("orders")
                    uses(orders)
                    uses(nothing)
                    uses(database["main"])
                }
                run {
                    store(service["orders"].database["cache"])
                    store(service["orders"].handler)
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun a_path_goes_into_the_blocks() {
        val text = """
            service("build") { }
            stages {
                step("build") { }
                group("release") {
                    step("ship") { }
                    step { }
                }
                group("nightly") { step { } }
            }
            run {
                item(step["ship"])
                item(group["release"].step["ship"])
                item(stages.group["nightly"].step)
                item(stages.step)
                item(step["build"])
                store(service["build"])
                item(group["release"].step)
                item(step)
            }
        """.trimIndent()
        assertEquals(
            listOf(
                "group[\"release\"].step: ambiguous-reference: 'step' is ambiguous: 2 statements are a 'step'. Write which one it is, as in step[\"ship\"]",
                "step: ambiguous-reference: 'step' is ambiguous: 4 statements are a 'step'. Write which one it is, as in step[\"build\"]",
            ),
            problems(text),
        )
    }

    @Test
    fun an_index_says_which_of_the_statements_of_a_keyword() {
        val text = """
            stages {
                step("build") { }
                group("release") {
                    step { }
                    step("ship") { }
                }
            }
            stages { step { } }
            run {
                item(stages[0].step)
                item(stages[0].step[0])
                item(group["release"].step[1])
                item(stages[1].step)
                item(stages[0].group["release"].step[2])
                item(stages[2].step)
                item(step[0])
                item(stages[0].group[0])
                item(group["release"].queue[0])
            }
        """.trimIndent()
        assertEquals(
            listOf(
                "step[2]: unresolved-reference: 'group[\"release\"]' has 2 'step': the index goes from 0 to 1",
                "stages[2]: unresolved-reference: The script has 2 'stages': the index goes from 0 to 1",
                "step[0]: unresolved-reference: The script has no 'step'",
                "stages[0].group[0]: unresolved-reference: Expected a reference to a step, but 'group[0]' is a group",
                "queue[0]: unresolved-reference: 'queue' is not a keyword. A reference names the keyword of what it refers to, as in step[\"name\"]",
            ),
            problems(text),
        )
        assertEquals("ship", target(text.replace("group[\"release\"].step[1]", "group[\"release\"].step[|1]")))
        assertEquals("step", target(text.replace("item(stages[1].step)", "item(stages[1].st|ep)")))
        assertEquals("stages", target(text.replace("item(stages[1].step)", "item(stag|es[1].step)")))
    }

    @Test
    fun what_can_be_referred_to_is_offered_with_its_keyword() {
        val text = "stages {\n step { }\n group(\"release\") {\n  step { }\n  step(\"ship\") { }\n }\n}\nrun { item(§) }"
        fun at(written: String) = values(text.replace("§", written))
        assertEquals(listOf("stages.step", "group[\"release\"].step[0]", "step[\"ship\"]"), at("|"))
        assertEquals(listOf("stages.step", "group[\"release\"].step[0]", "step[\"ship\"]"), at("st|"))
        assertEquals(listOf("\"ship\"]", "0]"), at("group[\"release\"].step[|"))
        assertEquals(listOf("\"ship\"", "0"), at("group[\"release\"].step[|]"))
        assertEquals(listOf("ship"), at("group[\"release\"].step[\"|\"]"))
        assertEquals(listOf("ship"), at("step[\"sh|"))
        assertEquals(listOf("\"release\"]"), at("group[|"))
        assertEquals(listOf("step[0]", "step[\"ship\"]"), at("group[\"release\"].|"))
        assertEquals(listOf("step", "group[\"release\"]"), at("stages[0].|"))
    }

    @Test
    fun a_name_is_of_one_statement_of_its_keyword() {
        assertEquals(
            listOf(
                "\"a\": duplicate-name: 'a' is already declared as a service",
                "\"a\": duplicate-name: 'a' is already declared as a database",
            ),
            problems("service(\"a\") { database(\"a\") }\nservice(\"a\") { }\nservice(\"b\") { database(\"a\") }"),
        )
    }

    @Test
    fun only_the_first_argument_names_the_statement() {
        fun invalid(vararg arguments: Parameter) = Schema(listOf("a"), listOf(Keyword("a", arguments = arguments.toList()))).invalid()
        assertEquals(emptyList(), invalid(Parameter("name", Keyword.NAME), Parameter("size", Keyword.NUMBER)))
        assertEquals(
            listOf("the arguments of 'a' have 'name' as the name of the statement, which has to be the first argument"),
            invalid(Parameter("size", Keyword.NUMBER), Parameter("name", Keyword.NAME)),
        )
        assertEquals(
            listOf("the arguments of 'a' have more than one that names the statement"),
            invalid(Parameter("name", Keyword.NAME), Parameter("other", Keyword.NAME)),
        )
    }

    @Test
    fun a_reference_points_at_its_statement() {
        val text = "service(\"orders\") { database(\"main\") }\nstages { step { } }\nrun {\n store(service[\"orders\"].database[\"main\"])\n item(stages.step)\n}"
        assertEquals("main", target(text.replace("database[\"main\"])", "data|base[\"main\"])")))
        assertEquals("main", target(text.replace("database[\"main\"])", "database[\"ma|in\"])")))
        assertEquals("orders", target(text.replace("service[\"orders\"].", "serv|ice[\"orders\"].")))
        assertEquals("step", target(text.replace("stages.step)", "stages.st|ep)")))
        assertEquals("stages", target(text.replace("stages.step)", "|stages.step)")))
        assertEquals("orders", target(text.replace("(\"orders\")", "(\"ord|ers\")")))
        assertNull(target(text.replace("run {", "run |{")))
    }

    @Test
    fun a_statement_is_renamed_with_its_references() {
        val text = "service(\"orders\") { }\nservice(\"b\") { uses(service[\"orders\"]) }\nrun { store(service[0]) }"
        val references = DslDocument(text, shop).references!!
        fun renamed(name: String) = references.rename(text.indexOf("orders\"])") + 1, name)!!.reversed().fold(text) { result, edit ->
            result.replaceRange(edit.range.start, edit.range.end, edit.text)
        }
        // The reference by its place stays as it is
        assertEquals("service(\"sales\") { }\nservice(\"b\") { uses(service[\"sales\"]) }\nrun { store(service[0]) }", renamed("sales"))
        assertEquals("service(\"web \\\"shop\\\"\") { }\nservice(\"b\") { uses(service[\"web \\\"shop\\\"\"]) }\nrun { store(service[0]) }", renamed("web \"shop\""))
        assertNull(references.rename(text.indexOf("uses"), "x"))
        assertNull(references.rename(text.indexOf("service[0]") + 1, "x"))
    }

    @Test
    fun what_fits_in_an_argument_is_offered() {
        val text = "handler(\"create\")\nservice(\"orders\") {\n database(\"main\")\n route(§)\n}\nservice(\"web shop\") { database(\"stock\") }\nstages { step { } }\nrun { }"
        fun at(written: String) = values(text.replace("route(§)", written))
        assertEquals(listOf("\"GET\"", "\"POST\"", "path = ", "auth = ", "handler = ", "retries = "), at("route(|)"))
        assertEquals(listOf("GET", "POST"), at("route(\"|\")"))
        assertEquals(listOf("GET", "POST"), at("route(\"P|"))
        assertEquals(listOf("true", "false", "handler = ", "retries = "), at("route(\"GET\", \"/\", |)"))
        assertEquals(listOf("handler[\"create\"]"), at("route(\"GET\", \"/\", handler = |)"))
        assertEquals(listOf("handler[\"create\"]"), at("route(\"GET\", \"/\", handler = ha|)"))
        assertEquals(listOf("0", "1", "3"), at("route(\"GET\", \"/\", retries = |)"))
        assertEquals(listOf("service[\"orders\"]", "service[\"web shop\"]"), at("uses(|)"))
        assertEquals(listOf("service[\"orders\"]", "database[\"main\"]", "service[\"web shop\"]", "database[\"stock\"]"), at("store(|)"))
        assertEquals(listOf("database[\"main\"]"), at("store(service[\"orders\"].|)"))
        assertEquals(listOf("database[\"main\"]"), at("store(service[\"orders\"].da|)"))
        assertEquals(listOf("step"), at("item(stages.|)"))
        assertEquals(listOf("step"), at("item(|)"))
        assertEquals(emptyList(), at("uses(\"|\")"))
        assertEquals(emptyList(), at("replicas(|)"))
    }
}
