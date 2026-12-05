'use strict';

const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { test } = require('node:test');
const { allCalls, argument, call, calls, DslSyntaxError, parse, parseOrThrow } = require('@flock/dsl-lang');

const service = `// The order service
service("orders") {
    replicas(3)
    routes {
        post("/orders", auth = true, level = Level.STRICT)
        get("/orders", handler = handle(timeout = 2.5))
    }
}
service("stock")
`;

test('calls, arguments and blocks', () => {
  const file = parse(service);
  assert.equal(file.valid, true);
  assert.deepEqual(file.problems, []);
  assert.deepEqual(calls(file, 'service').map((each) => argument(each, 0).value), ['orders', 'stock']);

  const orders = call(file, 'service');
  assert.deepEqual(calls(orders).map((each) => each.name), ['replicas', 'routes']);
  assert.equal(argument(call(orders, 'replicas'), 0).value, 3);
  assert.equal(call(orders, 'replicas').block, null);
  assert.equal(call(orders, 'missing'), undefined);
  assert.deepEqual(calls(calls(file)[1]), []);
});

test('values tell what they are by their kind', () => {
  const post = allCalls(parse(service), 'post')[0];
  assert.deepEqual(post.arguments.map((each) => each.name), [null, 'auth', 'level']);
  assert.deepEqual(post.arguments.map((each) => each.value.kind), ['string', 'boolean', 'qualified']);
  assert.equal(argument(post, 'auth').value, true);
  assert.equal(argument(post, 'level').path, 'Level.STRICT');
  assert.equal(argument(post, 'level').selector.name, 'STRICT');
  assert.equal(argument(post, 'missing'), undefined);
  assert.equal(argument(post, 3), undefined);

  const values = call(parse('f(null, 0xFF, 12abc, """raw\\n""", a.b(), { g() })'), 'f').arguments.map((each) => each.value);
  assert.deepEqual(values.map((each) => each.kind), ['null', 'number', 'number', 'string', 'qualified', 'block']);
  assert.equal(values[0].value, null);
  assert.equal(values[1].value, 255);
  assert.equal(values[2].value, null);
  assert.deepEqual([values[3].value, values[3].raw], ['raw\\n', true]);
  assert.equal(values[4].path, null);
  assert.equal(calls(values[5])[0].name, 'g');
});

test('all calls are in the order of the script and include those in arguments', () => {
  const file = parse(service);
  assert.deepEqual(
    allCalls(file).map((each) => each.name),
    ['service', 'replicas', 'routes', 'post', 'get', 'handle', 'service'],
  );
  assert.deepEqual(allCalls(call(call(file, 'service'), 'routes')).map((each) => each.name), ['post', 'get', 'handle']);
  assert.equal(argument(allCalls(file, 'handle')[0], 'timeout').value, 2.5);
});

test('ranges, source and comments', () => {
  const file = parse(service);
  const replicas = allCalls(file, 'replicas')[0];
  assert.equal(replicas.source, 'replicas(3)');
  assert.deepEqual(replicas.range.start, { offset: service.indexOf('replicas'), line: 3, column: 5 });
  assert.deepEqual(replicas.range.end, { offset: service.indexOf('replicas') + 11, line: 3, column: 16 });
  assert.deepEqual(file.comments.map((each) => [each.text, each.block, each.source]), [['The order service', false, '// The order service']]);
  assert.equal(file.text, service);
});

test('a file is plain objects', () => {
  const file = parse(service);
  assert.deepEqual(JSON.parse(JSON.stringify(file)), file);
});

test('a script with mistakes gives its problems and what could be read', () => {
  const file = parse('pkg("a") {\n    allow("x"\n}');
  assert.equal(file.valid, false);
  assert.equal(file.problems[0].severity, 'error');
  assert.equal(file.problems[0].message, "Missing ')' to end the arguments of the call");
  assert.deepEqual(file.problems[0].range.start, { offset: 21, line: 2, column: 11 });
  assert.equal(argument(call(call(file, 'pkg'), 'allow'), 0).value, 'x');

  assert.throws(() => parseOrThrow('pkg("a") {\n    allow("x"\n}'), (error) => {
    assert.ok(error instanceof DslSyntaxError);
    assert.ok(error instanceof Error);
    assert.equal(error.name, 'DslSyntaxError');
    assert.deepEqual(error.problems, file.problems);
    assert.equal(error.message, "2:11: Missing ')' to end the arguments of the call");
    return true;
  });
  assert.equal(parseOrThrow(service).valid, true);
});

test('the sample of the repository', () => {
  const sample = fs.readFileSync(path.join(__dirname, '../../samples/example.dsl'), 'utf8');
  const byterails = call(parseOrThrow(sample), 'byterails');
  assert.equal(calls(byterails, 'pkg').length, 37);
  assert.equal(argument(call(byterails, 'pkg'), 0).value, 'api');
});
