---
title: Neovim
description: Start the language server for .dsl files from Neovim.
---

# Neovim

For version 0.11 and later. [Install the language server](../server/index.md), and in `init.lua`:

```lua title="init.lua"
vim.filetype.add({ extension = { dsl = 'dsl' } })
vim.lsp.config('dsl', {
  cmd = { 'dsl-lsp' },
  filetypes = { 'dsl' },
  root_markers = { '.git' },
})
vim.lsp.enable('dsl')
```
