---
title: Libraries
description: Read a .dsl file in an application, with the parser of the language server.
slug: /libraries
---

# Libraries

A library parses a `.dsl` file and gives what is in it: the calls, their arguments and their blocks. There is one
for [Java](java.md) and one for [npm](npm.md), both named dsl-lang. Both use the parser of the language server, so
they read a file exactly as the editor does, and they give the same things under the same names.

| | Package | For |
|---|---|---|
| [Java](java.md) | `community.flock.dsl:dsl-lang` on Maven Central | Java 17 and later, and Kotlin |
| [npm](npm.md) | `@flock/dsl-lang` | Node.js and, with a bundler, a browser |

Both pages read this script:

```dsl title="services.dsl"
service("orders") {
    replicas(3)
    routes {
        post("/orders", auth = true)
    }
}
```

A library knows no function names: which functions a DSL has and what they take is up to the DSL.
[The DSL](../language.md) tells what the syntax is.
