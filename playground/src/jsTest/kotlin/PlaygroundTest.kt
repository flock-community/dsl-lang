import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaygroundTest {
    private val schema = """
        {
          "root": ["service"],
          "keywords": {
            "service": { "arguments": ["string"], "block": ["replicas", "routes"], "required": ["routes"], "single": ["replicas"] },
            "replicas": { "arguments": ["number"] },
            "routes": { "block": [] }
          }
        }
    """.trimIndent()

    @Test
    fun aScriptThatSatisfiesTheSchemaHasNoProblems() {
        val checked = check(schema, "service(\"orders\") {\n    replicas(3)\n    routes { }\n}\n")
        assertNull(checked.schemaError)
        assertEquals(0, checked.problems.length)
        assertEquals("keyword", checked.highlights[0].type)
    }

    @Test
    fun aProblemSaysWhereItIsAndWhatItIs() {
        val checked = check(schema, "service(\"orders\") { }")
        assertEquals(1, checked.problems.length)
        val problem = checked.problems[0]
        assertEquals(0, problem.from)
        assertEquals(7, problem.to)
        assertEquals("'service' requires 'routes' in its block", problem.message)
        assertEquals("missing-keyword", problem.code)
        assertEquals("error", problem.severity)
    }

    @Test
    fun aSchemaThatCannotBeUsedLeavesTheSyntaxErrors() {
        val checked = check("""{ "root": ["service"], "keywords": {} }""", "anything(")
        assertEquals("root names 'service', which is not in keywords", checked.schemaError)
        assertEquals("syntax", checked.problems[0].code)
    }

    @Test
    fun completionGivesTheKeywordsOfTheBlockWithTheirSnippets() {
        val script = "service(\"orders\") {\n    \n}\n"
        val proposals = complete(schema, script, script.indexOf("\n}"))
        assertEquals(listOf("replicas", "routes"), proposals.map { it.name })
        assertEquals("replicas($1)", proposals[0].snippet)
        assertEquals(false, proposals[0].required)
        assertEquals(true, proposals[1].required)
        assertEquals(true, proposals[1].block)
    }

    @Test
    fun withoutASchemaToUseNothingIsCompleted() {
        assertEquals(0, complete("{", "", 0).size)
    }
}
