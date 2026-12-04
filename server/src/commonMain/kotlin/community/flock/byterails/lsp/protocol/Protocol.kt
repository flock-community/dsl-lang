package community.flock.byterails.lsp.protocol

import kotlinx.serialization.Serializable

// The part of the language server protocol this server uses: https://microsoft.github.io/language-server-protocol/

object ErrorCodes {
    const val PARSE_ERROR = -32700
    const val INVALID_REQUEST = -32600
    const val METHOD_NOT_FOUND = -32601
    const val INVALID_PARAMS = -32602
    const val INTERNAL_ERROR = -32603
    const val SERVER_NOT_INITIALIZED = -32002
}

@Serializable
data class Position(val line: Int, val character: Int)

@Serializable
data class Range(val start: Position, val end: Position)

@Serializable
data class TextDocumentIdentifier(val uri: String)

@Serializable
data class VersionedTextDocumentIdentifier(val uri: String, val version: Int? = null)

@Serializable
data class TextDocumentItem(val uri: String, val languageId: String = "", val version: Int = 0, val text: String)

@Serializable
data class DidOpenTextDocumentParams(val textDocument: TextDocumentItem)

/** A change of a document: [text] replaces [range], or the whole document when there is no range. */
@Serializable
data class TextDocumentContentChangeEvent(val range: Range? = null, val text: String)

@Serializable
data class DidChangeTextDocumentParams(
    val textDocument: VersionedTextDocumentIdentifier,
    val contentChanges: List<TextDocumentContentChangeEvent>,
)

@Serializable
data class DidCloseTextDocumentParams(val textDocument: TextDocumentIdentifier)

/** The parameters of a request about one document, such as textDocument/semanticTokens/full. */
@Serializable
data class TextDocumentParams(val textDocument: TextDocumentIdentifier)

@Serializable
data class SemanticTokensRangeParams(val textDocument: TextDocumentIdentifier, val range: Range)

@Serializable
data class SemanticTokens(val data: List<Int>)

@Serializable
data class SemanticTokensLegend(val tokenTypes: List<String>, val tokenModifiers: List<String>)

@Serializable
data class SemanticTokensOptions(val legend: SemanticTokensLegend, val range: Boolean, val full: Boolean)

@Serializable
data class TextDocumentSyncOptions(val openClose: Boolean, val change: Int)

object TextDocumentSyncKind {
    const val INCREMENTAL = 2
}

@Serializable
data class ServerCapabilities(
    val positionEncoding: String,
    val textDocumentSync: TextDocumentSyncOptions,
    val semanticTokensProvider: SemanticTokensOptions,
    val documentSymbolProvider: Boolean,
    val foldingRangeProvider: Boolean,
)

@Serializable
data class ServerInfo(val name: String, val version: String)

@Serializable
data class InitializeResult(val capabilities: ServerCapabilities, val serverInfo: ServerInfo)

@Serializable
data class Diagnostic(
    val range: Range,
    val severity: Int,
    val code: String,
    val source: String,
    val message: String,
    val tags: List<Int>? = null,
)

object DiagnosticTag {
    const val UNNECESSARY = 1
}

@Serializable
data class PublishDiagnosticsParams(val uri: String, val version: Int? = null, val diagnostics: List<Diagnostic>)

@Serializable
data class DocumentSymbol(
    val name: String,
    val detail: String? = null,
    val kind: Int,
    val range: Range,
    val selectionRange: Range,
    val children: List<DocumentSymbol>? = null,
)

@Serializable
data class FoldingRange(val startLine: Int, val endLine: Int, val kind: String? = null)

@Serializable
data class LogMessageParams(val type: Int, val message: String)

object MessageType {
    const val ERROR = 1
    const val WARNING = 2
}
