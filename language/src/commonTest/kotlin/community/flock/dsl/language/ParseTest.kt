package community.flock.dsl.language

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ParseTest {
    private val service = """
        // The order service
        service("orders") {
            replicas(3)
            uses("community.flock.payments.PaymentClient")
            routes {
                post("/orders", auth = true, level = Level.STRICT)
                get("/orders", handler = handle(timeout = 2.5))
            }
        }
        service("stock")
    """.trimIndent()

    @Test
    fun calls_arguments_and_blocks() {
        val file = parseDsl(service)
        assertTrue(file.isValid)
        assertSame(file, file.requireValid())
        assertEquals(listOf("orders", "stock"), file.calls("service").map { it.argument(0)?.asString() })

        val orders = file.call("service")!!
        assertEquals("service", orders.name)
        assertEquals(listOf("replicas", "uses", "routes"), orders.calls.map { it.name })
        assertEquals(3, orders.call("replicas")!!.argument(0)!!.asInt())
        assertNull(orders.call("replicas")!!.block)
        assertNull(orders.call("missing"))

        val stock = file.calls("service")[1]
        assertNull(stock.block)
        assertEquals(emptyList(), stock.calls)
    }

    @Test
    fun a_statement_that_is_only_a_name_is_a_call_without_arguments() {
        val file = parseDsl("rules {\n    kotlin\n    level(STRICT)\n}\nstrict")
        assertTrue(file.isValid)
        assertEquals(listOf("rules", "strict"), file.calls.map { it.name })
        val kotlin = file.call("rules")!!.call("kotlin")!!
        assertEquals(emptyList(), kotlin.arguments)
        assertNull(kotlin.block)
        assertEquals("kotlin", kotlin.source)
        // A name that is an argument is a value
        assertIs<DslName>(file.allCalls("level").single().argument(0))
    }

    @Test
    fun values() {
        val post = parseDsl(service).allCalls("post").single()
        assertEquals(listOf(null, "auth", "level"), post.arguments.map { it.name })
        assertEquals("/orders", assertIs<DslString>(post.argument(0)).value)
        assertEquals(true, assertIs<DslBoolean>(post.argument("auth")).value)
        val level = assertIs<DslQualified>(post.argument("level"))
        assertEquals("Level.STRICT", level.path)
        assertEquals("STRICT", assertIs<DslName>(level.selector).name)
        assertNull(post.argument("missing"))
        assertNull(post.argument(3))
        // A value answers null for what it is not
        assertNull(post.argument(0)!!.asInt())
        assertNull(post.argument("auth")!!.asString())

        val values = parseDsl("f(null, `true`, a.b.c, a.b(), { g() })").call("f")!!
        assertIs<DslNull>(values.argument(0))
        assertEquals("true", assertIs<DslName>(values.argument(1)).name)
        assertEquals("a.b.c", assertIs<DslQualified>(values.argument(2)).path)
        assertNull(assertIs<DslQualified>(values.argument(3)).path)
        assertEquals("g", assertIs<DslBlock>(values.argument(4)).calls.single().name)
    }

    @Test
    fun numbers() {
        fun number(text: String) = assertIs<DslNumber>(parseDsl("f($text)").call("f")!!.argument(0))
        assertEquals(1000, number("1_000").asInt())
        assertEquals(255, number("0xFF").asInt())
        assertEquals(5, number("0b101").asInt())
        assertEquals(10L, number("10L").asLong())
        assertNull(number("3000000000").asInt())
        assertEquals(3000000000L, number("3000000000").asLong())
        assertEquals(3.0, number("3").asDouble())
        assertTrue(number("3").isWhole)
        assertEquals(1.5, number("1.5").value)
        assertEquals(2.5, number("2.5f").asDouble())
        assertEquals(1000.0, number("1e3").asDouble())
        assertFalse(number("1.5").isWhole)
        assertNull(number("1.5").asLong())
        assertNull(number("12abc").value)
        assertNull(number("1d").value)
    }

    @Test
    fun strings() {
        val f = parseDsl("f(\"a\\n\\\"b\\\"\", \"\"\"raw\\n\"\"\", \"\${name}\")").call("f")!!
        assertEquals("a\n\"b\"", f.argument(0)!!.asString())
        val raw = assertIs<DslString>(f.argument(1))
        assertTrue(raw.raw)
        assertEquals("raw\\n", raw.value)
        assertEquals("\${name}", f.argument(2)!!.asString())
    }

    @Test
    fun all_calls_are_in_the_order_of_the_script_and_include_those_in_arguments() {
        val file = parseDsl(service)
        assertEquals(
            listOf("service", "replicas", "uses", "routes", "post", "get", "handle", "service"),
            file.allCalls().map { it.name },
        )
        assertEquals(listOf("post", "get", "handle"), file.call("service")!!.call("routes")!!.allCalls().map { it.name })
        assertEquals(2.5, file.allCalls("handle").single().argument("timeout")!!.asDouble())
    }

    @Test
    fun ranges_and_source() {
        val file = parseDsl(service)
        val replicas = file.allCalls("replicas").single()
        assertEquals("replicas(3)", replicas.source)
        assertEquals("replicas(3)", replicas.toString())
        assertEquals(DslPosition(offset = service.indexOf("replicas"), line = 3, column = 5), replicas.range.start)
        assertEquals(DslPosition(offset = service.indexOf("replicas") + 11, line = 3, column = 16), replicas.range.end)
        assertEquals("auth = true", file.allCalls("post").single().arguments[1].toString())
        assertEquals(service, file.text)
    }

    @Test
    fun comments() {
        val file = parseDsl("// one\nf() /* two\n lines */\n")
        assertEquals(listOf("one", "two\n lines"), file.comments.map { it.text })
        assertEquals(listOf(false, true), file.comments.map { it.block })
        assertEquals("// one", file.comments[0].source)
        assertEquals(2, file.comments[1].range.start.line)
    }

    @Test
    fun a_script_with_mistakes_gives_its_problems_and_what_could_be_read() {
        val file = parseDsl("pkg(\"a\") {\n    allow(\"x\"\n    allow(name = )\n    allow(a.)\n}")
        assertFalse(file.isValid)
        assertEquals(DslSeverity.ERROR, file.problems.first().severity)
        assertEquals("2:11: Missing ')' to end the arguments of the call", file.problems.first().toString())
        val allows = file.call("pkg")!!.calls("allow")
        assertEquals("x", allows[0].argument(0)!!.asString())
        assertEquals(emptyList(), allows[1].arguments)
        assertEquals("a", assertIs<DslName>(allows[2].argument(0)).name)

        val exception = assertFailsWith<DslSyntaxException> { file.requireValid() }
        assertEquals(file.problems, exception.problems)
        assertEquals(file.problems.joinToString("\n"), exception.message)
    }

    @Test
    fun an_empty_script() {
        val file = parseDsl("")
        assertTrue(file.isValid)
        assertEquals(emptyList(), file.statements)
        assertEquals(emptyList(), file.allCalls())
    }
}
