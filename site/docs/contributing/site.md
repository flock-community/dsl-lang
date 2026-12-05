---
title: This site
description: How the documentation site is built and published.
---

# This site

The site is built with [Docusaurus](https://docusaurus.io), as wirespec's is, from the `site` folder of the
repository. It needs Node.js 20 or later, and nothing of the Gradle build.

| In `site/` | |
|---|---|
| `docs/` | The pages, in Markdown. |
| `sidebars.ts` | The order of the pages in the sidebar. A new page has to be added to it. |
| `docusaurus.config.ts` | The title, the navigation bar, the footer and the address of the site. |
| `src/pages/index.tsx` | The home page. |
| `src/css/custom.css` | The colors: the black and yellow of Flock. |
| `src/theme/prism-include-languages.ts` | The colors of a `dsl` code block. |
| `static/` | The logo and the other files that are served as they are. |

## Write a page

```bash
cd site && npm install
```

```bash
npm start
```

That serves the site at `http://localhost:3000` and shows a change as soon as it is saved. Every page has an *Edit
this page* link to its file on GitHub.

A code block in the DSL takes `dsl` as its language. It is colored the way the language server colors a script,
with the one difference of the [Orca plugin](../editors/orca.md): a call is a keyword only when its arguments and
the `{` are on the line of its name.

`DSL_LANG_VERSION` between double braces in a page is the version of the latest release, the one in
`orca-plugin.json`.

## Build it

```bash
npm run build
```

The build writes the site to `site/build`, and fails on a link to a page or a heading that does not exist.
`npm run serve` serves that folder, to see the site as it will be published.

## How it is published

The `site` job of the [pipeline](releasing.md) builds the site on every push and every pull request, and keeps it as
the `github-pages` artifact. After a push to `main`, the `deploy-site` job puts that build on GitHub Pages, so a
change to a page is live a few minutes after it is merged.

The repository has to have *Settings > Pages > Source* set to *GitHub Actions*. The pipeline asks GitHub Pages for
the address of the site and builds the site for it, so a custom domain is set there and nowhere else.
