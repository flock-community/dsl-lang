/**
 * Parses the text of a script. It never throws: a script with mistakes gives the `problems`, and everything that
 * could still be read. Check `valid`, or use {@link parseOrThrow}, before trusting the contents.
 *
 * What it gives are plain objects, which can go through `JSON.stringify`.
 */
export function parse(text: string): DslFile;

/** As {@link parse}, but throws a {@link DslSyntaxError} for a script with errors. */
export function parseOrThrow(text: string): DslFile;

/** Thrown by {@link parseOrThrow}. The message has every problem on a line, such as `3:14: Missing ')' ...`. */
export class DslSyntaxError extends Error {
  constructor(problems: DslProblem[]);
  readonly problems: DslProblem[];
}

/** What has statements: a file, a block, or a call, which has those of its block. */
export type DslContainer = DslFile | DslCall | DslBlock;

/**
 * The statements of `parent` that are calls, or only those of the function `name`. Calls nested deeper are not in
 * it: see {@link allCalls}.
 */
export function calls(parent: DslContainer, name?: string): DslCall[];

/** The first of the {@link calls} of the function `name`. */
export function call(parent: DslContainer, name: string): DslCall | undefined;

/**
 * Every call in `parent`, however deep, in the order of the script, or only those of the function `name`. That
 * includes the calls in arguments.
 */
export function allCalls(parent: DslContainer, name?: string): DslCall[];

/**
 * The value of an argument of a call: with a number the argument at that index, counted from 0 over all arguments,
 * and with a string the argument of that name, as in `name = value`.
 */
export function argument(call: DslCall, nameOrIndex: number | string): DslValue | undefined;

/** A parsed script. */
export interface DslFile {
  /** The text that was parsed. */
  text: string;
  /** Whether the script has no errors. */
  valid: boolean;
  /** The statements, in the order of the script. Most are calls, but any value can be a statement. */
  statements: DslValue[];
  /** The comments, in the order of the script. They are not part of the statements. */
  comments: DslComment[];
  /** What is wrong with the script, in the order of the script. */
  problems: DslProblem[];
}

/** A place in the text. `offset` counts from 0, as a string does; `line` and `column` count from 1. */
export interface DslPosition {
  offset: number;
  line: number;
  column: number;
}

/** A piece of the text, from `start` up to, and not including, `end`. */
export interface DslRange {
  start: DslPosition;
  end: DslPosition;
}

interface DslNode {
  /** Where it is in the script. */
  range: DslRange;
  /** How it is written in the script. */
  source: string;
}

/** Anything that can be a statement or an argument. `kind` tells which it is. */
export type DslValue = DslString | DslNumber | DslBoolean | DslNull | DslName | DslQualified | DslCall | DslBlock;

/**
 * A string, `"..."` or `"""..."""` (`raw`). `value` is what is between the quotes, with escapes such as `\n`
 * resolved. A template such as `${name}` is not filled in: it is in `value` as it is written.
 */
export interface DslString extends DslNode {
  kind: 'string';
  value: string;
  raw: boolean;
}

/**
 * A number, as Kotlin writes it: `3`, `1_000`, `10L`, `0xFF`, `0b101`, `1.5`, `2.5f`, `1e3`. `value` is null when
 * it is not one of those, such as `12abc`. A whole number over 2^53 is rounded: `source` has it as it is written.
 */
export interface DslNumber extends DslNode {
  kind: 'number';
  value: number | null;
}

/** `true` or `false`. */
export interface DslBoolean extends DslNode {
  kind: 'boolean';
  value: boolean;
}

/** `null`. */
export interface DslNull extends DslNode {
  kind: 'null';
  value: null;
}

/**
 * A name as a value, such as a constant: `STRICT`. A statement that is only a name is a `DslCall`. With brackets
 * after it, `index` is the number of `route[0]` and `key` the string of `database["main"]`.
 */
export interface DslName extends DslNode {
  kind: 'name';
  name: string;
  index: number | null;
  key: string | null;
}

/**
 * `receiver.selector`, such as `Level.STRICT` or `config.limit(3)`. Of `a.b.c` the receiver is `a.b` and the
 * selector `c`.
 */
export interface DslQualified extends DslNode {
  kind: 'qualified';
  receiver: DslValue;
  selector: DslValue;
  /** The dotted name, such as `"Level.STRICT"`, when every part is a name; null when a part is a call. */
  path: string | null;
}

/**
 * A call: `name(arguments) { block }`, where the arguments and the block can be left out: a statement that is only
 * a name, such as `strict`, is a call without arguments.
 */
export interface DslCall extends DslNode {
  kind: 'call';
  /** The name of the function that is called. */
  name: string;
  /** The arguments between the parentheses, in the order of the script. Empty without parentheses. */
  arguments: DslArgument[];
  /** The block between braces after the call; null when it has none. */
  block: DslBlock | null;
}

/** An argument of a call, by position (`"a"`) or by name (`name = "a"`). */
export interface DslArgument {
  /** The name of a named argument; null for an argument by position. */
  name: string | null;
  value: DslValue;
  /** Where it is in the script, its name included. */
  range: DslRange;
}

/** The statements between braces: the block of a call, or a block on its own. */
export interface DslBlock extends DslNode {
  kind: 'block';
  statements: DslValue[];
}

/** A line comment, after `//`, or a block comment (`block`), between `/*` and its end. */
export interface DslComment extends DslNode {
  /** The comment without the marks that make it a comment, and without the spaces around it. */
  text: string;
  block: boolean;
}

/** Something that is wrong with a script, such as a missing `)`, `}` or `"`. */
export interface DslProblem {
  message: string;
  severity: 'error' | 'warning' | 'information' | 'hint';
  range: DslRange;
}
