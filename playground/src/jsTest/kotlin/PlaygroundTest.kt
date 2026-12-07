import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaygroundTest {
    private val schema = """
        {
          "root": ["service"],
          "keywords": {
            "service": { "arguments": [{ "name": "name", "type": "name" }], "block": ["replicas", "routes", "uses"], "required": ["routes"] },
            "uses": { "arguments": [{ "name": "service", "ref": "service" }] },
            "replicas": { "arguments": [{ "name": "count", "type": "number" }] },
            "routes": { "block": [] }
          }
        }
    """.trimIndent()

    private val files = mutableMapOf("/shop/.dsl/shop.json" to schema)
    private val sent = mutableListOf<dynamic>()
    private val receive = languageServer({ files[it] }, { sent.add(JSON.parse<dynamic>(it)) })

    private fun open(script: String) {
        receive("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"capabilities":{}}}""")
        receive("""{"jsonrpc":"2.0","method":"initialized","params":{}}""")
        val document = js("({})")
        document.uri = "file:///shop/shop.dsl"
        document.languageId = "dsl"
        document.version = 1
        document.text = script
        val params = js("({})")
        params.textDocument = document
        val message = js("({})")
        message.jsonrpc = "2.0"
        message.method = "textDocument/didOpen"
        message.params = params
        receive(JSON.stringify(message))
    }

    private fun diagnostics(): Array<dynamic> =
        sent.last { it.method == "textDocument/publishDiagnostics" }.params.diagnostics.unsafeCast<Array<dynamic>>()

    @Test
    fun theServerAnswersInitialize() {
        open("")
        assertEquals("dsl", sent.first().result.serverInfo.name)
    }

    @Test
    fun aScriptIsCheckedAgainstTheSchemaThatIsRead() {
        open("service(\"orders\") { }")
        val diagnostics = diagnostics()
        assertEquals(1, diagnostics.size)
        assertEquals("'service' requires 'routes' in its block", diagnostics[0].message)
    }

    @Test
    fun aChangeOfTheSchemaChecksTheScriptAgain() {
        open("service(\"orders\") { }")
        files["/shop/.dsl/shop.json"] = schema.replace("\"required\": [\"routes\"]", "\"required\": []")
        receive("""{"jsonrpc":"2.0","method":"workspace/didChangeWatchedFiles","params":{"changes":[]}}""")
        assertEquals(0, diagnostics().size)
    }

    @Test
    fun theKeywordsOfABlockAreCompleted() {
        open("service(\"orders\") {\n    \n}\n")
        receive(
            """{"jsonrpc":"2.0","id":2,"method":"textDocument/completion",""" +
                """"params":{"textDocument":{"uri":"file:///shop/shop.dsl"},"position":{"line":1,"character":4}}}""",
        )
        val items = sent.last().result.unsafeCast<Array<dynamic>>()
        assertEquals(listOf("replicas", "routes", "uses"), items.map { it.label.unsafeCast<String>() })
        assertTrue(items[1].detail == "required")
    }

    @Test
    fun aReferenceIsCheckedAndGoesToItsStatement() {
        open("service(\"orders\") { routes { } }\nservice(\"billing\") {\n    routes { }\n    uses(service[\"orders\"])\n    uses(service[\"ordres\"])\n}\n")
        assertEquals(listOf("Unknown service 'ordres'. Declared: orders, billing"), diagnostics().map { it.message.unsafeCast<String>() })
        receive(
            """{"jsonrpc":"2.0","id":2,"method":"textDocument/definition",""" +
                """"params":{"textDocument":{"uri":"file:///shop/shop.dsl"},"position":{"line":3,"character":11}}}""",
        )
        val start = sent.last().result.unsafeCast<Array<dynamic>>().single().range.start
        assertEquals(0, start.line.unsafeCast<Int>())
        assertEquals(9, start.character.unsafeCast<Int>())
    }
}
