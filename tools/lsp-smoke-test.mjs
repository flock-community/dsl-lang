#!/usr/bin/env node
// Talks to a build of the language server over stdio the way an editor does, and checks its answers about a script.
//
//   node tools/lsp-smoke-test.mjs [--file samples/example.dsl] [--html preview.html] -- <command to start the server>
//
//   node tools/lsp-smoke-test.mjs -- java -jar server/build/libs/dsl-lsp.jar
//   node tools/lsp-smoke-test.mjs -- node editors/vscode/server/dsl-lsp.js
//   node tools/lsp-smoke-test.mjs -- server/build/bin/linuxX64/releaseExecutable/dsl-lsp.kexe
//
// With --html it also writes the script as HTML, colored by the semantic tokens of the server.
//
// A script with a schema (.dsl/<name>.json in a folder above it, as samples/example.dsl has, or one of a plugin or
// an npm package) must fit it: the test
// then also checks that the server reads the schema, by what it completes and by what it says of a wrong keyword.
import { spawn } from 'node:child_process'
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import { fileURLToPath, pathToFileURL } from 'node:url'
import { basename, dirname, join, resolve } from 'node:path'

const args = process.argv.slice(2)
const separator = args.indexOf('--')
if (separator < 0 || separator === args.length - 1) {
  console.error('usage: node tools/lsp-smoke-test.mjs [--file <script>] [--html <output>] -- <server command...>')
  process.exit(2)
}
const option = (name, fallback) => {
  const index = args.indexOf(name)
  return index >= 0 && index < separator ? args[index + 1] : fallback
}
const file = resolve(option('--file', fileURLToPath(new URL('../samples/example.dsl', import.meta.url))))
const html = option('--html')
const [command, ...commandArgs] = args.slice(separator + 1)

const text = readFileSync(file, 'utf8')
const uri = pathToFileURL(file).href
const server = spawn(command, commandArgs, { stdio: ['pipe', 'pipe', 'inherit'] })
const timeout = setTimeout(() => fail('no answer within 30 seconds'), 30_000)

function fail(message) {
  console.error(`FAIL: ${message}`)
  server.kill()
  process.exit(1)
}

server.on('error', (error) => fail(`cannot start ${command}: ${error.message}`))

// Reading and writing messages: a Content-Length header, an empty line and the JSON body
let buffer = Buffer.alloc(0)
const waiting = []
const received = []
server.stdout.on('data', (chunk) => {
  buffer = Buffer.concat([buffer, chunk])
  while (true) {
    const headerEnd = buffer.indexOf('\r\n\r\n')
    if (headerEnd < 0) return
    const length = Number(/content-length:\s*(\d+)/i.exec(buffer.subarray(0, headerEnd).toString('ascii'))?.[1])
    if (Number.isNaN(length)) return fail('a message without a Content-Length')
    if (buffer.length < headerEnd + 4 + length) return
    const message = JSON.parse(buffer.subarray(headerEnd + 4, headerEnd + 4 + length).toString('utf8'))
    buffer = buffer.subarray(headerEnd + 4 + length)
    received.push(message)
    for (const waiter of [...waiting]) {
      if (waiter.matches(message)) {
        waiting.splice(waiting.indexOf(waiter), 1)
        waiter.resolve(message)
      }
    }
  }
})

function send(message) {
  const body = Buffer.from(JSON.stringify({ jsonrpc: '2.0', ...message }), 'utf8')
  server.stdin.write(Buffer.concat([Buffer.from(`Content-Length: ${body.length}\r\n\r\n`, 'ascii'), body]))
}

function waitFor(matches) {
  const earlier = received.find(matches)
  if (earlier) return Promise.resolve(earlier)
  return new Promise((resolve) => waiting.push({ matches, resolve }))
}

let nextId = 1
async function request(method, params) {
  const id = nextId++
  send({ id, method, params })
  const response = await waitFor((message) => message.id === id)
  if (response.error) fail(`${method}: ${response.error.message}`)
  return response.result
}

const exited = new Promise((resolve) => server.on('exit', (code) => resolve(code)))

const initialize = await request('initialize', { processId: process.pid, rootUri: null, capabilities: {} })
const legend = initialize.capabilities.semanticTokensProvider.legend
console.log(`server: ${initialize.serverInfo.name} ${initialize.serverInfo.version}`)
send({ method: 'initialized', params: {} })

send({ method: 'textDocument/didOpen', params: { textDocument: { uri, languageId: 'dsl', version: 1, text } } })
const diagnostics = (await waitFor((message) => message.method === 'textDocument/publishDiagnostics')).params.diagnostics
const lines = text.split(/\r\n|\r|\n/)
for (const diagnostic of diagnostics) {
  console.log(`  ${diagnostic.range.start.line + 1}:${diagnostic.range.start.character + 1} ${diagnostic.message}`)
}

// Decode the tokens: the line and start of each are relative to the token before it
const { data } = await request('textDocument/semanticTokens/full', { textDocument: { uri } })
const tokens = []
let line = 0
let start = 0
for (let i = 0; i < data.length; i += 5) {
  line += data[i]
  start = data[i] === 0 ? start + data[i + 1] : data[i + 1]
  const modifiers = legend.tokenModifiers.filter((_, bit) => data[i + 4] & (1 << bit))
  tokens.push({ line, start, length: data[i + 2], type: legend.tokenTypes[data[i + 3]], modifiers })
}
const counts = {}
for (const token of tokens) counts[token.type] = (counts[token.type] ?? 0) + 1

const symbols = await request('textDocument/documentSymbol', { textDocument: { uri } })
const countSymbols = (list) => list.reduce((sum, symbol) => sum + 1 + countSymbols(symbol.children ?? []), 0)
const folding = await request('textDocument/foldingRange', { textDocument: { uri } })

// The schema of the script, found the way the server finds it: that of the project in a .dsl folder, or else the one
// a plugin of Gradle or Maven wrote, or the one of an npm package the project depends on
function findSchema() {
  const name = `${basename(file).replace(/\.[^.]*$/, '')}.json`
  const folders = []
  for (let folder = dirname(file); ; folder = dirname(folder)) {
    folders.push(folder)
    if (dirname(folder) === folder) break
  }
  for (const folder of folders) {
    const candidate = join(folder, '.dsl', name)
    if (existsSync(candidate)) return candidate
  }
  for (const [index, folder] of folders.entries()) {
    for (const build of ['build/dsl', 'target/dsl']) {
      const candidate = join(folder, build, name)
      if (existsSync(candidate)) return candidate
    }
    if (!existsSync(join(folder, 'package.json'))) continue
    const pkg = JSON.parse(readFileSync(join(folder, 'package.json'), 'utf8'))
    const dependencies = ['dependencies', 'devDependencies', 'optionalDependencies', 'peerDependencies'].flatMap((key) => Object.keys(pkg[key] ?? {}))
    for (const dependency of dependencies) {
      for (const modules of folders.slice(index)) {
        const candidate = join(modules, 'node_modules', dependency, '.dsl', name)
        if (existsSync(candidate)) return candidate
      }
    }
  }
  return undefined
}
const schemaFile = findSchema()
let completions = []
let wrong = []
if (schemaFile) {
  const schema = JSON.parse(readFileSync(schemaFile, 'utf8'))
  // At the end of the file the root keywords fit
  const end = { line: lines.length - 1, character: lines[lines.length - 1].length }
  completions = (await request('textDocument/completion', { textDocument: { uri }, position: end })).map((item) => item.label)
  if (completions.join() !== schema.root.join()) fail(`completion gave [${completions}], the root of ${schemaFile} is [${schema.root}]`)
  // A keyword the schema does not have is an error
  const published = received.length
  const change = { range: { start: end, end }, text: '\nnotAKeywordOfThisSchema()' }
  send({ method: 'textDocument/didChange', params: { textDocument: { uri, version: 2 }, contentChanges: [change] } })
  wrong = (await waitFor((message) => received.indexOf(message) >= published && message.method === 'textDocument/publishDiagnostics')).params.diagnostics
  if (!wrong.some((diagnostic) => diagnostic.code === 'unknown-keyword')) fail('a keyword that is not in the schema is not an error')
}

await request('shutdown', null)
send({ method: 'exit' })
const code = await exited
clearTimeout(timeout)

console.log(`${file}: ${lines.length} lines`)
console.log(`  diagnostics: ${diagnostics.length}`)
console.log(`  semantic tokens: ${tokens.length} (${Object.entries(counts).map(([type, n]) => `${type} ${n}`).join(', ')})`)
console.log(`  outline symbols: ${countSymbols(symbols)}, folding ranges: ${folding.length}`)
if (schemaFile) console.log(`  schema: ${schemaFile}, completes ${completions.join(', ')}; ${wrong[wrong.length - 1].message}`)
console.log(`  exit code: ${code}`)
if (schemaFile && diagnostics.length > 0) fail(`the script does not fit ${schemaFile}`)
if (tokens.length === 0) fail('no semantic tokens')
if (code !== 0) fail(`the server exited with ${code}`)

if (html) {
  const colors = {
    comment: '#6a9955', string: '#ce9178', number: '#b5cea8', keyword: '#569cd6', function: '#dcdcaa',
    namespace: '#4ec9b0', class: '#4fc1ff', parameter: '#9cdcfe', variable: '#9cdcfe', property: '#9cdcfe',
  }
  const escape = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
  const byLine = lines.map(() => [])
  for (const token of tokens) byLine[token.line].push(token)
  const body = lines.map((content, index) => {
    let out = ''
    let column = 0
    for (const token of byLine[index]) {
      out += escape(content.slice(column, token.start))
      out += `<span style="color:${colors[token.type] ?? 'inherit'}" title="${[token.type, ...token.modifiers].join(' ')}">${escape(content.slice(token.start, token.start + token.length))}</span>`
      column = token.start + token.length
    }
    return `<span class="n">${index + 1}</span>${out + escape(content.slice(column))}`
  }).join('\n')
  const legendHtml = Object.entries(colors).map(([type, color]) => `<span style="color:${color}">${type}</span>`).join(' ')
  writeFileSync(html, `<!DOCTYPE html>
<html><head><meta charset="utf-8"><title>${escape(file)}</title>
<style>
body { margin: 0; background: #1f1f1f; color: #d4d4d4; font: 13px/1.5 ui-monospace, 'JetBrains Mono', Menlo, Consolas, monospace; }
header { padding: 8px 16px; background: #181818; border-bottom: 1px solid #2b2b2b; color: #9d9d9d; }
pre { margin: 0; padding: 12px 16px; font: inherit; }
.n { display: inline-block; width: 3em; margin-right: 1.5em; text-align: right; color: #6e7681; user-select: none; }
</style></head>
<body><header>Semantic tokens of the DSL language server: ${legendHtml}</header><pre>${body}</pre></body></html>
`)
  console.log(`  wrote ${html}`)
}
console.log('OK')
