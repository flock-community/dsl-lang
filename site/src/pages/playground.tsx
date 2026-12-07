import type { ReactNode } from "react";
import BrowserOnly from "@docusaurus/BrowserOnly";
import Link from "@docusaurus/Link";
import Layout from "@theme/Layout";
import styles from "./playground.module.css";

export default function PlaygroundPage(): ReactNode {
  return (
    <Layout
      title="Playground"
      description="Write a schema of a DSL and a script in it, with the language server running in the browser."
    >
      <main className={styles.main}>
        <h1>Playground</h1>
        <p className={styles.intro}>
          On the left a <Link to="/docs/schemas">schema</Link>: the keywords of a DSL, which of them go in the
          block of which, and <Link to="/docs/schemas/arguments">what each takes as arguments</Link>. On the right a
          script in that DSL. The language server runs in this page, and the editor of the script talks to it as any
          editor does: it checks the script against the schema, colors it, folds it and completes its keywords and
          arguments (Ctrl+Space). <code>service["payments"]</code> refers to another statement: Ctrl-click it to go there, or
          hold the mouse over it. Change either one and see what the other makes of it.
        </p>
        {/* The editors need a window and the language server a worker: neither is for the render on the server */}
        <BrowserOnly fallback={<p>Loading the playground…</p>}>
          {() => {
            const Playground = require("@site/src/playground/Playground").default;
            return <Playground />;
          }}
        </BrowserOnly>
      </main>
    </Layout>
  );
}
