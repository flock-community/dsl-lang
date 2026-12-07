package community.flock.dsl.lsp

import community.flock.dsl.language.analysis.DslDocument
import community.flock.dsl.language.analysis.FoldingKind
import community.flock.dsl.language.analysis.OutlineSymbol
import community.flock.dsl.language.analysis.Problem
import community.flock.dsl.language.analysis.Severity
import community.flock.dsl.language.analysis.SymbolKind
import community.flock.dsl.language.syntax.LineColumn
import community.flock.dsl.language.syntax.LineIndex
import community.flock.dsl.language.syntax.TextRange
import community.flock.dsl.lsp.protocol.CompletionItem
import community.flock.dsl.lsp.protocol.CompletionItemKind
import community.flock.dsl.lsp.protocol.CompletionItemLabelDetails
import community.flock.dsl.lsp.protocol.CompletionOptions
import community.flock.dsl.lsp.protocol.CompletionParams
import community.flock.dsl.lsp.protocol.DidChangeTextDocumentParams
import community.flock.dsl.lsp.protocol.DidCloseTextDocumentParams
import community.flock.dsl.lsp.protocol.DidOpenTextDocumentParams
import community.flock.dsl.lsp.protocol.ErrorCodes
import community.flock.dsl.lsp.protocol.FileSystemWatcher
import community.flock.dsl.lsp.protocol.InitializeResult
import community.flock.dsl.lsp.protocol.InsertTextFormat
import community.flock.dsl.lsp.protocol.LogMessageParams
import community.flock.dsl.lsp.protocol.MessageType
import community.flock.dsl.lsp.protocol.Position
import community.flock.dsl.lsp.protocol.PublishDiagnosticsParams
import community.flock.dsl.lsp.protocol.Range
import community.flock.dsl.lsp.protocol.Registration
import community.flock.dsl.lsp.protocol.RegistrationParams
import community.flock.dsl.lsp.protocol.SaveOptions
import community.flock.dsl.lsp.protocol.SemanticTokens
import community.flock.dsl.lsp.protocol.SemanticTokensOptions
import community.flock.dsl.lsp.protocol.SemanticTokensRangeParams
import community.flock.dsl.lsp.protocol.ServerCapabilities
import community.flock.dsl.lsp.protocol.ServerInfo
import community.flock.dsl.lsp.protocol.TextDocumentContentChangeEvent
import community.flock.dsl.lsp.protocol.TextDocumentParams
import community.flock.dsl.lsp.protocol.TextDocumentSyncKind
import community.flock.dsl.lsp.protocol.TextDocumentSyncOptions
import community.flock.dsl.lsp.protocol.WatchedFilesRegistrationOptions
import community.flock.dsl.language.analysis.References
import community.flock.dsl.language.analysis.ValueKind
import community.flock.dsl.lsp.protocol.DocumentHighlight
import community.flock.dsl.lsp.protocol.Hover
import community.flock.dsl.lsp.protocol.Location
import community.flock.dsl.lsp.protocol.MarkupContent
import community.flock.dsl.lsp.protocol.ReferenceParams
import community.flock.dsl.lsp.protocol.RenameOptions
import community.flock.dsl.lsp.protocol.RenameParams
import community.flock.dsl.lsp.protocol.TextDocumentPositionParams
import community.flock.dsl.lsp.protocol.TextEdit
import community.flock.dsl.lsp.protocol.WorkspaceEdit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import community.flock.dsl.lsp.protocol.Diagnostic as LspDiagnostic
import community.flock.dsl.lsp.protocol.DocumentSymbol as LspDocumentSymbol
import community.flock.dsl.lsp.protocol.FoldingRange as LspFoldingRange

/**
 * The DSL language server: semantic highlighting, syntax errors, the outline and folding of .dsl files. A script
 * that has a schema, which [Schemas] finds through [read], is also checked against it, and gets its keywords
 * completed.
 *
 * It is the protocol without the transport: [receive] takes the JSON of each message the client sends, and the
 * server passes the JSON of each message it sends to [send], responses and notifications alike. It handles one
 * message at a time and sends what it has to say before [receive] returns, so it needs no threads and runs the
 * same on the JVM, on Node.js and natively. After the exit notification [exitCode] tells with what code to stop.
 */
class DslLanguageServer(read: (path: String) -> String? = ::readFile, private val send: (String) -> Unit) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    private enum class State { Starting, Running, ShuttingDown }

    private class OpenDocument(val version: Int, val document: DslDocument, val schema: SchemaSource?)

    private val schemas = Schemas(read)
    private var state = State.Starting
    private var watchesSchemas = false
    private var snippets = false
    private val documents = mutableMapOf<String, OpenDocument>()

    /** The exit code once the client sent exit: 0 after a shutdown request, 1 without one. */
    var exitCode: Int? = null
        private set

    fun receive(message: String) {
        val element = try {
            json.parseToJsonElement(message)
        } catch (e: SerializationException) {
            return error(JsonNull, ErrorCodes.PARSE_ERROR, "The message is not JSON: ${e.message}")
        }
        if (element !is JsonObject) return error(JsonNull, ErrorCodes.INVALID_REQUEST, "A message is a JSON object")
        // A message without a method is a response: to client/registerCapability, the one request this server sends
        val method = (element["method"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
        val params = element["params"] ?: JsonNull
        val id = element["id"]
        if (id == null) notification(method, params) else request(id, method, params)
    }

    private fun request(id: JsonElement, method: String, params: JsonElement) {
        if (state == State.Starting && method != "initialize") {
            return error(id, ErrorCodes.SERVER_NOT_INITIALIZED, "The server is not initialized yet")
        }
        if (state == State.ShuttingDown) return error(id, ErrorCodes.INVALID_REQUEST, "The server is shutting down")
        if (state == State.Running && method == "initialize") {
            return error(id, ErrorCodes.INVALID_REQUEST, "The server is initialized already")
        }
        val result = try {
            when (method) {
                "initialize" -> initialize(params)
                "shutdown" -> {
                    state = State.ShuttingDown
                    JsonNull
                }

                "textDocument/semanticTokens/full" -> encode(SemanticTokens.serializer(), semanticTokens(decode(TextDocumentParams.serializer(), params)))
                "textDocument/semanticTokens/range" -> encode(SemanticTokens.serializer(), semanticTokens(decode(SemanticTokensRangeParams.serializer(), params)))
                "textDocument/documentSymbol" -> encode(documentSymbolsSerializer, documentSymbols(decode(TextDocumentParams.serializer(), params)))
                "textDocument/completion" -> encode(completionItemsSerializer, completion(decode(CompletionParams.serializer(), params)))
                "textDocument/definition" -> encode(locationsSerializer, definition(decode(TextDocumentPositionParams.serializer(), params)))
                "textDocument/references" -> encode(locationsSerializer, references(decode(ReferenceParams.serializer(), params)))
                "textDocument/documentHighlight" -> encode(documentHighlightsSerializer, documentHighlights(decode(TextDocumentPositionParams.serializer(), params)))
                "textDocument/hover" -> hover(decode(TextDocumentPositionParams.serializer(), params))?.let { encode(Hover.serializer(), it) } ?: JsonNull
                "textDocument/prepareRename" -> prepareRename(decode(TextDocumentPositionParams.serializer(), params))?.let { encode(Range.serializer(), it) } ?: JsonNull
                "textDocument/rename" -> rename(decode(RenameParams.serializer(), params))?.let { encode(WorkspaceEdit.serializer(), it) } ?: JsonNull
                "textDocument/foldingRange" -> encode(foldingRangesSerializer, foldingRanges(decode(TextDocumentParams.serializer(), params)))
                else -> return error(id, ErrorCodes.METHOD_NOT_FOUND, "Unknown method $method")
            }
        } catch (e: InvalidParams) {
            return error(id, ErrorCodes.INVALID_PARAMS, e.message ?: "Invalid params")
        } catch (e: Exception) {
            return error(id, ErrorCodes.INTERNAL_ERROR, "$method failed: $e")
        }
        respond(id, result)
    }

    private fun notification(method: String, params: JsonElement) {
        if (method == "exit") {
            exitCode = if (state == State.ShuttingDown) 0 else 1
            return
        }
        // Before initialize a server drops notifications, and after shutdown there is nothing left to do
        if (state != State.Running) return
        try {
            when (method) {
                "textDocument/didOpen" -> didOpen(decode(DidOpenTextDocumentParams.serializer(), params))
                "textDocument/didChange" -> didChange(decode(DidChangeTextDocumentParams.serializer(), params))
                "textDocument/didClose" -> didClose(decode(DidCloseTextDocumentParams.serializer(), params))
                "initialized" -> watchSchemas()
                // A schema may have changed on disk. An editor that watches the files tells; for one that does
                // not, saving the script is the moment to look again
                "workspace/didChangeWatchedFiles", "textDocument/didSave" -> reloadSchemas()
                // $/cancelRequest, $/setTrace and the rest need nothing from this server
                else -> Unit
            }
        } catch (e: Exception) {
            log(MessageType.ERROR, "$method failed: $e")
        }
    }

    private fun initialize(params: JsonElement): JsonElement {
        state = State.Running
        watchesSchemas = listOf("capabilities", "workspace", "didChangeWatchedFiles", "dynamicRegistration")
            .fold(params as JsonElement?) { element, key -> (element as? JsonObject)?.get(key) }
            .let { (it as? JsonPrimitive)?.booleanOrNull == true }
        snippets = listOf("capabilities", "textDocument", "completion", "completionItem", "snippetSupport")
            .fold(params as JsonElement?) { element, key -> (element as? JsonObject)?.get(key) }
            .let { (it as? JsonPrimitive)?.booleanOrNull == true }
        val result = InitializeResult(
            capabilities = ServerCapabilities(
                // Kotlin strings are UTF-16 on every platform, which is what the protocol counts in by default
                positionEncoding = "utf-16",
                textDocumentSync = TextDocumentSyncOptions(openClose = true, change = TextDocumentSyncKind.INCREMENTAL, save = SaveOptions()),
                semanticTokensProvider = SemanticTokensOptions(SemanticTokensEncoder.legend, range = true, full = true),
                documentSymbolProvider = true,
                foldingRangeProvider = true,
                // In an argument the list opens by itself: after the parenthesis, a comma, the dot of a path, the bracket of an index and a quote
                completionProvider = CompletionOptions(triggerCharacters = listOf("(", ",", ".", "\"", "[")),
                definitionProvider = true,
                referencesProvider = true,
                documentHighlightProvider = true,
                hoverProvider = true,
                renameProvider = RenameOptions(prepareProvider = true),
            ),
            serverInfo = ServerInfo(NAME, VERSION),
        )
        return encode(InitializeResult.serializer(), result)
    }

    private fun didOpen(params: DidOpenTextDocumentParams) {
        val item = params.textDocument
        val schema = schemas.of(item.uri)
        documents[item.uri] = OpenDocument(item.version, DslDocument(item.text, schema?.schema), schema)
        publishDiagnostics(item.uri)
    }

    /** Asks the client to tell when a schema changes, if it can: the files of [Schemas.WATCHED] in any folder. */
    private fun watchSchemas() {
        if (!watchesSchemas) return
        val options = WatchedFilesRegistrationOptions(Schemas.WATCHED.map { FileSystemWatcher(it) })
        val registration = Registration(
            id = "schemas",
            method = "workspace/didChangeWatchedFiles",
            registerOptions = encode(WatchedFilesRegistrationOptions.serializer(), options),
        )
        send(
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", "watch-schemas")
                put("method", "client/registerCapability")
                put("params", encode(RegistrationParams.serializer(), RegistrationParams(listOf(registration))))
            }.toString(),
        )
    }

    /** Reads the schema of each open document again, and checks the document again when its schema changed. */
    private fun reloadSchemas() {
        for ((uri, open) in documents.toList()) {
            val schema = schemas.of(uri)
            if (schema?.path == open.schema?.path && schema?.text == open.schema?.text) continue
            documents[uri] = OpenDocument(open.version, DslDocument(open.document.text, schema?.schema), schema)
            publishDiagnostics(uri)
        }
    }

    private fun didChange(params: DidChangeTextDocumentParams) {
        val uri = params.textDocument.uri
        val open = documents[uri] ?: return log(MessageType.WARNING, "A change of $uri, which is not open")
        val text = params.contentChanges.fold(open.document.text) { text, change -> apply(text, change) }
        documents[uri] = OpenDocument(params.textDocument.version ?: open.version, DslDocument(text, open.schema?.schema), open.schema)
        publishDiagnostics(uri)
    }

    private fun didClose(params: DidCloseTextDocumentParams) {
        val uri = params.textDocument.uri
        documents.remove(uri)
        // Clear the diagnostics of a closed document
        notify("textDocument/publishDiagnostics", encode(PublishDiagnosticsParams.serializer(), PublishDiagnosticsParams(uri, null, emptyList())))
    }

    private fun apply(text: String, change: TextDocumentContentChangeEvent): String {
        val range = change.range ?: return change.text
        val lines = LineIndex(text)
        val start = lines.offset(range.start.toLineColumn())
        val end = maxOf(start, lines.offset(range.end.toLineColumn()))
        return text.substring(0, start) + change.text + text.substring(end)
    }

    private fun publishDiagnostics(uri: String) {
        val open = documents[uri] ?: return
        val lines = open.document.lines
        val diagnostics = (listOfNotNull(schemaProblem(open)) + open.document.problems).map { diagnostic(it, lines) }
        notify("textDocument/publishDiagnostics", encode(PublishDiagnosticsParams.serializer(), PublishDiagnosticsParams(uri, open.version, diagnostics)))
    }

    /** A schema that cannot be used is a warning on the first line of the script, which is then not checked against it. */
    private fun schemaProblem(open: OpenDocument): Problem? {
        val schema = open.schema ?: return null
        val error = schema.error ?: return null
        val range = TextRange(0, open.document.lines.lineEnd(0))
        return Problem(range, Severity.Warning, "The schema ${schema.path} is not used: $error", "schema")
    }

    private fun completion(params: CompletionParams): List<CompletionItem> {
        val document = documents[params.textDocument.uri]?.document ?: return emptyList()
        val offset = document.lines.offset(params.position.toLineColumn())
        val values = document.values(offset).mapIndexed { index, value ->
            CompletionItem(
                label = value.label,
                kind = when (value.kind) {
                    ValueKind.EnumMember -> CompletionItemKind.ENUM_MEMBER
                    ValueKind.Boolean -> CompletionItemKind.VALUE
                    ValueKind.Reference -> CompletionItemKind.REFERENCE
                    ValueKind.Parameter -> CompletionItemKind.FIELD
                },
                documentation = value.description,
                detail = value.detail,
                labelDetails = value.detail?.let { CompletionItemLabelDetails(it) },
                // As the schema and the script have them, the values before the names of the arguments
                sortText = index.toString().padStart(4, '0'),
                textEdit = TextEdit(range(value.range, document.lines), value.text),
                filterText = value.text,
            )
        }
        if (values.isNotEmpty()) return values
        return document.proposals(offset).mapIndexed { index, proposal ->
            val keyword = proposal.keyword
            val required = proposal.required
            // A client without snippets cannot put the cursor between the parentheses, so it writes the name alone,
            // which is the label
            val snippet = proposal.snippet.takeIf { snippets && it != keyword.name }
            CompletionItem(
                label = keyword.name,
                // The kinds the highlighting gives them: a call with a block is a keyword, any other a function
                kind = if (keyword.block != null) CompletionItemKind.KEYWORD else CompletionItemKind.FUNCTION,
                documentation = keyword.description,
                insertText = snippet,
                insertTextFormat = snippet?.let { InsertTextFormat.SNIPPET },
                detail = if (required) REQUIRED else null,
                labelDetails = if (required) CompletionItemLabelDetails(REQUIRED) else null,
                // The required ones first, and then as the schema has them
                sortText = (if (required) "0" else "1") + index.toString().padStart(4, '0'),
            )
        }
    }

    private fun offset(document: DslDocument, position: Position): Int = document.lines.offset(position.toLineColumn())

    /** Where the statement is that the reference at the cursor points at; on the statement itself, where it is referred to. */
    private fun definition(params: TextDocumentPositionParams): List<Location> {
        val uri = params.textDocument.uri
        val document = documents[uri]?.document ?: return emptyList()
        val references = document.references ?: return emptyList()
        val offset = offset(document, params.position)
        val step = references.stepAt(offset)
        if (step != null) return listOfNotNull(step.target?.let { Location(uri, range(it.selection, document.lines)) })
        val declaration = references.declarationAt(offset) ?: return emptyList()
        return references.usages(declaration).map { Location(uri, range(it.range, document.lines)) }
    }

    private fun references(params: ReferenceParams): List<Location> {
        val uri = params.textDocument.uri
        val document = documents[uri]?.document ?: return emptyList()
        val references = document.references ?: return emptyList()
        val declaration = references.targetAt(offset(document, params.position)) ?: return emptyList()
        val ranges = (if (params.context.includeDeclaration) listOf(declaration.selection) else emptyList()) + references.usages(declaration).map { it.range }
        return ranges.map { Location(uri, range(it, document.lines)) }
    }

    private fun documentHighlights(params: TextDocumentPositionParams): List<DocumentHighlight> {
        val document = documents[params.textDocument.uri]?.document ?: return emptyList()
        val references = document.references ?: return emptyList()
        val declaration = references.targetAt(offset(document, params.position)) ?: return emptyList()
        val usages = references.usages(declaration)
        // A statement that nothing refers to is a keyword like any other
        if (usages.isEmpty() && declaration.name == null) return emptyList()
        return listOf(DocumentHighlight(range(declaration.selection, document.lines), 3)) + usages.map { DocumentHighlight(range(it.range, document.lines), 2) }
    }

    /** What a reference points at: its keyword and its name, what the schema says of the keyword, and where it is. */
    private fun hover(params: TextDocumentPositionParams): Hover? {
        val document = documents[params.textDocument.uri]?.document ?: return null
        val step = document.references?.stepAt(offset(document, params.position)) ?: return null
        val target = step.target ?: return null
        val line = document.lines.position(target.selection.start).line + 1
        val title = "**${target.keyword.name}**" + (target.name?.let { " `$it`" } ?: "")
        val text = listOfNotNull(title, target.keyword.description, "Line $line").joinToString("\n\n")
        return Hover(MarkupContent("markdown", text), range(step.range, document.lines))
    }

    private fun prepareRename(params: TextDocumentPositionParams): Range? {
        val document = documents[params.textDocument.uri]?.document ?: return null
        return document.references?.renameable(offset(document, params.position))?.let { range(it, document.lines) }
    }

    private fun rename(params: RenameParams): WorkspaceEdit? {
        val uri = params.textDocument.uri
        val document = documents[uri]?.document ?: return null
        if (!References.isValidName(params.newName)) throw InvalidParams("A name cannot be empty, and cannot have a backtick or a line break in it")
        val edits = document.references?.rename(offset(document, params.position), params.newName) ?: return null
        return WorkspaceEdit(mapOf(uri to edits.map { TextEdit(range(it.range, document.lines), it.text) }))
    }

    private fun diagnostic(problem: Problem, lines: LineIndex) = LspDiagnostic(
        range = range(problem.range, lines),
        severity = when (problem.severity) {
            Severity.Error -> 1
            Severity.Warning -> 2
            Severity.Information -> 3
            Severity.Hint -> 4
        },
        code = problem.code,
        source = NAME,
        message = problem.message,
    )

    private fun semanticTokens(params: TextDocumentParams): SemanticTokens {
        val document = documents[params.textDocument.uri]?.document ?: return SemanticTokens(emptyList())
        return SemanticTokens(SemanticTokensEncoder.encode(document))
    }

    private fun semanticTokens(params: SemanticTokensRangeParams): SemanticTokens {
        val document = documents[params.textDocument.uri]?.document ?: return SemanticTokens(emptyList())
        val start = document.lines.offset(params.range.start.toLineColumn())
        val end = maxOf(start, document.lines.offset(params.range.end.toLineColumn()))
        return SemanticTokens(SemanticTokensEncoder.encode(document, TextRange(start, end)))
    }

    private fun documentSymbols(params: TextDocumentParams): List<LspDocumentSymbol> {
        val document = documents[params.textDocument.uri]?.document ?: return emptyList()
        return document.outline.map { symbol(it, document.lines) }
    }

    private fun symbol(symbol: OutlineSymbol, lines: LineIndex): LspDocumentSymbol = LspDocumentSymbol(
        name = symbol.name,
        detail = symbol.detail,
        kind = when (symbol.kind) {
            SymbolKind.Module -> 2
            SymbolKind.Namespace -> 3
            SymbolKind.Package -> 4
            SymbolKind.Property -> 7
            SymbolKind.Function -> 12
        },
        range = range(symbol.range, lines),
        selectionRange = range(symbol.selectionRange, lines),
        children = symbol.children.takeIf { it.isNotEmpty() }?.map { symbol(it, lines) },
    )

    private fun foldingRanges(params: TextDocumentParams): List<LspFoldingRange> {
        val document = documents[params.textDocument.uri]?.document ?: return emptyList()
        return document.folding.map { region ->
            LspFoldingRange(region.startLine, region.endLine, if (region.kind == FoldingKind.Comment) "comment" else null)
        }
    }

    private fun range(range: TextRange, lines: LineIndex) = Range(
        lines.position(range.start).toPosition(),
        lines.position(range.end).toPosition(),
    )

    private fun LineColumn.toPosition() = Position(line, column)

    private fun Position.toLineColumn() = LineColumn(line, character)

    private class InvalidParams(message: String) : Exception(message)

    private fun <T> decode(serializer: KSerializer<T>, params: JsonElement): T = try {
        json.decodeFromJsonElement(serializer, params)
    } catch (e: SerializationException) {
        throw InvalidParams("Invalid params: ${e.message}")
    } catch (e: IllegalArgumentException) {
        throw InvalidParams("Invalid params: ${e.message}")
    }

    private fun <T> encode(serializer: KSerializer<T>, value: T): JsonElement = json.encodeToJsonElement(serializer, value)

    private fun respond(id: JsonElement, result: JsonElement) = send(
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("result", result)
        }.toString(),
    )

    private fun error(id: JsonElement, code: Int, message: String) = send(
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put(
                "error",
                buildJsonObject {
                    put("code", code)
                    put("message", message)
                },
            )
        }.toString(),
    )

    private fun notify(method: String, params: JsonElement) = send(
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("method", method)
            put("params", params)
        }.toString(),
    )

    private fun log(type: Int, message: String) =
        notify("window/logMessage", encode(LogMessageParams.serializer(), LogMessageParams(type, message)))

    companion object {
        private const val REQUIRED = "required"

        const val NAME = "dsl"

        private val documentSymbolsSerializer = kotlinx.serialization.builtins.ListSerializer(LspDocumentSymbol.serializer())
        private val completionItemsSerializer = kotlinx.serialization.builtins.ListSerializer(CompletionItem.serializer())
        private val locationsSerializer = kotlinx.serialization.builtins.ListSerializer(Location.serializer())
        private val documentHighlightsSerializer = kotlinx.serialization.builtins.ListSerializer(DocumentHighlight.serializer())
        private val foldingRangesSerializer = kotlinx.serialization.builtins.ListSerializer(LspFoldingRange.serializer())
    }
}
