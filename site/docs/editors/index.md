---
title: Editors
description: What each editor needs to highlight, check and complete .dsl files.
slug: /editors
---

# Editors

| Editor | How | What it gives |
|---|---|---|
| [VS Code](vscode.md) | The dsl-lang extension, which comes with the server. | Everything. |
| [IntelliJ IDEA and other JetBrains IDEs](intellij.md) | The dsl-lang plugin, which comes with the server. | Everything. |
| [Neovim](neovim.md) | The server, and a few lines in `init.lua`. | Everything. |
| [Orca](orca.md) | A plugin with a grammar: Orca starts no language server. | The colors. |
| [Other editors](other.md) | The server, and the language server client of the editor. | What the client supports. |

Everything is: the semantic highlighting, the syntax errors, the checks against a [schema](../schemas/index.md), the
completion of its keywords, the outline and the folding.

Where an editor starts the server itself, the examples use the native executable as `dsl-lsp`,
[installed](../server/index.md) on the `PATH`. Give the full path if it is somewhere else, or use
`java -jar /path/to/dsl-lsp.jar` or `node /path/to/dsl-lsp.js` instead.
