import type { ReactNode } from "react";
import clsx from "clsx";
import Link from "@docusaurus/Link";
import useBaseUrl from "@docusaurus/useBaseUrl";
import useDocusaurusContext from "@docusaurus/useDocusaurusContext";
import Layout from "@theme/Layout";
import CodeBlock from "@theme/CodeBlock";
import Heading from "@theme/Heading";
import styles from "./index.module.css";

const script = `// Services and what they may use
service("orders") {
    replicas(3)
    uses("community.flock.payments.PaymentClient")
    routes {
        post("/orders", auth = true)
    }
}`;

const schema = `{
  "root": ["service"],
  "keywords": {
    "service": { "block": ["replicas", "uses", "routes"] },
    "replicas": { "description": "How many run." },
    "uses": {},
    "routes": { "block": ["get", "post"] },
    "get": {},
    "post": {}
  }
}`;

const checked = `service("orders") {
    // Unknown keyword 'replica'.
    // Allowed here: replicas, uses, routes
    replica(3)
    // 'post' is not allowed in 'service'.
    post("/orders")
}`;

const features: { title: string; text: ReactNode }[] = [
  {
    title: "Highlighting for any DSL",
    text: "The colors go by the shape of a file, not by the names in it: a call with a block is a keyword, any other call a function.",
  },
  {
    title: "Checks against a schema",
    text: "A JSON file says which keywords your DSL has and where they go. Anything else is an error, right in the editor.",
  },
  {
    title: "Completion",
    text: "The editor offers the keywords that fit at the cursor, with their descriptions, from the same schema.",
  },
  {
    title: "Outline and folding",
    text: "The calls and their blocks, as an outline and as breadcrumbs. Blocks, argument lists and comments fold.",
  },
  {
    title: "The same parser in your tool",
    text: "The libraries for Java and npm read a script exactly as the editor does: calls, arguments and blocks.",
  },
  {
    title: "Runs everywhere",
    text: "One server in Kotlin Multiplatform, as a native executable, a jar and a Node.js script. Nothing else to install.",
  },
];

const editors = [
  { label: "VS Code", to: "/docs/editors/vscode" },
  { label: "IntelliJ IDEA", to: "/docs/editors/intellij" },
  { label: "Neovim", to: "/docs/editors/neovim" },
  { label: "Orca", to: "/docs/editors/orca" },
  { label: "Any editor with a language server client", to: "/docs/editors/other" },
];

export default function Home(): ReactNode {
  const { siteConfig } = useDocusaurusContext();
  return (
    <Layout title="Editor support for your own DSL" description={siteConfig.tagline}>
      <header className={styles.hero}>
        <div className="container">
          <div className={clsx("row", styles.heroRow)}>
            <div className="col col--6">
              <img className={styles.wordmark} src={useBaseUrl("/img/wordmark-dark.svg")} alt="dsl-lang" />
              <Heading as="h1" className={styles.title}>
                Editor support for <span className={styles.accent}>your own DSL</span>
              </Heading>
              <p className={styles.subtitle}>
                A language server for <code>.dsl</code> files: domain-specific languages made of calls with arguments
                and trailing blocks. Describe yours in a schema, and every editor highlights, checks and completes it.
              </p>
              <div className={styles.buttons}>
                <Link className="button button--primary button--lg" to="/docs/getting-started">
                  Get started
                </Link>
                <Link className={clsx("button button--lg", styles.outline)} to="/docs/intro">
                  Read the docs
                </Link>
              </div>
            </div>
            <div className={clsx("col col--6", styles.code)}>
              <CodeBlock language="dsl" title="services.dsl">
                {script}
              </CodeBlock>
            </div>
          </div>
        </div>
      </header>
      <main>
        <section className={styles.section}>
          <div className="container">
            <div className={styles.grid}>
              {features.map(({ title, text }) => (
                <div key={title} className={styles.card}>
                  <Heading as="h3">{title}</Heading>
                  <p>{text}</p>
                </div>
              ))}
            </div>
          </div>
        </section>
        <section className={clsx(styles.section, styles.sectionAlt)}>
          <div className="container">
            <Heading as="h2" className={styles.sectionTitle}>
              A schema makes it your language
            </Heading>
            <p className={styles.sectionLead}>
              Put <code>services.json</code> in a <code>.dsl</code> folder, or let your tool bring it through its plugin
              of Gradle or Maven or in its npm package. Every <code>services.dsl</code> is then checked against it.
            </p>
            <div className="row">
              <div className="col col--6">
                <CodeBlock language="json" title=".dsl/services.json">
                  {schema}
                </CodeBlock>
              </div>
              <div className="col col--6">
                <CodeBlock language="dsl" title="services.dsl">
                  {checked}
                </CodeBlock>
                <div className={styles.buttons}>
                  <Link className="button button--primary" to="/docs/schemas">
                    How a schema works
                  </Link>
                  <Link className="button button--secondary" to="/playground">
                    Try it in the playground
                  </Link>
                </div>
              </div>
            </div>
          </div>
        </section>
        <section className={styles.section}>
          <div className="container">
            <Heading as="h2" className={styles.sectionTitle}>
              In your editor
            </Heading>
            <p className={styles.sectionLead}>
              The extension for VS Code and the plugin for the IDEs of JetBrains come with the server. Every other
              editor starts it with one command.
            </p>
            <div className={styles.editors}>
              {editors.map(({ label, to }) => (
                <Link key={label} className={styles.editor} to={to}>
                  {label}
                </Link>
              ))}
            </div>
          </div>
        </section>
      </main>
    </Layout>
  );
}
