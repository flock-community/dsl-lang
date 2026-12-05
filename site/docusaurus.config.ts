import { readFileSync } from "node:fs";
import { join } from "node:path";
import { themes as prismThemes } from "prism-react-renderer";
import type { Config } from "@docusaurus/types";
import type * as Preset from "@docusaurus/preset-classic";

const repository = "https://github.com/flock-community/dsl-lang";

// The version the pages show in the dependencies of the libraries. orca-plugin.json is set to the version of a
// release before the release is created, so it is the one file of main that knows it.
const version: string = JSON.parse(
  readFileSync(join(__dirname, "..", "orca-plugin.json"), "utf8"),
).version;

// Where the site is served. The pipeline asks GitHub Pages and passes its answer, so the site keeps working when
// the custom domain changes or is removed (it is then at flock-community.github.io/dsl-lang/).
const url = process.env.SITE_URL || "https://dsl-lang.io";
const baseUrl = `/${process.env.SITE_BASE_PATH ?? ""}/`.replace(/\/+/g, "/");

const description =
  "A language server and libraries for .dsl files: domain-specific languages made of calls with arguments and trailing blocks.";

const config: Config = {
  title: "dsl-lang",
  tagline: "Editor support for your own DSL",
  favicon: "img/favicon.png",
  url,
  baseUrl,
  organizationName: "flock-community",
  projectName: "dsl-lang",
  trailingSlash: false,
  onBrokenLinks: "throw",
  onBrokenAnchors: "throw",
  i18n: {
    defaultLocale: "en",
    locales: ["en"],
  },
  customFields: {
    version,
  },
  presets: [
    [
      "classic",
      {
        docs: {
          sidebarPath: "./sidebars.ts",
          editUrl: `${repository}/tree/main/site/`,
        },
        blog: false,
        theme: {
          customCss: "./src/css/custom.css",
        },
        sitemap: {
          changefreq: "weekly",
          priority: 0.5,
          filename: "sitemap.xml",
        },
      } satisfies Preset.Options,
    ],
  ],
  themeConfig: {
    colorMode: {
      defaultMode: "dark",
      respectPrefersColorScheme: true,
    },
    metadata: [
      { name: "description", content: description },
      { property: "og:description", content: description },
      { property: "og:type", content: "website" },
    ],
    navbar: {
      title: "dsl-lang",
      logo: {
        alt: "The logo of dsl-lang",
        src: "img/logo.svg",
      },
      items: [
        {
          type: "docSidebar",
          sidebarId: "docsSidebar",
          position: "left",
          label: "Docs",
        },
        { to: "/docs/schemas", label: "Schemas", position: "left" },
        { to: "/docs/editors", label: "Editors", position: "left" },
        { to: "/docs/libraries", label: "Libraries", position: "left" },
        {
          href: `${repository}/releases`,
          label: `v${version}`,
          position: "right",
        },
        {
          href: repository,
          label: "GitHub",
          position: "right",
        },
      ],
    },
    footer: {
      style: "dark",
      links: [
        {
          title: "Docs",
          items: [
            { label: "Introduction", to: "/docs/intro" },
            { label: "Getting started", to: "/docs/getting-started" },
            { label: "The DSL", to: "/docs/language" },
            { label: "Schemas", to: "/docs/schemas" },
          ],
        },
        {
          title: "Use it",
          items: [
            { label: "Install the language server", to: "/docs/server" },
            { label: "Editors", to: "/docs/editors" },
            { label: "Libraries", to: "/docs/libraries" },
          ],
        },
        {
          title: "More",
          items: [
            { label: "GitHub", href: repository },
            { label: "Releases", href: `${repository}/releases` },
            { label: "Flock.", href: "https://flock.community" },
          ],
        },
      ],
      copyright: `© ${new Date().getFullYear()} Flock. Community`,
    },
    prism: {
      theme: prismThemes.vsLight,
      darkTheme: prismThemes.vsDark,
      // dsl is not a language of Prism: src/theme/prism-include-languages.ts adds it
      additionalLanguages: ["java", "kotlin", "bash", "json", "lua", "groovy"],
    },
  } satisfies Preset.ThemeConfig,
  markdown: {
    // .md is CommonMark, so a page can say <name> and { } outside code; .mdx is MDX
    format: "detect",
    hooks: {
      onBrokenMarkdownLinks: "throw",
    },
    preprocessor: ({ fileContent }) =>
      fileContent.replaceAll("{{DSL_LANG_VERSION}}", version),
  },
};

export default config;
