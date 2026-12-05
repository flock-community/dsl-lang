// dist/dsl-playground.js is the checker, the highlighter and the completion of the language server, compiled from
// Kotlin by ./gradlew :playground:sitePlayground (playground/src/jsMain/kotlin/Playground.kt). Offsets count from 0,
// as a string does.

/** Something that is wrong with the script. */
export interface Problem {
  from: number;
  to: number;
  message: string;
  /** What kind of problem it is, such as `syntax` or `unknown-keyword`. */
  code: string;
  severity: "error" | "warning" | "information" | "hint";
}

/** What a piece of the script is: the token type the language server gives it. */
export interface Highlight {
  from: number;
  to: number;
  type:
    | "comment"
    | "string"
    | "number"
    | "keyword"
    | "function"
    | "namespace"
    | "class"
    | "parameter"
    | "variable"
    | "property";
}

export interface Checked {
  /** Why the schema cannot be used; null when it can. The script is then checked for syntax errors only. */
  schemaError: string | null;
  problems: Problem[];
  highlights: Highlight[];
}

/** A keyword that fits at the cursor. */
export interface Proposal {
  name: string;
  description: string | null;
  /** What to write for it, in the snippet syntax of the language server protocol. */
  snippet: string;
  /** Whether the keyword takes a block. */
  block: boolean;
  /** Whether the block the cursor is in requires it. */
  required: boolean;
}

interface Engine {
  check(schema: string, script: string): Checked;
  complete(schema: string, script: string, offset: number): Proposal[];
}

const engine: Engine = require("./dist/dsl-playground.js");

export const check = engine.check;
export const complete = engine.complete;
