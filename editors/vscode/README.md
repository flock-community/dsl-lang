# dsl-lang

Language support for `.dsl` files: domain-specific languages written in the syntax of Kotlin, made of calls with
arguments and trailing blocks.

```
// Services and what they may use
service("orders") {
    replicas(3)
    uses("community.flock.payments.PaymentClient")
    routes {
        get("/orders")
    }
}
```

- **Semantic highlighting.** It goes by the shape of a file, not by the names in it, so it works for any DSL:
  - A call with a block, such as `service("orders") { }`, is a keyword.
  - Any other call is a function, also one that leaves out its parentheses: a name on its own, such as `strict`.
  - In a string with a dotted name, such as `"community.flock.payments.PaymentClient"`, every package is a namespace
    and every class is a class.
  - Strings, numbers, comments, named arguments, `true`, `false` and `null` have their own colors.
- **Syntax errors**, such as a missing `)`, `}` or `"`.
- **Checks against a schema** of the DSL, when there is one. A schema is a JSON file that says which
  keywords the DSL has and which of them go in the block of which: `.dsl/byterails.json` at the root of the project
  is the schema of every `byterails.dsl` in it. A tool can bring the schema of its DSL instead: its plugin of Gradle
  or Maven writes it to `build/dsl` or `target/dsl`, and an npm package has it in its own `.dsl` folder. A keyword the schema does not have, or one in a block where it does
  not belong, is an error. The [README of dsl-lang](https://github.com/flock-community/dsl-lang#schemas) shows how
  to write one.
- **Completion** of the keywords that fit at the cursor, from the same schema.
- **An outline** of the calls and their blocks, also used for breadcrumbs.
- **Folding** of blocks, argument lists and comments.

The extension starts the DSL language server, which it comes with: it needs no Java.

## Settings

- `dsl.server.command`: the command that starts another build of the language server, for example
  `["java", "-jar", "/path/to/dsl-lsp.jar"]` or a native executable.
- `dsl.trace.server`: shows the messages between VS Code and the language server in the DSL output.
