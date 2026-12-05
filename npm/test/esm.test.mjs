import assert from 'node:assert/strict';
import { test } from 'node:test';
import * as lang from '@flock/dsl-lang';
import { argument, call, parse } from '@flock/dsl-lang';

test('the package can be imported', () => {
  assert.deepEqual(Object.keys(lang).sort(), ['DslSyntaxError', 'allCalls', 'argument', 'call', 'calls', 'parse', 'parseOrThrow']);
  assert.equal(argument(call(parse('name("dsl")'), 'name'), 0).value, 'dsl');
});
