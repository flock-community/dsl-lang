import { useEffect, useRef, useState, type ReactNode } from "react";
import { useColorMode } from "@docusaurus/theme-common";
import { basicSetup, minimalSetup } from "codemirror";
import { Compartment, EditorState, StateEffect, StateField, type Extension, type Text } from "@codemirror/state";
import {
  Decoration,
  EditorView,
  highlightActiveLine,
  highlightActiveLineGutter,
  hoverTooltip,
  keymap,
  lineNumbers,
  type DecorationSet,
} from "@codemirror/view";
import { indentWithTab } from "@codemirror/commands";
import {
  bracketMatching,
  foldGutter,
  foldKeymap,
  foldService,
  HighlightStyle,
  indentService,
  indentUnit,
  syntaxHighlighting,
} from "@codemirror/language";
import {
  autocompletion,
  closeBrackets,
  closeBracketsKeymap,
  completionKeymap,
  snippet,
  type Completion,
  type CompletionContext,
  type CompletionResult,
} from "@codemirror/autocomplete";
import { setDiagnostics, type Diagnostic } from "@codemirror/lint";
import { json } from "@codemirror/lang-json";
import { tags } from "@lezer/highlight";
import {
  LanguageClient,
  type CompletionItem,
  type Diagnostic as LspDiagnostic,
  type FoldingRange,
  type Hover,
  type InitializeResult,
  type Location,
  type Position,
  type PublishDiagnosticsParams,
  type SemanticTokens,
} from "./client";
import * as example from "./example";
import styles from "./Playground.module.css";

// The files of the playground, as the language server sees them: a script, and its schema in the .dsl folder next
// to it
const SCRIPT = "file:///shop/shop.dsl";
const SCHEMA_PATH = "/shop/.dsl/shop.json";

// The colors are those of a code block of the site, in Playground.module.css, so one theme does for light and dark
const theme = EditorView.theme({
  "&": { height: "100%", fontSize: "0.85rem", backgroundColor: "var(--pg-background)", color: "var(--pg-text)" },
  "&.cm-focused": { outline: "none" },
  ".cm-scroller": { fontFamily: "var(--ifm-font-family-monospace)", lineHeight: "1.55" },
  ".cm-content": { caretColor: "var(--pg-text)" },
  ".cm-cursor": { borderLeftColor: "var(--pg-text)" },
  ".cm-gutters": { backgroundColor: "var(--pg-background)", color: "var(--pg-muted)", border: "none" },
  ".cm-activeLine, .cm-activeLineGutter": { backgroundColor: "var(--pg-active-line)" },
  ".cm-tooltip": { fontFamily: "var(--ifm-font-family-base)", fontSize: "0.8rem" },
  ".cm-tooltip.cm-tooltip-autocomplete > ul": { fontFamily: "var(--ifm-font-family-monospace)" },
  ".cm-completionDetail": { color: "var(--pg-muted)" },
});

/** The colors of the schema: a name is colored as a parameter, a value as what it is. */
const jsonColors = syntaxHighlighting(
  HighlightStyle.define([
    { tag: tags.propertyName, color: "var(--pg-parameter)" },
    { tag: tags.string, color: "var(--pg-string)" },
    { tag: tags.number, color: "var(--pg-number)" },
    { tag: [tags.bool, tags.null], color: "var(--pg-keyword)" },
  ]),
);

interface Token {
  from: number;
  to: number;
  type: string;
}

/** The colors of the script: the semantic tokens of the language server, each a class named after its type. */
const setTokens = StateEffect.define<Token[]>();
const tokens = StateField.define<DecorationSet>({
  create: () => Decoration.none,
  update(value, transaction) {
    let decorations = value.map(transaction.changes);
    for (const effect of transaction.effects) {
      if (effect.is(setTokens)) {
        decorations = Decoration.set(
          effect.value.map(({ type, from, to }) => Decoration.mark({ class: `dsl-${type}` }).range(from, to)),
        );
      }
    }
    return decorations;
  },
  provide: (field) => EditorView.decorations.from(field),
});

/** What can be folded: the folding ranges of the language server. */
const setFolding = StateEffect.define<FoldingRange[]>();
const folding = StateField.define<FoldingRange[]>({
  create: () => [],
  update(value, transaction) {
    for (const effect of transaction.effects) if (effect.is(setFolding)) return effect.value;
    return value;
  },
});
const folds = foldService.of((state, lineStart) => {
  const { doc } = state;
  const line = doc.lineAt(lineStart).number - 1;
  const range = state.field(folding).find(({ startLine, endLine }) => startLine === line && endLine < doc.lines);
  return range ? { from: doc.line(line + 1).to, to: doc.line(range.endLine + 1).to } : null;
});

/**
 * What the editor of the script is made of. It is the basic setup of CodeMirror, with a gutter that looks again
 * when the server has sent what can be folded: the one of the basic setup only does when the text changes.
 */
const scriptSetup: Extension = [
  lineNumbers(),
  highlightActiveLineGutter(),
  foldGutter({
    foldingChanged: (update) =>
      update.transactions.some((transaction) => transaction.effects.some((effect) => effect.is(setFolding))),
  }),
  minimalSetup,
  bracketMatching(),
  closeBrackets(),
  autocompletion(),
  highlightActiveLine(),
  keymap.of([...closeBracketsKeymap, ...completionKeymap, ...foldKeymap]),
];

/** A place in the text as the protocol counts it: lines and characters, both from 0. */
function position(doc: Text, offset: number): Position {
  const line = doc.lineAt(offset);
  return { line: line.number - 1, character: offset - line.from };
}

function offset(doc: Text, { line, character }: Position): number {
  if (line >= doc.lines) return doc.length;
  const { from, to } = doc.line(line + 1);
  return Math.min(from + character, to);
}

/** The semantic tokens as they are sent: each five numbers, with its line and start counted from the token before it. */
function decode({ data }: SemanticTokens, types: string[], doc: Text): Token[] {
  const decoded: Token[] = [];
  let line = 0;
  let character = 0;
  for (let i = 0; i + 4 < data.length; i += 5) {
    character = data[i] === 0 ? character + data[i + 1] : data[i + 1];
    line += data[i];
    const from = offset(doc, { line, character });
    const to = offset(doc, { line, character: character + data[i + 2] });
    if (from < to) decoded.push({ from, to, type: types[data[i + 3]] });
  }
  return decoded;
}

const severities = ["error", "error", "warning", "info", "hint"] as const;

/** A new line is as deep as the one before it, and one deeper after a `{`. */
const indentation = indentService.of((context, position) => {
  if (position === 0) return 0;
  const before = context.state.doc.lineAt(position - 1);
  const depth = /^\s*/.exec(before.text)![0].length;
  return /\{\s*$/.test(before.text) ? depth + context.unit : depth;
});

/**
 * A snippet of the language server protocol as one of CodeMirror: `$1` is `${1}`, a choice `${2|true,false|}` is
 * its first value, and `$0`, where the cursor ends, is a field without a number, which comes last.
 */
function template(lspSnippet: string): string {
  return lspSnippet.replace(/\\([\\$}])|\$\{(\d+)\|([^,|]*)[^|]*\|\}|\$(\d+)/g, (_, escaped, choice, first, stop) => {
    if (escaped) return escaped;
    if (choice) return `\${${choice}:${first}}`;
    return stop === "0" ? "${}" : `\${${stop}}`;
  });
}

/** What a completion is shown as, by its kind in the protocol. */
const completionTypes: Record<number, string> = { 3: "function", 5: "property", 12: "constant", 14: "keyword", 18: "variable", 20: "enum" };

/**
 * What fits at the cursor: what the language server answers to textDocument/completion. In a block that is the
 * keywords, and between parentheses what the argument takes: the values of an enum, the statements to refer to.
 */
function completion(client: LanguageClient) {
  return async (context: CompletionContext): Promise<CompletionResult | null> => {
    const word = context.matchBefore(/[A-Za-z_][\w$]*/);
    // In an argument the list opens by itself, after what starts one
    const starts = context.matchBefore(/[(,."=[]\s*/);
    if (!word && !starts && !context.explicit) return null;
    // What was just typed is sent to the server first
    await Promise.resolve();
    const items = await client.request<CompletionItem[] | null>("textDocument/completion", {
      textDocument: { uri: SCRIPT },
      position: position(context.state.doc, context.pos),
    });
    if (context.aborted || !items || items.length === 0) return null;
    // What fits in an argument says itself what it replaces: the text between quotes is not a word
    const replaced = items[0].textEdit?.range;
    return {
      from: replaced ? offset(context.state.doc, replaced.start) : word ? word.from : context.pos,
      to: replaced ? offset(context.state.doc, replaced.end) : undefined,
      validFor: replaced ? undefined : /^[\w$]*$/,
      options: items.map(
        (item, index): Completion => ({
          label: item.label,
          type: completionTypes[item.kind] ?? "function",
          detail: item.detail,
          info: item.documentation,
          // The order of the server: the required ones first
          boost: Math.max(-99, -index),
          apply: item.textEdit
            ? item.textEdit.newText
            : item.insertTextFormat === 2
              ? snippet(template(item.insertText!))
              : (item.insertText ?? item.label),
        }),
      ),
    };
  };
}

/** Ctrl or Cmd and a click on a reference goes to its statement: what the server answers to textDocument/definition. */
function goToDefinition(client: LanguageClient): Extension {
  return EditorView.domEventHandlers({
    mousedown(event, view) {
      if (!(event.ctrlKey || event.metaKey) || event.button !== 0) return false;
      const at = view.posAtCoords({ x: event.clientX, y: event.clientY });
      if (at === null) return false;
      client
        .request<Location[] | null>("textDocument/definition", { textDocument: { uri: SCRIPT }, position: position(view.state.doc, at) })
        .then((locations) => {
          const range = locations?.[0]?.range;
          if (!range) return;
          const anchor = offset(view.state.doc, range.start);
          view.dispatch({
            selection: { anchor, head: offset(view.state.doc, range.end) },
            effects: EditorView.scrollIntoView(anchor, { y: "center" }),
          });
          view.focus();
        });
      return true;
    },
  });
}

/** With the mouse over a reference, what it points at: what the server answers to textDocument/hover. */
function hover(client: LanguageClient): Extension {
  return hoverTooltip(async (view, at) => {
    const result = await client.request<Hover | null>("textDocument/hover", {
      textDocument: { uri: SCRIPT },
      position: position(view.state.doc, at),
    });
    if (!result) return null;
    return {
      pos: offset(view.state.doc, result.range.start),
      end: offset(view.state.doc, result.range.end),
      create() {
        const dom = document.createElement("div");
        dom.className = "dsl-hover";
        // The little Markdown the server writes: paragraphs, **bold** and `code`
        for (const paragraph of result.contents.value.split("\n\n")) {
          const line = dom.appendChild(document.createElement("div"));
          for (const part of paragraph.split(/(\*\*[^*]+\*\*|`[^`]+`)/)) {
            if (part.startsWith("**")) line.appendChild(document.createElement("strong")).textContent = part.slice(2, -2);
            else if (part.startsWith("`")) line.appendChild(document.createElement("code")).textContent = part.slice(1, -1);
            else if (part) line.appendChild(document.createTextNode(part));
          }
        }
        return { dom };
      },
    };
  });
}

function editor(parent: HTMLElement, text: string, extensions: Extension[]): EditorView {
  return new EditorView({
    parent,
    state: EditorState.create({ doc: text, extensions: [keymap.of([indentWithTab]), theme, ...extensions] }),
  });
}

/** Where the reading of the schema stopped, when the message says so. */
function schemaDiagnostics(error: string | null, length: number): Diagnostic[] {
  const offset = error && /\bat offset (\d+)/.exec(error);
  if (!error || !offset) return [];
  const from = Math.min(Number(offset[1]), length);
  return [{ from, to: Math.min(from + 1, length), severity: "error", message: error }];
}

function replace(view: EditorView | null, text: string): void {
  view?.dispatch({ changes: { from: 0, to: view.state.doc.length, insert: text } });
}

/** What the server says of the script, for the list below it. */
interface Problem extends LspDiagnostic {
  from: number;
  to: number;
}

export default function Playground(): ReactNode {
  // What the language server said last: who it is, why it cannot use the schema, and what is wrong with the script
  const [server, setServer] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  const [schemaError, setSchemaError] = useState<string | null>(null);
  const [problems, setProblems] = useState<Problem[]>([]);

  const schemaParent = useRef<HTMLDivElement>(null);
  const scriptParent = useRef<HTMLDivElement>(null);
  const schemaView = useRef<EditorView | null>(null);
  const scriptView = useRef<EditorView | null>(null);

  const dark = useColorMode().colorMode === "dark";
  const darkTheme = useRef(new Compartment());

  useEffect(() => {
    const mode = darkTheme.current;
    let version = 1;
    let tokenTypes: string[] = [];

    const client = new LanguageClient(
      (method, params) => {
        if (method !== "textDocument/publishDiagnostics") return;
        const { uri, version: checked, diagnostics } = params as PublishDiagnosticsParams;
        // What the server says of an older text is followed by what it says of this one
        if (uri !== SCRIPT || checked !== version) return;
        const { doc } = ofScript.state;
        const found = diagnostics.map((diagnostic) => ({
          ...diagnostic,
          from: offset(doc, diagnostic.range.start),
          to: offset(doc, diagnostic.range.end),
        }));
        ofScript.dispatch(
          setDiagnostics(
            ofScript.state,
            found.map(({ from, to, message, severity }) => ({ from, to, message, severity: severities[severity] })),
          ),
        );
        // A schema that cannot be used is a warning on the first line of the script: it is also shown at the schema
        const unused = found.find(({ code }) => code === "schema");
        const error = unused ? unused.message.replace(/^.*? is not used: /, "") : null;
        ofSchema.dispatch(setDiagnostics(ofSchema.state, schemaDiagnostics(error, ofSchema.state.doc.length)));
        setSchemaError(error);
        setProblems(found);
      },
      () => setFailed(true),
    );

    /** Asks the server for the colors and the folding of the script as it is now. */
    const refresh = () => {
      const asked = version;
      const textDocument = { uri: SCRIPT };
      client.request<SemanticTokens>("textDocument/semanticTokens/full", { textDocument }).then((result) => {
        if (asked !== version) return;
        ofScript.dispatch({ effects: setTokens.of(decode(result, tokenTypes, ofScript.state.doc)) });
      });
      client.request<FoldingRange[]>("textDocument/foldingRange", { textDocument }).then((result) => {
        if (asked === version) ofScript.dispatch({ effects: setFolding.of(result) });
      });
    };

    const ofSchema = editor(schemaParent.current!, example.schema, [
      basicSetup,
      json(),
      jsonColors,
      mode.of(EditorView.darkTheme.of(dark)),
      EditorView.contentAttributes.of({ "aria-label": "The schema, in JSON" }),
      // The schema is a file of the server: write it, and tell the server that it changed
      EditorView.updateListener.of((update) => {
        if (!update.docChanged) return;
        client.writeFile(SCHEMA_PATH, update.state.doc.toString());
        client.notify("workspace/didChangeWatchedFiles", { changes: [{ uri: `file://${SCHEMA_PATH}`, type: 2 }] });
      }),
    ]);
    // One object, for the editor to see that the completion is still the same one
    const languageData = [{ autocomplete: completion(client), commentTokens: { line: "//" } }];
    const ofScript = editor(scriptParent.current!, example.script, [
      scriptSetup,
      tokens,
      folding,
      folds,
      goToDefinition(client),
      hover(client),
      indentation,
      indentUnit.of("    "),
      mode.of(EditorView.darkTheme.of(dark)),
      EditorState.languageData.of(() => languageData),
      EditorView.contentAttributes.of({ "aria-label": "The script, in the DSL of the schema" }),
      // Each change goes to the server as it is made. The last one first: a range is then a place in the text
      // as the changes before it left it
      EditorView.updateListener.of((update) => {
        if (!update.docChanged) return;
        const contentChanges: { range: { start: Position; end: Position }; text: string }[] = [];
        update.changes.iterChanges((from, to, _from, _to, inserted) => {
          const { doc } = update.startState;
          contentChanges.unshift({ range: { start: position(doc, from), end: position(doc, to) }, text: inserted.toString() });
        });
        version += 1;
        client.notify("textDocument/didChange", { textDocument: { uri: SCRIPT, version }, contentChanges });
        refresh();
      }),
    ]);
    schemaView.current = ofSchema;
    scriptView.current = ofScript;

    client.writeFile(SCHEMA_PATH, example.schema);
    client
      .request<InitializeResult>("initialize", {
        processId: null,
        rootUri: "file:///shop",
        capabilities: {
          workspace: { didChangeWatchedFiles: { dynamicRegistration: true } },
          textDocument: { completion: { completionItem: { snippetSupport: true } } },
        },
      })
      .then(({ capabilities, serverInfo }) => {
        tokenTypes = capabilities.semanticTokensProvider.legend.tokenTypes;
        setServer(`${serverInfo.name} ${serverInfo.version}`);
      });
    client.notify("initialized", {});
    client.notify("textDocument/didOpen", {
      textDocument: { uri: SCRIPT, languageId: "dsl", version, text: ofScript.state.doc.toString() },
    });
    refresh();

    return () => {
      client.stop();
      ofSchema.destroy();
      ofScript.destroy();
    };
    // The editors and the server are made once; the next effect follows the color mode
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    const effects = darkTheme.current.reconfigure(EditorView.darkTheme.of(dark));
    schemaView.current?.dispatch({ effects });
    scriptView.current?.dispatch({ effects });
  }, [dark]);

  const show = ({ from, to }: Problem) => {
    const view = scriptView.current;
    if (!view) return;
    const length = view.state.doc.length;
    view.dispatch({
      selection: { anchor: Math.min(from, length), head: Math.min(to, length) },
      effects: EditorView.scrollIntoView(Math.min(from, length), { y: "center" }),
    });
    view.focus();
  };

  const ofScript = problems.filter(({ code }) => code !== "schema");
  return (
    <div className={styles.root}>
      <section className={styles.pane} aria-label="Schema">
        <header className={styles.header}>
          <h2 className={styles.title}>Schema</h2>
          <code className={styles.file}>.dsl/shop.json</code>
        </header>
        <div className={styles.editor} ref={schemaParent} />
        <div className={styles.feedback} role="status">
          {schemaError ? (
            <p className={styles.bad}>
              This schema cannot be used: {schemaError}. The script is checked for syntax errors only.
            </p>
          ) : (
            <p className={styles.good}>The schema is valid.</p>
          )}
        </div>
      </section>
      <section className={styles.pane} aria-label="Script">
        <header className={styles.header}>
          <h2 className={styles.title}>Script</h2>
          <code className={styles.file}>shop.dsl</code>
          <span className={styles.server} role="status">
            <span className={failed ? styles.stopped : server ? styles.running : styles.starting} />
            {failed
              ? "The language server did not start"
              : server
                ? `Language server ${server} is running`
                : "Starting the language server…"}
          </span>
          <button
            type="button"
            className={styles.reset}
            onClick={() => {
              replace(schemaView.current, example.schema);
              replace(scriptView.current, example.script);
            }}
          >
            Reset the example
          </button>
        </header>
        <div className={styles.editor} ref={scriptParent} />
        <div className={styles.feedback} role="status">
          {ofScript.length === 0 ? (
            <p className={styles.good}>
              {schemaError ? "The script has no syntax errors." : "The script satisfies the schema."}
            </p>
          ) : (
            <ul className={styles.problems}>
              {ofScript.map((problem, index) => (
                <li key={index}>
                  <button type="button" className={styles.problem} onClick={() => show(problem)}>
                    <span className={styles.place}>
                      {problem.range.start.line + 1}:{problem.range.start.character + 1}
                    </span>
                    <span className={problem.severity === 1 ? styles.bad : undefined}>{problem.message}</span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      </section>
    </div>
  );
}
