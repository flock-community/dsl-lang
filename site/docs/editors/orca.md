---
title: Orca
description: The Orca plugin for .dsl files.
---

# Orca

For version 1.4.246 and later. The repository is also an
[Orca plugin](https://github.com/stablyai/orca/blob/main/docs/reference/plugin-syntax.md):
[`orca-plugin.json`](https://github.com/flock-community/dsl-lang/blob/main/orca-plugin.json) gives Orca a TextMate
grammar and a language configuration, both in `editors/orca/syntaxes`, for files that end in `.dsl`.

```bash
orca plugin install flock-community/dsl-lang
```

## What it does not do

Orca plugins cannot start a language server, so the grammar does by pattern what the server does from the parsed
file, and Orca does not check a script against its schema or complete its keywords. The colors are the same, with
one difference: a call is a keyword only when its arguments and the `{` are on the line of its name. Orca shows no
syntax errors, and has no outline or folding from the server.

## Try a checkout

To try a checkout without installing it, run `orca plugin dev load .`; `orca plugin validate .` checks the plugin.
