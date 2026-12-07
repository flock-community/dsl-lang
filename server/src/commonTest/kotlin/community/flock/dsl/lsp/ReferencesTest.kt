package community.flock.dsl.lsp

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class ReferencesTest {
    private val files = mutableMapOf<String, String>()
    private val sent = mutableListOf<JsonObject>()
    private val server = DslLanguageServer(read = { files[it] }) { sent += Json.parseToJsonElement(it).jsonObject }
    private var nextId = 1
    private val uri = "file:///project/shop.dsl"

    private val schema = """
        {
          "root": ["service", "run"],
          "types": { "method": { "enum": ["GET", "POST"], "description": "How the request is made." } },
          "keywords": {
            "service": {
              "description": "A service.",
              "arguments": [{ "name": "name", "type": "name" }],
              "block": ["uses", "route"]
            },
            "uses": { "arguments": [{ "name": "service", "ref": "service" }] },
            "route": {
              "arguments": [
                { "name": "method", "type": "method" },
                { "name": "path", "type": "string" },
                { "name": "retries", "enum": [0, 1, 3], "optional": true },
                { "name": "auth", "type": "boolean", "optional": true }
              ]
            },
            "run": { "arguments": [{ "name": "what", "ref": ["service", "route"] }] }
          }
        }
    """.trimIndent()

    private val script = """
        service("orders") {
            route("GET", "/orders", retries = 3)
        }
        service("billing") {
            uses(service["orders"])
        }
        run(service["orders"])
        run(service["billing"].route)
    """.trimIndent()

    private fun request(method: String, params: String): JsonElement {
        val id = nextId++
        sent.clear()
        server.receive("""{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}""")
        return sent.single { it["id"]?.jsonPrimitive?.int == id }.let { it["result"] ?: it.getValue("error") }
    }

    private fun open(text: String, schema: String = this.schema): List<String> {
        files["/project/.dsl/shop.json"] = schema
        request("initialize", """{"processId":null,"rootUri":null,"capabilities":{}}""")
        sent.clear()
        server.receive("""{"jsonrpc":"2.0","method":"initialized","params":{}}""")
        val document = """{"uri":"$uri","languageId":"dsl","version":1,"text":${Json.encodeToString(String.serializer(), text)}}"""
        server.receive("""{"jsonrpc":"2.0","method":"textDocument/didOpen","params":{"textDocument":$document}}""")
        return sent.last().getValue("params").jsonObject.getValue("diagnostics").jsonArray.map { it.jsonObject.getValue("message").jsonPrimitive.content }
    }

    private fun at(line: Int, character: Int, more: String = "") =
        """{"textDocument":{"uri":"$uri"},"position":{"line":$line,"character":$character}$more}"""

    /** A range as "line:character-line:character". */
    private fun range(element: JsonElement): String {
        val range = element.jsonObject.getValue("range").jsonObject
        fun position(key: String) = range.getValue(key).jsonObject.let { "${it.getValue("line").jsonPrimitive.int}:${it.getValue("character").jsonPrimitive.int}" }
        return "${position("start")}-${position("end")}"
    }

    @Test
    fun the_capabilities_say_what_can_be_asked_of_a_reference() {
        val capabilities = request("initialize", """{"capabilities":{}}""").jsonObject.getValue("capabilities").jsonObject
        listOf("definitionProvider", "referencesProvider", "documentHighlightProvider", "hoverProvider").forEach {
            assertEquals(true, capabilities.getValue(it).jsonPrimitive.boolean, it)
        }
        assertEquals(true, capabilities.getValue("renameProvider").jsonObject.getValue("prepareProvider").jsonPrimitive.boolean)
        assertEquals(
            listOf("(", ",", ".", "\"", "["),
            capabilities.getValue("completionProvider").jsonObject.getValue("triggerCharacters").jsonArray.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun a_script_that_fits_the_schema_has_no_problems() {
        assertEquals(emptyList(), open(script.replace("run(service[\"billing\"].route)", "run(service[\"orders\"].route)")))
    }

    @Test
    fun the_arguments_are_checked_against_the_schema() {
        assertEquals(
            listOf(
                "\"PUT\" is not allowed. Expected one of \"GET\", \"POST\"",
                "2 is not allowed. Expected one of 0, 1, 3",
                "Unknown service 'payments'. Declared: orders",
            ),
            open("service(\"orders\") {\n    route(\"PUT\", \"/\", 2)\n    uses(service[\"payments\"])\n}"),
        )
    }

    @Test
    fun a_reference_goes_to_its_statement_and_a_statement_to_its_references() {
        open(script)
        // uses(service["orders"]), on the keyword and on the name, and the first step of service["billing"].route
        assertEquals(listOf("0:9-0:15"), request("textDocument/definition", at(4, 11)).jsonArray.map(::range))
        assertEquals(listOf("0:9-0:15"), request("textDocument/definition", at(4, 20)).jsonArray.map(::range))
        assertEquals(listOf("3:9-3:16"), request("textDocument/definition", at(7, 6)).jsonArray.map(::range))
        // On the name of the statement: where it is referred to
        assertEquals(listOf("4:9-4:26", "6:4-6:21"), request("textDocument/definition", at(0, 10)).jsonArray.map(::range))
        assertEquals(listOf("4:9-4:26", "6:4-6:21"), request("textDocument/references", at(4, 11)).jsonArray.map(::range))
        assertEquals(
            listOf("0:9-0:15", "4:9-4:26", "6:4-6:21"),
            request("textDocument/references", at(4, 11, ""","context":{"includeDeclaration":true}""")).jsonArray.map(::range),
        )
        assertEquals(
            listOf("0:9-0:15 3", "4:9-4:26 2", "6:4-6:21 2"),
            request("textDocument/documentHighlight", at(6, 5)).jsonArray.map { "${range(it)} ${it.jsonObject.getValue("kind").jsonPrimitive.int}" },
        )
        assertEquals(emptyList(), request("textDocument/definition", at(1, 6)).jsonArray.map(::range))
    }

    @Test
    fun hover_says_what_a_reference_points_at() {
        open(script)
        val hover = request("textDocument/hover", at(4, 11)).jsonObject
        assertEquals("**service** `orders`\n\nA service.\n\nLine 1", hover.getValue("contents").jsonObject.getValue("value").jsonPrimitive.content)
        assertEquals("4:9-4:26", range(hover))
        assertEquals(JsonNull, request("textDocument/hover", at(1, 6)))
    }

    @Test
    fun a_statement_is_renamed_with_its_references() {
        open(script)
        // The name between the quotes is what is renamed
        assertEquals("4:18-4:24", range(JsonObject(mapOf("range" to request("textDocument/prepareRename", at(4, 20))))))
        assertEquals(JsonNull, request("textDocument/prepareRename", at(1, 6)))
        val edits = request("textDocument/rename", at(4, 20, ""","newName":"sales"""")).jsonObject.getValue("changes").jsonObject.getValue(uri).jsonArray
        assertEquals(
            listOf("0:8-0:16 \"sales\"", "4:17-4:25 \"sales\"", "6:12-6:20 \"sales\""),
            edits.map { "${range(it)} ${it.jsonObject.getValue("newText").jsonPrimitive.content}" },
        )
        assertEquals(-32602, request("textDocument/rename", at(4, 20, ",\"newName\":\"\"")).jsonObject.getValue("code").jsonPrimitive.int)
    }

    @Test
    fun what_fits_in_an_argument_is_completed() {
        open("service(\"orders\") {\n    route()\n    route(\"\")\n    uses()\n}\nrun(service[\"orders\"].)\nrun(service[])")
        fun complete(line: Int, character: Int) = request("textDocument/completion", at(line, character)).jsonArray.map {
            val item = it.jsonObject
            "${item.getValue("label").jsonPrimitive.content} ${item.getValue("kind").jsonPrimitive.int} ${range(item.getValue("textEdit"))} ${item.getValue("textEdit").jsonObject.getValue("newText").jsonPrimitive.content}"
        }
        assertEquals(
            listOf(
                "\"GET\" 20 1:10-1:10 \"GET\"",
                "\"POST\" 20 1:10-1:10 \"POST\"",
                "path 5 1:10-1:10 path = ",
                "retries 5 1:10-1:10 retries = ",
                "auth 5 1:10-1:10 auth = ",
            ),
            complete(1, 10),
        )
        // Between the quotes: the text alone
        assertEquals(listOf("GET 20 2:11-2:11 GET", "POST 20 2:11-2:11 POST"), complete(2, 11))
        assertEquals(listOf("service[\"orders\"] 18 3:9-3:9 service[\"orders\"]"), complete(3, 9))
        assertEquals(listOf("route[0] 18 5:22-5:22 route[0]", "route[1] 18 5:22-5:22 route[1]"), complete(5, 22))
        assertEquals(listOf("\"orders\" 18 6:12-6:12 \"orders\""), complete(6, 12))
    }

    @Test
    fun a_value_of_an_enum_is_an_enum_member() {
        open(script)
        val legend = "enumMember is the 11th type"
        val data = request("textDocument/semanticTokens/full", """{"textDocument":{"uri":"$uri"}}""").jsonObject.getValue("data").jsonArray.map { it.jsonPrimitive.int }
        // The type of the token that starts at 1:10, "GET"
        var line = 0
        val types = data.chunked(5).mapNotNull { (deltaLine, start, length, type) ->
            line += deltaLine
            if (line == 1 && length == 5 && start == 6) type else null
        }
        assertEquals(listOf(10), types, "$legend")
    }

    @Test
    fun a_schema_says_what_is_wrong_with_its_arguments() {
        fun unused(keywords: String, types: String = "{}"): String =
            ReferencesTest().open("x", """{"root":[],"types":$types,"keywords":$keywords}""").first().substringAfter("is not used: ")
        assertEquals(
            "the arguments of 'a' have one that is not an object with a name: write { \"name\": ..., \"type\": \"string\" }",
            unused("""{"a":{"arguments":["string"]}}"""),
        )
        assertEquals("the arguments of 'a' have one without a name", unused("""{"a":{"arguments":[{"type":"string"}]}}"""))
        assertEquals(
            "the arguments of 'a' name 'text', which is not one of string, number, boolean, any, name, method",
            unused("""{"a":{"arguments":[{"name":"x","type":"text"}]}}""", """{"method":{"enum":["GET"]}}"""),
        )
        assertEquals("the arguments of 'a' do not say what 'x' is: give it a type, an enum or a ref", unused("""{"a":{"arguments":[{"name":"x"}]}}"""))
        assertEquals("the arguments of 'a' refer to 'b', which is not in keywords", unused("""{"a":{"arguments":[{"name":"x","ref":"b"}]}}"""))
        assertEquals("the arguments of 'a' name 'x' twice", unused("""{"a":{"arguments":[{"name":"x","type":"any"},{"name":"x","type":"any"}]}}"""))
        assertEquals("the arguments of 'a' have an enum without values", unused("""{"a":{"arguments":[{"name":"x","enum":[]}]}}"""))
        assertEquals(
            "the keyword '1st' is not a name: a name starts with a letter or '_', and has letters, digits and '_' after it",
            unused("""{"1st":{}}"""),
        )
    }
}
