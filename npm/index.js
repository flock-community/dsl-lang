'use strict';

// dist/dsl-lang.js is the parser, compiled from Kotlin by ./gradlew :npm:npmPackage. It gives plain objects;
// the functions here find things in them. index.d.ts describes both.
const { parse } = require('./dist/dsl-lang.js');

class DslSyntaxError extends Error {
  constructor(problems) {
    super(problems.map((problem) => `${problem.range.start.line}:${problem.range.start.column}: ${problem.message}`).join('\n'));
    this.name = 'DslSyntaxError';
    this.problems = problems;
  }
}

function parseOrThrow(text) {
  const file = parse(text);
  if (!file.valid) throw new DslSyntaxError(file.problems);
  return file;
}

// A file and a block have statements; a call has those of its block
function statements(parent) {
  if (parent.kind === 'call') return parent.block ? parent.block.statements : [];
  return parent.statements;
}

function calls(parent, name) {
  return statements(parent).filter((statement) => statement.kind === 'call' && (name === undefined || statement.name === name));
}

function call(parent, name) {
  return statements(parent).find((statement) => statement.kind === 'call' && statement.name === name);
}

function allCalls(parent, name) {
  const found = [];
  const collect = (value) => {
    switch (value.kind) {
      case 'call':
        if (name === undefined || value.name === name) found.push(value);
        value.arguments.forEach((argument) => collect(argument.value));
        if (value.block) value.block.statements.forEach(collect);
        break;
      case 'block':
        value.statements.forEach(collect);
        break;
      case 'qualified':
        collect(value.receiver);
        collect(value.selector);
        break;
    }
  };
  statements(parent).forEach(collect);
  return found;
}

function argument(ofCall, nameOrIndex) {
  const found = typeof nameOrIndex === 'number'
    ? ofCall.arguments[nameOrIndex]
    : ofCall.arguments.find((candidate) => candidate.name === nameOrIndex);
  return found && found.value;
}

module.exports = { parse, parseOrThrow, DslSyntaxError, calls, call, allCalls, argument };
