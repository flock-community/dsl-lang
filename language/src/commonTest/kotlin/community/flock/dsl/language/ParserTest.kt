package community.flock.dsl.language

import community.flock.dsl.language.syntax.Call
import community.flock.dsl.language.syntax.NameReference
import community.flock.dsl.language.syntax.Parser
import community.flock.dsl.language.syntax.QualifiedExpression
import community.flock.dsl.language.syntax.StringLiteral
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParserTest {
    private fun errors(text: String) = Parser(text).parse().errors.map { text.substring(it.range.start, it.range.end) to it.message }

    @Test
    fun the_sample_has_no_syntax_errors() {
        val script = Parser(sample).parse()
        assertEquals(emptyList(), script.errors)
        val root = assertIs<Call>(script.statements.single())
        assertEquals("byterails", root.name)
        val calls = root.lambda!!.statements.map { (it as Call).name }
        assertEquals(listOf("kotlin", "hexagonalSpring"), calls.take(2))
        assertEquals("slice", calls.last())
        assertEquals(37, calls.count { it == "pkg" })
    }

    @Test
    fun a_name_with_an_index() {
        val call = assertIs<Call>(Parser("item(services.route[1], route[0])").parse().statements.single())
        val (path, name) = call.arguments!!.arguments.map { it.value }
        val selector = assertIs<NameReference>(assertIs<QualifiedExpression>(path).selector)
        assertEquals("route", selector.identifier.name)
        assertEquals(1, selector.index!!.value)
        assertEquals("route[0]", "item(services.route[1], route[0])".substring(name!!.range.start, name.range.end))
        assertEquals(emptyList(), errors("item(services.route[1], route[0])"))
        assertEquals(listOf("[" to "Expected a name between quotes or a number after '['"), errors("item(route[])"))
        assertEquals(listOf("1.5" to "Expected a whole number between '[' and ']'"), errors("item(route[1.5])"))
        assertEquals(listOf("1" to "Missing ']' after the number", "1" to "Missing ')' to end the arguments of the call"), errors("item(route[1"))
        // A name between the brackets says which one by its name
        val named = assertIs<Call>(Parser("item(database[\"main\"])").parse().statements.single()).arguments!!.arguments.single().value
        assertEquals("main", assertIs<NameReference>(named).index!!.name!!.value)
        assertNull(named.index!!.value)
        assertEquals(listOf("\"main\"" to "Missing ']' after the name", "\"main\"" to "Missing ')' to end the arguments of the call"), errors("item(database[\"main\""))
        // A statement is a call, and a call has no index
        assertIs<NameReference>(Parser("route[0]").parse().statements.single())
    }

    @Test
    fun call_structure() {
        val call = assertIs<Call>(Parser("pkg(\"api\") {\n    allow(\"org.slf4j\")\n}").parse().statements.single())
        assertEquals("pkg", call.name)
        assertEquals("api", (call.arguments!!.arguments.single().value as StringLiteral).value)
        val allow = assertIs<Call>(call.lambda!!.statements.single())
        assertEquals("allow", allow.name)
        assertNull(allow.lambda)
    }

    @Test
    fun a_lambda_may_start_on_the_next_line() {
        val call = assertIs<Call>(Parser("slice\n{\n    allow(\"x\")\n}").parse().statements.single())
        assertEquals(1, call.lambda!!.statements.size)
    }

    @Test
    fun a_statement_that_is_only_a_name_is_a_call_without_arguments() {
        val script = Parser("rules {\n    kotlin\n    flat()\n}\nstrict; `true`\ntrue").parse()
        assertEquals(emptyList(), script.errors)
        val rules = assertIs<Call>(script.statements[0])
        val kotlin = assertIs<Call>(rules.lambda!!.statements[0])
        assertEquals("kotlin", kotlin.name)
        assertNull(kotlin.arguments)
        assertNull(kotlin.lambda)
        assertEquals(kotlin.callee.range, kotlin.range)
        assertTrue(assertIs<Call>(rules.lambda.statements[1]).arguments!!.arguments.isEmpty())
        assertEquals("strict", assertIs<Call>(script.statements[1]).name)
        // Between backticks true is a name like any other, and so a call; without them it is the literal
        assertEquals("true", assertIs<Call>(script.statements[2]).name)
        assertIs<NameReference>(script.statements[3])
    }

    @Test
    fun named_arguments_and_selections() {
        val script = Parser("layout(name = \"x\", strict = true)\nconfig.value").parse()
        assertEquals(emptyList(), script.errors)
        val call = script.statements[0] as Call
        assertEquals(listOf("name", "strict"), call.arguments!!.arguments.map { it.name?.name })
        assertIs<NameReference>(call.arguments.arguments[1].value)
        assertIs<QualifiedExpression>(script.statements[1])
    }

    @Test
    fun missing_closing_parenthesis() {
        val text = "pkg(\"a\") {\n    allow(\"x\"\n    allow(\"y\")\n}"
        assertEquals(listOf("\"x\"" to "Missing ')' to end the arguments of the call"), errors(text))
        val pkg = Parser(text).parse().statements.single() as Call
        assertEquals(2, pkg.lambda!!.statements.size)
        assertFalse((pkg.lambda.statements[0] as Call).arguments!!.closed)
    }

    @Test
    fun missing_closing_brace() {
        val text = "rules {\n    pkg(\"a\") {\n        allow(\"x\")\n}"
        assertEquals(listOf("{" to "Missing '}' to close this block"), errors(text))
    }

    @Test
    fun closing_brace_without_opening_brace() {
        assertEquals(listOf("}" to "Unexpected '}': there is no '{' that it closes"), errors("flat()\n}"))
    }

    @Test
    fun two_statements_on_one_line_need_a_semicolon() {
        assertEquals(listOf("allow" to "Expected a line break or ';' before 'allow'"), errors("flat() allow(\"x\")"))
        assertEquals(emptyList(), errors("flat(); allow(\"x\")"))
    }

    @Test
    fun unexpected_tokens_are_skipped() {
        val text = "pkg(\"a\" + \"b\") {\n    ) allow(\"x\")\n}"
        assertEquals(
            listOf(
                "+" to "Expected ',' or ')' before '+'",
                "+" to "Unexpected '+' in the arguments",
                ")" to "Unexpected ')'",
            ),
            errors(text),
        )
        val pkg = Parser(text).parse().statements.single() as Call
        assertEquals("allow", (pkg.lambda!!.statements.single() as Call).name)
    }

    @Test
    fun unterminated_string() {
        assertEquals(listOf("\"org)" to "Missing '\"' to end the string"), errors("allow(\"org)\nflat()"))
    }

    @Test
    fun empty_input() {
        val script = Parser("").parse()
        assertTrue(script.statements.isEmpty())
        assertTrue(script.errors.isEmpty())
    }
}
