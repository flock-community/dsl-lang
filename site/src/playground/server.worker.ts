// The language server of the playground, in a worker of its own. dist/dsl-playground.js is the server an editor
// runs, compiled from Kotlin by ./gradlew :playground:sitePlayground. A message that is a string is one of the
// language server protocol, and goes to the server as it is; what the server sends goes back the same way. Anything
// else writes a file: the server has no disk here, so the files it reads, the schema of the script, are kept in
// this worker.

interface WriteFile {
  path: string;
  text: string;
}

const files = new Map<string, string>();
const scope = self as unknown as Worker;

const { languageServer } = require("./dist/dsl-playground.js") as {
  languageServer(read: (path: string) => string | null, send: (message: string) => void): (message: string) => void;
};

const receive = languageServer(
  (path) => files.get(path) ?? null,
  (message) => scope.postMessage(message),
);

scope.onmessage = ({ data }: MessageEvent<string | WriteFile>) => {
  if (typeof data === "string") receive(data);
  else files.set(data.path, data.text);
};
