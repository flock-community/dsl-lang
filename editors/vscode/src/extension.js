// Starts the byterails language server for byterails.kts files. The server is written in Kotlin Multiplatform; the
// extension comes with its Node.js build, so it needs no Java. byterails.server.command runs another build instead.
const path = require('node:path')
const vscode = require('vscode')
const { LanguageClient, TransportKind } = require('vscode-languageclient/node')

/** @type {LanguageClient | undefined} */
let client

function createClient(context) {
  const command = vscode.workspace.getConfiguration('byterails').get('server.command', [])
  const serverOptions = command.length > 0
    ? { command: command[0], args: command.slice(1), transport: TransportKind.stdio }
    : { module: context.asAbsolutePath(path.join('server', 'byterails-lsp.js')), transport: TransportKind.stdio }
  return new LanguageClient('byterails', 'Byterails', serverOptions, {
    documentSelector: [{ language: 'byterails' }],
  })
}

async function activate(context) {
  client = createClient(context)
  await client.start()
  context.subscriptions.push(
    vscode.workspace.onDidChangeConfiguration(async (event) => {
      if (!event.affectsConfiguration('byterails.server.command')) return
      await client?.stop()
      client = createClient(context)
      await client.start()
    }),
  )
}

async function deactivate() {
  await client?.stop()
}

module.exports = { activate, deactivate }
