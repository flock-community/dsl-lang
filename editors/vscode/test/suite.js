// Runs in VS Code: opens test/example.dsl and checks what the language server says about it, also from its schema.
const assert = require('node:assert/strict')
const path = require('node:path')
const vscode = require('vscode')

async function waitFor(what, get, timeout = 30_000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    const value = await get()
    if (value) return value
    await new Promise((resolve) => setTimeout(resolve, 200))
  }
  throw new Error(`No ${what} within ${timeout / 1000} seconds`)
}

/** The semantic tokens as "line:column text type[+modifiers]". */
function decode(document, tokens, legend) {
  const result = []
  let line = 0
  let start = 0
  for (let i = 0; i < tokens.data.length; i += 5) {
    line += tokens.data[i]
    start = tokens.data[i] === 0 ? start + tokens.data[i + 1] : tokens.data[i + 1]
    const text = document.lineAt(line).text.substr(start, tokens.data[i + 2])
    const modifiers = legend.tokenModifiers.filter((_, bit) => tokens.data[i + 4] & (1 << bit)).map((m) => `+${m}`).join('')
    result.push(`${line + 1}:${start + 1} ${text} ${legend.tokenTypes[tokens.data[i + 3]]}${modifiers}`)
  }
  return result
}

exports.run = async function () {
  const file = path.resolve(__dirname, 'example.dsl')
  const document = await vscode.workspace.openTextDocument(file)
  await vscode.window.showTextDocument(document)
  assert.equal(document.languageId, 'dsl')

  const legend = await waitFor('legend', () =>
    vscode.commands.executeCommand('vscode.provideDocumentSemanticTokensLegend', document.uri))
  const tokens = await waitFor('semantic tokens', async () => {
    const result = await vscode.commands.executeCommand('vscode.provideDocumentSemanticTokens', document.uri)
    return result?.data.length > 0 ? result : undefined
  })
  const decoded = decode(document, tokens, legend)
  for (const expected of [
    '1:1 // Services and what they may use comment',
    '2:1 service keyword',
    '2:9 "orders" string',
    '3:5 replicas function',
    '3:14 3 number',
    '4:11 community namespace',
    '4:36 PaymentClient class',
    '5:5 routes keyword',
    '7:9 post function',
    '7:25 auth parameter',
    '7:32 true keyword',
  ]) {
    assert.ok(decoded.includes(expected), `expected the token ${expected}`)
  }
  console.log(`semantic tokens: ${decoded.length}`)

  const symbols = await vscode.commands.executeCommand('vscode.executeDocumentSymbolProvider', document.uri)
  assert.equal(symbols[0].name, 'orders')
  assert.equal(symbols[0].detail, 'service')
  assert.deepEqual(symbols[0].children.map((s) => s.name), ['replicas()', 'community.flock.payments.PaymentClient', 'routes'])
  console.log(`outline: ${symbols[0].children.length} entries in ${symbols[0].name}`)

  assert.deepEqual(vscode.languages.getDiagnostics(document.uri), [])
  // Delete the ")" at the end of line 3: replicas(3)
  const line = document.lineAt(2)
  assert.ok(line.text.endsWith(')'))
  const edit = new vscode.WorkspaceEdit()
  edit.delete(document.uri, new vscode.Range(2, line.text.length - 1, 2, line.text.length))
  assert.ok(await vscode.workspace.applyEdit(edit))
  const diagnostic = await waitFor('diagnostic', () =>
    vscode.languages.getDiagnostics(document.uri).find((d) => d.code === 'syntax'))
  assert.equal(diagnostic.range.start.line, 2)
  console.log(`diagnostic: ${diagnostic.message}`)

  // test/.dsl/example.json is the schema of example.dsl: it says what fits in the block of routes on line 6
  const completions = await vscode.commands.executeCommand(
    'vscode.executeCompletionItemProvider', document.uri, new vscode.Position(5, 8))
  const keywords = completions.items.filter((item) => item.kind === vscode.CompletionItemKind.Function).map((item) => item.label)
  assert.deepEqual(keywords, ['get', 'post'])
  // After the { of routes on line 5 a keyword is written with its parentheses, and with the quotes of a string.
  // On line 6, before the ( of get, it is the name alone
  assert.ok(document.lineAt(4).text.endsWith('{'))
  const written = await vscode.commands.executeCommand(
    'vscode.executeCompletionItemProvider', document.uri, new vscode.Position(4, document.lineAt(4).text.length))
  const get = written.items.find((item) => item.label === 'get')
  assert.equal(get.insertText.value, 'get("$1")')
  console.log(`completion: get is written as ${get.insertText.value}`)
  console.log(`completion: ${keywords.join(', ')}`)

  // A call that is not a keyword of the schema, before line 6
  const insert = new vscode.WorkspaceEdit()
  insert.insert(document.uri, new vscode.Position(5, 0), '        put("/orders")\n')
  assert.ok(await vscode.workspace.applyEdit(insert))
  const unknown = await waitFor('diagnostic of the schema', () =>
    vscode.languages.getDiagnostics(document.uri).find((d) => d.code === 'unknown-keyword'))
  assert.equal(unknown.message, "Unknown keyword 'put'. Allowed here: get, post")
  console.log(`diagnostic: ${unknown.message}`)
}
