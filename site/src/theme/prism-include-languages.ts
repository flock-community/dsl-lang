import siteConfig from "@generated/docusaurus.config";
import type * as PrismNamespace from "prismjs";

// The theme's own file, with the dsl language added: Docusaurus loads the languages of
// themeConfig.prism.additionalLanguages here, and it is the place to register one Prism does not have.
// https://docusaurus.io/docs/markdown-features/code-blocks#supported-languages

const name = "[A-Za-z_][\\w$]*";
const string = '"(?:[^"\\\\\\n]|\\\\.)*"';
// An argument list on one line, with strings and one level of calls in it
const inner = `\\((?:[^()"\\n]|${string})*\\)`;
const args = `\\((?:[^()"\\n]|${string}|${inner})*\\)`;

/**
 * The colors the language server gives a script, by pattern: a call with a block is a keyword, any other call a
 * function, and a string with a dotted name is packages and classes. Like the grammar of the Orca plugin, a call
 * counts as one with a block when its arguments and the { are on the line of its name.
 */
export function dsl(Prism: typeof PrismNamespace): void {
  Prism.languages.dsl = {
    comment: [
      { pattern: /\/\*[\s\S]*?\*\//, greedy: true },
      { pattern: /\/\/.*/, greedy: true },
    ],
    "triple-quoted-string": {
      pattern: /"""[\s\S]*?"""/,
      greedy: true,
      alias: "string",
    },
    "qualified-string": {
      pattern: new RegExp(`"${name}(?:\\.${name})+"`),
      greedy: true,
      alias: "string",
      inside: {
        "class-name": /\b[A-Z][\w$]*/,
        namespace: /[A-Za-z_][\w$]*/,
      },
    },
    string: { pattern: new RegExp(string), greedy: true },
    keyword: {
      pattern: new RegExp(`\\b${name}(?=[ \\t]*(?:${args})?[ \\t]*\\{)`),
      greedy: true,
    },
    boolean: /\b(?:true|false|null)\b/,
    function: new RegExp(`\\b${name}(?=[ \\t]*\\()`),
    "attr-name": new RegExp(`\\b${name}(?=[ \\t]*=(?!=))`),
    number: /\b(?:0[xX][\da-fA-F_]+|0[bB][01_]+|\d[\d_]*(?:\.\d[\d_]*)?(?:[eE][+-]?\d+)?[fFL]?)\b/,
    punctuation: /[{}(),;.=]/,
  };
}

export default function prismIncludeLanguages(
  PrismObject: typeof PrismNamespace,
): void {
  const { additionalLanguages } = siteConfig.themeConfig.prism as {
    additionalLanguages: string[];
  };

  // The components of Prism work on the Prism of the window, and prism-react-renderer has its own: put that one
  // there while they load.
  const PrismBefore = globalThis.Prism;
  globalThis.Prism = PrismObject;

  additionalLanguages.forEach((lang) => {
    require(`prismjs/components/prism-${lang}`);
  });
  dsl(PrismObject);

  delete (globalThis as { Prism?: typeof PrismNamespace }).Prism;
  if (typeof PrismBefore !== "undefined") {
    globalThis.Prism = PrismBefore;
  }
}
