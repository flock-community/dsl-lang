package community.flock.byterails.lsp

import community.flock.byterails.language.analysis.ByterailsDocument
import community.flock.byterails.language.analysis.FoldingKind
import community.flock.byterails.language.analysis.OutlineSymbol
import community.flock.byterails.language.analysis.Problem
import community.flock.byterails.language.analysis.Severity
import community.flock.byterails.language.analysis.SymbolKind
import community.flock.byterails.language.syntax.LineColumn
import community.flock.byterails.language.syntax.LineIndex
import community.flock.byterails.language.syntax.TextRange
import community.flock.byterails.lsp.protocol.DiagnosticTag
import community.flock.byterails.lsp.protocol.DidChangeTextDocumentParams
import community.flock.byterails.lsp.protocol.DidCloseTextDocumentParams
import community.flock.byterails.lsp.protocol.DidOpenTextDocumentParams
import community.flock.byterails.lsp.protocol.ErrorCodes
import community.flock.byterails.lsp.protocol.InitializeResult
import community.flock.byterails.lsp.protocol.LogMessageParams
import community.flock.byterails.lsp.protocol.MessageType
import community.flock.byterails.lsp.protocol.Position
import community.flock.byterails.lsp.protocol.PublishDiagnosticsParams
import community.flock.byterails.lsp.protocol.Range
import community.flock.byterails.lsp.protocol.SemanticTokens
import community.flock.byterails.lsp.protocol.SemanticTokensOptions
import community.flock.byterails.lsp.protocol.SemanticTokensRangeParams
import community.flock.byterails.lsp.protocol.ServerCapabilities
import community.flock.byterails.lsp.protocol.ServerInfo
import community.flock.byterails.lsp.protocol.TextDocumentContentChangeEvent
import community.flock.byterails.lsp.protocol.TextDocumentParams
import community.flock.byterails.lsp.protocol.TextDocumentSyncKind
import community.flock.byterails.lsp.protocol.TextDocumentSyncOptions
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import community.flock.byterails.lsp.protocol.Diagnostic as LspDiagnostic
import community.flock.byterails.lsp.protocol.DocumentSymbol as LspDocumentSymbol
import community.flock.byterails.lsp.protocol.FoldingRange as LspFoldingRange

/**
 * The byterails language server: semantic highlighting, diagnostics, the outline and folding of byterails.kts.
 *
 * It is the protocol without the transport: [receive] takes the JSON of each message the client sends, and the
 * server passes the JSON of each message it sends to [send], responses and notifications alike. It handles one
 * message at a time and sends what it has to say before [receive] returns, so it needs no threads and runs the
 * same on the JVM, on Node.js and natively. After the exit notification [exitCode] tells with what code to stop.
 */
class ByterailsLanguageServer(private val send: (String) -> Unit) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    private enum class State { Starting, Running, ShuttingDown }

    private class OpenDocument(val version: Int, val document: ByterailsDocument)

    private var state = State.Starting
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
        // A message without a method is a response, to a request this server never sends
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
                "initialize" -> initialize()
                "shutdown" -> {
                    state = State.ShuttingDown
                    JsonNull
                }

                "textDocument/semanticTokens/full" -> encode(SemanticTokens.serializer(), semanticTokens(decode(TextDocumentParams.serializer(), params)))
                "textDocument/semanticTokens/range" -> encode(SemanticTokens.serializer(), semanticTokens(decode(SemanticTokensRangeParams.serializer(), params)))
                "textDocument/documentSymbol" -> encode(documentSymbolsSerializer, documentSymbols(decode(TextDocumentParams.serializer(), params)))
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
                // initialized, didSave, $/cancelRequest, $/setTrace and the rest need nothing from this server
                else -> Unit
            }
        } catch (e: Exception) {
            log(MessageType.ERROR, "$method failed: $e")
        }
    }

    private fun initialize(): JsonElement {
        state = State.Running
        val result = InitializeResult(
            capabilities = ServerCapabilities(
                // Kotlin strings are UTF-16 on every platform, which is what the protocol counts in by default
                positionEncoding = "utf-16",
                textDocumentSync = TextDocumentSyncOptions(openClose = true, change = TextDocumentSyncKind.INCREMENTAL),
                semanticTokensProvider = SemanticTokensOptions(SemanticTokensEncoder.legend, range = true, full = true),
                documentSymbolProvider = true,
                foldingRangeProvider = true,
            ),
            serverInfo = ServerInfo(NAME, VERSION),
        )
        return encode(InitializeResult.serializer(), result)
    }

    private fun didOpen(params: DidOpenTextDocumentParams) {
        val item = params.textDocument
        documents[item.uri] = OpenDocument(item.version, ByterailsDocument(item.text))
        publishDiagnostics(item.uri)
    }

    private fun didChange(params: DidChangeTextDocumentParams) {
        val uri = params.textDocument.uri
        val open = documents[uri] ?: return log(MessageType.WARNING, "A change of $uri, which is not open")
        val text = params.contentChanges.fold(open.document.text) { text, change -> apply(text, change) }
        documents[uri] = OpenDocument(params.textDocument.version ?: open.version, ByterailsDocument(text))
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
        val diagnostics = open.document.problems.map { diagnostic(it, lines) }
        notify("textDocument/publishDiagnostics", encode(PublishDiagnosticsParams.serializer(), PublishDiagnosticsParams(uri, open.version, diagnostics)))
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
        tags = if (problem.unnecessary) listOf(DiagnosticTag.UNNECESSARY) else null,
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
            SymbolKind.Object -> 19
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
        const val NAME = "byterails"
        const val VERSION = "0.1.0"

        private val documentSymbolsSerializer = kotlinx.serialization.builtins.ListSerializer(LspDocumentSymbol.serializer())
        private val foldingRangesSerializer = kotlinx.serialization.builtins.ListSerializer(LspFoldingRange.serializer())
    }
}
