// No package, so that the compiled module exports `languageServer` at its top

import community.flock.dsl.lsp.DslLanguageServer

/**
 * Starts a language server, the one an editor runs, for the playground of the site to talk to. [read] gives the
 * text of a file, or null when there is none: it is how the server finds the schema of a script. [send] gets the
 * JSON of each message of the server. What is returned takes the JSON of each message for the server.
 */
@OptIn(ExperimentalJsExport::class)
@JsExport
fun languageServer(read: (path: String) -> String?, send: (message: String) -> Unit): (message: String) -> Unit {
    val server = DslLanguageServer(read, send)
    return { message -> server.receive(message) }
}
