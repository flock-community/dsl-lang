// Runs in VS Code: opens samples/byterails.kts and checks what the language server says about it.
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
  const file = path.resolve(__dirname, '../../../samples/byterails.kts')
  const document = await vscode.workspace.openTextDocument(file)
  await vscode.window.showTextDocument(document)
  assert.equal(document.languageId, 'byterails')

  const legend = await waitFor('legend', () =>
    vscode.commands.executeCommand('vscode.provideDocumentSemanticTokensLegend', document.uri))
  const tokens = await waitFor('semantic tokens', async () => {
    const result = await vscode.commands.executeCommand('vscode.provideDocumentSemanticTokens', document.uri)
    return result?.data.length > 0 ? result : undefined
  })
  const decoded = decode(document, tokens, legend)
  for (const expected of [
    '1:1 // Architecture rules, checked on the compiled classes by the byterails Maven plugin (app/pom.xml). comment',
    '4:1 byterails keyword+defaultLibrary',
    '5:5 kotlin macro+defaultLibrary',
    '19:5 pkg keyword+defaultLibrary',
    '19:10 api namespace+declaration',
    '21:9 exclusive function+defaultLibrary',
    '21:59 Configuration class',
  ]) {
    assert.ok(decoded.includes(expected), `expected the token ${expected}`)
  }
  console.log(`semantic tokens: ${decoded.length}`)

  const symbols = await vscode.commands.executeCommand('vscode.executeDocumentSymbolProvider', document.uri)
  assert.equal(symbols[0].name, 'byterails')
  assert.equal(symbols[0].children[2].name, 'api')
  console.log(`outline: ${symbols[0].children.length} entries in byterails`)

  assert.deepEqual(vscode.languages.getDiagnostics(document.uri), [])
  // Make a typo: allow becomes alow on line 22
  const edit = new vscode.WorkspaceEdit()
  edit.delete(document.uri, new vscode.Range(21, 9, 21, 10))
  assert.ok(await vscode.workspace.applyEdit(edit))
  const diagnostic = await waitFor('diagnostic', () =>
    vscode.languages.getDiagnostics(document.uri).find((d) => d.code === 'unknown-function'))
  assert.equal(diagnostic.range.start.line, 21)
  console.log(`diagnostic: ${diagnostic.message}`)
}
