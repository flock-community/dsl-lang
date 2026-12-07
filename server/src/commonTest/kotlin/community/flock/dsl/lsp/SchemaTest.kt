package community.flock.dsl.lsp

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SchemaTest {
    private val files = mutableMapOf<String, String>()
    private val sent = mutableListOf<JsonObject>()
    private val server = DslLanguageServer(read = { files[it] }) { sent += Json.parseToJsonElement(it).jsonObject }
    private var nextId = 1
    private val uri = "file:///project/app/rules/byterails.dsl"
    private val schema = """{"root":["rules"],"keywords":{"rules":{"block":["pkg"]},"pkg":{"block":["allow"],"description":"A package"},"allow":{}}}"""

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

    private fun initialize(capabilities: String = "{}"): List<JsonObject> {
        request("initialize", """{"processId":null,"rootUri":null,"capabilities":$capabilities}""")
        return notify("initialized")
    }

    private fun open(text: String, uri: String = this.uri): List<String> = notify(
        "textDocument/didOpen",
        """{"textDocument":{"uri":"$uri","languageId":"dsl","version":1,"text":${string(text)}}}""",
    ).single().diagnostics

    /** The diagnostics as "line:column code: message". */
    private val JsonObject.diagnostics: List<String>
        get() {
            assertEquals("textDocument/publishDiagnostics", getValue("method").jsonPrimitive.content)
            return getValue("params").jsonObject.getValue("diagnostics").jsonArray.map { it.jsonObject }.map {
                val start = it.getValue("range").jsonObject.getValue("start").jsonObject
                val position = "${start.getValue("line").jsonPrimitive.int}:${start.getValue("character").jsonPrimitive.int}"
                "$position ${it.getValue("code").jsonPrimitive.content}: ${it.getValue("message").jsonPrimitive.content}"
            }
        }

    private fun complete(line: Int, character: Int): List<JsonObject> =
        request("textDocument/completion", """{"textDocument":{"uri":"$uri"},"position":{"line":$line,"character":$character}}""")
            .getValue("result").jsonArray.map { it.jsonObject }

    @Test
    fun a_script_without_a_schema_is_not_checked_against_one() {
        initialize()
        assertEquals(emptyList(), open("anything {\n    goes(1)\n}"))
        assertEquals(emptyList(), complete(1, 4))
    }

    @Test
    fun the_schema_has_the_name_of_the_script_and_is_in_the_dsl_folder_of_a_folder_above_it() {
        files["/project/.dsl/byterails.json"] = schema
        // The schema of another DSL, and that of this name in a folder that is not above the script
        files["/project/app/rules/.dsl/other.json"] = """{"root":[],"keywords":{}}"""
        files["/project/app/other/.dsl/byterails.json"] = """{"root":[],"keywords":{}}"""
        initialize()
        assertEquals(
            listOf("1:4 unknown-keyword: Unknown keyword 'package'. Allowed here: pkg"),
            open("rules {\n    package(\"api\") { allow(\"x\") }\n}"),
        )
    }

    @Test
    fun a_script_with_a_kind_in_its_name_takes_the_schema_of_its_kind() {
        files["/project/.dsl/intent.json"] = schema
        initialize()
        assertEquals(
            listOf("1:4 unknown-keyword: Unknown keyword 'package'. Allowed here: pkg"),
            open("rules {\n    package(\"api\") { allow(\"x\") }\n}", "file:///project/apps/shop.intent.dsl"),
        )
    }

    @Test
    fun a_schema_of_the_name_of_the_script_goes_before_that_of_its_kind() {
        files["/project/apps/.dsl/intent.json"] = """{"root":[],"keywords":{}}"""
        files["/project/.dsl/shop.intent.json"] = schema
        initialize()
        assertEquals(emptyList(), open("rules { pkg(\"api\") { allow(\"x\") } }", "file:///project/apps/shop.intent.dsl"))
    }

    @Test
    fun the_nearest_schema_is_the_one() {
        files["/project/.dsl/byterails.json"] = """{"root":[],"keywords":{}}"""
        files["/project/app/rules/.dsl/byterails.json"] = schema
        initialize()
        assertEquals(emptyList(), open("rules { pkg(\"api\") { allow(\"x\") } }"))
    }

    @Test
    fun the_script_is_checked_again_as_it_changes() {
        files["/project/.dsl/byterails.json"] = schema
        initialize()
        assertEquals(emptyList(), open("rules {\n}"))
        val changed = notify(
            "textDocument/didChange",
            """{"textDocument":{"uri":"$uri","version":2},"contentChanges":[{"range":{"start":{"line":0,"character":7},"end":{"line":0,"character":7}},"text":"\n    allow(\"x\")"}]}""",
        ).single().diagnostics
        assertEquals(listOf("1:4 misplaced-keyword: 'allow' is not allowed in 'rules'. Allowed here: pkg"), changed)
    }

    @Test
    fun completion_gives_the_keywords_that_fit() {
        files["/project/.dsl/byterails.json"] = schema
        val capabilities = request("initialize", """{"capabilities":{}}""").getValue("result").jsonObject.getValue("capabilities").jsonObject
        assertNotNull(capabilities["completionProvider"])
        notify("initialized")
        open("rules {\n    \n    pkg(\"api\") {  }\n}")
        val inRules = complete(1, 4).single()
        assertEquals("pkg", inRules.getValue("label").jsonPrimitive.content)
        assertEquals(14, inRules.getValue("kind").jsonPrimitive.int)
        assertEquals("A package", inRules.getValue("documentation").jsonPrimitive.content)
        val inPkg = complete(2, 16).single()
        assertEquals("allow", inPkg.getValue("label").jsonPrimitive.content)
        assertEquals(3, inPkg.getValue("kind").jsonPrimitive.int)
        assertNull(inPkg["documentation"])
        assertEquals(emptyList(), complete(2, 9))
        assertEquals(listOf("rules"), complete(3, 1).map { it.getValue("label").jsonPrimitive.content })
    }

    @Test
    fun completion_writes_the_parentheses_and_the_block_for_a_client_with_snippets() {
        files["/project/.dsl/byterails.json"] =
            """{"root":["rules"],"keywords":{"rules":{"block":["pkg","flat"]},"pkg":{"arguments":[{"name":"name","type":"string"}],"block":[]},"flat":{"arguments":[]}}}"""
        initialize("""{"textDocument":{"completion":{"completionItem":{"snippetSupport":true}}}}""")
        open("rules {\n    \n    pk(\"api\") {  }\n}")
        val (pkg, flat) = complete(1, 4)
        assertEquals("pkg", pkg.getValue("label").jsonPrimitive.content)
        assertEquals("pkg(\"$1\") {\n\t$0\n}", pkg.getValue("insertText").jsonPrimitive.content)
        assertEquals(2, pkg.getValue("insertTextFormat").jsonPrimitive.int)
        assertEquals("flat()", flat.getValue("insertText").jsonPrimitive.content)
        // The name alone where the parentheses are there already
        val changed = complete(2, 6).first()
        assertEquals("pkg", changed.getValue("label").jsonPrimitive.content)
        assertNull(changed["insertText"])
        assertNull(changed["insertTextFormat"])
    }

    @Test
    fun completion_writes_the_name_alone_for_a_client_without_snippets() {
        files["/project/.dsl/byterails.json"] = """{"root":["rules"],"keywords":{"rules":{"arguments":[{"name":"name","type":"string"}],"block":[]}}}"""
        initialize()
        open("")
        val rules = complete(0, 0).single()
        assertEquals("rules", rules.getValue("label").jsonPrimitive.content)
        assertNull(rules["insertText"])
        assertNull(rules["insertTextFormat"])
    }

    @Test
    fun completion_shows_the_keywords_a_block_requires_and_has_them_first() {
        initialize()
        files["/project/.dsl/byterails.json"] =
            """{"root":["rules"],"keywords":{"rules":{"block":["pkg"]},"pkg":{"block":["flat","allow"],"required":["allow"]},"allow":{},"flat":{}}}"""
        open("rules {\n    pkg(\"api\") {  }\n}")
        val (flat, allow) = complete(1, 16)
        assertEquals("allow", allow.getValue("label").jsonPrimitive.content)
        assertEquals("required", allow.getValue("detail").jsonPrimitive.content)
        assertEquals("required", allow.getValue("labelDetails").jsonObject.getValue("description").jsonPrimitive.content)
        assertNull(flat["detail"])
        assertNull(flat["labelDetails"])
        assertTrue(allow.getValue("sortText").jsonPrimitive.content < flat.getValue("sortText").jsonPrimitive.content)
    }

    @Test
    fun a_keyword_the_schema_requires_in_a_block_is_missed() {
        initialize()
        files["/project/.dsl/byterails.json"] =
            """{"root":["rules"],"keywords":{"rules":{"block":["pkg"]},"pkg":{"block":["allow"],"required":["allow"]},"allow":{}}}"""
        assertEquals(
            listOf("2:4 missing-keyword: 'pkg' requires 'allow' in its block"),
            open("rules {\n    pkg(\"api\") { allow(\"x\") }\n    pkg(\"web\") { }\n}"),
        )
    }

    @Test
    fun a_single_keyword_of_the_schema_is_an_error_the_second_time() {
        initialize()
        files["/project/.dsl/byterails.json"] =
            """{"root":["rules"],"keywords":{"rules":{"block":["pkg"]},"pkg":{"block":["allow","flat"],"single":["flat"]},"allow":{},"flat":{}}}"""
        assertEquals(
            listOf("1:37 repeated-keyword: 'flat' may stand in 'pkg' only once"),
            open("rules {\n    pkg(\"api\") { flat(); allow(\"x\"); flat() }\n    pkg(\"web\") { flat() }\n}"),
        )
    }

    @Test
    fun a_schema_that_cannot_be_used_is_a_warning_and_the_script_is_not_checked() {
        initialize()
        val text = "// Rules\nanything { goes() }"
        files["/project/.dsl/byterails.json"] = "{ not json"
        val broken = open(text).single()
        assertTrue(broken.startsWith("0:0 schema: The schema /project/.dsl/byterails.json is not used: "), broken)

        files["/project/.dsl/byterails.json"] = """{"root":["rules"],"keywords":{"rules":{"block":["pkgs"]}}}"""
        assertEquals(
            listOf("0:0 schema: The schema /project/.dsl/byterails.json is not used: the block of 'rules' names 'pkgs', which is not in keywords"),
            notify("textDocument/didSave", """{"textDocument":{"uri":"$uri"}}""").single().diagnostics,
        )

        files["/project/.dsl/byterails.json"] = """{"root":["rules"],"keywords":{"rules":{"arguments":[{"name":"name","type":"text"}]}}}"""
        assertEquals(
            listOf("0:0 schema: The schema /project/.dsl/byterails.json is not used: the arguments of 'rules' name 'text', which is not one of string, number, boolean, any, name"),
            notify("textDocument/didSave", """{"textDocument":{"uri":"$uri"}}""").single().diagnostics,
        )

        files["/project/.dsl/byterails.json"] = """{"root":["rules"],"keywords":{"rules":{"block":["pkg"],"required":["allow"]},"pkg":{},"allow":{}}}"""
        assertEquals(
            listOf("0:0 schema: The schema /project/.dsl/byterails.json is not used: the required of 'rules' names 'allow', which is not in its block"),
            notify("textDocument/didSave", """{"textDocument":{"uri":"$uri"}}""").single().diagnostics,
        )

        files["/project/.dsl/byterails.json"] = """{"keywords":{}}"""
        val incomplete = notify("textDocument/didSave", """{"textDocument":{"uri":"$uri"}}""").single().diagnostics.single()
        assertTrue("root" in incomplete, incomplete)
    }

    @Test
    fun the_server_asks_to_watch_the_schemas_when_the_client_can() {
        assertEquals(emptyList(), initialize())
    }

    @Test
    fun a_changed_schema_checks_the_open_scripts_again() {
        val asked = initialize("""{"workspace":{"didChangeWatchedFiles":{"dynamicRegistration":true}}}""").single()
        assertEquals("client/registerCapability", asked.getValue("method").jsonPrimitive.content)
        val registration = asked.getValue("params").jsonObject.getValue("registrations").jsonArray.single().jsonObject
        assertEquals("workspace/didChangeWatchedFiles", registration.getValue("method").jsonPrimitive.content)
        assertEquals(
            listOf(
                "**/.dsl/*.json", "**/build/dsl/*.json", "**/target/dsl/*.json",
                "**/package.json", "**/package-lock.json", "**/pnpm-lock.yaml", "**/yarn.lock",
            ),
            registration.getValue("registerOptions").jsonObject.getValue("watchers").jsonArray
                .map { it.jsonObject.getValue("globPattern").jsonPrimitive.content },
        )
        // The answer of the client needs no answer
        sent.clear()
        server.receive("""{"jsonrpc":"2.0","id":"watch-schemas","result":null}""")
        assertEquals(emptyList(), sent)

        assertEquals(emptyList(), open("rules { pkg(\"api\") { deny(\"x\") } }"))
        val change = """{"changes":[{"uri":"file:///project/.dsl/byterails.json","type":1}]}"""
        files["/project/.dsl/byterails.json"] = schema
        assertEquals(
            listOf("0:21 unknown-keyword: Unknown keyword 'deny'. Allowed here: allow"),
            notify("workspace/didChangeWatchedFiles", change).single().diagnostics,
        )
        // Nothing is sent when the schema is the same
        assertEquals(emptyList(), notify("workspace/didChangeWatchedFiles", change))
        files.clear()
        assertEquals(emptyList(), notify("workspace/didChangeWatchedFiles", change).single().diagnostics)
    }

    private val empty = """{"root":[],"keywords":{}}"""
    private val wrong = listOf("0:0 unknown-keyword: Unknown keyword 'nope'. Allowed here: rules")

    @Test
    fun a_plugin_of_gradle_or_maven_writes_the_schema_in_the_build_folder() {
        initialize()
        files["/project/build/dsl/byterails.json"] = schema
        assertEquals(wrong, open("nope()"))
        files.clear()
        files["/project/app/target/dsl/byterails.json"] = schema
        assertEquals(wrong, open("nope()"))
        // The nearest one, and Gradle before Maven in the same folder
        files["/project/build/dsl/byterails.json"] = empty
        files["/project/app/build/dsl/byterails.json"] = schema
        files["/project/app/target/dsl/byterails.json"] = empty
        assertEquals(wrong, open("nope()"))
    }

    @Test
    fun a_schema_of_the_project_goes_before_one_that_is_written_or_installed() {
        files["/project/.dsl/byterails.json"] = schema
        files["/project/app/rules/build/dsl/byterails.json"] = empty
        files["/project/app/package.json"] = """{"dependencies":{"tool":"1.0.0"}}"""
        files["/project/app/node_modules/tool/.dsl/byterails.json"] = empty
        initialize()
        assertEquals(wrong, open("nope()"))
    }

    @Test
    fun an_npm_package_the_project_depends_on_comes_with_the_schema() {
        files["/project/app/package.json"] = """{"name":"app","dependencies":{"left-pad":"1.0.0"},"devDependencies":{"@flock/tool":"^2"}}"""
        // Hoisted to the root, as in a workspace
        files["/project/node_modules/@flock/tool/.dsl/byterails.json"] = schema
        // A package that is installed and that the project does not depend on
        files["/project/app/node_modules/stray/.dsl/byterails.json"] = empty
        initialize()
        assertEquals(wrong, open("nope()"))
        // A build folder goes before a package, in the same folder
        files["/project/app/build/dsl/byterails.json"] = empty
        assertEquals(listOf("0:0 unknown-keyword: Unknown keyword 'nope'. Nothing is allowed here"), open("nope()"))
    }

    @Test
    fun a_package_is_looked_for_as_node_does() {
        files["/project/package.json"] = """{"dependencies":{"tool":"1.0.0"}}"""
        files["/project/node_modules/tool/.dsl/byterails.json"] = empty
        files["/project/app/package.json"] = """{"dependencies":{"tool":"2.0.0"}}"""
        files["/project/app/node_modules/tool/.dsl/byterails.json"] = schema
        initialize()
        assertEquals(wrong, open("nope()"))
    }

    @Test
    fun two_packages_with_a_schema_of_the_script_is_a_warning() {
        files["/project/package.json"] = """{"dependencies":{"a":"1","b":"1","c":"1"}}"""
        files["/project/node_modules/a/.dsl/byterails.json"] = schema
        files["/project/node_modules/b/.dsl/byterails.json"] = schema
        initialize()
        assertEquals(
            listOf(
                "0:0 schema: The schema /project/node_modules/a/.dsl/byterails.json is not used: " +
                    "/project/node_modules/b/.dsl/byterails.json is a schema of this script too; put the one to use in a .dsl folder of the project",
            ),
            open("nope()"),
        )
    }

    @Test
    fun a_package_json_that_cannot_be_read_has_no_packages() {
        files["/project/app/package.json"] = "{ not json"
        files["/project/package.json"] = """{"dependencies":{"../../etc":"1","tool":"1"},"devDependencies":[]}"""
        files["/project/node_modules/tool/.dsl/byterails.json"] = schema
        initialize()
        assertEquals(wrong, open("nope()"))
    }

    @Test
    fun the_path_of_a_file_uri() {
        assertEquals("/home/me/a.dsl", Schemas.path("file:///home/me/a.dsl"))
        assertEquals("/home/me/my rules/caf\u00e9.dsl", Schemas.path("file:///home/me/my%20rules/caf%C3%A9.dsl"))
        assertEquals("c:/Users/me/a.dsl", Schemas.path("file:///c%3A/Users/me/a.dsl"))
        assertEquals("C:/Users/me/a.dsl", Schemas.path("file:///C:/Users/me/a.dsl"))
        assertEquals("/home/me/a.dsl", Schemas.path("file://localhost/home/me/a.dsl"))
        assertEquals("//server/share/a.dsl", Schemas.path("file://server/share/a.dsl"))
        assertNull(Schemas.path("untitled:Untitled-1"))
        assertNull(Schemas.path("file:///home/me/a%2.dsl"))
    }

    @Test
    fun the_schema_of_a_script_on_windows() {
        files["c:/Users/me/project/.dsl/byterails.json"] = schema
        initialize()
        assertEquals(
            listOf("0:0 unknown-keyword: Unknown keyword 'nope'. Allowed here: rules"),
            open("nope()", "file:///c%3A/Users/me/project/rules/byterails.dsl"),
        )
    }

    @Test
    fun the_sample_fits_its_schema() {
        files["/samples/.dsl/example.json"] = sampleSchema
        initialize()
        assertEquals(emptyList(), open(sample, "file:///samples/example.dsl"))
        assertEquals(
            listOf("0:0 misplaced-keyword: 'pkg' is not allowed at the top of the file. Allowed here: byterails"),
            open("pkg(\"api\") { }", "file:///samples/example.dsl"),
        )
    }
}
