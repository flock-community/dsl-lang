---
title: Other editors
description: Any editor with a language server client, and where T3 Code stands.
---

# Other editors

Any editor with a language server client works. [Install the language server](../server/index.md); the editor then
needs to know three things:

- The command: `dsl-lsp`.
- That the server talks over stdio.
- That it is for files that end in `.dsl`.

For the colors, the editor has to support semantic tokens: the server is what highlights the file.

## T3 Code

T3 Code has no plugins or extensions: the languages it highlights are part of the app, and its maintainers take
new features only after an approved discussion in
[Ideas](https://github.com/pingdotgg/t3code/discussions/categories/ideas). Until `.dsl` is added there, open the
project in VS Code next to T3 Code.
