import { useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { useColorMode } from "@docusaurus/theme-common";
import { basicSetup } from "codemirror";
import { Compartment, EditorState, StateEffect, StateField, type Extension } from "@codemirror/state";
import { Decoration, EditorView, keymap, type DecorationSet } from "@codemirror/view";
import { indentWithTab } from "@codemirror/commands";
import { HighlightStyle, indentService, indentUnit, syntaxHighlighting } from "@codemirror/language";
import { snippet, type Completion, type CompletionContext, type CompletionResult } from "@codemirror/autocomplete";
import { setDiagnostics, type Diagnostic } from "@codemirror/lint";
import { json } from "@codemirror/lang-json";
import { tags } from "@lezer/highlight";
import { check, complete, type Highlight, type Problem } from "./engine";
import * as example from "./example";
import styles from "./Playground.module.css";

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

const types: Highlight["type"][] = [
  "comment",
  "string",
  "number",
  "keyword",
  "function",
  "namespace",
  "class",
  "parameter",
  "variable",
  "property",
];
const marks = Object.fromEntries(types.map((type) => [type, Decoration.mark({ class: `dsl-${type}` })]));

/** The colors of the script: what the highlighter of the language server says each piece is. */
const setHighlights = StateEffect.define<Highlight[]>();
const highlights = StateField.define<DecorationSet>({
  create: () => Decoration.none,
  update(value, transaction) {
    let decorations = value.map(transaction.changes);
    for (const effect of transaction.effects) {
      if (effect.is(setHighlights)) {
        decorations = Decoration.set(effect.value.map(({ type, from, to }) => marks[type].range(from, to)));
      }
    }
    return decorations;
  },
  provide: (field) => EditorView.decorations.from(field),
});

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

/** The keywords that fit at the cursor, as the language server completes them. */
function completion(schema: () => string) {
  return (context: CompletionContext): CompletionResult | null => {
    const word = context.matchBefore(/[A-Za-z_][\w$]*/);
    if (!word && !context.explicit) return null;
    const proposals = complete(schema(), context.state.doc.toString(), context.pos);
    if (proposals.length === 0) return null;
    return {
      from: word ? word.from : context.pos,
      validFor: /^[\w$]*$/,
      options: proposals.map(
        (proposal): Completion => ({
          label: proposal.name,
          type: proposal.block ? "keyword" : "function",
          detail: proposal.required ? "required" : undefined,
          info: proposal.description ?? undefined,
          boost: proposal.required ? 1 : 0,
          apply: snippet(template(proposal.snippet)),
        }),
      ),
    };
  };
}

function editor(parent: HTMLElement, text: string, onChange: (text: string) => void, extensions: Extension[]): EditorView {
  return new EditorView({
    parent,
    state: EditorState.create({
      doc: text,
      extensions: [
        basicSetup,
        keymap.of([indentWithTab]),
        theme,
        EditorView.updateListener.of((update) => {
          if (update.docChanged) onChange(update.state.doc.toString());
        }),
        ...extensions,
      ],
    }),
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

export default function Playground(): ReactNode {
  const [schema, setSchema] = useState(example.schema);
  const [script, setScript] = useState(example.script);
  const checked = useMemo(() => check(schema, script), [schema, script]);

  const schemaParent = useRef<HTMLDivElement>(null);
  const scriptParent = useRef<HTMLDivElement>(null);
  const schemaView = useRef<EditorView | null>(null);
  const scriptView = useRef<EditorView | null>(null);
  // The completion asks for the schema as it is when the cursor is there
  const currentSchema = useRef(schema);
  currentSchema.current = schema;

  const dark = useColorMode().colorMode === "dark";
  const darkTheme = useRef(new Compartment());

  useEffect(() => {
    const mode = darkTheme.current;
    const ofSchema = editor(schemaParent.current!, example.schema, setSchema, [
      json(),
      jsonColors,
      mode.of(EditorView.darkTheme.of(dark)),
      EditorView.contentAttributes.of({ "aria-label": "The schema, in JSON" }),
    ]);
    // One object, for the editor to see that the completion is still the same one
    const languageData = [{ autocomplete: completion(() => currentSchema.current), commentTokens: { line: "//" } }];
    const ofScript = editor(scriptParent.current!, example.script, setScript, [
      highlights,
      indentation,
      indentUnit.of("    "),
      mode.of(EditorView.darkTheme.of(dark)),
      EditorState.languageData.of(() => languageData),
      EditorView.contentAttributes.of({ "aria-label": "The script, in the DSL of the schema" }),
    ]);
    schemaView.current = ofSchema;
    scriptView.current = ofScript;
    return () => {
      ofSchema.destroy();
      ofScript.destroy();
    };
    // The editors are made once; the next effect follows the color mode
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    const effects = darkTheme.current.reconfigure(EditorView.darkTheme.of(dark));
    schemaView.current?.dispatch({ effects });
    scriptView.current?.dispatch({ effects });
  }, [dark]);

  // Show what was checked, unless the text has changed again since: that is checked next
  useEffect(() => {
    const view = schemaView.current;
    if (!view || view.state.doc.toString() !== schema) return;
    view.dispatch(setDiagnostics(view.state, schemaDiagnostics(checked.schemaError, schema.length)));
  }, [checked, schema]);

  useEffect(() => {
    const view = scriptView.current;
    if (!view || view.state.doc.toString() !== script) return;
    const diagnostics = checked.problems.map(
      ({ from, to, message, severity }): Diagnostic => ({
        from,
        to,
        message,
        severity: severity === "information" ? "info" : severity,
      }),
    );
    view.dispatch(setDiagnostics(view.state, diagnostics));
    view.dispatch({ effects: setHighlights.of(checked.highlights) });
  }, [checked, script]);

  const show = ({ from, to }: Problem) => {
    const view = scriptView.current;
    if (!view) return;
    view.dispatch({ selection: { anchor: from, head: to }, effects: EditorView.scrollIntoView(from, { y: "center" }) });
    view.focus();
  };

  const place = (offset: number) => {
    const before = script.slice(0, offset).split("\n");
    return `${before.length}:${before[before.length - 1].length + 1}`;
  };

  const { schemaError, problems } = checked;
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
          {problems.length === 0 ? (
            <p className={styles.good}>
              {schemaError ? "The script has no syntax errors." : "The script satisfies the schema."}
            </p>
          ) : (
            <ul className={styles.problems}>
              {problems.map((problem, index) => (
                <li key={index}>
                  <button type="button" className={styles.problem} onClick={() => show(problem)}>
                    <span className={styles.place}>{place(problem.from)}</span>
                    <span className={problem.severity === "error" ? styles.bad : undefined}>{problem.message}</span>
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
