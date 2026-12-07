package community.flock.dsl.lsp.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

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
data class TextDocumentSyncOptions(val openClose: Boolean, val change: Int, val save: SaveOptions? = null)

@Serializable
data class SaveOptions(val includeText: Boolean = false)

@Serializable
data class CompletionOptions(val resolveProvider: Boolean = false, val triggerCharacters: List<String>? = null)

@Serializable
data class RenameOptions(val prepareProvider: Boolean)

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
    val completionProvider: CompletionOptions? = null,
    val definitionProvider: Boolean = false,
    val referencesProvider: Boolean = false,
    val documentHighlightProvider: Boolean = false,
    val hoverProvider: Boolean = false,
    val renameProvider: RenameOptions? = null,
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
)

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
data class CompletionParams(val textDocument: TextDocumentIdentifier, val position: Position)

@Serializable
data class CompletionItem(
    val label: String,
    val kind: Int,
    val documentation: String? = null,
    val insertText: String? = null,
    val insertTextFormat: Int? = null,
    /** Shown next to the label. */
    val detail: String? = null,
    /** The same, for a client that shows this instead: since 3.17. */
    val labelDetails: CompletionItemLabelDetails? = null,
    /** What the client sorts by, in the place of the label. */
    val sortText: String? = null,
    /** What to write and in the place of what, when that is not the word at the cursor: the text between quotes. */
    val textEdit: TextEdit? = null,
    /** What the client compares with what is typed, in the place of the label. */
    val filterText: String? = null,
)

@Serializable
data class TextEdit(val range: Range, val newText: String)

/** The parameters of a request about a place in a document, such as textDocument/definition. */
@Serializable
data class TextDocumentPositionParams(val textDocument: TextDocumentIdentifier, val position: Position)

@Serializable
data class ReferenceContext(val includeDeclaration: Boolean = false)

@Serializable
data class ReferenceParams(val textDocument: TextDocumentIdentifier, val position: Position, val context: ReferenceContext = ReferenceContext())

@Serializable
data class RenameParams(val textDocument: TextDocumentIdentifier, val position: Position, val newName: String)

@Serializable
data class Location(val uri: String, val range: Range)

/** [kind] is 2 where the name is read, 3 where it is given. */
@Serializable
data class DocumentHighlight(val range: Range, val kind: Int)

@Serializable
data class MarkupContent(val kind: String, val value: String)

@Serializable
data class Hover(val contents: MarkupContent, val range: Range)

@Serializable
data class WorkspaceEdit(val changes: Map<String, List<TextEdit>>)

@Serializable
data class CompletionItemLabelDetails(val description: String? = null)

object InsertTextFormat {
    const val SNIPPET = 2
}

object CompletionItemKind {
    const val FUNCTION = 3
    const val FIELD = 5
    const val VALUE = 12
    const val KEYWORD = 14
    const val REFERENCE = 18
    const val ENUM_MEMBER = 20
}

/** What the server asks the client in client/registerCapability. */
@Serializable
data class RegistrationParams(val registrations: List<Registration>)

@Serializable
data class Registration(val id: String, val method: String, val registerOptions: JsonElement? = null)

@Serializable
data class WatchedFilesRegistrationOptions(val watchers: List<FileSystemWatcher>)

@Serializable
data class FileSystemWatcher(val globPattern: String)

@Serializable
data class LogMessageParams(val type: Int, val message: String)

object MessageType {
    const val ERROR = 1
    const val WARNING = 2
}
