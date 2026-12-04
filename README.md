# Byterails language server

A language server for `byterails.kts`, the architecture rules that the byterails Maven plugin checks on the
compiled classes. It is written in Kotlin Multiplatform, and gives an editor:

- **Semantic highlighting.** `byterails`, `pkg` and `slice` are keywords. Presets and options such as `kotlin()`,
  `hexagonalSpring()` and `flat()` are macros. Rules such as `allow`, `exclusive` and `exported` are functions.
  In a package or class name, every package is a namespace and every class is a class:
  `"org.springframework.context.annotation.Configuration"`. The name a `pkg` declares also has the `declaration`
  modifier.
- **Diagnostics.**
  - Syntax errors, such as a missing `)`, `}` or `"`.
  - A function the DSL does not have (`alow("org.slf4j")`).
  - Wrong arguments, and a block where none belongs or none where one is needed.
  - A name that cannot be a package or class (`"org..slf4j"`).
  - A rule or package that is already in the same block. A repeated rule is shown faded.
- **An outline** of `byterails`, `slice`, every `pkg` and its rules, also used for breadcrumbs.
- **Folding** of blocks, argument lists and comments.

```
byterails {                                   keyword
    kotlin()                                  macro
    pkg("api") {                              keyword, "api" a namespace (declaration)
        exclusive("org.springframework.context.annotation.Configuration")
                                              function, namespaces, Configuration a class
    }
}
```

The token types are the standard ones of the protocol (`keyword`, `macro`, `function`, `namespace`, `class`,
`string`, `comment`, ...), so every theme colors them.

## How it is built

```
language/   The DSL: lexer, parser, highlighting, checks, outline and folding. Common Kotlin without dependencies.
server/     The language server protocol, also in common Kotlin (kotlinx.serialization for the JSON), and a small
            main per platform that connects it to stdin and stdout.
editors/    The VS Code extension.
samples/    byterails.kts of flock-workday, which the tests also use.
tools/      lsp-smoke-test.mjs: talks to any build of the server the way an editor does.
```

The server does not use lsp4j or any other JVM library, so the same code runs on every target:

| Target | Gradle task | Output |
|---|---|---|
| JVM (Java 17+) | `./gradlew :server:jvmFatJar` | `server/build/libs/byterails-lsp.jar` |
| Node.js | `./gradlew :server:vscodeServer` | `editors/vscode/server/byterails-lsp.js` |
| Linux x64 | `./gradlew :server:linkReleaseExecutableLinuxX64` | `server/build/bin/linuxX64/releaseExecutable/byterails-lsp.kexe` |
| Linux arm64 | `./gradlew :server:linkReleaseExecutableLinuxArm64` | `server/build/bin/linuxArm64/releaseExecutable/byterails-lsp.kexe` |
| Windows x64 | `./gradlew :server:linkReleaseExecutableMingwX64` | `server/build/bin/mingwX64/releaseExecutable/byterails-lsp.exe` |
| macOS arm64 | `./gradlew :server:linkReleaseExecutableMacosArm64` (on a Mac) | `server/build/bin/macosArm64/releaseExecutable/byterails-lsp.kexe` |

All of them speak the protocol over stdin and stdout. `./gradlew build` builds and tests everything this machine can
build (Kotlin/Native builds the macOS executable on a Mac only).

## Editors

### VS Code

The extension comes with the Node.js build of the server, so it needs no Java. It uses the extension for the file
name `byterails.kts`.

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
press F5. To run another build of the server,
such as the jar or a native executable, set `byterails.server.command`, for example
`["java", "-jar", "/path/to/byterails-lsp.jar"]`. `byterails.trace.server` shows the messages between VS Code and the
server.

### IntelliJ IDEA

With the [LSP4IJ](https://plugins.jetbrains.com/plugin/23257-lsp4ij) plugin: in *Settings > Languages & Frameworks
> Language Servers* add a server with the command `java -jar /path/to/byterails-lsp.jar`. Under *Mappings > File name
patterns*, map `byterails.kts` to it.

### Neovim (0.11 and later)

```lua
vim.filetype.add({ filename = { ['byterails.kts'] = 'byterails' } })
vim.lsp.config('byterails', {
  cmd = { 'java', '-jar', '/path/to/byterails-lsp.jar' }, -- or the native executable
  filetypes = { 'byterails' },
  root_markers = { 'pom.xml', '.git' },
})
vim.lsp.enable('byterails')
```

## Tests

```bash
./gradlew build
```

This runs the tests in `language/src/commonTest` and `server/src/commonTest` on the JVM, on Node.js and natively.
They include `samples/byterails.kts`, which must parse and check without a single problem.

The smoke test starts a build of the server, opens a script and checks the answers. It runs against the jar, the
Node.js script or a native executable. With `--html` it also writes the script colored by the semantic tokens.

```bash
node tools/lsp-smoke-test.mjs --html preview.html -- java -jar server/build/libs/byterails-lsp.jar
```

The VS Code test downloads VS Code, opens the sample with the extension and checks the semantic tokens, the
outline and a diagnostic through VS Code itself (on a machine without a display, run it with `xvfb-run -a`):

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

A release of another branch gets an RC version, such as `0.1.0-RC.1`. The pipeline tags it but does not publish it,
because the Marketplace takes no pre-release versions. The `package.json` of the extension keeps version `0.0.0`; the
release sets the real one.

## The DSL

The functions the server knows are in
[`Vocabulary.kt`](language/src/commonMain/kotlin/community/flock/byterails/language/analysis/Vocabulary.kt). For each
function it records:

- its role, which decides the highlighting and the outline
- whether it takes the name of a package or class
- whether it takes a block

A function that byterails adds goes there, so the server stops reporting it as unknown.
