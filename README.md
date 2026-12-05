<picture>
  <source media="(prefers-color-scheme: dark)" srcset="artwork/wordmark-dark.svg">
  <img src="artwork/wordmark-light.svg" alt="dsl-lang" height="72">
</picture>

# DSL language server

A language server for `.dsl` files: domain-specific languages written in the syntax of Kotlin, made of calls with
arguments and trailing blocks. It is written in Kotlin Multiplatform, and gives an editor:

- **Semantic highlighting.** It goes by the shape of a file, not by the names in it, so it works for any DSL:
  - A call with a block is a keyword.
  - Any other call is a function.
  - In a string with a dotted name, every package is a namespace and every class is a class.
  - Strings, numbers, comments, named arguments, `true`, `false` and `null` have their own colors.
- **Syntax errors**, such as a missing `)`, `}` or `"`. Which functions a DSL has and what they take is up to the
  DSL, so the server does not check that.
- **An outline** of the calls and their blocks, also used for breadcrumbs. A call with one string argument, such as
  `pkg("api") { }`, is shown by that string.
- **Folding** of blocks, argument lists and comments.

```
service("orders") {                           keyword, "orders" a string
    replicas(3)                               function, 3 a number
    uses("community.flock.payments.PaymentClient")
                                              function, namespaces, PaymentClient a class
    routes {                                  keyword
        post("/orders", auth = true)          function, a string, auth a parameter, true a keyword
    }
}
```

The token types are the standard ones of the protocol (`keyword`, `function`, `namespace`, `class`, `string`,
`comment`, ...), so every theme colors them.

## How it is built

```
language/   The DSL: lexer, parser, highlighting, checks, outline and folding. Common Kotlin without dependencies.
server/     The language server protocol, also in common Kotlin (kotlinx.serialization for the JSON), and a small
            main per platform that connects it to stdin and stdout.
editors/    The VS Code extension, and the grammar and language configuration of the Orca plugin.
orca-plugin.json
            The Orca plugin. Orca wants it at the root of the repository.
artwork/    The logo and the wordmark. The extension's icons in editors/vscode/images are drawn from the same mark.
samples/    example.dsl: the architecture rules of flock-workday, a DSL that the tests also use.
tools/      lsp-smoke-test.mjs: talks to any build of the server the way an editor does.
```

The server does not use lsp4j or any other JVM library, so the same code runs on every target:

| Target | Gradle task | Output |
|---|---|---|
| JVM (Java 17+) | `./gradlew :server:jvmFatJar` | `server/build/libs/dsl-lsp.jar` |
| Node.js | `./gradlew :server:vscodeServer` | `editors/vscode/server/dsl-lsp.js` |
| Linux x64 | `./gradlew :server:linkReleaseExecutableLinuxX64` | `server/build/bin/linuxX64/releaseExecutable/dsl-lsp.kexe` |
| Linux arm64 | `./gradlew :server:linkReleaseExecutableLinuxArm64` | `server/build/bin/linuxArm64/releaseExecutable/dsl-lsp.kexe` |
| Windows x64 | `./gradlew :server:linkReleaseExecutableMingwX64` | `server/build/bin/mingwX64/releaseExecutable/dsl-lsp.exe` |
| macOS arm64 | `./gradlew :server:linkReleaseExecutableMacosArm64` (on a Mac) | `server/build/bin/macosArm64/releaseExecutable/dsl-lsp.kexe` |

All of them speak the protocol over stdin and stdout. `./gradlew build` builds and tests everything this machine can
build (Kotlin/Native builds the macOS executable on a Mac only).

## Editors

### VS Code

The extension comes with the Node.js build of the server, so it needs no Java. It uses the extension for files that
end in `.dsl`.

```bash
./gradlew :server:vscodeServer
```

```bash
cd editors/vscode && npm install && npm run build
```

```bash
code --install-extension editors/vscode/dsl.vsix
```

`npm run build` bundles the extension with esbuild into `build/extension.js` and packages it with the server as
`dsl.vsix`. To try it without installing it, run `npm run esbuild`, then open `editors/vscode` in VS Code and
press F5. To run another build of the server, such as the jar or a native executable, set `dsl.server.command`, for
example `["java", "-jar", "/path/to/dsl-lsp.jar"]`. `dsl.trace.server` shows the messages between VS Code and the
server.

### Orca (1.4.246 and later)

The repository is also an [Orca plugin](https://github.com/stablyai/orca/blob/main/docs/reference/plugin-syntax.md):
[`orca-plugin.json`](orca-plugin.json) gives Orca a TextMate grammar and a language configuration, both in
`editors/orca/syntaxes`, for files that end in `.dsl`.

```bash
orca plugin install flock-community/dsl-lang
```

Orca plugins cannot start a language server, so the grammar does by pattern what the server does from the parsed
file. The colors are the same, with one difference: a call is a keyword only when its arguments and the `{` are on
the line of its name. Orca shows no syntax errors, and has no outline or folding from the server. To try a checkout
without installing it, run `orca plugin dev load .`; `orca plugin validate .` checks the plugin.

### T3 Code

T3 Code has no plugins or extensions: the languages it highlights are part of the app, and its maintainers take
new features only after an approved discussion in
[Ideas](https://github.com/pingdotgg/t3code/discussions/categories/ideas). Until `.dsl` is added there, open the
project in VS Code next to T3 Code.

### IntelliJ IDEA

With the [LSP4IJ](https://plugins.jetbrains.com/plugin/23257-lsp4ij) plugin: in *Settings > Languages & Frameworks
> Language Servers* add a server with the command `java -jar /path/to/dsl-lsp.jar`. Under *Mappings > File name
patterns*, map `*.dsl` to it.

### Neovim (0.11 and later)

```lua
vim.filetype.add({ extension = { dsl = 'dsl' } })
vim.lsp.config('dsl', {
  cmd = { 'java', '-jar', '/path/to/dsl-lsp.jar' }, -- or the native executable
  filetypes = { 'dsl' },
  root_markers = { '.git' },
})
vim.lsp.enable('dsl')
```

## Tests

```bash
./gradlew build
```

This runs the tests in `language/src/commonTest` and `server/src/commonTest` on the JVM, on Node.js and natively.
They include `samples/example.dsl`, which must parse without a single problem.

The smoke test starts a build of the server, opens a script and checks the answers. It runs against the jar, the
Node.js script or a native executable. With `--html` it also writes the script colored by the semantic tokens.

```bash
node tools/lsp-smoke-test.mjs --html preview.html -- java -jar server/build/libs/dsl-lsp.jar
```

The VS Code test downloads VS Code, opens `editors/vscode/test/example.dsl` with the extension and checks the
semantic tokens, the outline and a syntax error through VS Code itself (on a machine without a display, run it with `xvfb-run -a`):

```bash
cd editors/vscode && npm test
```

## Releasing

The pipeline in [`.github/workflows/build.yml`](.github/workflows/build.yml) is set up the same way as wirespec's.
Every push to `main` and every pull request runs these jobs:

- Build and test on Linux (JVM, Node.js and Linux native), macOS and Windows.
- Run the smoke test against each build of the server.
- Test the VS Code extension in VS Code, and keep the `.vsix` as an artifact.

To publish the VS Code extension, create a GitHub release of `main` with a tag such as `v0.1.0`. Once the build passes,
the `release-vscode` job publishes it to the Marketplace as `dsl-lang.dsl-language`, shown as dsl-lang, with the
version of the tag. It uses the `VSCODE_TOKEN` secret: a Marketplace token of a member of the `dsl-lang` publisher.
The `name` in `package.json` has to be unique in the whole Marketplace, not only within the publisher: `dsl` and
`dsl-lang` are taken by other extensions.

Orca has no pipeline job: its plugin directory reads the tag itself. Before you create the release, set `version` in
[`orca-plugin.json`](orca-plugin.json) to the version of the tag and merge that to `main`, so that the tagged commit
has it. The repository needs the `orca-plugin` topic, once, to be listed at
`https://orca.dev/plugins/flock-community/dsl-lang`.

A release of another branch gets an RC version, such as `0.1.0-RC.1`. The pipeline tags it but does not publish it,
because the Marketplace takes no pre-release versions. The `package.json` of the extension keeps version `0.0.0`; the
release sets the real one.

## The DSL

The server reads a `.dsl` file as Kotlin code made of calls: `name(arguments) { statements }`, where the arguments
and the block are each optional. An argument can be named (`auth = true`) and is a string, a number, a name, a
dotted name (`a.b`) or another call. Comments are `//` and `/* */`, strings are `"..."` (with escapes and `${...}`
templates) or `"""..."""`. Statements are separated by a line break or `;`.

Nothing in the server is about one DSL: it knows no function names, and highlights, outlines and checks any file in
this syntax. `samples/example.dsl`, the architecture rules of a Maven build, is one such DSL.
