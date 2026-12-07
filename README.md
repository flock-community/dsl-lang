<picture>
  <source media="(prefers-color-scheme: dark)" srcset="artwork/wordmark-dark.png">
  <img src="artwork/wordmark-light.png" alt="dsl-lang" height="72">
</picture>

# DSL language server

**[dsl-lang.io](https://dsl-lang.io)** has the documentation.

A language server for `.dsl` files: domain-specific languages, made of calls with
arguments and trailing blocks. With the [libraries](#libraries) for Java and npm, an application reads such a file itself. The
server is written in Kotlin Multiplatform, and gives an editor:

- **Semantic highlighting.** It goes by the shape of a file, not by the names in it, so it works for any DSL:
  - A call with a block is a keyword.
  - Any other call is a function, also one that leaves out its parentheses: a name on its own, such as `strict`.
  - In a string with a dotted name, every package is a namespace and every class is a class.
  - Strings, numbers, comments, named arguments, `true`, `false` and `null` have their own colors.
- **Syntax errors**, such as a missing `)`, `}` or `"`.
- **Checks against a schema** of the DSL, when the project has one: a keyword the schema does not have, or one in a
  block where it does not belong, is an error. See [Schemas](#schemas).
- **Completion** of the keywords that fit at the cursor, and of what fits in an argument, from the same schema.
- **References** from one statement to another: go to definition, find references, rename and hover. See
  [Arguments and references](#arguments-and-references).
- **An outline** of the calls and their blocks, also used for breadcrumbs. A call with one string argument, such as
  `pkg("api") { }`, is shown by that string.
- **Folding** of blocks, argument lists and comments.

```
service("orders") {                           keyword, "orders" a string
    replicas(3)                               function, 3 a number
    strict                                    function: a call without arguments needs no ()
    uses("community.flock.payments.PaymentClient")
                                              function, namespaces, PaymentClient a class
    routes {                                  keyword
        post("/orders", auth = true)          function, a string, auth a parameter, true a keyword
    }
}
```

The token types are the standard ones of the protocol (`keyword`, `function`, `namespace`, `class`, `string`,
`comment`, ...), so every theme colors them.

## Schemas

A schema says which keywords a DSL has and which of them go in the block of which. It is a JSON file with the name
of the scripts it is for: `byterails.json` is the schema of every `byterails.dsl`. The server looks for it in three
places:

| Where | Whose schema it is |
|---|---|
| `.dsl/byterails.json` | The project's own. |
| `build/dsl/byterails.json`, `target/dsl/byterails.json` | That of a tool, written by its plugin of Gradle or Maven. |
| `node_modules/<package>/.dsl/byterails.json` | That of an npm package the project depends on. |

A schema usually belongs to the tool that reads the scripts, and then the tool brings it: nothing of it is in the
sources of the project. See [A schema that comes with a tool](#a-schema-that-comes-with-a-tool).

A project that writes the schema itself has a `.dsl` folder at its root. Its schema is for every script of that name
in that folder and the folders under it; a script in a folder with a `.dsl` folder of its own uses the nearest one
that has its schema.

```
my-project/
    .dsl/
        byterails.json        the schema
    app/
        byterails.dsl         checked against it
```

```json
{
  "root": ["byterails"],
  "keywords": {
    "byterails": { "block": ["kotlin", "pkg"] },
    "kotlin": { "description": "Allows what compiled Kotlin uses everywhere.", "arguments": [] },
    "pkg": {
      "description": "A package, and what it may use.",
      "arguments": [{ "name": "name", "type": "string" }],
      "block": ["flat", "allow"],
      "required": ["allow"],
      "single": ["flat"]
    },
    "flat": { "arguments": [] },
    "allow": {
      "arguments": [
        { "name": "name", "type": "string" },
        { "name": "transitive", "type": "boolean", "optional": true }
      ]
    }
  }
}
```

- `root`: the keywords that may stand at the top of a script.
- `keywords`: every keyword of the DSL, by name.
  - `block`: the keywords that may stand in its block. A keyword without `block` takes no block.
  - `required`: the keywords of `block` that have to stand in its block, at least once.
  - `single`: the keywords of `block` that may stand in its block at most once.
  - `arguments`: what it takes between its parentheses: for each argument its `name` and its `type`, `enum` or
    `ref`. `[]` when it takes none. A script is checked against it: see
    [Arguments and references](#arguments-and-references).
  - `description`: shown with the keyword when it is completed.

A script with a schema is a whitelist. Every statement, which is a call at the top of the script or in a block, has
to be a keyword of the schema, in a place where the schema allows it:

```
byterails {
    kotlin()
    package("api") { }        Unknown keyword 'package'. Allowed here: kotlin, pkg
    allow("org.slf4j")        'allow' is not allowed in 'byterails'. Allowed here: kotlin, pkg
    pkg("api") {
        flat { }              'flat' does not take a block
        allow("org.slf4j", transitive = true)
    }
    pkg("web") {              'pkg' requires 'allow' in its block
        flat()
        flat()                'flat' may stand in 'pkg' only once
    }
}
```

The arguments of a keyword are checked against its `arguments`: see
[Arguments and references](#arguments-and-references). Only a keyword without `arguments` takes anything. A
keyword means the same wherever it stands. How often it may be used is free, unless the keyword of the block says
otherwise:

| | The keyword stands in the block |
|---|---|
| in `required` | at least once |
| in `single` | at most once |
| in both | exactly once |

Only what stands directly in the block counts, not what is in a block inside it. A keyword that requires one and
is written without a block misses it too.

Completion offers the keywords that fit where the cursor is: those of `root` at the top of the script, those of
`block` in a block. It writes the keyword with what belongs to it, and puts the cursor where you go on typing:

| The keyword | `arguments` | What is written |
|---|---|---|
| Takes a string | one of the type `string` or `name` | `allow("")`, with the cursor between the quotes |
| Takes something else | a `number`, a `ref`, or no `arguments` | `replicas()`, with the cursor between the parentheses |
| Takes nothing | `[]` | `flat()` |
| Has a block | no `arguments`, or `[]` | `byterails {`, the cursor on a line of its own, and `}` |
| Has arguments and a block | a `string` | `pkg("") {`, a line, and `}`: Tab takes the cursor from the quotes to the block |

With more arguments there is a place for each, with a comma between them, and Tab goes from one to the next; a
`boolean` offers `true` and `false`, and an enum its values. An argument that is `optional` is not written. What the
script already has is not written again: a name that is changed before its `(` stays a name.

Between the parentheses completion offers what the argument takes: the values of an enum, the statements a
reference may point at, and the names of the arguments that are not given yet.

This needs an editor that says it has snippets, as VS Code does. In any other, completion writes the name alone.

A keyword that the block requires is shown as `required`, and those come first in the list.

### Arguments and references

`arguments` has an object for each argument a keyword takes, in the order a script gives them. Every argument has a
`name`, and a `type`, an `enum` or a `ref`:

```json
{
  "root": ["service"],
  "types": { "method": { "enum": ["GET", "POST", "PUT", "DELETE"] } },
  "keywords": {
    "service": { "arguments": [{ "name": "name", "type": "name" }], "block": ["database", "uses", "route"] },
    "database": { "arguments": [{ "name": "name", "type": "name" }] },
    "uses": { "arguments": [{ "name": "service", "ref": "service" }] },
    "route": {
      "arguments": [
        { "name": "method", "type": "method" },
        { "name": "path", "type": "string" },
        { "name": "auth", "type": "boolean", "optional": true },
        { "name": "stores", "ref": "database", "optional": true }
      ]
    }
  }
}
```

- `type`: `string`, `number`, `boolean`, `any`, which is not checked, or `name`: a string that names the statement,
  so that another can refer to it. Only the first argument can be the name, and a name is of one statement of
  its keyword. It can also be a name from `types`, where the schema names an enum that more
  keywords use.
- `enum`: the values that are allowed, each written as what it is: `"GET"` between quotes, `3` as a number.
- `ref`: the keyword, or a list of keywords, of which a statement is referred to.
- `optional`: the argument may be left out.

A script gives the arguments in the order of the schema, or by name: `route("GET", "/orders", auth = true)`. **A
value between quotes is always a string. A reference is written without quotes, with the keyword of what it refers
to**:

```
service("payments") {
    database("ledger")
    route("POST", "/payments", auth = true, stores = database["ledger"])
}
service("orders") {
    database("main")
    uses(service["payments"])                 the service "payments"
    uses(service["payment"])                  Unknown service 'payment'. Declared: payments, orders
    uses("payments")                          Expected a reference to a service: write service["payments"]
    route("PATCH", "/orders")                 "PATCH" is not allowed. Expected one of "GET", "POST", "PUT", "DELETE"
    route("GET")                              'route' misses 'path': a string
    route("GET", "/orders", stores = service["orders"].database["main"])
}
```

A reference has to exist. A step of it is the keyword of a statement, and which one it is: `service["orders"]` is
the service with that name, `route[0]` the first `route`, counted from 0, and `settings` the one `settings` there
is. A path has a dot between its steps, and each step goes into the block of the one before it:
`service["orders"].database["main"]`. The first step is looked for in the whole script, and a name is of one
statement of its keyword, so `database["main"]` is enough. A reference that can mean more than one statement is an
error.

The server knows what every reference points at. An editor completes what fits in an argument, goes from a
reference to its statement and back, finds the references to a statement, renames a statement with its references,
and shows what a reference points at when the mouse is over it.

### A schema that comes with a tool

The server looks from the folder of the script upwards. A schema in a `.dsl` folder, in any folder above the
script, goes before every other, so a project can always put its own in the place of the one a tool brings. When
there is none, each folder from that of the script upwards is tried for:

1. `build/dsl/<name>.json`, where a plugin of **Gradle** writes the schema of its DSL.
2. `target/dsl/<name>.json`, where a plugin of **Maven** does.
3. The schema of an **npm** package, when the folder has a `package.json`.

```
my-project/
    build/dsl/byterails.json                  written by the Gradle plugin of byterails, or
    target/dsl/byterails.json                 by its Maven plugin
    package.json                              "devDependencies": { "some-tool": "^1.0.0" }
    node_modules/some-tool/.dsl/sometool.json comes with the package
    byterails.dsl
    sometool.dsl
```

A plugin writes the schema when it runs, so a script is checked against it once the build has run, or once the IDE
has imported it when the plugin writes at that moment. The build folder is not in version control, and after a
`clean` the schema is back with the next build.

An npm package puts its schemas in a `.dsl` folder at its root, and lists that folder in `files` if its
`package.json` has that list. The server reads the `dependencies`, `devDependencies`, `optionalDependencies` and
`peerDependencies` of the `package.json` and looks for each of those packages in `node_modules` as Node.js does: in
the folder of the `package.json` and then in the folders above it, which is where a workspace installs them. So:

- Only a package the project depends on itself is looked at, not what that package depends on.
- When two packages have a schema of the same name, the script gets a warning that names both and is checked for
  syntax errors only. A schema in a `.dsl` folder of the project says which one it is.
- An install without `node_modules`, such as Yarn Plug'n'Play, is not read.

### When a schema is read

The server reads the schema when a script is opened, and again when a schema, a `package.json` or the lock file of
npm, pnpm or Yarn changes on disk, if the editor watches files for the server (VS Code does), or else when a script
is saved. A schema that cannot be used, because
it is not valid JSON, because it names a keyword that is not in `keywords` or a kind of argument that there is
not, or because a `required` or `single` names one that is not in the `block` of that keyword, is a warning on the
first line of the
script, which is then checked for syntax errors only. A script without a schema is checked for syntax errors
only too, without a warning.

[`samples/.dsl/example.json`](samples/.dsl/example.json) is the schema of
[`samples/example.dsl`](samples/example.dsl).

## Install the language server

Every [release](https://github.com/flock-community/dsl-lang/releases) comes with the server, built for each platform.
The native executables need nothing else installed:

| Platform | File |
|---|---|
| Linux x64 | `dsl-lsp-linux-x64` |
| Linux arm64 | `dsl-lsp-linux-arm64` |
| macOS arm64 (Apple silicon) | `dsl-lsp-macos-arm64` |
| Windows x64 | `dsl-lsp-windows-x64.exe` |
| Any, with Java 17 or later | `dsl-lsp.jar` |
| Any, with Node.js | `dsl-lsp.js` |

`checksums.txt` has the SHA-256 of each file. To install the latest release on Linux or macOS, download the file of
your platform, make it executable and put it on your `PATH`:

```bash
curl -fL -o dsl-lsp https://github.com/flock-community/dsl-lang/releases/latest/download/dsl-lsp-linux-x64
```

```bash
chmod +x dsl-lsp
```

```bash
sudo mv dsl-lsp /usr/local/bin/
```

On a Mac, a file downloaded with a browser instead of `curl` is held back by Gatekeeper until you run
`xattr -d com.apple.quarantine dsl-lsp`. On Windows, download `dsl-lsp-windows-x64.exe`, rename it to `dsl-lsp.exe`
and put it in a folder that is on your `PATH`.

### Start it

The server takes no arguments and speaks the language server protocol over stdin and stdout, so you do not start it
yourself: the editor starts it, and stops it again, with one of these commands.

```bash
dsl-lsp
```

```bash
java -jar dsl-lsp.jar
```

```bash
node dsl-lsp.js
```

Started in a terminal, it waits for a message from an editor and prints nothing; Ctrl+C stops it. To see that it
works without an editor, let the smoke test of this repository talk to it. It opens `samples/example.dsl` and checks
the highlighting, the outline, the folding, the syntax errors and what the server makes of the schema of the sample:

```bash
node tools/lsp-smoke-test.mjs -- dsl-lsp
```

[Editors](#editors) shows how to tell an editor to start the server for `.dsl` files.

## Libraries

A library parses a `.dsl` file and gives what is in it: the calls, their arguments and their blocks. There is one for
Java and one for npm, both named dsl-lang. Both use the parser of the language server, so they read a file exactly as the editor does,
and they give the same things under the same names.

```
service("orders") {
    replicas(3)
    routes {
        post("/orders", auth = true)
    }
}
```

### Java

`community.flock.dsl:dsl-lang` on Maven Central, for Java 17 and later. It needs the Kotlin standard library and
nothing else. With Maven:

```xml
<dependency>
    <groupId>community.flock.dsl</groupId>
    <artifactId>dsl-lang</artifactId>
    <version>VERSION</version>
</dependency>
```

With Gradle:

```kotlin
implementation("community.flock.dsl:dsl-lang:VERSION")
```

`VERSION` is the [latest release](https://github.com/flock-community/dsl-lang/releases/latest); the
[documentation](https://dsl-lang.io/docs/libraries/java) has it filled in.

```java
import community.flock.dsl.language.Dsl;
import community.flock.dsl.language.DslCall;
import community.flock.dsl.language.DslFile;
import community.flock.dsl.language.DslValue;

DslFile file = Dsl.parse(Path.of("services.dsl")).requireValid();

for (DslCall service : file.calls("service")) {
    String name = service.argument(0).asString();                      // "orders"
    int replicas = service.call("replicas").argument(0).asInt();       // 3
    for (DslCall route : service.allCalls("post")) {
        String path = route.argument(0).asString();                    // "/orders"
        DslValue auth = route.argument("auth");                        // null when the call does not have it
        boolean secured = auth != null && auth.asBoolean();            // true
    }
}
```

- `Dsl.parse` takes a `Path` or the text. It never fails on what is in a script: a script with mistakes gives
  `getProblems()`, and everything that could still be read. `isValid()` tells whether it has errors, and
  `requireValid()` throws a `DslSyntaxException` with the problems.
- `calls()` gives the calls directly in a file, a block or the block of a call, `calls(name)` those of one function
  and `call(name)` the first of them. `allCalls()` gives every call, however deep.
- `argument(index)` and `argument(name)` give the value of an argument, or `null` when the call does not have it.
- A `DslValue` is a `DslCall`, `DslString`, `DslNumber`, `DslBoolean`, `DslNull`, `DslName` (`STRICT`),
  `DslQualified` (`Level.STRICT`) or `DslBlock`. `asString()`, `asInt()`, `asLong()`, `asDouble()`, `asBoolean()` and
  `asCall()` give `null` for a value that is something else.
- Every value has its `getRange()`, with lines and columns that count from 1, and its `getSource()`, how it is
  written in the script. `getComments()` gives the comments of a file.

- `Dsl.parse(text, schema)` and `Dsl.parse(path, schema)` check the script against a [schema](#schemas) as well, as
  the language server does: a statement that is not a keyword of the schema, or one in a block where it does not
  belong, is one of the problems, and `getCode()` tells which kind each is. The schema is a `Schema` made in code,
  `new Schema(List.of("service"), List.of(new Keyword("service", List.of("replicas")), new Keyword("replicas")))`:
  the library has no dependencies, so it does not read the JSON file.

From Kotlin it is the same library; `parseDsl(text)` and `parseDsl(text, schema)` are there next to `Dsl.parse`.

### npm

`@flock/dsl-lang`, with TypeScript types and no dependencies. It runs in Node.js and, with a bundler, in a browser.

```bash
npm install @flock/dsl-lang
```

```js
import { readFileSync } from 'node:fs';
import { allCalls, argument, call, calls, parseOrThrow } from '@flock/dsl-lang';

const file = parseOrThrow(readFileSync('services.dsl', 'utf8'));

for (const service of calls(file, 'service')) {
  const name = argument(service, 0).value;                         // "orders"
  const replicas = argument(call(service, 'replicas'), 0).value;   // 3
  for (const route of allCalls(service, 'post')) {
    const path = argument(route, 0).value;                         // "/orders"
    const auth = argument(route, 'auth')?.value ?? false;          // true
  }
}
```

A file is plain objects, so it can go through `JSON.stringify`; the `kind` of a value (`'call'`, `'string'`,
`'number'`, ...) tells what it is. `parse` never throws and gives the `problems`; `parseOrThrow` throws a
`DslSyntaxError` for a script with errors. The [README of the package](npm/README.md) has all of it.

## How it is built

```
language/   The DSL: lexer, parser, highlighting, checks, completion, outline and folding, and a script as calls,
            arguments and values, which is what the libraries give. Common Kotlin without dependencies.
server/     The language server protocol and the reading of schemas, also in common Kotlin (kotlinx.serialization
            for the JSON), and per platform a small main that connects it to stdin and stdout, and the reading of
            a file.
java/       The Java library: language/ as one jar for Maven Central, and its tests, in Java.
npm/        The npm package: language/ compiled to JavaScript, with the package.json, the types and the tests.
playground/ What the playground of the site runs in the browser: the language server, compiled to JavaScript. `./gradlew :playground:sitePlayground` copies it into site/.
editors/    The VS Code extension, the IntelliJ plugin, and the grammar and language configuration of the Orca
            plugin.
orca-plugin.json
            The Orca plugin. Orca wants it at the root of the repository.
artwork/    The logo and the wordmark, in the black and yellow of Flock.; the readme shows the PNG copies of the wordmark. The extension's icons in editors/vscode/images are drawn from the same mark; the IntelliJ plugin takes its icons from both when it is built.
samples/    example.dsl: the architecture rules of flock-workday, a DSL that the tests also use, and its schema in
            .dsl/example.json.
site/       The documentation site, built with Docusaurus: `./gradlew :playground:sitePlayground` and then
            `cd site && npm install && npm start`. A push to main puts it on GitHub Pages.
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

All of them speak the protocol over stdin and stdout, and are the files of a release under another name.
`./gradlew build` builds and tests everything this machine can
build (Kotlin/Native builds the macOS executable on a Mac only). That includes the IntelliJ plugin, for which Gradle
downloads an IntelliJ IDEA of about 1.7 GB; `./gradlew build -x :intellij:build` leaves it out.

The libraries are built from the same code:

| Library | Gradle task | Output |
|---|---|---|
| Java | `./gradlew :java:jar` | `java/build/libs/dsl-lang-0.0.0-SNAPSHOT.jar` |
| npm | `./gradlew :npm:npmPackage` | `npm/dist/dsl-lang.js`, which completes the package in `npm` |

`./gradlew :java:publishToMavenLocal` puts the Java library in `~/.m2`, and `npm pack ./npm` makes the package
of the npm package, to try either in an application before it is released.

## Editors

The examples start the native executable as `dsl-lsp`, [installed](#install-the-language-server) on the `PATH`. Give
the full path if it is somewhere else, or use `java -jar /path/to/dsl-lsp.jar` or `node /path/to/dsl-lsp.js` instead.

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
press F5. To run another build of the server, such as a native executable or the jar, set `dsl.server.command` in
`settings.json`. `dsl.trace.server` shows the messages between VS Code and the server.

```json
{
  "dsl.server.command": ["dsl-lsp"]
}
```

### Orca (1.4.246 and later)

The repository is also an [Orca plugin](https://github.com/stablyai/orca/blob/main/docs/reference/plugin-syntax.md):
[`orca-plugin.json`](orca-plugin.json) gives Orca a TextMate grammar and a language configuration, both in
`editors/orca/syntaxes`, for files that end in `.dsl`.

```bash
orca plugin install flock-community/dsl-lang
```

Orca plugins cannot start a language server, so the grammar does by pattern what the server does from the parsed
file, and Orca does not check a script against its schema or complete its keywords. The colors are the same, with one difference: a call is a keyword only when its arguments and the `{` are on
the line of its name. Orca shows no syntax errors, and has no outline or folding from the server. To try a checkout
without installing it, run `orca plugin dev load .`; `orca plugin validate .` checks the plugin.

### T3 Code

T3 Code has no plugins or extensions: the languages it highlights are part of the app, and its maintainers take
new features only after an approved discussion in
[Ideas](https://github.com/pingdotgg/t3code/discussions/categories/ideas). Until `.dsl` is added there, open the
project in VS Code next to T3 Code.

### IntelliJ IDEA and other JetBrains IDEs (2026.1.4 and later)

The plugin comes with the JVM build of the server and runs it on the Java runtime of the IDE, so it needs nothing
else installed. Install it from *Settings > Plugins > Marketplace*, where it is called dsl-lang. Every
[release](https://github.com/flock-community/dsl-lang/releases) also has it as `dsl-intellij.zip`: in *Settings >
Plugins*, choose *Install Plugin from Disk...* under the gear icon. To build it yourself:

```bash
./gradlew :intellij:buildPlugin
```

That gives `editors/intellij/build/distributions/dsl-intellij.zip`. `./gradlew :intellij:runIde` starts an IntelliJ
IDEA with the plugin, to try it without installing it.

The plugin has no code that knows the DSL. It uses the LSP client of the IDE, which shows what the server answers:
the semantic tokens as colors, the syntax errors and those against a [schema](#schemas), the completion of its
keywords, the outline in *Structure*, the breadcrumbs and the folding. Until
the server answers, the grammar of the VS Code extension colors comments and strings; its language configuration
gives the editor its brackets, quotes and comment actions. The colors are those of *Settings > Editor > Color Scheme
> Language Defaults*. A string is in one color, as in any other language in the IDE: the packages and classes of a
dotted name in it are not colored apart.

The LSP client is part of IntelliJ IDEA, WebStorm, PyCharm, GoLand, Rider and the other IDEs of JetBrains, but not of
Android Studio or of an IDE built from the open source code. In those, install the server and the
[LSP4IJ](https://plugins.jetbrains.com/plugin/23257-lsp4ij) plugin instead: in *Settings > Languages & Frameworks
> Language Servers* add a server with the command `dsl-lsp`, and under *Mappings > File name patterns* map `*.dsl` to
it.

### Neovim (0.11 and later)

In `init.lua`:

```lua
vim.filetype.add({ extension = { dsl = 'dsl' } })
vim.lsp.config('dsl', {
  cmd = { 'dsl-lsp' },
  filetypes = { 'dsl' },
  root_markers = { '.git' },
})
vim.lsp.enable('dsl')
```

### Other editors

Any editor with a language server client works. It needs to know three things: the command (`dsl-lsp`), that the
server talks over stdio, and that it is for files that end in `.dsl`. For the colors, the editor has to support
semantic tokens: the server is what highlights the file.

## Tests

```bash
./gradlew build
```

This runs the tests in `language/src/commonTest` and `server/src/commonTest` on the JVM, on Node.js and natively.
They include `samples/example.dsl`, which must parse without a single problem and fit its schema.

The tests of the Java library are written in Java and use the jar
that is published. Those of the npm package use the package as an application does, with `require` and with `import`,
and check its types with TypeScript:

```bash
./gradlew :npm:npmPackage
```

```bash
cd npm && npm install && npm test
```

The smoke test starts a build of the server, opens a script and checks the answers. A script with a schema must fit
it, and the test then also asks for a completion and adds a keyword the schema does not have. It runs against the jar, the
Node.js script or a native executable. With `--html` it also writes the script colored by the semantic tokens.

```bash
node tools/lsp-smoke-test.mjs --html preview.html -- java -jar server/build/libs/dsl-lsp.jar
```

The VS Code test downloads VS Code, opens `editors/vscode/test/example.dsl` with the extension and checks the
semantic tokens, the outline, a syntax error, and a completion and an error from its schema through VS Code itself (on a machine without a display, run it with `xvfb-run -a`):

```bash
cd editors/vscode && npm test
```

The test of the IntelliJ plugin runs in an IntelliJ IDEA that Gradle downloads. It starts the server the way the
plugin does, with the jar that comes with the plugin on the Java runtime of the IDE, and checks that it answers:

```bash
./gradlew :intellij:test
```

## Releasing

The pipeline in [`.github/workflows/build.yml`](.github/workflows/build.yml) is set up the same way as wirespec's.
Every push to `main` and every pull request runs these jobs:

- Build and test on Linux (JVM, Node.js and Linux native), macOS and Windows.
- Run the smoke test against each build of the server.
- Test the VS Code extension in VS Code, and keep the `.vsix` as an artifact.
- Build and test the IntelliJ plugin, check it with the plugin verifier of JetBrains against the oldest and the
  newest IDE it is for, and keep `dsl-intellij.zip` as an artifact.
- Test the libraries: the Java library with the rest of the build, the npm package with `npm test`.
- Build the documentation site in `site`, and keep it as the `github-pages` artifact.
- Keep the builds of the server as artifacts (`dsl-lsp-linux`, `dsl-lsp-macos` and `dsl-lsp-windows`), and the jar
  and the npm package of the libraries (`dsl-lang`), so a pull request can be tried before it is released.

To release, create a GitHub release of `main` with a tag such as `v0.1.0`. The `version` job takes the version from
the tag, and every build of the run gets it: nothing in the repository holds the version of a release, so there is none to
change before a release. Once the build passes, six jobs publish it:

- `release-server` adds the builds of the server that this run tested to the release, with a `checksums.txt`. These
  are the files of [Install the language server](#install-the-language-server). The Linux arm64 executable is built
  on x64, so it is the one build the pipeline does not run.
- `release-vscode` publishes the extension to the Marketplace as `dsl-lang.dsl-language`, shown as dsl-lang, with
  the version of the tag. It uses the `VSCODE_TOKEN` secret: a Marketplace token of a member of the `dsl-lang`
  publisher. The `name` in `package.json` has to be unique in the whole Marketplace, not only within the publisher:
  `dsl` and `dsl-lang` are taken by other extensions.

- `release-intellij` builds the IntelliJ plugin with the version of the tag, adds it to the release as
  `dsl-intellij.zip` and publishes it to the JetBrains Marketplace as `community.flock.dsl`, shown as dsl-lang. It
  uses the `JETBRAINS_TOKEN` secret, the same as wirespec: a Marketplace token of a member of the vendor that owns
  the plugin. The plugin is not signed. The pipeline can only update a plugin the Marketplace knows, so the first
  version is uploaded by hand, once: build `dsl-intellij.zip` with `./gradlew -Pversion=0.1.0 :intellij:buildPlugin`
  and upload it at [plugins.jetbrains.com/plugin/add](https://plugins.jetbrains.com/plugin/add). JetBrains reviews
  it before it is listed. Until then this job fails at its last step, after the zip is added to the release.
- `deploy-site` publishes the documentation site, which shows the version of the release, to GitHub Pages, at
  [dsl-lang.io](https://dsl-lang.io). The site is published by a release only, not by a push to `main`. For that,
  *Settings > Pages > Source* of the repository has to be *GitHub Actions*, and the `github-pages` environment
  under *Settings > Environments* has to allow deployments from the tags `v*`.
- `release-maven-central` publishes the Java library as `community.flock.dsl:dsl-lang`, signed, and releases it without
  a manual step in the Central Portal. It uses four secrets, the same as wirespec: `SONATYPE_USERNAME` and
  `SONATYPE_PASSWORD`, a user token of [central.sonatype.com](https://central.sonatype.com) of an account that may
  publish under the `community.flock` namespace, and `GPG_PRIVATE_KEY` and `GPG_PASSPHRASE`, the armored private
  key (`gpg --armor --export-secret-keys`) and its passphrase. The public key has to be on a key server, such as
  `keys.openpgp.org`.
- `release-npm` publishes the npm package as `@flock/dsl-lang`. It uses npm trusted publishing, so it needs no secret:
  on npmjs.com, under the settings of the package, the trusted publisher has to be this repository with the
  workflow `build.yml`. A package can only get a trusted publisher once it exists, so the first version is
  published by hand, once, by a member of the `@flock` organization on npm: `./gradlew :npm:npmPackage`, then in
  `npm`, `npm version 0.0.1 --no-git-tag-version`, `npm login` and `npm publish --access public`. Do not commit
  the version: `package.json` keeps `0.0.0`.

Orca has no pipeline job, as its plugin directory reads [`orca-plugin.json`](orca-plugin.json) from the tagged
commit itself. Orca wants a `version` in that file, which the pipeline cannot set. It is the version of the Orca
plugin, not of the release: change it when the grammar or the language configuration in `editors/orca` changes,
and leave it as it is for a release. The repository needs the `orca-plugin` topic, once, to be listed at
`https://orca.dev/plugins/flock-community/dsl-lang`.

A release of another branch gets an RC version, such as `0.1.0-RC.1`. The pipeline tags it and publishes the libraries
only: an application asks for a library by its version, and on npm an RC gets the tag `rc`, so `npm install
@flock/dsl-lang` keeps giving the latest release of `main`. The extension, the plugin and the server are not published: the
Marketplaces take stable versions, and `releases/latest/download` has to give a build of `main`. The
`package.json` of the extension and of the npm package keep version `0.0.0`, and a build that is not a release is
`0.0.0-SNAPSHOT`: the server reports that version, and the site shows it.

## The DSL

The server reads a `.dsl` file as Kotlin code made of calls: `name(arguments) { statements }`, where the arguments
and the block are each optional. A statement that is only a name is a call as well: `strict` is `strict()`. An argument can be named (`auth = true`) and is a string, a number, a name, a
dotted name (`a.b`) or another call. Comments are `//` and `/* */`, strings are `"..."` (with escapes and `${...}`
templates) or `"""..."""`. Statements are separated by a line break or `;`.

Nothing in the server is about one DSL: it knows no function names, and highlights, outlines and checks any file in
this syntax. What it knows of a DSL comes from the [schema](#schemas) of that DSL, if the project has one.
`samples/example.dsl`, the architecture rules of a Maven build, is one such DSL.
