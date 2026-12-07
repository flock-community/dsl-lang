// The side of the editor in the language server protocol: JSON-RPC with the server in server.worker.ts.

export interface Position {
  line: number;
  character: number;
}

export interface Range {
  start: Position;
  end: Position;
}

export interface Diagnostic {
  range: Range;
  /** 1 an error, 2 a warning, 3 information, 4 a hint */
  severity: 1 | 2 | 3 | 4;
  /** What kind of problem it is, such as `syntax`, `unknown-keyword` or `schema` */
  code: string;
  message: string;
}

export interface PublishDiagnosticsParams {
  uri: string;
  version?: number;
  diagnostics: Diagnostic[];
}

export interface InitializeResult {
  capabilities: { semanticTokensProvider: { legend: { tokenTypes: string[] } } };
  serverInfo: { name: string; version: string };
}

export interface SemanticTokens {
  /** Five numbers a token: its line and start after the token before it, its length, its type and its modifiers */
  data: number[];
}

export interface FoldingRange {
  startLine: number;
  endLine: number;
}

export interface CompletionItem {
  label: string;
  /** 14 a keyword, 3 a function; in an argument 20 a value of an enum, 18 a reference, 12 a boolean, 5 a name */
  kind: number;
  detail?: string;
  documentation?: string;
  insertText?: string;
  /** 2 when insertText is a snippet */
  insertTextFormat?: number;
  /** What to write and in the place of what, for what fits in an argument */
  textEdit?: { range: Range; newText: string };
}

export interface Location {
  uri: string;
  range: Range;
}

export interface Hover {
  contents: { kind: string; value: string };
  range: Range;
}

interface Message {
  id?: number | string;
  method?: string;
  params?: unknown;
  result?: unknown;
  error?: { code: number; message: string };
}

export class LanguageClient {
  private readonly worker: Worker;
  private readonly pending = new Map<number, { resolve(result: unknown): void; reject(error: Error): void }>();
  private nextId = 1;

  /** [onNotification] gets what the server tells without being asked, such as textDocument/publishDiagnostics. */
  constructor(onNotification: (method: string, params: unknown) => void, onError: () => void) {
    this.worker = new Worker(new URL("./server.worker.ts", import.meta.url));
    this.worker.onerror = onError;
    this.worker.onmessage = ({ data }: MessageEvent<string>) => {
      const message: Message = JSON.parse(data);
      if (message.method === undefined) {
        const request = this.pending.get(message.id as number);
        this.pending.delete(message.id as number);
        if (message.error) request?.reject(new Error(message.error.message));
        else request?.resolve(message.result);
      } else if (message.id === undefined) {
        onNotification(message.method, message.params);
      } else {
        // The one request of the server is client/registerCapability, to be told when a schema changes: it is
        this.send({ id: message.id, result: null });
      }
    };
  }

  request<Result>(method: string, params: unknown): Promise<Result> {
    const id = this.nextId++;
    return new Promise<Result>((resolve, reject) => {
      this.pending.set(id, { resolve: resolve as (result: unknown) => void, reject });
      this.send({ id, method, params });
    });
  }

  notify(method: string, params: unknown): void {
    this.send({ method, params });
  }

  /** Writes a file where the server reads its files. It does not tell the server: workspace/didChangeWatchedFiles does. */
  writeFile(path: string, text: string): void {
    this.worker.postMessage({ path, text });
  }

  stop(): void {
    this.worker.terminate();
  }

  private send(message: Message): void {
    this.worker.postMessage(JSON.stringify({ jsonrpc: "2.0", ...message }));
  }
}
