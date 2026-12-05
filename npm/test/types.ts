// Not run: `tsc -p test` checks that index.d.ts lets TypeScript use the package the way the README shows.
import { allCalls, argument, call, calls, DslSyntaxError, parse, parseOrThrow } from '@flock/dsl-lang';
import type { DslCall, DslFile, DslValue } from '@flock/dsl-lang';

const file: DslFile = parse('service("orders") { replicas(3) }');
const valid: boolean = file.valid;
const line: number = file.problems[0].range.start.line;

const service: DslCall | undefined = call(file, 'service');
if (service) {
  const replicas: DslCall[] = calls(service, 'replicas');
  const nested: DslCall[] = allCalls(service);
  const name: DslValue | undefined = argument(service, 0);
  // `kind` narrows a value to what it is
  if (name?.kind === 'string') {
    const text: string = name.value;
  }
  const byName = argument(service, 'auth');
  if (byName?.kind === 'boolean') {
    const auth: boolean = byName.value;
  }
}

function describe(value: DslValue): string {
  switch (value.kind) {
    case 'string': return value.value;
    case 'number': return String(value.value);
    case 'boolean': return String(value.value);
    case 'null': return 'null';
    case 'name': return value.name;
    case 'qualified': return value.path ?? value.source;
    case 'call': return value.name;
    case 'block': return `${value.statements.length} statements`;
  }
}

try {
  parseOrThrow('service(');
} catch (error) {
  if (error instanceof DslSyntaxError) {
    const messages: string[] = error.problems.map((problem) => problem.message);
  }
}
