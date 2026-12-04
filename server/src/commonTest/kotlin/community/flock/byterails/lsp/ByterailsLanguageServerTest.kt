package community.flock.byterails.lsp

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ByterailsLanguageServerTest {
    private val sent = mutableListOf<JsonObject>()
    private val server = ByterailsLanguageServer { sent += Json.parseToJsonElement(it).jsonObject }
    private var nextId = 1
    private val uri = "file:///project/byterails.kts"

    private fun string(value: String) = Json.encodeToString(String.serializer(), value)

    private fun request(method: String, params: String = "{}"): JsonObject {
        val id = nextId++
        sent.clear()
        server.receive("""{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}""")
        return sent.single { it["id"]?.jsonPrimitive?.int == id }
    }

    private fun notify(method: String, params: String = "{}"): List<JsonObject> {
        sent.clear()
        server.receive("""{"jsonrpc":"2.0","method":"$method","params":$params}""")
        return sent.toList()
    }

    private fun initialize(): JsonObject {
        val response = request("initialize", """{"processId":null,"rootUri":null,"capabilities":{}}""")
        notify("initialized")
        return response
    }

    private fun open(text: String): JsonObject = notify(
        "textDocument/didOpen",
        """{"textDocument":{"uri":"$uri","languageId":"byterails","version":1,"text":${string(text)}}}""",
    ).single()

    private val JsonObject.result: JsonElement get() = getValue("result")

    private val JsonObject.errorCode: Int get() = getValue("error").jsonObject.getValue("code").jsonPrimitive.int

    /** Decodes semantic tokens into "line:column text type", with the legend of the server. */
    private fun decode(text: String, data: List<Int>, legend: List<String>): List<String> {
        val lines = text.lines()
        var line = 0
        var column = 0
        return data.chunked(5).map { (deltaLine, deltaStart, length, type, _) ->
            line += deltaLine
            column = if (deltaLine == 0) column + deltaStart else deltaStart
            "$line:$column ${lines[line].substring(column, column + length)} ${legend[type]}"
        }
    }

    @Test
    fun initialize_announces_the_capabilities() {
        val capabilities = initialize().result.jsonObject.getValue("capabilities").jsonObject
        assertEquals("utf-16", capabilities.getValue("positionEncoding").jsonPrimitive.content)
        val semanticTokens = capabilities.getValue("semanticTokensProvider").jsonObject
        val types = semanticTokens.getValue("legend").jsonObject.getValue("tokenTypes").jsonArray.map { it.jsonPrimitive.content }
        assertTrue(listOf("keyword", "function", "macro", "namespace", "class", "string", "comment").all { it in types })
        assertEquals(2, capabilities.getValue("textDocumentSync").jsonObject.getValue("change").jsonPrimitive.int)
    }

    @Test
    fun semantic_tokens() {
        val response = initialize()
        val legend = response.result.jsonObject.getValue("capabilities").jsonObject.getValue("semanticTokensProvider")
            .jsonObject.getValue("legend").jsonObject.getValue("tokenTypes").jsonArray.map { it.jsonPrimitive.content }
        val text = "// Rules\nbyterails {\n    pkg(\"api\") { allow(\"org.Foo\") }\n}"
        open(text)
        val data = request("textDocument/semanticTokens/full", """{"textDocument":{"uri":"$uri"}}""")
            .result.jsonObject.getValue("data").jsonArray.map { it.jsonPrimitive.int }
        assertEquals(
            listOf(
                "0:0 // Rules comment",
                "1:0 byterails keyword",
                "2:4 pkg keyword",
                "2:8 \" string",
                "2:9 api namespace",
                "2:12 \" string",
                "2:17 allow function",
                "2:23 \" string",
                "2:24 org namespace",
                "2:28 Foo class",
                "2:31 \" string",
            ),
            decode(text, data, legend),
        )
        val range = request(
            "textDocument/semanticTokens/range",
            """{"textDocument":{"uri":"$uri"},"range":{"start":{"line":1,"character":0},"end":{"line":1,"character":20}}}""",
        ).result.jsonObject.getValue("data").jsonArray.map { it.jsonPrimitive.int }
        assertEquals(listOf("1:0 byterails keyword"), decode(text, range, legend))
    }

    @Test
    fun a_block_comment_over_lines_becomes_a_token_per_line() {
        initialize()
        open("/* one\ntwo */")
        val data = request("textDocument/semanticTokens/full", """{"textDocument":{"uri":"$uri"}}""")
            .result.jsonObject.getValue("data").jsonArray.map { it.jsonPrimitive.int }
        assertEquals(listOf(0, 0, 6, 0, 0, 1, 0, 6, 0, 0), data)
    }

    @Test
    fun diagnostics_follow_the_changes() {
        initialize()
        val opened = open("byterails {\n    alow(\"x\")\n}")
        assertEquals("textDocument/publishDiagnostics", opened.getValue("method").jsonPrimitive.content)
        val diagnostic = opened.getValue("params").jsonObject.getValue("diagnostics").jsonArray.single().jsonObject
        assertEquals("unknown-function", diagnostic.getValue("code").jsonPrimitive.content)
        assertEquals(2, diagnostic.getValue("severity").jsonPrimitive.int)
        assertEquals(
            """{"start":{"line":1,"character":4},"end":{"line":1,"character":8}}""",
            diagnostic.getValue("range").toString(),
        )

        // Fix the typo: insert the missing "l" in alow
        val changed = notify(
            "textDocument/didChange",
            """{"textDocument":{"uri":"$uri","version":2},"contentChanges":[{"range":{"start":{"line":1,"character":5},"end":{"line":1,"character":5}},"text":"l"}]}""",
        ).single().getValue("params").jsonObject
        assertEquals(2, changed.getValue("version").jsonPrimitive.int)
        assertEquals(JsonArray(emptyList()), changed.getValue("diagnostics"))

        // Replace the whole text
        val replaced = notify(
            "textDocument/didChange",
            """{"textDocument":{"uri":"$uri","version":3},"contentChanges":[{"text":"pkg(\"a\""}]}""",
        ).single().getValue("params").jsonObject
        assertEquals("syntax", replaced.getValue("diagnostics").jsonArray.single().jsonObject.getValue("code").jsonPrimitive.content)

        val closed = notify("textDocument/didClose", """{"textDocument":{"uri":"$uri"}}""").single().getValue("params").jsonObject
        assertEquals(JsonArray(emptyList()), closed.getValue("diagnostics"))
    }

    @Test
    fun document_symbols_and_folding() {
        initialize()
        open("byterails {\n    pkg(\"api\") {\n        allow(\"org.slf4j\")\n    }\n}")
        val symbols = request("textDocument/documentSymbol", """{"textDocument":{"uri":"$uri"}}""").result.jsonArray
        val root = symbols.single().jsonObject
        assertEquals("byterails", root.getValue("name").jsonPrimitive.content)
        assertEquals(2, root.getValue("kind").jsonPrimitive.int)
        val api = root.getValue("children").jsonArray.single().jsonObject
        assertEquals("api", api.getValue("name").jsonPrimitive.content)
        assertEquals("pkg", api.getValue("detail").jsonPrimitive.content)
        assertEquals(4, api.getValue("kind").jsonPrimitive.int)

        val folding = request("textDocument/foldingRange", """{"textDocument":{"uri":"$uri"}}""").result
        assertEquals("""[{"startLine":0,"endLine":3},{"startLine":1,"endLine":2}]""", folding.toString())
    }

    @Test
    fun requests_about_documents_that_are_not_open() {
        initialize()
        assertEquals("""{"data":[]}""", request("textDocument/semanticTokens/full", """{"textDocument":{"uri":"file:///x"}}""").result.toString())
        assertEquals("[]", request("textDocument/documentSymbol", """{"textDocument":{"uri":"file:///x"}}""").result.toString())
    }

    @Test
    fun errors() {
        assertEquals(-32002, request("textDocument/documentSymbol").errorCode)
        initialize()
        assertEquals(-32600, request("initialize").errorCode)
        assertEquals(-32601, request("textDocument/hover").errorCode)
        assertEquals(-32602, request("textDocument/documentSymbol", """{"textDocument":42}""").errorCode)
        sent.clear()
        server.receive("{not json")
        assertEquals(-32700, sent.single().errorCode)
    }

    @Test
    fun shutdown_and_exit() {
        initialize()
        assertEquals("null", request("shutdown").result.toString())
        assertEquals(-32600, request("textDocument/documentSymbol").errorCode)
        assertNull(server.exitCode)
        notify("exit")
        assertEquals(0, server.exitCode)
    }

    @Test
    fun exit_without_shutdown() {
        initialize()
        notify("exit")
        assertEquals(1, server.exitCode)
    }
}
