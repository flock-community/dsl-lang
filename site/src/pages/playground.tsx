import type { ReactNode } from "react";
import BrowserOnly from "@docusaurus/BrowserOnly";
import Link from "@docusaurus/Link";
import Layout from "@theme/Layout";
import styles from "./playground.module.css";

export default function PlaygroundPage(): ReactNode {
  return (
    <Layout
      title="Playground"
      description="Write a schema of a DSL and a script in it, and see what the language server makes of them."
    >
      <main className={styles.main}>
        <h1>Playground</h1>
        <p className={styles.intro}>
          On the left a <Link to="/docs/schemas">schema</Link>: the keywords of a DSL, and which of them go in the
          block of which. On the right a script in that DSL, checked, colored and completed (Ctrl+Space) as the
          language server does it in an editor. Change either one and see what the other makes of it.
        </p>
        {/* The editors need a window, and the checker is a good half megabyte: neither is for the server's render */}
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
